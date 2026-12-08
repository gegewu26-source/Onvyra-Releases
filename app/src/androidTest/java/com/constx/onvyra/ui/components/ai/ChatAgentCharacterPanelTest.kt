package com.constx.onvyra.ui.components.ai

import android.animation.ValueAnimator
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.constx.onvyra.R
import com.constx.onvyra.data.ai.withAgentWorkerName
import com.constx.onvyra.data.ai.tools.AgentDelegationProgress
import com.constx.onvyra.data.ai.tools.AgentDelegationStage
import com.constx.onvyra.data.ai.tools.AgentDelegationStatus
import com.constx.onvyra.data.datastore.Settings
import com.constx.onvyra.data.model.ChatAgentRunStatus
import com.constx.onvyra.data.model.ChatCommand
import com.constx.onvyra.data.model.ChatCommandState
import com.constx.onvyra.ui.context.LocalSettings
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.uuid.Uuid

@RunWith(AndroidJUnit4::class)
class ChatAgentCharacterPanelTest {
    @get:Rule val compose = createComposeRule()

    @Test fun composerHidesFinishedRunEvenWhenItsProgressIsStillAvailable() {
        val state = mutableStateOf(ChatCommandState(
            agents = makeWorkers(2),
            agentSessionActive = true,
            agentRunStatus = ChatAgentRunStatus.COMPLETED,
            agentRunKey = Uuid.random(),
        ))
        compose.setContent {
            MaterialExpressiveTheme {
                ChatCommandPanels(
                    state = state.value,
                    canApprovePlan = false,
                    onClearCommand = {},
                    onPauseGoal = {},
                    onResumeGoal = {},
                    onEndGoal = {},
                    onApprovePlan = {},
                    onDismissPlan = {},
                )
            }
        }

        compose.onNodeWithTag("chat_agent_progress").assertIsDisplayed()
        compose.runOnIdle { state.value = state.value.copy(agentSessionActive = false) }
        compose.onNodeWithTag("chat_agent_progress").assertDoesNotExist()
        compose.runOnIdle { state.value = state.value.copy(selected = setOf(ChatCommand.AGENT)) }
        compose.onNodeWithTag("chat_agent_selected").assertIsDisplayed()
    }

