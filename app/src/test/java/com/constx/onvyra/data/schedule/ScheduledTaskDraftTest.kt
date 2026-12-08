package com.constx.onvyra.data.schedule

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.*
import org.junit.Test
import java.time.OffsetDateTime
import kotlin.uuid.Uuid

class ScheduledTaskDraftTest {
    private val now = OffsetDateTime.parse("2026-11-29T10:00:00+08:00").toInstant().toEpochMilli()
    private val assistantId = Uuid.parse("18820b57-3311-40f3-9e11-ea7193b2ca7b")
    private fun input(
        firstRun: String = "2026-11-30T08:00:00",
        repeat: String = "daily",
        title: String = "全球新闻",
        prompt: String = "给我一份全球新闻摘要",
        zone: String? = "Asia/Shanghai",
    ) = buildJsonObject {
        put("title", title)
        put("prompt", prompt)
        put("first_run_at", firstRun)
        put("repeat", repeat)
        if (zone != null) put("zone_id", zone)
    }
    private fun parse(value: JsonElement) = parseScheduledTaskDraft(value, now, "Asia/Shanghai")
    private fun epoch(value: String) = OffsetDateTime.parse(value).toInstant().toEpochMilli()

    @Test fun dailyLocalTimeUsesTheDeviceZoneAndPreservesTaskContent() {
        val draft = parse(input(zone = null))
        assertEquals("Asia/Shanghai", draft.zoneId)
        assertEquals(epoch("2026-11-30T08:00:00+08:00"), draft.firstRunAtMillis)
        assertEquals(ScheduledTaskRepeat.DAILY, draft.repeat)
        assertEquals("给我一份全球新闻摘要", draft.prompt)
    }

    @Test fun matchingOffsetSelectsTheExactInstant() {
        val draft = parse(input(firstRun = "2026-11-30T08:00:00+08:00", repeat = "once"))
        assertEquals(epoch("2026-11-30T08:00:00+08:00"), draft.firstRunAtMillis)
        assertEquals(ScheduledTaskRepeat.ONCE, draft.repeat)
    }

    @Test fun weeklyKeepsTheRequestedWeekday() {
        val draft = parse(input(firstRun = "2026-12-02T19:45:00", repeat = "weekly"))
        assertEquals(ScheduledTaskRepeat.WEEKLY, draft.repeat)
        val local = java.time.Instant.ofEpochMilli(draft.firstRunAtMillis).atZone(java.time.ZoneId.of(draft.zoneId))
        assertEquals(java.time.DayOfWeek.WEDNESDAY, local.dayOfWeek)
        assertEquals(19, local.hour)
        assertEquals(45, local.minute)
    }

    @Test fun emptyTitleIsGeneratedFromThePromptWithoutAnExtraQuestion() {
        val draft = parse(input(title = "  ", prompt = "  全球新闻\n  摘要  "))
        assertEquals("全球新闻 摘要", draft.title)
        assertEquals("全球新闻\n  摘要", draft.prompt)
    }

    @Test fun generatedAndExplicitTitlesAreBounded() {
        assertEquals(80, parse(input(title = "", prompt = "新闻".repeat(90))).title.length)
        assertEquals(80, parse(input(title = "任务".repeat(90))).title.length)
    }

    @Test fun missingTimeDoesNotDefaultToAnArbitraryHour() {
        val missing = buildJsonObject { put("prompt", "新闻摘要"); put("repeat", "daily") }
        assertThrows(IllegalArgumentException::class.java) { parse(missing) }
    }

    @Test fun missingRepeatIsNotSilentlyOneTime() {
        val missing = buildJsonObject { put("prompt", "新闻摘要"); put("first_run_at", "2026-11-30T08:00:00") }
        assertThrows(IllegalArgumentException::class.java) { parse(missing) }
    }

    @Test fun unsupportedRecurrenceCannotBeDowngradedToDaily() {
        listOf("monthly", "weekdays", "hourly", "every_5_minutes").forEach { repeat ->
            assertThrows(IllegalArgumentException::class.java) { parse(input(repeat = repeat)) }
        }
    }

    @Test fun atOrBeforeNowOneTimeIsRejected() {
        listOf("2026-11-29T10:00:00", "2026-11-28T08:00:00").forEach { time ->
            assertThrows(IllegalArgumentException::class.java) { parse(input(firstRun = time, repeat = "once")) }
        }
    }

    @Test fun recurringAnchorInThePastCanStillUseExistingFutureOccurrenceCalculation() {
        val draft = parse(input(firstRun = "2026-11-29T08:00:00"))
        val task = ScheduledTask(
            title = draft.title, assistantId = assistantId.toString(), prompt = draft.prompt,
            firstRunAtMillis = draft.firstRunAtMillis, repeat = draft.repeat, zoneId = draft.zoneId,
        )
        assertEquals(epoch("2026-11-30T08:00:00+08:00"), nextScheduledTaskTime(task, now))
    }

