package com.constx.onvyra.data.ai

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.constx.onvyra.data.datastore.NetworkSetting
import com.constx.onvyra.data.datastore.Settings
import com.constx.onvyra.data.ai.tools.AgentDelegationProgress
import com.constx.onvyra.data.ai.tools.AgentDelegationStatus
import com.constx.onvyra.data.model.Assistant
import com.constx.onvyra.data.model.ChatAgentRunStatus
import com.constx.onvyra.data.model.ChatPlan
import com.constx.onvyra.data.model.Conversation
import com.constx.onvyra.service.hasCurrentPlan
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.ai.core.MessageRole
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ProviderManager
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.ToolApprovalState
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.uuid.Uuid

@RunWith(AndroidJUnit4::class)
class GenerationLoopAgentDispatchTest {
    @Test
    fun dispatchAndWorkerToolAreVisibleBeforeTheMainAssistantChecksTheResult() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val model = Model(modelId = "agent-dispatch-fixture")
        val assistant = Assistant(chatModelId = model.id, streamOutput = false)
        val provider = ProviderSetting.OpenAI(
            baseUrl = "https://agent-dispatch-fixture.example.test/v1", apiKey = "", models = listOf(model),
        )
        val settings = Settings(
            providers = listOf(provider), assistants = listOf(assistant),
            assistantId = assistant.id, chatModelId = model.id,
            networkSetting = NetworkSetting(enableAutoRetry = false),
        )
        val request = UIMessage.user("核查来源")
        val notice = "我先安排 1 个子代理核查来源，拿到结果后由我汇总。"
        val history = AgentWorkflowHistory(request.id, ChatAgentRunStatus.COMPLETED, listOf(
            AgentDelegationProgress("资料员", AgentDelegationStatus.COMPLETED, detail = "已核对"),
        ))
        val workerCall = UIMessagePart.Tool(
            toolCallId = "worker_fixture_tool",
            toolName = "workspace_write_file",
            input = """{"path":"fixture.txt"}""",
            approvalState = ToolApprovalState.Pending,
            metadata = JsonObject(mapOf("onvyra_agent_worker_name" to JsonPrimitive("资料员"))),
        )
        val events = CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val outgoing = chain.request()
            val payload = Json.parseToJsonElement(Buffer().also { outgoing.body!!.writeTo(it) }.readUtf8()).jsonObject
            val sent = payload.getValue("messages").jsonArray.map { it.jsonObject }
            assertFalse(sent.any { it["role"]?.jsonPrimitive?.content == "assistant" })
            assertTrue(sent.any { it["role"]?.jsonPrimitive?.content == "user" &&
                it["content"].toString().contains("核查来源") })
            assertTrue(sent.any { it["role"]?.jsonPrimitive?.content == "system" &&
                it["content"].toString().contains("Verified fixture output") })
            events += "main-request"
            Response.Builder().request(outgoing).protocol(Protocol.HTTP_1_1).code(200).message("Fixture")
                .body("""{"id":"reply","model":"agent-dispatch-fixture","choices":[{"index":0,"finish_reason":"stop","message":{"role":"assistant","content":"已核对来源。"}}]}"""
                    .toResponseBody("application/json".toMediaType())).build()
        }.build()
        try {
            var dispatchMessage: UIMessage? = null
            var finalMessages = emptyList<UIMessage>()
            val toolSnapshots = mutableListOf<UIMessagePart.Tool>()
            withTimeout(10_000) {
                GenerationLoop(context, ProviderManager(client, context), Json).generateText(
                    settings = settings, model = model, messages = listOf(request), assistant = assistant,
                    maxSteps = 1, startNewMessage = true,
                    prepareAgentHandoff = { messages, onDispatch, publishWorkerTool, onArchive ->
                        assertEquals(listOf(request), messages)
                        onDispatch(notice)
                        events += "worker-start"
                        publishWorkerTool(workerCall)
                        publishWorkerTool(workerCall.copy(
                            approvalState = ToolApprovalState.Approved,
                            output = listOf(UIMessagePart.Text("Verified fixture output")),
                        ))
                        onArchive(history)
                        "Verify and use the outcome. Verified fixture output."
                    },
                ).collect { chunk ->
                    when (chunk) {
                        is GenerationChunk.Messages -> {
                            chunk.agentDispatchReceipt?.let { receipt ->
                                val latest = chunk.messages.last()
                                if (latest.getTools().isEmpty()) {
                                    assertTrue(events.isEmpty())
                                    events += "dispatch"
                                    dispatchMessage = latest
                                    assertEquals(notice, latest.toText())
                                } else {
                                    assertTrue(latest.getTools().single().isPending)
                                    events += "worker-approval"
                                }
                                receipt.complete(Unit)
                            }
                            finalMessages = chunk.messages
                            chunk.messages.last().getTools().singleOrNull()?.let(toolSnapshots::add)
                        }
                    }
                }
            }
            assertEquals(listOf("dispatch", "worker-start", "worker-approval", "main-request"), events.toList())
            val response = finalMessages.single { it.role == MessageRole.ASSISTANT }
            assertEquals(dispatchMessage?.id, response.id)
            assertEquals(history, response.agentWorkflowHistory())
            assertEquals(request.id, dispatchMessage?.agentWorkflowRequestId())
            assertEquals(listOf(notice, "已核对来源。"), response.parts.filterIsInstance<UIMessagePart.Text>().map { it.text })
            assertTrue(toolSnapshots.any { it.isPending && it.agentWorkerName() == "资料员" })
            assertEquals("Verified fixture output", response.getTools().single().output.single().let {
                (it as UIMessagePart.Text).text
            })
            assertEquals("已核对来源。", response.withoutAgentDispatch().toText().trim())
            val conversation = Conversation.ofId(Uuid.random()).updateCurrentMessages(finalMessages)
            assertTrue(conversation.hasCurrentPlan(ChatPlan("已核对来源。", generating = false, messageId = response.id)))
        } finally {
            client.dispatcher.executorService.shutdown()
            client.connectionPool.evictAll()
        }
    }
}
