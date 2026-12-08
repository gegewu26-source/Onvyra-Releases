package com.constx.onvyra.ui.pages.setting

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.constx.onvyra.R
import com.constx.onvyra.data.ai.tools.isEligibleForAgentWorker
import com.constx.onvyra.data.datastore.Settings
import com.constx.onvyra.ui.components.ai.ModelListSheet
import com.constx.onvyra.ui.components.ai.rememberModelListState
import me.rerere.ai.provider.ModelType
import me.rerere.ai.provider.ProviderSetting
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.UserGroup
import kotlin.uuid.Uuid

@Composable
internal fun AgentModelSettingRows(settings: Settings, onUpdateSettings: ((Settings) -> Settings) -> Unit) {
    val providers = remember(settings.providers) {
        settings.providers.filter { it.enabled }.mapNotNull { provider ->
            val models = provider.models.filter { it.isEligibleForAgentWorker() }
            provider.copyProvider(models = models).takeIf { models.isNotEmpty() }
        }
    }
    AgentModelSettingRow(1, settings.agentWorkerModelId, providers) { id ->
        onUpdateSettings { latest -> latest.copy(agentWorkerModelId = id) }
    }
    ModelSettingOutlineDivider()
    AgentModelSettingRow(2, settings.agentSecondWorkerModelId, providers) { id ->
        onUpdateSettings { latest -> latest.copy(agentSecondWorkerModelId = id) }
    }
}

@Composable
private fun AgentModelSettingRow(
    slot: Int,
    modelId: Uuid?,
    providers: List<ProviderSetting>,
    onUpdateModel: (Uuid?) -> Unit,
) {
    val state = rememberModelListState(modelId, providers, ModelType.CHAT)
    val followChatModel = stringResource(R.string.setting_model_page_agent_follow_chat)
    ModelSettingModelRow(
        icon = HugeIcons.UserGroup,
        title = stringResource(R.string.setting_model_page_agent_model, slot),
        state = state,
        fallbackName = followChatModel,
        modifier = Modifier.testTag("agent_worker_model_$slot"),
    )
    ModelListSheet(
        state = state,
        onClear = { onUpdateModel(null) },
        clearLabel = followChatModel,
        onSelect = { onUpdateModel(it.id) },
    )
}
