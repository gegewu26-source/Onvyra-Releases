package com.constx.onvyra.data.ai.tools

import com.constx.onvyra.data.schedule.ScheduledTask
import com.constx.onvyra.data.schedule.ScheduledTaskDraft
import com.constx.onvyra.data.schedule.ScheduledTaskRepeat
import com.constx.onvyra.data.ai.requiresTaskToolApproval
import com.constx.onvyra.data.model.AndroidControlPermissionMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.Tool
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelAbility
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.ZonedDateTime
import kotlinx.datetime.LocalDateTime

class ScheduledTaskToolsTest {
    private val now = Instant.parse("2026-11-29T09:00:00Z").toEpochMilli()
    private val instruction = UIMessage(role = MessageRole.USER,
        parts = listOf(UIMessagePart.Text("每天早上八点给我全球新闻")))

    private fun arguments(time: String = "2026-11-30T08:00:00", repeat: String = "daily") = buildJsonObject {
        put("title", "每日全球新闻")
        put("prompt", "查找并总结执行时最新的全球新闻，用中文列出来源。")
        put("first_run_at", time)
        put("repeat", repeat)
        put("zone_id", "Asia/Shanghai")
    }

    private fun tool(
        message: () -> UIMessage? = { instruction },
        save: suspend (ScheduledTaskDraft, String) -> ScheduledTask,
    ) = createScheduledTaskTool(message, save, { now }, { "Asia/Shanghai" })

    @Test
    fun `chat scheduling saves the future prompt and returns the actual saved occurrence`() = runBlocking {
        var received: ScheduledTaskDraft? = null
        var request: String? = null
        val actualNext = Instant.parse("2026-11-30T00:00:00Z").toEpochMilli()
        val result = tool { draft, id ->
            received = draft
            request = id
            ScheduledTask(id = "saved-task", title = draft.title, prompt = draft.prompt,
                assistantId = "bound-by-app", firstRunAtMillis = draft.firstRunAtMillis,
                repeat = draft.repeat, zoneId = draft.zoneId, nextRunAtMillis = actualNext)
        }.payload(arguments())
        assertEquals(instruction.id.toString(), request)
        assertEquals(ScheduledTaskRepeat.DAILY, received?.repeat)
        assertEquals(actualNext, received?.firstRunAtMillis)
        assertEquals("saved", result.getValue("status").jsonPrimitive.content)
        assertEquals("saved-task", result.getValue("task_id").jsonPrimitive.content)
        assertEquals("2026-11-30T08:00+08:00", result.getValue("next_run_at").jsonPrimitive.content)
        assertEquals("chat_history", result.getValue("result_location").jsonPrimitive.content)
    }

    @Test
    fun `missing time unsupported repeat and past one off never reach persistence`() = runBlocking {
        var saves = 0
        val tool = tool { _, _ -> saves++; error("must not save") }
        val missingTime = JsonObject(arguments().filterKeys { it != "first_run_at" })
        listOf(missingTime, arguments(repeat = "monthly"),
            arguments(time = "2026-11-28T08:00:00", repeat = "once"), JsonNull).forEach {
            assertEquals("error", tool.payload(it).getValue("status").jsonPrimitive.content)
        }
        assertEquals(0, saves)
    }

    @Test
    fun `tool requires a current user instruction before saving`() = runBlocking {
        var saves = 0
        listOf(null, UIMessage(role = MessageRole.ASSISTANT, parts = instruction.parts)).forEach { message ->
            val result = tool({ message }) { _, _ -> saves++; error("must not save") }.payload(arguments())
            assertEquals("error", result.getValue("status").jsonPrimitive.content)
        }
        assertEquals(0, saves)
    }

    @Test
    fun `persistence or scheduler failure cannot be reported as a saved task`() = runBlocking {
        val result = tool { _, _ -> error("排程失败，请重试") }.payload(arguments())
        assertEquals("error", result.getValue("status").jsonPrimitive.content)
        assertFalse(result.containsKey("task_id"))
        assertFalse(result.containsKey("next_run_at"))
    }

    @Test
    fun `cancellation propagates to the generation session`() = runBlocking {
        try {
            tool { _, _ -> throw CancellationException("stopped") }.payload(arguments())
            fail("Cancellation must propagate")
        } catch (_: CancellationException) {
            // The generation must stop instead of sending a fabricated schedule result.
        }
    }

    @Test
    fun `system guidance remains identical across clocks zones and user turns`() {
        val tool = tool { _, _ -> error("not executed") }
        val model = Model(abilities = listOf(ModelAbility.TOOL))
        val guidance = tool.systemPrompt(model, emptyList())
        val elsewhere = createScheduledTaskTool({ null }, { _, _ -> error("not executed") },
            { now + 86_400_000 }, { "America/New_York" })
        assertEquals(guidance, elsewhere.systemPrompt(model, listOf(instruction)))
        assertTrue(guidance.contains("Do not fetch the news now"))
        assertTrue(guidance.contains("Ask the user to clarify"))
        assertEquals("", tool.systemPrompt(Model(abilities = emptyList()), emptyList()))
    }

