package com.constx.onvyra.data.ai.tools

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart
import kotlin.uuid.Uuid

private const val MAX_DSML_CHARS = 12_000
private const val MAX_DSML_VALUE_CHARS = 4_096
private const val DSML = """[|｜](?:\s*[|｜])?\s*DSML\s*[|｜](?:\s*[|｜])?\s*"""
private const val DSML_BLOCKS = "function_calls|tool_calls|calls"
private val dsmlTag = Regex("""<\s*/?\s*$DSML(?:$DSML_BLOCKS|invoke|parameter)\b""", RegexOption.IGNORE_CASE)
private val openBlock = Regex("""<\s*$DSML($DSML_BLOCKS)\s*>""")
private val closeBlock = Regex("""<\s*/\s*$DSML($DSML_BLOCKS)\s*>""")
private val openInvocation = Regex("""<\s*${DSML}invoke\s+name="([a-z_]{1,40})"\s*>""")
private val closeInvocation = Regex("""<\s*/\s*${DSML}invoke\s*>""")
private val parameter = Regex(
    """<\s*${DSML}parameter\s+name="([A-Za-z][A-Za-z0-9_]{0,39})"\s+string="(true|false)"\s*>([^<>]*)<\s*/\s*${DSML}parameter\s*>""",
)

internal fun String.withoutAgentToolMarkup(): String =
    dsmlTag.find(this)?.range?.first?.let { substring(0, it) } ?: this

/** Accept only a complete, trailing web-read block from the model's own reply. */
internal fun parseAgentDsmlWebReads(
    text: String,
    available: List<Tool>,
): List<UIMessagePart.Tool>? {
    val start = dsmlTag.find(text)?.range?.first ?: return null
    if (text.length - start > MAX_DSML_CHARS) return null
    val introduction = text.substring(0, start)
    if (introduction.substringAfterLast('\n').isNotBlank() ||
        introduction.lineSequence().any { it.trimStart().startsWith("```") || it.trimStart().startsWith("~~~") }) return null

    val reader = DsmlReader(text, start)
    val block = reader.take(openBlock)?.groupValues?.get(1) ?: return null
    val calls = mutableListOf<UIMessagePart.Tool>()
    while (true) {
        val terminal = reader.take(closeBlock)
        if (terminal != null) {
            return calls.takeIf { it.isNotEmpty() && terminal.groupValues[1] == block && reader.atEnd() }
        }
        val name = when (reader.take(openInvocation)?.groupValues?.get(1)) {
            "search_web", "web_search" -> "search_web"
            "web_fetch" -> "web_fetch"
            else -> return null
        }
        val schema = available.firstOrNull { it.name == name }?.parameters?.invoke() as? InputSchema.Obj
            ?: return null
        val arguments = mutableMapOf<String, JsonElement>()
        while (reader.take(closeInvocation) == null) {
            val (_, key, stringFlag, content) = reader.take(parameter)?.groupValues ?: return null
            val field = schema.properties[key] as? JsonObject ?: return null
            if (key in arguments || content.length > MAX_DSML_VALUE_CHARS) return null
            arguments[key] = parseArgument(content.trim(), stringFlag == "true", field) ?: return null
        }
        if (!arguments.keys.containsAll(schema.required.orEmpty()) || !validReadArguments(name, arguments)) return null
        calls += UIMessagePart.Tool(
            toolCallId = "call_onvyra_${Uuid.random().toString().replace("-", "")}",
            toolName = name,
            input = JsonObject(arguments).toString(),
        )
    }
}

private fun parseArgument(text: String, isString: Boolean, field: JsonObject): JsonElement? {
    if (text.isBlank()) return null
    val value = when ((field["type"] as? JsonPrimitive)?.contentOrNull) {
        "string" -> JsonPrimitive(text).takeIf { isString && text.none(Char::isISOControl) }
        "integer" -> text.toIntOrNull()?.let { number ->
            val minimum = (field["minimum"] as? JsonPrimitive)?.intOrNull ?: 0
            val maximum = (field["maximum"] as? JsonPrimitive)?.intOrNull ?: MAX_WEB_DOCUMENT_CHARS
            JsonPrimitive(number).takeIf { !isString && number in minimum..maximum }
        }
        "boolean" -> text.toBooleanStrictOrNull()?.let(::JsonPrimitive)?.takeUnless { isString }
        "array" -> {
            val items = field["items"] as? JsonObject ?: return null
            if (isString || items["type"] != JsonPrimitive("string")) return null
            val array = runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonArray ?: return null
            array.takeIf { values -> values.size <= 16 && values.all { item ->
                item is JsonPrimitive && item.isString && item.content.length in 1..256 &&
                    item.content.none(Char::isISOControl)
            } }
        }
        else -> null
    } ?: return null
    val allowedValues = field["enum"] as? JsonArray
    return value.takeIf { allowedValues == null || it in allowedValues }
}

private fun validReadArguments(name: String, arguments: Map<String, JsonElement>): Boolean {
    fun value(key: String) = (arguments[key] as? JsonPrimitive)?.contentOrNull
    if (name == "search_web") return (value("query")?.length ?: 0) in 1..512
    val url = value("url") ?: return false
    if (arguments.keys.any { it !in setOf("url", "maxChars", "offset", "pageId") }) return false
    if ((value("maxChars")?.toIntOrNull() ?: 1_000) !in 1_000..24_000) return false
    val offset = value("offset")?.toIntOrNull() ?: 0
    val pageId = value("pageId")
    if (offset !in 0..MAX_WEB_DOCUMENT_CHARS || offset > 0 && pageId == null || (pageId?.length ?: 0) > 64) return false
    return runCatching { validateWebUrl(url) }.isSuccess
}

private class DsmlReader(private val text: String, private var cursor: Int) {
    fun take(pattern: Regex): MatchResult? {
        while (cursor < text.length && text[cursor].isWhitespace()) cursor++
        return pattern.matchAt(text, cursor)?.also { cursor = it.range.last + 1 }
    }

    fun atEnd(): Boolean = (cursor until text.length).all { text[it].isWhitespace() }
}
