package com.constx.onvyra.data.ai.tools

import com.constx.onvyra.data.ai.MCP_TOOL_SEARCH
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.ai.core.Tool
import me.rerere.ai.provider.TextGenerationResult
import me.rerere.ai.ui.ServerToolStatus
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.util.HttpErrorCategory
import me.rerere.ai.util.HttpException
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AgentDelegationTest {
    @Test fun providerReadIsReportedForItsWorkerWithoutExecutingItAgain() = runTest {
        val records = mutableListOf<Pair<String, UIMessagePart.Tool>>()
        val source = UIMessagePart.ServerTool("provider-call", "web_search",
            input = Json.parseToJsonElement("""{"type":"open_page","url":"https://example.org/story?token=private"}"""),
            status = ServerToolStatus.COMPLETED)

        val result = investigateSubtask(
            Subtask("Research", "Check the original article"),
            emptyList(),
            reportStep = {},
            onHostedTool = { worker, tool -> records += worker to tool },
        ) { _, _ ->
            TextGenerationResult("test", "fixture",
                UIMessage.assistant("The article was checked.").copy(parts = listOf(
                    source.copy(status = ServerToolStatus.IN_PROGRESS),
                    source,
                    source,
                    UIMessagePart.Text("The article was checked."),
                )))
        }

        assertEquals("The article was checked.", result)
        val (worker, record) = records.single()
        assertEquals("Research", worker)
        assertEquals("provider_web_fetch", record.toolName)
        assertEquals("https://example.org/story", record.inputAsJson().jsonObject.getValue("url").jsonPrimitive.content)
        assertTrue(record.isExecuted)
        assertFalse(record.input.contains("private"))
    }

    private val tasks = listOf(
        Subtask("Inspect", "Inspect the supplied evidence"),
        Subtask("Review", "Review the proposed approach"),
    )

    @Test
    fun configuredWorkersWaitIndependentlyForRealToolResultsAndReturnEvidence() = runTest {
        val calls = mutableSetOf<String>()
        val permit = CompletableDeferred<Unit>()
        val firstTool = Tool("workspace_write_file", "Update an assigned file", execute = { error("Use bridge") })
        val secondTool = Tool("generate_native_image", "Generate approved image", execute = { error("Use bridge") })
        val original = UIMessagePart.Image("file:///initial.png")
        val generated = UIMessagePart.Image("file:///result.png")
        fun slot(definition: Tool): AgentExecutionSlot = AgentExecutionSlot(
            tools = listOf(definition),
            newRequest = {
                { messages, offered ->
                    val reply = if (messages.size == 2) {
                        assertSame(definition, offered.single())
                        assertEquals(original, messages.last().parts.filterIsInstance<UIMessagePart.Image>().single())
                        UIMessage.assistant("").copy(parts = listOf(UIMessagePart.Tool(
                            "fixture-${definition.name}", definition.name, "{}",
                        )))
                    } else {
                        val result = messages.last().getTools().single()
                        if (definition == secondTool) assertEquals(listOf(generated), result.output)
                        else assertEquals(listOf(UIMessagePart.Text("Updated assigned file.")), result.output)
                        UIMessage.assistant("Verified the assigned result.")
                    }
                    TextGenerationResult("fixture", "fixture", reply, "stop")
                }
            },
            requestGate = AgentRequestGate(),
        )
        val task = async {
            runAgentWorkerSlots(tasks, listOf(slot(firstTool), slot(secondTool)),
                executeTool = { worker, tool, _ ->
                    calls += worker
                    permit.await()
                    if (tool == secondTool) listOf(generated) else listOf(UIMessagePart.Text("Updated assigned file."))
                },
                requestImages = listOf(original),
                onProgress = {},
            )
        }
        runCurrent()
        assertEquals(setOf("Inspect", "Review"), calls)
        advanceTimeBy(180_000)
        assertFalse(task.isCompleted)
        permit.complete(Unit)
        val rows = task.await()
        assertTrue(rows.all { it.status == AgentDelegationStatus.COMPLETED })
        assertTrue(rows[0].detail.orEmpty().contains("Updated assigned file."))
        assertTrue(rows[1].detail.orEmpty().contains("工具已返回图片"))
    }

    @Test
    fun aDeferredMcpToolCanOnlyExecuteOnceDeclaredAndReceivesItsOriginalDefinition() = runTest {
        val registry = List(17) { index ->
            Tool("mcp__Fixture__tool_$index", "Fixture", execute = { error("Use bridge") })
        }
        val expected = registry.last()
        val observed = mutableListOf<String>()
        fun reply(vararg parts: UIMessagePart) =
            TextGenerationResult("fixture", "fixture", UIMessage.assistant("").copy(parts = parts.toList()), "stop")
        val findings = investigateSubtask(
            tasks.first(),
            registry,
            reportStep = {},
            executeTool = { _, tool, call ->
                assertSame(expected, tool)
                observed += call.toolCallId
                listOf(UIMessagePart.Text("Verified remote result"))
            },
        ) { messages, offered ->
            when (messages.size) {
                2 -> {
                    assertEquals(listOf(MCP_TOOL_SEARCH), offered.map(Tool::name))
                    reply(
                        UIMessagePart.Tool("undeclared", expected.name, "{}"),
                        UIMessagePart.Tool("lookup", MCP_TOOL_SEARCH, """{"tool_names":["${expected.name}"]}"""),
                    )
                }
                3 -> {
                    assertEquals(setOf(expected.name, MCP_TOOL_SEARCH), offered.map(Tool::name).toSet())
                    assertTrue(messages.last().getTools().first().output.single().toString().contains("unavailable"))
                    reply(
                        UIMessagePart.Tool("malformed", expected.name, "invalid"),
                        UIMessagePart.Tool("approved", expected.name, "{}"),
                    )
                }
                else -> reply(UIMessagePart.Text("The remote result is ready."))
            }
        }
        assertEquals(listOf("approved"), observed)
        assertTrue(findings.contains("Verified remote result"))
    }

    @Test
    fun bothSubtasksStartBeforeEitherCanFinish() = runTest {
        val started = mutableSetOf<String>()
        val release = CompletableDeferred<Unit>()
        val parent = async {
            runSubtasks(tasks, onProgress = {}) { task, _ ->
                started += task.name
                release.await()
                task.assignment
            }
        }

        runCurrent()
        assertEquals(tasks.map { it.name }.toSet(), started)
        assertFalse(parent.isCompleted)

        release.complete(Unit)
        val results = parent.await()
        assertEquals(tasks.map { it.name }, results.map { it.name })
        assertEquals(tasks.map { it.assignment }, results.map { it.detail })
        assertEquals(listOf(AgentDelegationStatus.COMPLETED, AgentDelegationStatus.COMPLETED), results.map { it.status })
    }

    @Test
    fun additionalAssignmentsStayQueuedUntilAWorkerSlotOpens() = runTest {
        val batch = tasks + Subtask("Verify", "Verify an independent detail")
        val gates = batch.associate { it.name to CompletableDeferred<Unit>() }
        var progress = emptyList<AgentDelegationProgress>()
        val parent = async {
            runSubtasks(batch, onProgress = { progress = it }) { task, reportStep ->
                reportStep("Reading ${task.name}")
                gates.getValue(task.name).await()
                reportStep("Checking ${task.name}")
                "Result"
            }
        }

        runCurrent()
        assertEquals(
            listOf(AgentDelegationStatus.RUNNING, AgentDelegationStatus.RUNNING, AgentDelegationStatus.QUEUED),
            progress.map { it.status },
        )
        assertEquals(listOf("Reading ${batch[0].name}", "Reading ${batch[1].name}", null),
            progress.map { it.currentStep })
        assertEquals(listOf("分析任务", "Reading ${batch.first().name}"), progress.first().activity)
        assertEquals(emptyList<String>(), progress.last().activity)

        gates.getValue(batch.first().name).complete(Unit)
        runCurrent()
        assertEquals(
            listOf(AgentDelegationStatus.COMPLETED, AgentDelegationStatus.RUNNING, AgentDelegationStatus.RUNNING),
            progress.map { it.status },
        )
        gates.values.forEach { it.complete(Unit) }
        val completed = parent.await()
        assertEquals(batch.map { it.name }, completed.map { it.name })
        assertEquals(batch.map { listOf("分析任务", "Reading ${it.name}", "Checking ${it.name}") },
            completed.map { it.activity })
    }

    @Test
    fun stoppingParentCancelsBothRunningSubtasks() = runTest {
        val stopped = mutableSetOf<String>()
        var progress = emptyList<AgentDelegationProgress>()
        val parent = launch {
            runSubtasks(tasks, onProgress = { progress = it }) { task, _ ->
                try {
                    awaitCancellation()
                } finally {
                    stopped += task.name
                }
            }
        }

        runCurrent()
        assertEquals(listOf(AgentDelegationStatus.RUNNING, AgentDelegationStatus.RUNNING), progress.map { it.status })
        parent.cancelAndJoin()

        assertEquals(tasks.map { it.name }.toSet(), stopped)
        assertEquals(listOf(AgentDelegationStatus.CANCELLED, AgentDelegationStatus.CANCELLED), progress.map { it.status })
    }

    @Test
    fun failedSubtaskDoesNotCancelItsSibling() = runTest {
        val release = CompletableDeferred<Unit>()
        var progress = emptyList<AgentDelegationProgress>()
        val parent = async {
            runSubtasks(tasks, onProgress = { progress = it }) { task, _ ->
                if (task == tasks.first()) error("Simulated provider failure")
                release.await()
                "Independent result"
            }
        }

        runCurrent()
        assertEquals(listOf(AgentDelegationStatus.FAILED, AgentDelegationStatus.RUNNING), progress.map { it.status })
        assertFalse(parent.isCompleted)

        release.complete(Unit)
        val results = parent.await()
        assertEquals(AgentDelegationStatus.FAILED, results[0].status)
        assertEquals(AgentDelegationStatus.COMPLETED, results[1].status)
        assertEquals("Independent result", results[1].detail)
    }

    @Test
    fun workerHistoryContainsItsOwnToolActivityWithoutUrlSecrets() = runTest {
        val work = tasks.first()
        val fetch = Tool(name = "web_fetch", description = "Read a source") {
            listOf(UIMessagePart.Text("Verified source"))
        }
        val results = runSubtasks(listOf(work), onProgress = {}) { assignment, reportStep ->
            investigateSubtask(assignment, listOf(fetch), reportStep) { messages, _ ->
                val reply = if (messages.size == 2) {
                    val progress = UIMessage.assistant("Checking the original source")
                    progress.copy(parts = progress.parts + UIMessagePart.Tool(
                        toolCallId = "first-source",
                        toolName = fetch.name,
                        input = """{"url":"https://docs.example.org/report?token=private-value"}""",
                    ))
                } else {
                    assertEquals("Verified source", messages.last().getTools().single().output.single()
                        .let { (it as UIMessagePart.Text).text })
                    UIMessage.assistant("Confirmed")
                }
                TextGenerationResult(id = "test-response", model = "test-model", message = reply)
            }
        }
        val worker = results.single()
        assertEquals("Confirmed", worker.detail)
        assertEquals(
            listOf("分析任务", "进展 · Checking the original source", "读取网页 · docs.example.org", "整理工具结果"),
            worker.activity,
        )
    }

    @Test
    fun productiveWorkerKeepsItsToolsThroughLongInvestigation() = runTest {
        var executions = 0
        val reader = Tool(name = "web_fetch", description = "Read a source") {
            listOf(UIMessagePart.Text("Recorded evidence ${++executions}"))
        }
        val results = runSubtasks(listOf(tasks.first()), onProgress = {}) { assignment, reportStep ->
            investigateSubtask(
                assignment, listOf(reader), reportStep,
                executeTool = { _, definition, call -> definition.execute(call.inputAsJson()) },
            ) { messages, tools ->
                val round = messages.size - 2
                assertEquals(listOf(reader.name), tools.map { it.name })
                val reply = if (round < 18) {
                    UIMessage.assistant("").copy(parts = List(5) { index ->
                        UIMessagePart.Tool(
                            "tool-$round-$index",
                            "web_fetch",
                            """{"url":"https://example.org/$round/$index"}""",
                        )
                    })
                } else {
                    assertEquals(
                        (86..90).map { "Recorded evidence $it" },
                        messages.last().getTools().map { (it.output.single() as UIMessagePart.Text).text },
                    )
                    UIMessage.assistant("Published evidence")
                }
                TextGenerationResult("test", "fixture", reply)
            }
        }
        assertEquals(90, executions)
        assertEquals(AgentDelegationStatus.COMPLETED, results.single().status)
        assertTrue(results.single().detail.orEmpty().startsWith("Published evidence"))
    }

    @Test
    fun identicalReadsReuseEarlierResultWhileOtherCallsContinue() = runTest {
        var executions = 0
        val reader = Tool(name = "web_fetch", description = "Read a source") {
            listOf(UIMessagePart.Text("Verified read ${++executions}"))
        }
        fun call(id: String, slug: String) =
            UIMessagePart.Tool(id, reader.name, """{"url":"https://example.org/$slug"}""")
        val result = runSubtasks(listOf(tasks.first()), onProgress = {}) { assignment, reportStep ->
            investigateSubtask(assignment, listOf(reader), reportStep) { messages, _ ->
                val response = when (messages.size) {
                    2 -> UIMessage.assistant("").copy(parts = listOf(call("first", "first"), call("duplicate", "first")))
                    3 -> UIMessage.assistant("").copy(parts = listOf(call("again", "first"), call("second", "second"), call("third", "third")))
                    else -> {
                        assertEquals(
                            listOf("Verified read 1", "Verified read 2", "Verified read 3"),
                            messages.last().getTools().map { (it.output.single() as UIMessagePart.Text).text },
                        )
                        UIMessage.assistant("Confirmed all three sources")
                    }
                }
                TextGenerationResult("test", "fixture", response, "stop")
            }
        }.single()
        assertEquals(3, executions)
        assertEquals(AgentDelegationStatus.COMPLETED, result.status)
        assertTrue(result.activity.any { it.startsWith("复用本轮读取") })
    }

    @Test
    fun repeatingOnlyTheSameCachedReadStopsAndKeepsTheEvidence() = runTest {
        var executions = 0
        var requests = 0
        val reader = Tool(name = "web_fetch", description = "Read a source") {
            executions++
            listOf(UIMessagePart.Text("Verified source evidence"))
        }
        val worker = runSubtasks(listOf(tasks.first()), onProgress = {}) { assignment, reportStep ->
            investigateSubtask(assignment, listOf(reader), reportStep) { _, _ ->
                TextGenerationResult("test", "fixture", UIMessage.assistant("").copy(parts = listOf(
                    UIMessagePart.Tool("read-${++requests}", reader.name, """{"url":"https://example.org/source"}"""),
                )))
            }
        }.single()
        assertEquals(1, executions)
        assertEquals(4, requests)
        assertEquals(AgentDelegationStatus.FAILED, worker.status)
        assertTrue(worker.hasPartialEvidence)
        assertTrue(worker.detail.orEmpty().contains("Verified source evidence"))
    }

    @Test
    fun quotaAfterToolUsePreservesThatWorkersCollectedEvidence() = runTest {
        val reader = Tool(name = "web_fetch", description = "Read a source") {
            listOf(UIMessagePart.Text("Independent source excerpt"))
        }
        val results = runSubtasks(listOf(tasks.first()), onProgress = {}) { assignment, reportStep ->
            investigateSubtask(assignment, listOf(reader), reportStep) { messages, _ ->
                if (messages.size > 2) {
                    throw HttpException("https://provider.example?secret=123", HttpErrorCategory.QUOTA_EXHAUSTED)
                }
                TextGenerationResult("test", "fixture", UIMessage.assistant("").copy(parts = listOf(
                    UIMessagePart.Tool("read", "web_fetch", """{"url":"https://example.org"}"""),
                )))
            }
        }
        val worker = results.single()
        assertEquals(AgentDelegationStatus.FAILED, worker.status)
        assertTrue(worker.hasPartialEvidence)
        assertTrue(worker.detail.orEmpty().contains("Independent source excerpt"))
        assertTrue(worker.detail.orEmpty().contains("额度不足"))
        assertFalse(worker.detail.orEmpty().contains("secret=123"))
    }

    @Test
    fun incompleteDsmlToolRequestIsNeverExecutedOrDisplayedAndKeepsEarlierEvidence() = runTest {
        var called = 0
        val reader = Tool(name = "web_fetch", description = "Read a source") {
            called++
            listOf(UIMessagePart.Text("Earlier independent excerpt"))
        }
        val result = runSubtasks(listOf(tasks.first()), onProgress = {}) { assignment, reportStep ->
            investigateSubtask(assignment, listOf(reader), reportStep) { messages, _ ->
                val reply = if (messages.size == 2) {
                    UIMessage.assistant("").copy(parts = listOf(
                        UIMessagePart.Tool("verified-read", "web_fetch", """{"url":"https://example.org"}"""),
                    ))
                } else UIMessage.assistant(
                    """
                    One other source still needs verification.
                    < | | DSML | | calls>
                    < | | DSML | | invoke name="web_fetch">
                    < | | DSML | | parameter name="url" string="true">https://unexecuted.example.org/</ | | DSML | | parameter>
                    </ | | DSML | | invoke>
                    """.trimIndent(),
                )
                TextGenerationResult("test", "fixture", reply, "stop")
            }
        }.single()
        assertEquals(1, called)
        assertEquals(AgentDelegationStatus.FAILED, result.status)
        assertTrue(result.hasPartialEvidence)
        val detail = result.detail.orEmpty()
        assertTrue(detail.contains("Earlier independent excerpt"))
        assertTrue(detail.contains("One other source still needs verification."))
        assertTrue(detail.contains("该请求未执行"))
        assertFalse(detail.contains("DSML"))
        assertFalse(detail.contains("unexecuted.example.org"))
        assertEquals("", "<｜DSML｜function_calls>".withoutAgentToolMarkup())
    }

    @Test
    fun onlyCompleteEnabledWebReadsWithValidArgumentsAreDecoded() {
        val reader = createWebFetchTool(WebPageFetcher(OkHttpClient()))
        val body = """
            <||DSML||invoke name="web_fetch">
            <||DSML||parameter name="url" string="true">https://example.org/verified</||DSML||parameter>
            </||DSML||invoke>
        """.trimIndent()
        val block = "<||DSML||calls>\n$body\n</||DSML||calls>"
        assertEquals("web_fetch", parseAgentDsmlWebReads(block, listOf(reader))?.single()?.toolName)
        assertNull(parseAgentDsmlWebReads(block, emptyList()))
        assertNull(parseAgentDsmlWebReads(block.replace("https://example.org/verified", "http://127.0.0.1/private"), listOf(reader)))
        assertNull(parseAgentDsmlWebReads(block.replace("name=\"url\"", "name=\"body\""), listOf(reader)))
        assertNull(parseAgentDsmlWebReads(block.replace("string=\"true\"", "string=\"false\""), listOf(reader)))
        assertNull(parseAgentDsmlWebReads(block.replace("</||DSML||calls>", "</||DSML||function_calls>"), listOf(reader)))
        assertNull(parseAgentDsmlWebReads("```xml\n$block\n```", listOf(reader)))
        assertNull(parseAgentDsmlWebReads("$block\nUnexpected trailing text.", listOf(reader)))
        val forbidden = reader.copy(name = "workspace_write_file")
        val mixed = "<||DSML||calls>\n$body\n${body.replace("web_fetch", forbidden.name)}\n</||DSML||calls>"
        assertNull(parseAgentDsmlWebReads(mixed, listOf(reader, forbidden)))
        val multipleReads = "<||DSML||calls>\n$body\n$body\n$body\n</||DSML||calls>"
        assertEquals(3, parseAgentDsmlWebReads(multipleReads, listOf(reader))?.size)
    }

    @Test
    fun filteredStructuredResponseDoesNotExecuteItsCall() = runTest {
        var reads = 0
        val reader = Tool(name = "web_fetch", description = "Read a source") {
            reads++
            listOf(UIMessagePart.Text("Unexpected source"))
        }
        val result = runSubtasks(listOf(tasks.first()), onProgress = {}) { assignment, reportStep ->
            investigateSubtask(assignment, listOf(reader), reportStep) { _, _ ->
                val response = UIMessage.assistant("").copy(parts = listOf(
                    UIMessagePart.Tool("filtered", reader.name, """{"url":"https://example.org"}"""),
                ))
                TextGenerationResult("test", "fixture", response, "content_filter")
            }
        }.single()
        assertEquals(0, reads)
        assertEquals(AgentDelegationStatus.FAILED, result.status)
        assertFalse(result.hasPartialEvidence)
    }

    @Test
    fun responsesIncompleteSuffixRetainsTruncatedTextAndDropsFilteredText() = runTest {
        val reports = runSubtasks(tasks, onProgress = {}) { assignment, reportStep ->
            investigateSubtask(assignment, emptyList(), reportStep) { _, _ ->
                val first = assignment == tasks.first()
                TextGenerationResult("test", "fixture", UIMessage.assistant(
                    if (first) "The model returned a partial source" else "Filtered model text",
                ), if (first) "incomplete:max_output_tokens" else "incomplete:content_filter")
            }
        }
        val truncated = reports.first()
        val filtered = reports.last()
        assertEquals(listOf(AgentDelegationStatus.FAILED, AgentDelegationStatus.FAILED), reports.map { it.status })
        assertTrue(truncated.hasPartialEvidence)
        assertTrue(truncated.detail.orEmpty().contains("partial source"))
        assertFalse(filtered.hasPartialEvidence)
        assertFalse(filtered.detail.orEmpty().contains("Filtered model text"))
    }
}