    @Test
    fun `clock stays with the current request across midnight and tool calls without modifying the transcript`() {
        val first = UIMessage.user("earlier request")
        val image = UIMessagePart.Image("file:///original-image.webp")
        val user = UIMessage.user("schedule this in ten minutes")
            .copy(parts = listOf(UIMessagePart.Text("schedule this in ten minutes"), image),
                createdAt = LocalDateTime.parse("2026-11-29T23:59:50"))
        val call = UIMessage.assistant("").copy(parts = listOf(
            UIMessagePart.Tool(toolCallId = "first", toolName = "example", input = "{}",
                output = listOf(UIMessagePart.Text("result"))),
        ))
        val source = listOf(first, user, call)
        val reminder = UIMessage.user("synthetic reminder").copy(isSynthetic = true)
        val prepared = listOf(first, user, reminder, call)
        val model = Model(abilities = listOf(ModelAbility.TOOL))
        val tools = listOf(tool { _, _ -> error("not executed") })
        val start = ZonedDateTime.parse("2026-11-30T00:00:02+08:00[Asia/Shanghai]")
        val providerInput = prepared.withScheduleClock(source, model, tools, start)
        assertEquals(prepared.map { it.id }, providerInput.map { it.id })
        assertSame(first, providerInput[0])
        assertSame(reminder, providerInput[2])
        assertSame(call, providerInput[3])
        assertEquals(2, user.parts.size)
        assertSame(image, providerInput[1].parts[1])
        assertSame(user.parts[0], providerInput[1].parts[0])
        val metadata = (providerInput[1].parts.last() as UIMessagePart.Text).text
        assertTrue(metadata.contains("2026-11-29T23:59:50"))
        assertTrue(metadata.contains("2026-11-30T00:00:02+08:00[Asia/Shanghai]"))
        val nextStep = prepared + UIMessage.assistant("another tool step")
        assertEquals(providerInput, nextStep.withScheduleClock(source, model, tools, start).take(prepared.size))
        val abroad = start.withZoneSameInstant(java.time.ZoneId.of("America/New_York"))
        val abroadInput = prepared.withScheduleClock(source, model, tools, abroad)
        assertTrue((abroadInput[1].parts.last() as UIMessagePart.Text).text.contains("America/New_York"))
    }

    @Test
    fun `unavailable schedule tool image models and missing real user text leave input unchanged`() {
        val start = ZonedDateTime.parse("2026-11-29T12:00Z[UTC]")
        val model = Model(abilities = listOf(ModelAbility.TOOL))
        val tools = listOf(tool { _, _ -> error("not executed") })
        val source = listOf(instruction)
        assertSame(source, source.withScheduleClock(source, model, emptyList(), start))
        assertSame(source, source.withScheduleClock(source, model.copy(abilities = emptyList()), tools, start))
        assertSame(source, source.withScheduleClock(source, model.copy(modelId = "dall-e-3"), tools, start))
        listOf(instruction.copy(isContextCheckpoint = true), instruction.copy(isSynthetic = true),
            instruction.copy(parts = listOf(UIMessagePart.Image("file:///image.webp")))).forEach { user ->
            val unchanged = listOf(user)
            assertSame(unchanged, unchanged.withScheduleClock(unchanged, model, tools, start))
        }
        val truncated = listOf(UIMessage.assistant("compacted history"))
        assertSame(truncated, truncated.withScheduleClock(source, model, tools, start))
        val imageOnly = listOf(instruction.copy(parts = listOf(UIMessagePart.Image("file:///preview.webp"))))
        assertSame(imageOnly, imageOnly.withScheduleClock(source, model, tools, start))
        val toolResult = listOf(instruction.copy(parts = instruction.parts + UIMessagePart.Tool(
            toolCallId = "1", toolName = "example", input = "{}", output = listOf(UIMessagePart.Text("done")),
        )))
        assertSame(toolResult, toolResult.withScheduleClock(source, model, tools, start))
    }

    @Test
    fun `scheduling follows the existing conversation approval mode`() {
        val tool = tool { _, _ -> error("not executed") }
        assertTrue(requiresTaskToolApproval(AndroidControlPermissionMode.CONFIRM_CHANGES, tool, arguments()))
        assertFalse(requiresTaskToolApproval(AndroidControlPermissionMode.AUTONOMOUS, tool, arguments()))
        assertFalse(requiresTaskToolApproval(AndroidControlPermissionMode.FULL_ACCESS, tool, arguments()))
    }

    private suspend fun Tool.payload(arguments: JsonElement): JsonObject =
        Json.parseToJsonElement((execute(arguments).single() as UIMessagePart.Text).text).jsonObject
}
