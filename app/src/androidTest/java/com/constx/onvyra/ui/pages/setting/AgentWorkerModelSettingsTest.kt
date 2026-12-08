package com.constx.onvyra.ui.pages.setting

import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.constx.onvyra.R
import com.constx.onvyra.data.datastore.Settings
import com.constx.onvyra.ui.context.LocalNavController
import com.constx.onvyra.ui.context.LocalSettings
import com.constx.onvyra.ui.context.Navigator
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ProviderSetting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class AgentWorkerModelSettingsTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun eachWorkerCanChooseAModelAndReturnToFollowingTheChat() {
        val main = Model(modelId = "main", displayName = "QA main chat")
        val first = Model(modelId = "worker-first", displayName = "QA worker Alpha")
        val second = Model(modelId = "worker-second", displayName = "QA worker Beta")
        val settings = mutableStateOf(Settings(
            chatModelId = main.id,
            providers = listOf(ProviderSetting.OpenAI(name = "QA selectable models", enabled = true, models = listOf(main, first, second))),
        ))
        val followChat = InstrumentationRegistry.getInstrumentation().targetContext
            .getString(R.string.setting_model_page_agent_follow_chat)
        val navigator = Navigator(mutableListOf())
        compose.setContent {
            MaterialExpressiveTheme {
                CompositionLocalProvider(
                    LocalSettings provides settings.value,
                    LocalNavController provides navigator,
                ) {
                    ModelSettingOutlineGroup {
                        AgentModelSettingRows(settings.value) { update -> settings.value = update(settings.value) }
                    }
                }
            }
        }

        val firstRow = compose.onNodeWithTag("agent_worker_model_1").assert(hasText(followChat))
        val secondRow = compose.onNodeWithTag("agent_worker_model_2").assert(hasText(followChat))
        firstRow.performClick()
        compose.onNodeWithText(first.displayName).performClick()
        firstRow.assert(hasText(first.displayName))
        secondRow.performClick()
        compose.onNodeWithText(second.displayName).performClick()
        secondRow.assert(hasText(second.displayName))
        firstRow.performClick()
        compose.onNodeWithTag("model_list_clear").assert(hasText(followChat)).performClick()
        firstRow.assert(hasText(followChat))
        secondRow.assert(hasText(second.displayName))
        compose.runOnIdle {
            assertEquals(main.id, settings.value.chatModelId)
            assertNull(settings.value.agentWorkerModelId)
            assertEquals(second.id, settings.value.agentSecondWorkerModelId)
        }
    }
}
