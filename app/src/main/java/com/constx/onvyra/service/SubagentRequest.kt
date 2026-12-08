package com.constx.onvyra.service

import com.constx.onvyra.data.ai.hasAgentDispatchAnnouncement
import com.constx.onvyra.data.ai.agentWorkflowRequestId
import com.constx.onvyra.data.model.ChatCommand
import com.constx.onvyra.data.model.Conversation
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart

private const val AGENT_ZH = "(?:子代理|子智能体|子代[理里]|子带理|词代理|指代理|指代里)"
private const val AGENT_EN = """\bsub[ -]?agents?\b"""
private const val ACTION_ZH = "(?:使用|调用|启用|开启|动用|选用|采用|启动|派出?|分派|安排|调度|让|请|交给|分给|用|靠)"
private const val QUANTITY_ZH = """(?:(?:并行|同时|独立的|不同的|多个|几个|几位|一些|一组|一批|这个|该|[0-9一二两三四五六七八九十]+\s*(?:个|名|位))\s*)*"""
private const val ACTION_EN = """(?:use|launch|spawn|dispatch|assign|have|start|delegate\s+to)\s+"""
private const val QUANTITY_EN = """(?:(?:\d+|a|an|the|your|my|our|some|several|multiple|one|two|three|four|five|parallel|independent|different)\s+)*"""
private val ignoreQuotedContent = Regex("""(?s)```.*?(?:```|\z)|`[^`\n]*`|“[^”\n]*”|‘[^’\n]*’|"[^"\n]*"|(?m)^\s*>[^\n]*""")
private val requestClauses = Regex("""[^，,。！？!?；;\n]+[。！？!?；;]?""")
private val agentActionZh = Regex("""$ACTION_ZH\s*$QUANTITY_ZH\s*$AGENT_ZH""")
private val agentActionEn = Regex("""\b$ACTION_EN$QUANTITY_EN$AGENT_EN""", RegexOption.IGNORE_CASE)
private val negativeZh = Regex(
    """(?:不要|不用|不必|无需|别|禁止|避免|不需要|(?<!能)不能|不应|不许|不再|停止)\s*(?:再|去|让|对|需要)?\s*(?:$ACTION_ZH\s*)?$QUANTITY_ZH\s*$AGENT_ZH""",
)
private val negativeEn = Regex(
    """\b(?:do not|don['’]t|never|without|avoid|no need to)\s+(?:$ACTION_EN)?$QUANTITY_EN$AGENT_EN""",
    RegexOption.IGNORE_CASE,
)
private val informationalZh = Regex("""(?:怎么|怎样|如何|为什么|为何|是否支持|有没有|什么是|解释|介绍|举例|如果|假如|之前|上次|以前|曾经|已经|示例)""")
private val informationalZhSuffix = Regex("""^(?:是[什么否]|有什么|怎么用|如何用|怎么样|什么意思|好用吗|作为(?:关键词|标题|字符串)|吗[？?。]?$)""")
private val practicalZh = Regex("""(?:帮我|替我|给我|查|搜|找|跑|做|完成|处理|分析|检查|验证|实现|执行|整理|编写|读取|对比|生成|写|并行)""")
private val informationalEn = Regex(
    """\b(?:how|why|what|which|whether|explain|describe|if|when|previously|example)\b""",
    RegexOption.IGNORE_CASE,
)
private val directEnglish = Regex(
    """^(?:pls\s+|please\s+|now\s+|(?:can|could|would|will)\s+you\s+|i\s+(?:want|need)\s+you\s+to\s+|you\s+(?:may|should|must)\s+|then\s+)*$""",
    RegexOption.IGNORE_CASE,
)
private val practicalEnglish = Regex("""\b(?:to|for|so|on|and)\s+\p{L}+""", RegexOption.IGNORE_CASE)

internal enum class SubagentInstruction { REQUEST, DECLINE, UNSPECIFIED }

internal fun subagentInstruction(parts: List<UIMessagePart>): SubagentInstruction {
    val content = parts.filterIsInstance<UIMessagePart.Text>().joinToString("\n") { it.text }
    return requestClauses.findAll(content.replace(ignoreQuotedContent, " ")).fold(SubagentInstruction.UNSPECIFIED) { intent, match ->
        val clause = match.value.trim()
        val zh = agentActionZh.find(clause)
        val en = agentActionEn.find(clause)
        when {
            negativeZh.containsMatchIn(clause) || negativeEn.containsMatchIn(clause) -> SubagentInstruction.DECLINE
            zh != null -> {
                val before = clause.substring(0, zh.range.first)
                val after = clause.substring(zh.range.last + 1).trim()
                if (informationalZh.containsMatchIn(before) || informationalZhSuffix.containsMatchIn(after) ||
                    clause.last() in "？?" && !practicalZh.containsMatchIn(after)) intent
                else SubagentInstruction.REQUEST
            }
            en != null -> {
                val before = clause.substring(0, en.range.first)
                val after = clause.substring(en.range.last + 1)
                if (informationalEn.containsMatchIn(before) || !directEnglish.matches(before) ||
                    clause.last() == '?' && !practicalEnglish.containsMatchIn(after)) intent
                else SubagentInstruction.REQUEST
            }
            else -> intent
        }
    }
}

internal fun QueuedMessage.requestsSubagents(): Boolean = answer &&
    when (subagentInstruction(parts)) {
        SubagentInstruction.REQUEST -> true
        SubagentInstruction.DECLINE -> false
        SubagentInstruction.UNSPECIFIED -> ChatCommand.AGENT in commands
    }

internal fun Conversation.userTurnRequestedSubagents(message: UIMessage): Boolean {
    if (message.role != MessageRole.USER) return false
    message.subagentRequested?.let { return it }
    when (subagentInstruction(message.parts)) {
        SubagentInstruction.REQUEST -> return true
        SubagentInstruction.DECLINE -> return false
        SubagentInstruction.UNSPECIFIED -> Unit
    }
    val task = chatTask
    if (task?.agentRun?.requestId == message.id || task?.agentTurnId == message.id ||
        task?.originId == message.id && task.useAgents) return true

    val index = messageNodes.indexOfFirst { node -> node.messages.any { it.id == message.id } }
    if (index < 0) return false
    val node = messageNodes[index]
    return messageNodes.drop(index + 1).takeWhile { it.role != MessageRole.USER }.any { response ->
        response.messages.any { reply ->
            val origin = reply.agentWorkflowRequestId()
            if (origin != null) origin == message.id
            else node.messages.firstOrNull()?.id == message.id && reply.hasAgentDispatchAnnouncement()
        }
    }
}

internal fun Conversation.retainEditedSubagentMode(original: UIMessage, newParts: List<UIMessagePart>): Boolean? {
    if (original.role != MessageRole.USER) return null
    return when (subagentInstruction(newParts)) {
        SubagentInstruction.REQUEST -> true
        SubagentInstruction.DECLINE -> false
        SubagentInstruction.UNSPECIFIED -> userTurnRequestedSubagents(original)
    }
}
