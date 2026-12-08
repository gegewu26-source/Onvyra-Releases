package com.constx.onvyra.data.ai

import me.rerere.ai.core.MessageRole
import me.rerere.ai.provider.Modality
import me.rerere.ai.provider.Model
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.util.encodeBase64
import java.io.File
import java.io.InputStream
import java.net.URI
import java.security.MessageDigest
import java.util.Base64

internal fun UIMessagePart.Image.goalImageFingerprint(): String {
    val bytes = runCatching {
        when {
            url.startsWith("file://") -> File(URI(url)).inputStream().use { it.imageDigest() }
            url.startsWith("data:") -> Base64.getMimeDecoder()
                .wrap(url.substringAfter(";base64,", "").byteInputStream()).use { it.imageDigest() }
            else -> null
        }
    }.getOrNull() ?: MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
    return Base64.getEncoder().encodeToString(bytes)
}

private fun InputStream.imageDigest(): ByteArray {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (true) {
        val count = read(buffer)
        if (count < 0) break
        digest.update(buffer, 0, count)
    }
    return digest.digest()
}

internal fun goalImageReviewInput(
    model: Model,
    image: UIMessagePart.Image,
    encode: (UIMessagePart.Image) -> String? = { it.encodeBase64().getOrNull()?.base64 },
): UIMessage? {
    if (Modality.IMAGE !in model.inputModalities) return null
    // A remote URL by itself is not image data and several chat providers only accept bytes.
    val data = encode(image)?.takeIf {
        it.startsWith("data:image/") && it.substringAfter(";base64,", "").isNotBlank()
    } ?: return null
    return UIMessage(
        role = MessageRole.USER,
        parts = listOf(
            UIMessagePart.Text("Review this generated image against the current goal. Report the visible evidence and any specific unmet requirement."),
            UIMessagePart.Image(data),
        ),
        isSynthetic = true,
    )
}

/** Replay just the newest output as the review attachment while keeping saved chat and user inputs intact. */
internal fun List<UIMessage>.withoutAssistantImagesForGoalReview(): List<UIMessage> = mapNotNull { message ->
    if (message.role != MessageRole.ASSISTANT || message.parts.none { it is UIMessagePart.Image }) {
        message
    } else {
        val parts = message.parts.filterNot { it is UIMessagePart.Image }
        message.copy(parts = parts).takeIf { parts.isNotEmpty() }
    }
}
