package com.constx.onvyra.data.schedule

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.time.DateTimeException
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.UUID
import kotlin.uuid.Uuid

data class ScheduledTaskDraft(
    val title: String,
    val prompt: String,
    val firstRunAtMillis: Long,
    val repeat: ScheduledTaskRepeat,
    val zoneId: String,
)

/** Accept structured scheduling data only; never guess a missing time or a different repeat rule. */
internal fun parseScheduledTaskDraft(
    value: JsonElement,
    nowMillis: Long = System.currentTimeMillis(),
    defaultZoneId: String = ZoneId.systemDefault().id,
): ScheduledTaskDraft {
    val input = value as? JsonObject ?: throw IllegalArgumentException("任务解析结果必须是 JSON 对象")
    val clarification = input["needs_clarification"]
    require(clarification == null || clarification is JsonPrimitive && !clarification.isString && clarification.booleanOrNull != null) {
        "needs_clarification 必须是布尔值"
    }
    if ((clarification as? JsonPrimitive)?.booleanOrNull == true) {
        throw IllegalArgumentException(input.string("question").orEmpty().ifBlank { "请补充任务内容、执行时间和重复方式" })
    }
    val prompt = input.string("prompt").orEmpty().trim()
    require(prompt.isNotBlank()) { "请说明到时需要执行的内容" }
    val firstRun = input.string("first_run_at").orEmpty().trim()
    require(firstRun.isNotBlank()) { "请说明明确的执行时间，例如每天早上八点" }
    val repeat = when (input.string("repeat")?.trim()?.lowercase()) {
        "once" -> ScheduledTaskRepeat.ONCE
        "daily" -> ScheduledTaskRepeat.DAILY
        "weekly" -> ScheduledTaskRepeat.WEEKLY
        null, "" -> throw IllegalArgumentException("请说明任务执行一次、每天还是每周重复")
        else -> throw IllegalArgumentException("目前支持执行一次、每天或每周，请选择其中一种重复方式")
    }
    val zoneText = input.string("zone_id")?.trim() ?: defaultZoneId
    require(zoneText.isNotBlank()) { "任务时区不能为空" }
    val zone = try {
        ZoneId.of(zoneText)
    } catch (_: DateTimeException) {
        throw IllegalArgumentException("任务时区无效，请使用有效的时区，例如 Asia/Shanghai")
    }
    val offsetTime = runCatching { OffsetDateTime.parse(firstRun) }.getOrNull()
    val firstMillis = if (offsetTime != null) {
        val validOffsets = zone.rules.getValidOffsets(offsetTime.toLocalDateTime())
        require(offsetTime.offset in validOffsets) { "执行时间的 UTC 偏移与任务时区不一致，请重新说明时间和时区" }
        offsetTime.toInstant().toEpochMilli()
    } else {
        val local = try {
            LocalDateTime.parse(firstRun)
        } catch (_: DateTimeException) {
            throw IllegalArgumentException("执行时间格式无效，请提供包含日期和时间的 ISO 时间")
        }
        val validOffsets = zone.rules.getValidOffsets(local)
        require(validOffsets.isNotEmpty()) { "该当地时间因夏令时切换而不存在，请选择有效时间" }
        require(validOffsets.size == 1) { "该当地时间因夏令时切换而出现两次，请补充 UTC 偏移以确定具体时间" }
        local.toInstant(validOffsets.single()).toEpochMilli()
    }
    require(repeat != ScheduledTaskRepeat.ONCE || firstMillis > nowMillis) { "执行时间已经过去，请选择未来时间" }
    return normalizeScheduledTaskDraft(
        ScheduledTaskDraft(input.string("title").orEmpty(), prompt, firstMillis, repeat, zone.id),
    )
}

internal fun normalizeScheduledTaskDraft(draft: ScheduledTaskDraft): ScheduledTaskDraft {
    val prompt = draft.prompt.trim()
    require(prompt.isNotBlank()) { "请说明到时需要执行的内容" }
    val zone = try {
        ZoneId.of(draft.zoneId)
    } catch (_: DateTimeException) {
        throw IllegalArgumentException("任务时区无效")
    }
    val title = draft.title.trim().ifBlank { prompt.replace(Regex("\\s+"), " ") }.take(80)
    return draft.copy(title = title, prompt = prompt, zoneId = zone.id)
}

/** A retry of one tool request reuses its task; a new message or another draft can create another task. */
internal fun scheduledTaskCreationId(draft: ScheduledTaskDraft, assistantId: Uuid, requestId: String): String {
    require(requestId.isNotBlank()) { "任务请求编号不能为空，请重新发送" }
    val normalized = normalizeScheduledTaskDraft(draft)
    val identity = buildJsonObject {
        put("request_id", requestId)
        put("assistant_id", assistantId.toString())
        put("title", normalized.title)
        put("prompt", normalized.prompt)
        put("first_run_at_ms", normalized.firstRunAtMillis)
        put("repeat", normalized.repeat.name)
        put("zone_id", normalized.zoneId)
    }
    return UUID.nameUUIDFromBytes(identity.toString().toByteArray(Charsets.UTF_8)).toString()
}

/** The text composer creates one task per submission, so parsing changes cannot create retry duplicates. */
internal fun scheduledTaskTextCreationId(assistantId: Uuid, requestId: String): String {
    require(requestId.isNotBlank()) { "任务请求编号不能为空，请重新发送" }
    val identity = buildJsonObject {
        put("type", "scheduled_task_text")
        put("assistant_id", assistantId.toString())
        put("request_id", requestId)
    }
    return UUID.nameUUIDFromBytes(identity.toString().toByteArray(Charsets.UTF_8)).toString()
}

private fun JsonObject.string(name: String): String? {
    val value = get(name) ?: return null
    require(value is JsonPrimitive && value.isString) { "$name 必须是文本" }
    return value.contentOrNull
}
