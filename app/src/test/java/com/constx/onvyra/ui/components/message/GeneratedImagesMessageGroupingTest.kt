package com.constx.onvyra.ui.components.message

import com.constx.onvyra.data.ai.withAgentWorkerName
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.*
import org.junit.Test

class GeneratedImagesMessageGroupingTest {
    @Test fun parentTimelineKeepsItsOwnToolsAndHidesWorkerToolsAndOutputs() {
        val workerRead = UIMessagePart.Tool("child-read", "web_fetch", """{"url":"https://example.com"}""",
            output = listOf(UIMessagePart.Text("Worker page")))
            .withAgentWorkerName("调研员")
        val workerImage = UIMessagePart.Tool("child-image", "generate_native_image", "{}",
            output = listOf(UIMessagePart.Image("file:///fixture/result.png")))
            .withAgentWorkerName("绘图员")
        val workerApproval = UIMessagePart.Tool("child-write", "workspace_write_file", "{}",
            approvalState = ToolApprovalState.Pending).withAgentWorkerName("绘图员")
        val parentRead = workerRead.copy(toolCallId = "parent-read", metadata = null)
        val reply = UIMessagePart.Text("Parent verified the results.")
        val parts = listOf(workerRead, workerImage, workerApproval, parentRead, reply)

        val grouped = parts.mainChatMessageBlocks()

        assertEquals(2, grouped.size)
        assertEquals(listOf(ThinkingStep.ToolStep(parentRead)), (grouped[0] as MessagePartBlock.ThinkingBlock).steps)
        assertEquals(reply, (grouped[1] as MessagePartBlock.ContentBlock).part)
        assertEquals(5, parts.size)
    }

    @Test fun generatedImagesAppearInChatBodyOutsideCollapsedThinkingSteps() {
        val image = UIMessagePart.Image("file:///fixture/one.png")
        val original = listOf(UIMessagePart.Reasoning("fixture reasoning"),
            UIMessagePart.Tool("call", "generate_media", "{}", listOf(UIMessagePart.Text("success"), image)),
            UIMessagePart.Text("Done"))
        val grouped = original.groupMessageParts()
        assertTrue(grouped[0] is MessagePartBlock.ThinkingBlock)
        assertEquals(listOf(image), (grouped[1] as MessagePartBlock.GeneratedImagesBlock).images)
        assertTrue(grouped[2] is MessagePartBlock.ContentBlock)
        assertEquals(3, original.size)
    }

    @Test fun pendingOrFailedGenerationKeepsItsNormalToolStatusAndUnrelatedToolsAreUntouched() {
        val pending = UIMessagePart.Tool("p", "generate_media", "{}")
        val failed = pending.copy(toolCallId = "f", output = listOf(UIMessagePart.Text("failed")))
        val other = pending.copy(toolCallId = "o", toolName = "screenshot", output = listOf(UIMessagePart.Image("file:///fixture/shot.png")))
        val grouped = listOf(pending, failed, other).groupMessageParts()
        assertEquals(1, grouped.size)
        assertEquals(3, (grouped.single() as MessagePartBlock.ThinkingBlock).steps.size)
    }
}
