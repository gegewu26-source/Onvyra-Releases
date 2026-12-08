package com.constx.onvyra.data.datastore

import com.constx.onvyra.data.ai.prompts.LEARNING_MODE_PROMPT
import com.constx.onvyra.data.ai.prompts.LIN_AN_PROMPT
import com.constx.onvyra.data.ai.prompts.LIN_XIA_PROMPT
import com.constx.onvyra.data.model.Assistant
import com.constx.onvyra.data.model.InjectionPosition
import com.constx.onvyra.data.model.PromptInjection
import me.rerere.ai.core.MessageRole
import me.rerere.tts.provider.TTSProviderSetting
import kotlin.uuid.Uuid

internal val DEFAULT_ASSISTANT_ID = Uuid.parse("0950e2dc-9bd5-4801-afa3-aa887aa36b4e")
internal val DEFAULT_ASSISTANTS = listOf(
    Assistant(
        id = DEFAULT_ASSISTANT_ID,
        name = "",
        systemPrompt = ""
    ),
    Assistant(
        id = Uuid.parse("3d47790c-c415-4b90-9388-751128adb0a0"),
        name = "",
        systemPrompt = """
            You are a helpful assistant, called {{char}}, based on model {{model_name}}.

            ## Info
            - Date: {{cur_date}}
            - Locale: {{locale}}
            - Timezone: {{timezone}}
            - Device Info: {{device_info}}
            - System Version: {{system_version}}
            - User Nickname: {{user}}

            ## Hint
            - If the user does not specify a language, reply in the user's primary language.
            - Remember to use Markdown syntax for formatting, and use latex for mathematical expressions.
        """.trimIndent()
    ),
)

val DEFAULT_SYSTEM_TTS_ID = Uuid.parse("026a01a2-c3a0-4fd5-8075-80e03bdef200")
internal val DEFAULT_TTS_PROVIDERS = listOf(
    TTSProviderSetting.SystemTTS(
        id = DEFAULT_SYSTEM_TTS_ID,
        name = "",
    ),
)

internal val DEFAULT_ASSISTANTS_IDS = DEFAULT_ASSISTANTS.map { it.id }

internal val DEFAULT_CHARACTER_MODES = listOf(
    PromptInjection.ModeInjection(
        id = Uuid.parse("8c14fe30-c4aa-43d5-9949-355be75dbee1"),
        name = "林夏（女）",
        position = InjectionPosition.AFTER_SYSTEM_PROMPT,
        content = LIN_XIA_PROMPT,
        role = MessageRole.SYSTEM,
    ),
    PromptInjection.ModeInjection(
        id = Uuid.parse("c023333b-957a-4f09-ae13-cde86f49bc93"),
        name = "林安（男）",
        position = InjectionPosition.AFTER_SYSTEM_PROMPT,
        content = LIN_AN_PROMPT,
        role = MessageRole.SYSTEM,
    ),
)

val DEFAULT_MODE_INJECTIONS = listOf(
    PromptInjection.ModeInjection(
        id = Uuid.parse("b87eaf16-f5cd-4ac1-9e4f-b11ae3a61d74"),
        content = LEARNING_MODE_PROMPT,
        position = InjectionPosition.AFTER_SYSTEM_PROMPT,
        name = "Learning Mode"
    )
) + DEFAULT_CHARACTER_MODES
