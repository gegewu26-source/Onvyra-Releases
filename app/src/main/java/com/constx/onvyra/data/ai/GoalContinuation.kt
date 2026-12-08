package com.constx.onvyra.data.ai

import com.constx.onvyra.data.ai.tools.GENERATE_MEDIA_TOOL
import com.constx.onvyra.data.ai.tools.GENERATE_NATIVE_IMAGE_TOOL
import com.constx.onvyra.data.model.ChatGoal
import com.constx.onvyra.data.model.ChatGoalImageCheckpoint
import com.constx.onvyra.data.model.ChatGoalStatus
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import kotlin.uuid.Uuid

private const val STATUS_PREFIX = "[[ONVYRA_GOAL:"
private const val COMPLETE = "${STATUS_PREFIX}COMPLETE]]"
private const val CONTINUE = "${STATUS_PREFIX}CONTINUE]]"
private const val BLOCKED = "${STATUS_PREFIX}BLOCKED]]"
private const val REVISE_IMAGE = "${STATUS_PREFIX}REVISE_IMAGE]]"

@Serializable
data class GoalRound(
    val status: ChatGoalStatus,
    val detail: String,
    val imageCheckpoint: ChatGoalImageCheckpoint? = null,
)

internal class GoalContinuation(goal: ChatGoal) {
    private val reportedProgress = mutableSetOf(goal.detail.trim())
    private var imageCheckpoint = goal.imageCheckpoint
    private val imageFingerprints = mutableSetOf<String>().apply { goal.imageCheckpoint?.let { add(it.fingerprint) } }
    private var imageInstructionRevision = Long.MIN_VALUE
    private var imageAttemptRevision = 0L
    private val imageRequests = mutableSetOf<Pair<String, JsonObject>>()
    private var toolReturnedImage = false

    val awaitingImageReview: Boolean
        get() = imageReviewMessageId != null || toolReturnedImage

    val imageReviewMessageId: Uuid?
        get() = imageCheckpoint?.takeUnless { it.needsRevision }?.messageId

    fun pauseImageReview(detail: String): GoalRound =
        GoalRound(ChatGoalStatus.PAUSED, detail, imageCheckpoint)

    fun onNewInstruction() {
        toolReturnedImage = false
    }

    fun imageAttemptRevision(userRevision: Long): Long {
        if (userRevision > imageInstructionRevision) {
            imageInstructionRevision = userRevision
            imageAttemptRevision++
            imageRequests.clear()
        }
        return imageAttemptRevision
    }

    fun imageRequestRejection(toolName: String, arguments: JsonElement, userRevision: Long): String? {
        val args = arguments as? JsonObject ?: return null
        val isImage = toolName == GENERATE_NATIVE_IMAGE_TOOL ||
            toolName == GENERATE_MEDIA_TOOL && (args["kind"] as? JsonPrimitive)?.contentOrNull == "image"
        if (!isImage) return null
        if (awaitingImageReview) return "Check the existing result before requesting another image."
        imageAttemptRevision(userRevision)
        return if (imageRequests.add(toolName to args)) null
        else "This image request was already submitted. Reuse its result or revise the specific unmet requirement."
    }

    fun recordImageToolResult(tool: UIMessagePart.Tool) {
        if (tool.isGeneratedImageResult()) toolReturnedImage = true
    }

    val prompt = """
        This chat has a persistent user goal:
        ${goal.title}
        Work toward the user's requested outcome and any acceptance criteria. Use available tools when needed.
        Treat later user instructions as updates to the work. Do not assume permission or an answer to a real question.
        At the end of a text reply, report concrete progress and what remains. On its own final line write exactly:
        $COMPLETE if the requested outcome has been achieved and you can explain how you verified it;
        $CONTINUE if useful work remains and you can take another concrete step now;
        $REVISE_IMAGE if you checked an actual generated image, found a specific unmet requirement, and can correct it;
        $BLOCKED if further progress needs the user, permission, or something you cannot obtain.
        A returned image starts verification. Check it against the actual goal before marking it complete.
        State the observed mismatch and the specific correction before requesting another image.
        Use new instructions for a revision. Do not resubmit identical billed requests.
        If you cannot inspect the result, or the image tool is unavailable, state what is blocked instead of claiming verification.
        Honor any user approval or spending limits on image requests.
        Plans and promises alone do not complete a goal. The app automatically continues while useful work remains.
    """.trimIndent()

    val imageReviewPrompt: String?
        get() = when {
            awaitingImageReview -> "A generated image is already recorded. Review that result against the user's requirements " +
                "before considering another image request. State what you actually checked."
            imageCheckpoint?.needsRevision == true -> "The last image did not meet the goal. Produce the revised image before you can verify completion."
            else -> null
        }

