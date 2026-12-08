package com.constx.onvyra.data.ai.tools

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.provider.TextGenerationResult
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.util.HttpErrorCategory
import me.rerere.ai.util.HttpException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class AgentWorkflowHttpIntegrationTest {
    @Test
    fun fourthResearchRoundExecutesDeepSeekTextWebFetchWithEarlierSearchAndReadResults() = runBlocking {
        ModelServer(textWebCalls = true).use { server ->
            val pageReads = CopyOnWriteArrayList<String>()
            val pageClient = OkHttpClient.Builder().addInterceptor { chain ->
                val request = chain.request()
                assertEquals("GET", request.method)
                pageReads += request.url.toString()
                val article = if (request.url.encodedPath == "/overview") "OVERVIEW_EVIDENCE" else "CONFIRMED_FROM_READABLE_ARTICLE"
                Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("Fixture")
                    .body(article.toResponseBody("text/plain".toMediaType())).build()
            }.build()
            try {
                val result = withTimeout(10_000) {
                    runAgentWorkflow(
                        request = UIMessage.user("Search today and read the original source"),
                        context = emptyList(),
                        tools = listOf(server.searchTool(), createWebFetchTool(WebPageFetcher(pageClient))),
                        newRequest = server::newRequest,
                        onProgress = {},
                    )
                }
                val left = result.rows.single { it.name == "Left" }
                assertEquals(AgentDelegationStatus.COMPLETED, left.status)
                assertTrue(left.detail.orEmpty().contains("CONFIRMED_FROM_READABLE_ARTICLE"))
                assertTrue(left.activity.any { it.contains("搜索资料") })
                assertTrue(left.activity.any { it.contains("读取网页 · public.example.test") })
                assertEquals(listOf("today verified findings", "confirm final source"), server.searchQueries.toList())
                assertEquals(listOf("https://public.example.test/overview", "https://public.example.test/news"), pageReads.toList())
                val workerCalls = server.requests.filter { it.stage == "left" }
                assertEquals(listOf(0, 1, 2, 3, 4), workerCalls.map { it.toolResults.size })
                assertTrue(workerCalls.last().toolResults.any { it.contains("CONFIRMED_FROM_READABLE_ARTICLE") })
                assertTrue(workerCalls.none { call -> call.messages.any { it.contains("DSML") } })
                assertTrue(server.requests.single { it.stage == "synthesize" }.messages.any {
                    it.contains("CONFIRMED_FROM_READABLE_ARTICLE")
                })
            } finally {
                pageClient.dispatcher.executorService.shutdownNow()
                pageClient.connectionPool.evictAll()
            }
        }
    }

    @Test
    fun ordinaryRequestPlansRunsBothWorkersInParallelThenSynthesizesTheirFindings() = runBlocking {
        ModelServer().use { server ->
            val stages = CopyOnWriteArrayList<List<AgentDelegationProgress>>()
            val notices = mutableListOf<String>()
            val result = withTimeout(10_000) {
                runAgentWorkflow(
                    request = UIMessage.user("Compare the two approaches"),
                    context = listOf(UIMessage.user("Main conversation context marker")),
                    tools = emptyList(),
                    newRequest = server::newRequest,
                    onDispatch = { notice ->
                        assertEquals(listOf("plan"), server.requests.map { it.stage })
                        assertFalse(stages.flatten().any { it.stage == AgentDelegationStage.WORKER })
                        notices += notice
                    },
                    onProgress = { stages.add(it) },
                )
            }

            val requests = server.requests.toList()
            val notice = notices.single()
            assertTrue(notice.contains("2 个子代理"))
            assertTrue(notice.contains("Left · Verify LEFT_ASSIGNMENT"))
            assertTrue(notice.contains("Right · Verify RIGHT_ASSIGNMENT"))
            assertEquals(notice, result.rows.first { it.stage == AgentDelegationStage.PLANNING }.detail)
            assertEquals(4, requests.size)
            assertEquals("plan", requests.first().stage)
            assertEquals(setOf("left", "right"), requests.subList(1, 3).map { it.stage }.toSet())
            assertEquals("synthesize", requests.last().stage)
            assertTrue(requests.first().messages.any { it.contains("Compare the two approaches") })
            assertTrue(stages.any { group -> group.count {
                it.stage == AgentDelegationStage.WORKER && it.status == AgentDelegationStatus.RUNNING
            } == 2 })
            for (request in requests.subList(1, 3)) {
                assertFalse(request.messages.any { it.contains("Main conversation context marker") })
                assertFalse("Worker should not receive the other assignment", request.messages.any {
                    it.contains(if (request.stage == "left") "RIGHT_ASSIGNMENT" else "LEFT_ASSIGNMENT")
                })
            }
            val synthesis = requests.last().messages.joinToString("\n")
            assertTrue(synthesis.contains("LEFT_EVIDENCE"))
            assertTrue(synthesis.contains("RIGHT_EVIDENCE"))
            assertTrue(result.handoff.contains("Combined verified findings"))
        }
    }

    @Test
    fun failedWorkerLeavesAnExplicitGapAndSuccessfulEvidenceStillReachesSynthesis() = runBlocking {
        ModelServer(failRight = true).use { server ->
            val result = withTimeout(10_000) {
                runAgentWorkflow(
                    request = UIMessage.user("Compare the two approaches"),
                    context = emptyList(),
                    tools = emptyList(),
                    newRequest = server::newRequest,
                    onProgress = {},
                )
            }

            val synthesis = server.requests.single { it.stage == "synthesize" }.messages.joinToString("\n")
            assertTrue(synthesis.contains("LEFT_EVIDENCE"))
            assertTrue(synthesis.contains("Right [FAILED]"))
            assertFalse(synthesis.contains("RIGHT_EVIDENCE"))
            val finalWorkers = result.rows.associateBy { it.name }
            assertEquals(AgentDelegationStatus.COMPLETED, finalWorkers.getValue("Left").status)
            assertEquals(AgentDelegationStatus.FAILED, finalWorkers.getValue("Right").status)
            assertTrue(result.handoff.contains("Combined verified findings"))
            assertTrue(result.hasUsableEvidence)
        }
    }

    @Test
    fun exhaustedQuotaInPlanningDoesNotStartWorkersOrSynthesis() = runBlocking {
        ModelServer(exhaustPlan = true).use { server ->
            val result = withTimeout(10_000) {
                runAgentWorkflow(
                    request = UIMessage.user("Compare the two approaches"),
                    context = emptyList(),
                    tools = emptyList(),
                    newRequest = server::newRequest,
                    onDispatch = { error("No assigned worker can start, so there must be no dispatch message") },
                    onProgress = {},
                )
            }

            assertEquals(listOf("plan"), server.requests.map { it.stage })
            assertEquals(AgentDelegationStatus.FAILED, result.rows.single().status)
            assertFalse(result.hasUsableEvidence)
            assertTrue(result.handoff.contains("额度不足"))
        }
    }

    private class ModelServer(
        private val failRight: Boolean = false,
        private val exhaustPlan: Boolean = false,
        private val textWebCalls: Boolean = false,
    ) : AutoCloseable {
        data class ModelCall(val stage: String, val messages: List<String>, val toolResults: List<String>)

        val requests = CopyOnWriteArrayList<ModelCall>()
        val searchQueries = CopyOnWriteArrayList<String>()
        private val workersArrived = CountDownLatch(2)
        private val executor = Executors.newFixedThreadPool(4)
        private val client = OkHttpClient()
        private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            executor = this@ModelServer.executor
            createContext("/model") { exchange -> exchange.use { respond(it) } }
            createContext("/lookup") { exchange -> exchange.use {
                val query = java.net.URLDecoder.decode(it.requestURI.rawQuery.orEmpty().substringAfter("query="), "UTF-8")
                searchQueries += query
                val path = if (query == "today verified findings") "overview" else "news"
                it.respondWith("""{"items":[{"title":"Original source","url":"https://public.example.test/$path"}]}""")
            } }
            start()
        }

        fun searchTool() = Tool(
            name = "search_web",
            description = "Search the fixture web index",
            parameters = {
                InputSchema.Obj(
                    properties = buildJsonObject { put("query", buildJsonObject { put("type", "string") }) },
                    required = listOf("query"),
                )
            },
            execute = { input: kotlinx.serialization.json.JsonElement ->
                val url = "http://127.0.0.1:${server.address.port}/lookup".toHttpUrl().newBuilder()
                    .addQueryParameter("query", input.jsonObject.text("query")).build()
                val response = withContext(Dispatchers.IO) {
                    client.newCall(Request.Builder().url(url).build()).execute().use {
                        check(it.isSuccessful)
                        checkNotNull(it.body).string()
                    }
                }
                listOf(UIMessagePart.Text(response))
            },
        )

        fun newRequest(): AgentModelRequest = { messages, _ ->
            val body = buildJsonObject {
                putJsonArray("messages") {
                    messages.forEach { add(buildJsonObject { put("text", it.toText()) }) }
                }
                putJsonArray("toolResults") {
                    messages.flatMap(UIMessage::getTools).filter { it.isExecuted }.forEach { tool ->
                        val output = tool.output.filterIsInstance<UIMessagePart.Text>().joinToString("\n") { it.text }
                        add(buildJsonObject { put("result", "${tool.toolName} $output") })
                    }
                }
            }.toString().toRequestBody("application/json".toMediaType())
            val url = "http://127.0.0.1:" + server.address.port + "/model"
            val request = Request.Builder().url(url).post(body).build()
            withContext(Dispatchers.IO) {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw HttpException(
                            "Fixture returned HTTP ${response.code}",
                            category = if (response.code == 402) HttpErrorCategory.QUOTA_EXHAUSTED else HttpErrorCategory.OTHER,
                            statusCode = response.code,
                        )
                    }
                    val reply = Json.parseToJsonElement(checkNotNull(response.body).string()).jsonObject
                    TextGenerationResult("fixture", "fixture", UIMessage.assistant(reply.text("text")), "stop")
                }
            }
        }

        private fun respond(exchange: HttpExchange) {
            val payload = Json.parseToJsonElement(exchange.requestBody.bufferedReader().use { it.readText() }).jsonObject
            val messages = payload.getValue("messages").jsonArray.map { it.jsonObject.text("text") }
            val toolResults = payload.getValue("toolResults").jsonArray.map { it.jsonObject.text("result") }
            val instruction = messages.firstOrNull().orEmpty()
            val stage = when {
                instruction.startsWith("You are the planning agent.") -> "plan"
                instruction.startsWith("You are the synthesis editor.") -> "synthesize"
                messages.getOrNull(1)?.contains("LEFT_ASSIGNMENT") == true -> "left"
                messages.getOrNull(1)?.contains("RIGHT_ASSIGNMENT") == true -> "right"
                else -> "unexpected"
            }
            requests.add(ModelCall(stage, messages, toolResults))
            if (stage == "plan" && exhaustPlan) {
                exchange.sendResponseHeaders(402, -1)
                return
            }
            if ((stage == "left" || stage == "right") && toolResults.isEmpty()) {
                workersArrived.countDown()
                if (!workersArrived.await(3, TimeUnit.SECONDS)) {
                    exchange.sendResponseHeaders(504, -1)
                    return
                }
            }
            if (stage == "unexpected" || (stage == "right" && failRight)) {
                exchange.sendResponseHeaders(503, -1)
                return
            }
            val text = when (stage) {
                "plan" -> """{"tasks":[{"name":"Left","assignment":"Verify LEFT_ASSIGNMENT"},{"name":"Right","assignment":"Verify RIGHT_ASSIGNMENT"}]}"""
                "left" -> if (textWebCalls) textWebReply(toolResults) else "LEFT_EVIDENCE"
                "right" -> "RIGHT_EVIDENCE"
                else -> "Combined verified findings"
            }
            exchange.respondWith(buildJsonObject { put("text", text) }.toString())
        }

        private fun textWebReply(results: List<String>): String = when {
            results.isEmpty() -> searchBlock("today verified findings")
            results.size == 1 && results.single().contains("https://public.example.test/overview") -> webReadBlock("overview")
            results.size == 2 && results.last().contains("OVERVIEW_EVIDENCE") -> searchBlock("confirm final source")
            results.size == 3 && results.last().contains("https://public.example.test/news") -> webReadBlock("news")
            results.any { it.contains("CONFIRMED_FROM_READABLE_ARTICLE") } -> "CONFIRMED_FROM_READABLE_ARTICLE"
            else -> "The source was not verified."
        }

        private fun searchBlock(query: String) = """
                <｜DSML｜function_calls>
                <｜DSML｜invoke name="web_search">
                <｜DSML｜parameter name="query" string="true">$query</｜DSML｜parameter>
                </｜DSML｜invoke>
                </｜DSML｜function_calls>
            """.trimIndent()

        private fun webReadBlock(path: String) = """
                Reading the original source from the search result.
                < | | DSML | | calls>
                < | | DSML | | invoke name="web_fetch">
                < | | DSML | | parameter name="url" string="true">https://public.example.test/$path</ | | DSML | | parameter>
                </ | | DSML | | invoke>
                </ | | DSML | | calls>
            """.trimIndent()

        private fun HttpExchange.respondWith(body: String) {
            val bytes = body.toByteArray()
            responseHeaders.set("Content-Type", "application/json")
            sendResponseHeaders(200, bytes.size.toLong())
            responseBody.write(bytes)
        }

        private fun JsonObject.text(name: String) = getValue(name).jsonPrimitive.content

        override fun close() {
            server.stop(0)
            executor.shutdownNow()
            client.dispatcher.executorService.shutdownNow()
            client.connectionPool.evictAll()
        }
    }
}
