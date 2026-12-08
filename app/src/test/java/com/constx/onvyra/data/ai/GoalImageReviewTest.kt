package com.constx.onvyra.data.ai

import com.constx.onvyra.data.ai.tools.GENERATE_NATIVE_IMAGE_TOOL
import com.constx.onvyra.data.ai.transformers.chatGeneratedImageRequestHistory
import me.rerere.ai.core.MessageRole
import me.rerere.ai.provider.Modality
import me.rerere.ai.provider.Model
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GoalImageReviewTest {
    private val visionModel = Model(inputModalities = listOf(Modality.TEXT, Modality.IMAGE))
    private val encodedImage = "data:image/png;base64,aW1hZ2U="

    @Test fun onlyTheLatestGeneratedArtifactIsAttached() {
        val earlier = UIMessagePart.Image("file:///first.png")
        val latest = UIMessagePart.Image("file:///second.png")
        val source = UIMessage.assistant("").copy(parts = listOf(
            earlier,
            UIMessagePart.Tool("new-image", GENERATE_NATIVE_IMAGE_TOOL, "{}", output = listOf(earlier, latest)),
            UIMessagePart.Tool("other-image", "web_fetch", "{}", output = listOf(UIMessagePart.Image("file:///unrelated.png"))),
        ))
        assertEquals(latest, source.latestGoalImage())

        val normalHistory = chatGeneratedImageRequestHistory(listOf(source)).single()
        assertTrue(normalHistory.getTools().first().output.none { it is UIMessagePart.Image })
        val review = requireNotNull(goalImageReviewInput(visionModel, requireNotNull(source.latestGoalImage())) {
            assertEquals(latest, it)
            encodedImage
        })

        assertEquals(MessageRole.USER, review.role)
        assertTrue(review.isSynthetic)
        assertEquals(listOf(UIMessagePart.Image(encodedImage)), review.parts.filterIsInstance<UIMessagePart.Image>())
        assertFalse(review.toText().contains("file:///"))
    }

    @Test fun textOnlyModelAndUnreadableArtifactCannotStartReview() {
        val artifact = UIMessagePart.Image("file:///missing.png")
        assertNull(goalImageReviewInput(Model(), artifact) { error("A text model must not encode the image") })
        assertNull(goalImageReviewInput(visionModel, artifact) { null })
        assertNull(goalImageReviewInput(visionModel, artifact) { "https://example.com/result.png" })
        assertNull(goalImageReviewInput(visionModel, artifact) { "data:image/png;base64," })
    }

    @Test fun ordinaryAssistantImageHistoryCanBeOmittedWithoutRemovingUserImages() {
        val artifact = UIMessagePart.Image("file:///result.png")
        val assistant = UIMessage.assistant("").copy(parts = listOf(artifact))
        val user = UIMessage.user("Use this reference").let { it.copy(parts = it.parts + artifact) }
        val history = listOf(user, assistant)

        assertEquals(artifact, assistant.latestGoalImage())
        assertEquals(listOf(user), history.withoutAssistantImagesForGoalReview())
        assertEquals(listOf(artifact), assistant.parts)
    }
}