    fun finishRound(reply: UIMessage): GoalRound {
        val text = reply.toText().trim()
        val marker = text.lineSequence().last()
        val detail = withoutGoalMarker(reply).toText().trim().takeLast(1500)
        val fingerprint = if (reply.id == imageCheckpoint?.messageId) null else reply.latestGoalImage()?.goalImageFingerprint()
        val duplicateImage = fingerprint != null && !imageFingerprints.add(fingerprint)
        val unexpectedImageDuringReview = fingerprint != null && imageReviewMessageId != null
        val newImage = fingerprint != null && !duplicateImage && !unexpectedImageDuringReview
        if (newImage && fingerprint != null) {
            imageCheckpoint = ChatGoalImageCheckpoint(reply.id, fingerprint)
        }
        toolReturnedImage = false
        val needsNewImage = imageCheckpoint?.needsRevision == true
        val separateImageReview = imageReviewMessageId?.let { it != reply.id } == true
        val newProgress = detail.isNotBlank() && reportedProgress.add(detail)
        val needsImageRevision = marker == REVISE_IMAGE && separateImageReview && newProgress
        val status = when {
            marker == BLOCKED || duplicateImage || unexpectedImageDuringReview -> ChatGoalStatus.PAUSED
            // Even if the generation response claimed completion, review its actual output separately.
            newImage -> ChatGoalStatus.RUNNING
            marker == COMPLETE && detail.isNotBlank() && !needsNewImage &&
                (imageReviewMessageId == null || separateImageReview) -> ChatGoalStatus.COMPLETED
            needsImageRevision -> ChatGoalStatus.RUNNING
            marker != REVISE_IMAGE && newProgress -> ChatGoalStatus.RUNNING
            else -> ChatGoalStatus.PAUSED
        }
        if (status == ChatGoalStatus.RUNNING && needsImageRevision && !newImage) {
            imageCheckpoint = imageCheckpoint?.copy(needsRevision = true)
            imageAttemptRevision++
        }
        val reason = when {
            marker == BLOCKED -> detail.ifBlank { "当前条件下无法继续，可补充信息后重试。" }
            duplicateImage -> "本轮返回了相同的图片，没有可核对的新结果，目标已暂停。"
            unexpectedImageDuringReview -> "检查时服务商又返回了新图片，已暂停自动生图。"
            newImage -> "已生成图片，正在检查是否符合目标。"
            needsNewImage && marker == COMPLETE -> if (status == ChatGoalStatus.RUNNING) {
                "正在等修订后的新图片进行检查。"
            } else "未返回可检查的修订图片，目标已暂停。"
            status != ChatGoalStatus.PAUSED -> detail
            else -> "本轮没有新的可核对进展，可补充要求后继续。\n$detail"
        }
        return GoalRound(status, reason.trim(), imageCheckpoint)
    }
}

private fun UIMessagePart.Tool.isGeneratedImageResult(): Boolean = latestGoalToolImage() != null

internal fun UIMessage.latestGoalImage(): UIMessagePart.Image? = parts.asReversed().firstNotNullOfOrNull { part ->
    when (part) {
        is UIMessagePart.Image -> part.takeIf { listOf(it).hasUsableGeneratedImage() }
        is UIMessagePart.Tool -> part.latestGoalToolImage()
        else -> null
    }
}

private fun UIMessagePart.Tool.latestGoalToolImage(): UIMessagePart.Image? =
    if (toolName == GENERATE_NATIVE_IMAGE_TOOL || toolName == GENERATE_MEDIA_TOOL) {
        output.asReversed().firstNotNullOfOrNull { part ->
            (part as? UIMessagePart.Image)?.takeIf { listOf(it).hasUsableGeneratedImage() }
        }
    } else null

/** Strip the control line from both streaming display and stored replies. */
internal fun withoutGoalMarker(reply: UIMessage): UIMessage {
    val textIndex = reply.parts.indexOfLast { it is UIMessagePart.Text }
    val lastPart = reply.parts.getOrNull(textIndex) as? UIMessagePart.Text ?: return reply
    val text = lastPart.text.trimEnd()
    val line = text.substringAfterLast('\n').trimStart()
    if (!line.startsWith(STATUS_PREFIX) && !(line.startsWith("[[") && STATUS_PREFIX.startsWith(line))) {
        return reply
    }
    val clean = text.substringBeforeLast('\n', "").trimEnd()
    return reply.copy(parts = reply.parts.mapIndexedNotNull { index, part ->
        if (index != textIndex) part else lastPart.copy(text = clean).takeIf { clean.isNotEmpty() }
    })
}