    @Test fun blankPromptAndNonObjectResponsesAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { parse(input(prompt = "  ")) }
        assertThrows(IllegalArgumentException::class.java) { parse(Json.parseToJsonElement("[]")) }
    }

    @Test fun clarificationQuestionIsReturnedWithoutCreatingADraft() {
        val failure = assertThrows(IllegalArgumentException::class.java) {
            parse(buildJsonObject { put("needs_clarification", true); put("question", "希望每天几点发送？") })
        }
        assertEquals("希望每天几点发送？", failure.message)
    }

    @Test fun wrongJsonTypesAreRejectedRatherThanConvertedToTextOrFalse() {
        assertThrows(IllegalArgumentException::class.java) {
            parse(buildJsonObject { put("needs_clarification", "true"); put("question", "几点？") })
        }
        val fields = input().toMutableMap().apply { this["first_run_at"] = JsonPrimitive(42) }
        assertThrows(IllegalArgumentException::class.java) { parse(kotlinx.serialization.json.JsonObject(fields)) }
    }

    @Test fun invalidZoneAndOffsetMismatchAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { parse(input(zone = "Mars/Olympus")) }
        assertThrows(IllegalArgumentException::class.java) { parse(input(zone = "")) }
        assertThrows(IllegalArgumentException::class.java) { parse(input(firstRun = "2026-11-30T08:00:00+00:00")) }
    }

    @Test fun dateOnlyAndInvalidDatesCannotBecomeMidnight() {
        listOf("2026-11-30", "2026-02-30T08:00:00", "2026-11-30T25:00:00").forEach { time ->
            assertThrows(IllegalArgumentException::class.java) { parse(input(firstRun = time)) }
        }
    }

    @Test fun missingDstLocalTimeAndInvalidDstOffsetAreRejected() {
        val beforeGap = epoch("2026-03-01T00:00:00Z")
        assertThrows(IllegalArgumentException::class.java) {
            parseScheduledTaskDraft(input("2026-03-08T02:30:00", zone = "America/New_York"), beforeGap)
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseScheduledTaskDraft(input("2026-03-08T02:30:00-05:00", zone = "America/New_York"), beforeGap)
        }
    }

    @Test fun explicitDstOverlapOffsetSelectsTheRequestedOccurrence() {
        val beforeOverlap = epoch("2026-10-01T00:00:00Z")
        val early = parseScheduledTaskDraft(input("2026-11-01T01:30:00-04:00", zone = "America/New_York"), beforeOverlap)
        val late = parseScheduledTaskDraft(input("2026-11-01T01:30:00-05:00", zone = "America/New_York"), beforeOverlap)
        assertEquals(60 * 60 * 1_000L, late.firstRunAtMillis - early.firstRunAtMillis)
    }

    @Test fun ambiguousDstOverlapWithoutOffsetRequiresClarification() {
        assertThrows(IllegalArgumentException::class.java) {
            parseScheduledTaskDraft(
                input("2026-11-01T01:30:00", zone = "America/New_York"), epoch("2026-10-01T00:00:00Z"),
            )
        }
    }

    @Test fun identicalRequestAndNormalizedDraftReuseTheSameCreationId() {
        val draft = parse(input())
        val padded = draft.copy(title = " ${draft.title} ", prompt = " ${draft.prompt} ")
        assertEquals(scheduledTaskCreationId(draft, assistantId, "message-1"), scheduledTaskCreationId(padded, assistantId, "message-1"))
    }

    @Test fun differentUserRequestsAssistantsAndDraftsCanCreateSeparateTasks() {
        val draft = parse(input())
        val original = scheduledTaskCreationId(draft, assistantId, "message-1")
        assertNotEquals(original, scheduledTaskCreationId(draft, assistantId, "message-2"))
        assertNotEquals(original, scheduledTaskCreationId(draft, Uuid.random(), "message-1"))
        assertNotEquals(original, scheduledTaskCreationId(draft.copy(prompt = "另一项任务"), assistantId, "message-1"))
        assertNotEquals(original, scheduledTaskCreationId(draft.copy(firstRunAtMillis = draft.firstRunAtMillis + 60_000), assistantId, "message-1"))
        assertThrows(IllegalArgumentException::class.java) { scheduledTaskCreationId(draft, assistantId, "  ") }
    }

    @Test fun composerRetriesKeepAnIdWithoutDependingOnAModelGeneratedTitleOrDate() {
        val original = scheduledTaskTextCreationId(assistantId, "message-1")
        assertEquals(original, scheduledTaskTextCreationId(assistantId, "message-1"))
        assertNotEquals(original, scheduledTaskTextCreationId(assistantId, "message-2"))
        assertNotEquals(original, scheduledTaskTextCreationId(Uuid.random(), "message-1"))
        assertNotEquals(original, scheduledTaskCreationId(parse(input()), assistantId, "message-1"))
    }
}