    @Test fun compactPanelShowsFiveWorkersAndLetsYouInspectTheRest() {
        val workers = mutableStateOf(makeWorkers(4))
        val runKey = Uuid.random()
        compose.setContent {
            MaterialExpressiveTheme {
                ChatAgentProgressButton(workers.value, ChatAgentRunStatus.COMPLETED, runKey)
            }
        }

        compose.onNodeWithTag("chat_agent_progress").performClick()
        compose.onNodeWithTag("chat_agent_panel").assertIsDisplayed()
        compose.onNodeWithTag("chat_agent_worker_3").assertIsDisplayed()
        compose.onNodeWithTag("chat_agent_more").assertDoesNotExist()
        compose.onNodeWithText("Detailed assignment 4").assertDoesNotExist()

        compose.runOnIdle { workers.value = makeWorkers(6) }
        compose.onNodeWithTag("chat_agent_worker_4").assertIsDisplayed()
        compose.onNodeWithTag("chat_agent_worker_5").assertDoesNotExist()
        compose.onNodeWithTag("chat_agent_more").assertIsDisplayed()

        compose.runOnIdle { workers.value = makeWorkers(8) }
        compose.onNodeWithTag("chat_agent_worker_7").assertDoesNotExist()
        compose.onNodeWithTag("chat_agent_more").performClick()
        compose.onNodeWithTag("chat_agent_worker_7").performScrollTo().performClick()
        compose.onNodeWithTag("chat_agent_worker_detail").assertExists()
        compose.onNodeWithText("Detailed assignment 8", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test fun longWorkerDetailsScrollWithoutMovingTheAvatarRow() {
        val worker = makeWorkers(1).single().copy(activity = List(30) { "Recorded event ${it + 1}" })
        val runKey = Uuid.random()
        compose.setContent {
            MaterialExpressiveTheme {
                ChatAgentProgressButton(listOf(worker), ChatAgentRunStatus.COMPLETED, runKey)
            }
        }

        compose.onNodeWithTag("chat_agent_progress").performClick()
        val track = compose.onNodeWithTag("chat_agent_worker_track").assertIsDisplayed()
        val avatar = compose.onNodeWithTag("chat_agent_worker_0").assertIsDisplayed()
        val trackBefore = track.fetchSemanticsNode().boundsInWindow
        val avatarBefore = avatar.fetchSemanticsNode().boundsInWindow

        avatar.performClick()
        compose.onNodeWithTag("chat_agent_worker_detail").assertIsDisplayed()
        compose.onNodeWithTag("chat_agent_detail_scroll").assertIsDisplayed()
        compose.onNodeWithText("Recorded event 30").assertDoesNotExist()
        compose.onNodeWithTag("chat_agent_worker_activity").performClick()
        val lastEvent = compose.onNodeWithText("Recorded event 30").assertIsNotDisplayed()
        lastEvent.performScrollTo().assertIsDisplayed()
        assertEquals(trackBefore, track.fetchSemanticsNode().boundsInWindow)
        assertEquals(avatarBefore, avatar.fetchSemanticsNode().boundsInWindow)

        avatar.performClick()
        compose.onNodeWithTag("chat_agent_worker_detail").assertDoesNotExist()
        assertEquals(avatarBefore, avatar.fetchSemanticsNode().boundsInWindow)
    }

    @Test fun workerDetailsShowCountsBeforeDisclosingOnlyThatWorkersTools() {
        val tools = listOf(
            UIMessagePart.Tool("first-read", "web_fetch", "{}", listOf(UIMessagePart.Text("First result")))
                .withAgentWorkerName("Worker 1"),
            UIMessagePart.Tool("first-hosted", "provider_search_web", "{}", listOf(UIMessagePart.Text("Provider result")))
                .withAgentWorkerName("Worker 1"),
            UIMessagePart.Tool("second-write", "fixture_write", "{}", listOf(UIMessagePart.Text("Second result")))
                .withAgentWorkerName("Worker 2"),
        )
        val runKey = Uuid.random()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        compose.setContent {
            MaterialExpressiveTheme {
                ChatAgentProgressButton(makeWorkers(2), ChatAgentRunStatus.COMPLETED, runKey, tools, historical = true)
            }
        }

        compose.onNodeWithTag("chat_agent_history_progress").performClick()
        compose.onNodeWithTag("chat_agent_worker_0").performClick()
        compose.onNodeWithText(context.getString(R.string.chat_command_agent_tools_read, 2)).assertIsDisplayed()
        compose.onNodeWithTag("chat_agent_tool_first-read").assertDoesNotExist()
        compose.onNodeWithTag("chat_agent_worker_tools").performClick()
        compose.onNodeWithTag("chat_agent_tool_first-read").assertIsDisplayed()
        compose.onNodeWithTag("chat_agent_tool_first-hosted").assertIsDisplayed()
        compose.onNodeWithTag("chat_agent_tool_second-write").assertDoesNotExist()

        compose.onNodeWithTag("chat_agent_worker_1").performClick()
        compose.onNodeWithText(context.getString(R.string.chat_command_agent_tools_executed, 1)).assertIsDisplayed()
        compose.onNodeWithTag("chat_agent_tool_second-write").assertDoesNotExist()
        compose.onNodeWithTag("chat_agent_worker_tools").performClick()
        compose.onNodeWithTag("chat_agent_tool_second-write").assertIsDisplayed()
        compose.onNodeWithTag("chat_agent_tool_first-read").assertDoesNotExist()
    }

    @Test fun pendingWorkerApprovalCanBeReachedDirectlyFromTheProgressButton() {
        val pendingCall = UIMessagePart.Tool(
            toolCallId = "pending-write",
            toolName = "fixture_write",
            input = "{}",
            approvalState = ToolApprovalState.Pending,
        ).withAgentWorkerName("Worker 2")
        val runKey = Uuid.random()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        var decision: Pair<String, Boolean>? = null
        compose.setContent {
            MaterialExpressiveTheme {
                ChatAgentProgressButton(
                    agents = makeWorkers(2),
                    runStatus = ChatAgentRunStatus.COMPLETED,
                    runKey = runKey,
                    tools = listOf(pendingCall),
                    onToolApproval = { id, approved, _ -> decision = id to approved },
                )
            }
        }

        compose.onNodeWithTag("chat_agent_progress").performClick()
        compose.onNodeWithTag("chat_agent_worker_detail").assertIsDisplayed()
        compose.onNodeWithTag("chat_agent_tool_pending-write").assertIsDisplayed()
        compose.onNodeWithContentDescription(context.getString(R.string.chat_message_tool_approve)).performClick()
        compose.runOnIdle { assertEquals("pending-write" to true, decision) }
    }

    @Test fun openWorkerDetailUpdatesAsTheRealWorkFinishes() {
        val worker = AgentDelegationProgress(
            name = "Sources",
            status = AgentDelegationStatus.RUNNING,
            assignment = "Cross-check the two sources",
            currentStep = "Reading the second source",
            activity = listOf("Searched the first catalog"),
        )
        val rows = mutableStateOf(listOf(worker))
        val status = mutableStateOf(ChatAgentRunStatus.RUNNING)
        val runKey = Uuid.random()
        compose.setContent {
            MaterialExpressiveTheme {
                CompositionLocalProvider(LocalSettings provides Settings()) {
                    ChatAgentProgressButton(rows.value, status.value, runKey)
                }
            }
        }
        compose.onNodeWithTag("chat_agent_progress").performClick()
        compose.onNodeWithTag("chat_agent_worker_0").performClick()
        compose.onNodeWithText("Reading the second source", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("chat_agent_worker_activity").performClick()
        compose.onNodeWithText("Searched the first catalog", substring = true).performScrollTo().assertIsDisplayed()

        compose.runOnIdle {
            rows.value = listOf(
                worker.copy(
                    status = AgentDelegationStatus.COMPLETED,
                    currentStep = null,
                    detail = "Both sources independently confirmed the result.",
                ),
                AgentDelegationProgress(
                    name = "Review",
                    status = AgentDelegationStatus.COMPLETED,
                    stage = AgentDelegationStage.SYNTHESIS,
                    detail = "The parent received both findings.",
                ),
            )
            status.value = ChatAgentRunStatus.COMPLETED
        }
        compose.onNodeWithText("Reading the second source", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Both sources independently confirmed the result.", substring = true)
            .performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Searched the first catalog", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("chat_agent_summary").assertExists()
    }

    @Test fun parentDetailsOpenOnlyWhenTheParentIsTapped() {
        val planner = AgentDelegationProgress(
            name = "Dispatch",
            status = AgentDelegationStatus.COMPLETED,
            stage = AgentDelegationStage.PLANNING,
            assignment = "Assign the research",
            detail = "Split the assignment into two independent checks.",
        )
        val synthesis = AgentDelegationProgress(
            name = "Synthesis",
            status = AgentDelegationStatus.COMPLETED,
            stage = AgentDelegationStage.SYNTHESIS,
            detail = "Returned both checked findings to the chat.",
        )
        val runKey = Uuid.random()
        compose.setContent {
            MaterialExpressiveTheme {
                CompositionLocalProvider(LocalSettings provides Settings()) {
                    ChatAgentProgressButton(listOf(planner) + makeWorkers(2) + synthesis, ChatAgentRunStatus.COMPLETED, runKey)
                }
            }
        }

        compose.onNodeWithTag("chat_agent_progress").performClick()
        compose.onNodeWithTag("chat_agent_worker_track").assertIsDisplayed()
        compose.onNodeWithTag("chat_agent_phase_detail").assertDoesNotExist()
        compose.onNodeWithText("Split the assignment", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Returned both checked findings", substring = true).assertDoesNotExist()
        compose.onNodeWithTag("chat_agent_parent_detail").performClick()
        compose.onNodeWithTag("chat_agent_phase_detail").assertExists()
        compose.onNodeWithText("Split the assignment", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Returned both checked findings", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test fun aSingleRunningWorkerVisiblyMovesWithoutAPartner() {
        assumeTrue("This visual test requires system animations", ValueAnimator.areAnimatorsEnabled())
        val worker = makeWorkers(1).single().copy(status = AgentDelegationStatus.RUNNING)
        val rows = mutableStateOf(listOf(worker.copy(status = AgentDelegationStatus.QUEUED)))
        val runKey = Uuid.random()
        compose.setContent {
            MaterialExpressiveTheme {
                ChatAgentProgressButton(rows.value, ChatAgentRunStatus.RUNNING, runKey)
            }
        }
        // Start the infinite frame callback under manual time, otherwise the Compose
        // test clock cancels its first request while trying to become idle.
        compose.onNodeWithTag("chat_agent_progress").performClick()
        val track = compose.onNodeWithTag("chat_agent_worker_track").assertIsDisplayed()
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { rows.value = listOf(worker) }
        compose.mainClock.advanceTimeBy(96L)
        var first = track.captureToImage().toPixelMap()
        var changedBodyPixels = 0
        compose.waitUntil(timeoutMillis = 6_000L) {
            compose.mainClock.advanceTimeBy(144L)
            val later = track.captureToImage().toPixelMap()
            val changed = (0 until first.height step 2).sumOf { y ->
                (0 until first.width step 2).count { x -> first[x, y] != later[x, y] }
            }
            changedBodyPixels = maxOf(changedBodyPixels, changed)
            first = later
            changedBodyPixels >= 60
        }
        assertTrue("A worker should move visibly, beyond a few changed eye pixels", changedBodyPixels >= 60)
    }

    private fun makeWorkers(count: Int): List<AgentDelegationProgress> = List(count) { index ->
        AgentDelegationProgress(
            name = "Worker ${index + 1}",
            status = AgentDelegationStatus.COMPLETED,
            assignment = "Detailed assignment ${index + 1}",
        )
    }
}
