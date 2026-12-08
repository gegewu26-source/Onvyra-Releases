package com.constx.onvyra.service

import com.constx.onvyra.data.model.ChatAgentRun
import com.constx.onvyra.data.model.ChatAgentRunStatus
import com.constx.onvyra.data.model.ChatCommand
import com.constx.onvyra.data.model.ChatPlan
import com.constx.onvyra.data.model.Conversation
import com.constx.onvyra.data.model.ConversationConfig
import com.constx.onvyra.data.model.ConversationTask
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class SubagentRequestTest {
    @Test
    fun explicitRequestsOpenTheSameWorkflowWithoutACommand() {
        val examples = listOf(
            "请使用子代理帮我核对这些文件。",
            "请派两个独立的子智能体并行检查。",
            "查一下今天的新闻，调用几个子代理分头找。",
            "能不能让子代理帮我找两种解释？",
            "派两个子带理去核对信息",
            "Please use two independent subagents to verify the numbers.",
            "Could you spawn two sub-agents to process the files?",
        )
        for (text in examples) {
            val queued = QueuedMessage(parts = listOf(UIMessagePart.Text(text)))
            assertTrue(text, queued.requestsSubagents())
            assertEquals(text, queued.id, taskForQueuedMessage(null, queued)?.originId)
            assertTrue(text, taskForQueuedMessage(null, queued)?.useAgents == true)
        }
    }

    @Test
    fun explanationsQuestionsQuotesAndNegationDoNotLaunchAgents() {
        val examples = listOf(
            "子代理是什么？",
            "如何使用子代理？",
            "使用子代理有什么好处？",
            "上次用子代理是为什么？",
            "请解释“使用子代理查资料”是什么意思。",
            "例子：\n> 请使用子代理分析\n告诉我这句话的意思。",
            "不要调用子代理，直接回答。",
            "请不要用两个子智能体。",
            "What happens if I use subagents?",
            "Do not use subagents for this.",
            "The setting was called \"use subagents\".",
        )
        for (text in examples) {
            assertFalse(text, QueuedMessage(parts = listOf(UIMessagePart.Text(text))).requestsSubagents())
        }
        assertFalse(QueuedMessage(
            parts = listOf(UIMessagePart.Text("不用子代理")),
            commands = setOf(ChatCommand.AGENT),
        ).requestsSubagents())
        assertFalse(QueuedMessage(
            parts = listOf(UIMessagePart.Text("用子代理核对")),
            answer = false,
        ).requestsSubagents())
    }

    @Test
    fun storedUserVariantKeepsAgentChoiceThroughLaterMessagesAndBranches() {
        val original = UIMessage.user("查一下最新资料").copy(subagentRequested = true)
        val ordinaryVariant = UIMessage.user("不用子代理，自己查一下").copy(subagentRequested = false)
        val later = UIMessage.user("谢谢").copy(subagentRequested = false)
        val base = Conversation.ofId(Uuid.random())
            .updateCurrentMessages(listOf(original, UIMessage.assistant("已检查。"), later))
        val originalNode = base.messageNodes.first()
        val conversation = base.copy(messageNodes = listOf(
            originalNode.copy(messages = listOf(original, ordinaryVariant), selectIndex = 1),
        ) + base.messageNodes.drop(1))
        val stored = Json.decodeFromString<Conversation>(Json.encodeToString(conversation))

        assertTrue(stored.userTurnRequestedSubagents(original))
        assertFalse(stored.userTurnRequestedSubagents(ordinaryVariant))
        assertFalse(stored.userTurnRequestedSubagents(later))
        assertTrue(stored.retainEditedSubagentMode(original, UIMessage.user("改查另一篇").parts) == true)
        assertFalse(stored.retainEditedSubagentMode(original, UIMessage.user("不要用子代理，换另一篇").parts) == true)
    }

    @Test
    fun historicalDispatchCanRecoverTheOldestVariantWithoutLeakingToNewerBranches() {
        val original = UIMessage.user("检查这份清单")
        val unrelatedVariant = UIMessage.user("说说其他事情")
        val dispatch = UIMessage.assistant("").copy(parts = listOf(
            UIMessagePart.Text("我安排两个子代理。", JsonObject(mapOf("onvyra_agent_dispatch" to JsonPrimitive(true)))),
        ))
        val base = Conversation.ofId(Uuid.random()).updateCurrentMessages(listOf(original, dispatch))
        val conversation = base.copy(messageNodes = listOf(
            base.messageNodes.first().copy(messages = listOf(original, unrelatedVariant), selectIndex = 1),
            base.messageNodes.last(),
        ))
        assertTrue(conversation.userTurnRequestedSubagents(original))
        assertFalse(conversation.userTurnRequestedSubagents(unrelatedVariant))
        assertTrue(conversation.retainEditedSubagentMode(original, unrelatedVariant.parts) == true)
    }

    @Test
    fun editingAnAgentPlanRebindsTheTaskButDoesNotCarryOldResults() {
        val original = UIMessage.user("拟定方案").copy(subagentRequested = true)
        val edited = UIMessage.user("换一个方案").copy(subagentRequested = true)
        val previous = ConversationTask(
            originId = original.id,
            plan = ChatPlan("旧方案", generating = false),
            useAgents = true,
            agentRun = ChatAgentRun(original.id, ChatAgentRunStatus.COMPLETED, handoff = "Old execution"),
        )
        val task = requireNotNull(taskAfterUserEdit(previous, original.id, edited))
        val conversation = Conversation.ofId(Uuid.random()).copy(config = ConversationConfig())
            .updateCurrentMessages(listOf(edited)).withChatTask(task)

        assertEquals(edited.id, task.originId)
        assertEquals(edited.id, conversation.agentOrigin(conversation.chatTask))
        assertNull(task.agentRun)
        assertEquals("", task.plan?.text)
        assertEquals(false, task.plan?.generating)
    }
}
