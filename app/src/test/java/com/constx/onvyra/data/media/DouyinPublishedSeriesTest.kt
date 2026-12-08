package com.constx.onvyra.data.media

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DouyinPublishedSeriesTest {
    @Test
    fun publishedEpisodeCountKeepsAnIncompleteDirectoryRetryable() {
        val snapshot = Json.parseToJsonElement(
            """
            {
              "directoryEndObserved": true,
              "latestPublishedEpisode": 3,
              "listed": [
                {"id":"7645000000000000001","seriesId":"42","number":1},
                {"id":"7645000000000000002","seriesId":"42","number":2},
                {"id":"7645000000000000003","seriesId":"42","number":3}
              ]
            }
            """.trimIndent()
        ).jsonObject
        val complete = parseDouyinPublishedData(snapshot, currentId = "")
        val episodes = complete.toEpisodes("42")
        assertEquals(listOf(1, 2, 3), episodes.map { it.number })
        assertEquals("https://www.douyin.com/video/7645000000000000003", episodes.last().url)
        assertTrue(complete.hasCompleteDirectory("42", episodes))

        val partial = complete.copy(listed = complete.listed.take(1))
        assertFalse(partial.hasCompleteDirectory("42", partial.toEpisodes("42")))
        val firstPageOnly = complete.copy(directoryEndObserved = false)
        assertFalse(firstPageOnly.hasCompleteDirectory("42", firstPageOnly.toEpisodes("42")))
    }
}
