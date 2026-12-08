package com.constx.onvyra.ui.pages.chat

import android.app.Application
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.constx.onvyra.utils.AppAnalytics
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import me.rerere.ai.provider.Model
import me.rerere.ai.core.MessageRole
import me.rerere.ai.provider.ModelType
import me.rerere.ai.provider.isDedicatedImageModel
import me.rerere.ai.ui.UIMessage
import com.constx.onvyra.data.ai.localVideoShareRequest
import com.constx.onvyra.data.model.ChatGoalStatus
import com.constx.onvyra.service.hasPendingGoalInput
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.isEmptyInputMessage
import com.constx.onvyra.R
import com.constx.onvyra.data.ai.agentWorkerName
import com.constx.onvyra.data.datastore.Settings
import com.constx.onvyra.data.datastore.SettingsStore
import com.constx.onvyra.data.files.FilesManager
import com.constx.onvyra.data.model.Assistant
import com.constx.onvyra.data.model.Avatar
import com.constx.onvyra.data.model.ChatAgentRunStatus
import com.constx.onvyra.data.model.ChatExtensionSelection
import com.constx.onvyra.data.model.ChatCommand
import com.constx.onvyra.data.model.ChatCommandState
import com.constx.onvyra.data.model.Conversation
import com.constx.onvyra.data.model.MessageNode
import com.constx.onvyra.data.model.NodeFavoriteTarget
import com.constx.onvyra.data.model.TemporaryChatMode
import com.constx.onvyra.data.model.forTemporaryChat
import com.constx.onvyra.data.model.getAssistantOf
import com.constx.onvyra.data.model.getChatModelOf
import com.constx.onvyra.data.repository.ConversationRepository
import com.constx.onvyra.data.repository.FavoriteRepository
import com.constx.onvyra.service.ChatError
import com.constx.onvyra.service.ChatService
import com.constx.onvyra.service.agentRows
import com.constx.onvyra.service.chatTask
import com.constx.onvyra.service.hasCurrentPlan
import com.constx.onvyra.service.userTurnRequestedSubagents
import com.constx.onvyra.ui.hooks.writeStringPreference
import com.constx.onvyra.ui.hooks.ChatInputState
import com.constx.onvyra.ui.components.ai.ContextCapacityState
import java.util.Locale
import kotlin.uuid.Uuid

private const val TAG = "ChatVM"

class ChatVM(
    id: String,
    private val context: Application,
    private val settingsStore: SettingsStore,
    private val conversationRepo: ConversationRepository,
    private val chatService: ChatService,
    private val analytics: AppAnalytics,
    private val filesManager: FilesManager,
    private val favoriteRepository: FavoriteRepository,
) : ViewModel() {
    private val _conversationId: Uuid = Uuid.parse(id)
    val conversation: StateFlow<Conversation> = chatService.getConversationFlow(_conversationId)
    private val selectedCommands = MutableStateFlow<Set<ChatCommand>>(emptySet())
    internal val modeState: StateFlow<ChatCommandState> = combine(
        conversation, settingsStore.settingsFlow, selectedCommands, chatService.getAgentRun(_conversationId),
        chatService.getGenerationJobStateFlow(_conversationId),
    ) { current, settings, selected, liveRun, job ->
        val task = current.chatTask
        val model = settings.getChatModelOf(current)
        val agentRun = liveRun?.takeIf { run ->
            job != null && !job.isCompleted && !job.isCancelled && run.status != ChatAgentRunStatus.CANCELLED &&
                (run.status == ChatAgentRunStatus.PREPARING || current.currentMessages.any { it.id == run.requestId })
        }
        val plan = task?.plan?.let {
            if (it.messageId == null || current.hasCurrentPlan(it)) it
            else it.copy(text = "", messageId = null)
        }
        ChatCommandState(
            selected = selected,
            goal = task?.goal,
            plan = plan,
            agents = agentRun?.agentRows().orEmpty(),
            agentAvailable = model != null && model.type == ModelType.CHAT &&
                !model.isDedicatedImageModel(),
            agentSessionActive = agentRun != null,
            agentRunStatus = agentRun?.status,
            agentRunKey = agentRun?.requestId,
            agentTools = if (agentRun == null) emptyList() else current.currentMessages.asSequence()
                .dropWhile { it.id != agentRun.requestId }
                .drop(1)
                .takeWhile { it.role != MessageRole.USER }
                .flatMap { it.getTools().asSequence() }
                .filter { it.agentWorkerName() != null }
                .toList(),
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ChatCommandState())
    val temporaryChatMode: StateFlow<TemporaryChatMode> = chatService.getTemporaryChatModeFlow(_conversationId)
    var chatListInitialized by mutableStateOf(false) // 聊天列表是否已经滚动到底部

    // 聊天输入状态 - 保存在 ViewModel 中避免 TransactionTooLargeException
    val inputState = ChatInputState()

    val voiceSession = VoiceSessionController(viewModelScope, context::getString) {
        chatService.enqueueVoiceMessage(_conversationId, it)
    }

    // 异步任务 (从ChatService获取，响应式)
    val conversationJob: StateFlow<Job?> =
        chatService
            .getGenerationJobStateFlow(_conversationId)
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val processingStatus: StateFlow<String?> =
        chatService
            .getProcessingStatusFlow(_conversationId)

    val conversationJobs = chatService
        .getConversationJobs()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    init {
        // 添加对话引用
        chatService.addConversationReference(_conversationId)

        // 初始化对话
        viewModelScope.launch {
            chatService.initializeConversation(_conversationId)
        }

        // 记住对话ID, 方便下次启动恢复
        context.writeStringPreference("lastConversationId", _conversationId.toString())
    }

    override fun onCleared() {
        voiceSession.stop()
        super.onCleared()
        // 移除对话引用
        chatService.removeConversationReference(_conversationId)
    }

    // 用户设置
    val settings: StateFlow<Settings> =
        settingsStore.settingsFlow.stateIn(viewModelScope, SharingStarted.Eagerly, Settings.dummy())

    // 流式输出时会话每个 chunk 都在变，助手和模型只取决于下面这几个字段
    private val configuredConversation = conversation.distinctUntilChanged { old, new ->
        old.assistantId == new.assistantId && old.config == new.config &&
            old.modeInjectionIds == new.modeInjectionIds && old.lorebookIds == new.lorebookIds
    }

    // 会话视角下的助手：会话开始后，模型、思考级别、搜索等以会话上固定的配置为准
    val assistant: StateFlow<Assistant> = combine(settings, configuredConversation, temporaryChatMode) { settings, conversation, mode ->
        settings.getAssistantOf(conversation).forTemporaryChat(mode)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, settings.value.getAssistantOf(conversation.value))

    // 当前模型
    val currentChatModel: StateFlow<Model?> = combine(settings, configuredConversation) { settings, conversation ->
        settings.getChatModelOf(conversation)
    }.stateIn(viewModelScope, SharingStarted.Lazily, settings.value.getChatModelOf(conversation.value))

    // Avoid scanning large histories on the UI thread or once per streamed token.
    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    val contextCapacity: StateFlow<ContextCapacityState> = combine(
        conversation, settings, assistant, currentChatModel,
    ) { current, config, selectedAssistant, selectedModel ->
        ContextCapacityInput(current, selectedModel, selectedAssistant,
            config.autoCompressContextTokenThreshold, config.autoCompressContext)
    }.conflate().sample(300L).mapLatest { input ->
        buildContextCapacityState(input.conversation.currentMessages, input.model, input.assistant,
            input.threshold, input.autoCompress)
    }.flowOn(Dispatchers.Default).distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L),
            ContextCapacityState(null, 0L, true, emptyList(), cacheHitRate = null))

    // 错误状态
    val errors: StateFlow<List<ChatError>> = chatService.errors

    fun dismissError(id: Uuid) = chatService.dismissError(id)

    fun clearAllErrors() = chatService.clearAllErrors()

    val messageQueue = chatService.getMessageQueueFlow(_conversationId)

    fun removeQueuedMessage(id: Uuid) = chatService.removeQueuedMessage(_conversationId, id)

    fun beginEditQueuedMessage(id: Uuid) = chatService.beginEditQueuedMessage(_conversationId, id)

    fun finishEditQueuedMessage(id: Uuid, parts: List<UIMessagePart>?) =
        chatService.finishEditQueuedMessage(_conversationId, id, parts)

    fun resumeMessageQueue() = chatService.resumeMessageQueue(_conversationId)

    internal fun continueAfterVideoFailure(playbackId: String, isPageActive: () -> Boolean) {
        viewModelScope.launch {
            chatService.continueAfterVideoFailure(_conversationId, playbackId, isPageActive)
        }
    }

    // 生成完成
    val generationDoneFlow: SharedFlow<Uuid> = chatService.generationDoneFlow

    // MCP管理器
    val mcpManager = chatService.mcpManager

    // 更新设置
    fun updateSettings(fn: (Settings) -> Settings): Job {
        return viewModelScope.launch {
            var oldSettings: Settings? = null
            var newSettings: Settings? = null
            settingsStore.update { old ->
                fn(old).also { new ->
                    oldSettings = old
                    newSettings = new
                }
            }
            // 检查用户头像是否有变化，如果有则删除旧头像
            checkUserAvatarDelete(oldSettings ?: return@launch, newSettings ?: return@launch)
        }
    }

    // 检查用户头像删除
    private fun checkUserAvatarDelete(oldSettings: Settings, newSettings: Settings) {
        val oldAvatar = oldSettings.displaySetting.userAvatar
        val newAvatar = newSettings.displaySetting.userAvatar

        if (oldAvatar is Avatar.Image && oldAvatar != newAvatar) {
            filesManager.deleteChatFiles(listOf(oldAvatar.url.toUri()))
        }
    }

    private var chatConfigurationUpdate: Job? = null

    private fun launchChatConfigurationUpdate(update: suspend () -> Unit) {
        val previous = chatConfigurationUpdate
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            previous?.join()
            update()
        }
        chatConfigurationUpdate = job
        chatService.trackChatConfigurationUpdate(_conversationId, job)
        job.start()
    }

    fun setTemporaryChatMode(mode: TemporaryChatMode) {
        launchChatConfigurationUpdate {
            runCatching { chatService.setTemporaryChatMode(_conversationId, mode) }
                .onSuccess {
                    // A process restart must never restore the identifier of a temporary conversation.
                    context.writeStringPreference("lastConversationId", if (mode.isTemporary) null else _conversationId.toString())
                }
                .onFailure { chatService.addError(it, _conversationId) }
        }
    }

    fun leaveTemporaryChat() {
        chatConfigurationUpdate?.cancel()
        chatService.leaveTemporaryChat(_conversationId)
        if (temporaryChatMode.value.isTemporary) context.writeStringPreference("lastConversationId", null)
    }

    fun isTemporaryChatClosed(): Boolean = chatService.isTemporaryChatClosed(_conversationId)

    fun setConversationLocked(locked: Boolean) {
        viewModelScope.launch {
            try { chatService.setConversationLocked(_conversationId, locked) }
            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (error: Exception) { chatService.addError(error, _conversationId) }
        }
    }

    suspend fun setConversationArchived(archived: Boolean) =
        chatService.setConversationArchived(_conversationId, archived)

    suspend fun restoreArchivedConversation(id: Uuid) = chatService.setConversationArchived(id, false)

    suspend fun moveConversationToProject(folderId: Uuid?) =
        chatService.moveConversationToFolder(_conversationId, folderId)

    fun followSelectedFolderForDraft(folderId: Uuid?) {
        launchChatConfigurationUpdate {
            chatService.followSelectedFolderForDraft(_conversationId, folderId)
        }
    }

    // 基于服务中最新的会话配置更新，连续切换时不能写回界面捕获的旧助手快照。
    // 明确修改的扩展选择也记为助手默认，供新聊天继承。
    fun updateAssistant(update: (Assistant) -> Assistant) {
        launchChatConfigurationUpdate {
            chatService.updateChatAssistant(_conversationId, update = update)
        }
    }

    fun updateExtensions(selection: ChatExtensionSelection, update: (Assistant) -> Assistant) {
        launchChatConfigurationUpdate {
            chatService.updateChatAssistant(_conversationId, selection, update)
        }
    }

    // 设置聊天模型
    fun setChatModel(model: Model) {
        launchChatConfigurationUpdate {
            chatService.updateChatModel(_conversationId, model.id)
        }
    }

    // 切换搜索方式
    fun updateSearch(enableWebSearch: Boolean, builtInSearch: Boolean) {
        launchChatConfigurationUpdate {
            chatService.updateChatSearch(_conversationId, enableWebSearch, builtInSearch)
        }
    }

    /**
     * 处理消息发送
     *
     * @param content 消息内容
     * @param answer 是否触发消息生成，如果为false，则仅添加消息到消息列表中
     */
    fun handleMessageSend(content: List<UIMessagePart>,answer: Boolean = true) {
        if (content.isEmptyInputMessage()) return
        analytics.logEvent("ai_send_message")

        val commands = if (answer) selectedCommands.value else emptySet()
        chatService.sendChatMessage(_conversationId, content, answer, commands)
        if (answer) selectedCommands.update { it - commands }
    }

    internal fun canSendLocalVideoWithoutModel(content: List<UIMessagePart>): Boolean {
        val current = conversation.value
        val task = current.chatTask
        return selectedCommands.value.isEmpty() && task?.plan == null &&
            task?.goal?.status !in setOf(ChatGoalStatus.RUNNING, ChatGoalStatus.WAITING) &&
            !current.hasPendingGoalInput() &&
            localVideoShareRequest(UIMessage.user("").copy(parts = content)) != null
    }

    internal fun selectCommand(command: ChatCommand) {
        if (command == ChatCommand.AGENT && !modeState.value.agentAvailable) return
        selectedCommands.update { selected ->
            val compatible = when (command) {
                ChatCommand.GOAL -> selected - ChatCommand.PLAN
                ChatCommand.PLAN -> selected - ChatCommand.GOAL
                ChatCommand.AGENT -> selected
            }
            compatible + command
        }
    }

    internal fun clearCommand(command: ChatCommand) {
        selectedCommands.update { it - command }
    }

    internal fun pauseGoal() {
        viewModelScope.launch { chatService.pauseGoal(_conversationId) }
    }

    internal fun resumeGoal() = chatService.resumeGoal(_conversationId)

    internal fun endGoal() {
        viewModelScope.launch { chatService.endGoal(_conversationId) }
    }

    internal fun approvePlan() = chatService.approvePlan(_conversationId)

    internal fun dismissPlan() {
        viewModelScope.launch { chatService.dismissPlan(_conversationId) }
    }

    fun handleMessageEdit(parts: List<UIMessagePart>, messageId: Uuid, rerunSubagentTurn: Boolean = false) {
        if (parts.isEmptyInputMessage()) return
        analytics.logEvent("ai_edit_message")

        viewModelScope.launch {
            val current = conversation.value
            val original = current.getMessageNodeByMessageId(messageId)?.messages?.firstOrNull { it.id == messageId }
            val wasSubagentTurn = original?.let(current::userTurnRequestedSubagents) == true
            val edited = chatService.editMessage(_conversationId, messageId, parts)
            if (rerunSubagentTurn && edited != null && (wasSubagentTurn || edited.subagentRequested == true)) {
                chatService.regenerateAtMessage(_conversationId, edited)
            }
        }
    }

    fun handleCompressContext(additionalPrompt: String, targetTokens: Int, keepRecentMessages: Int): Job {
        return viewModelScope.launch {
            chatService.compressConversation(
                _conversationId,
                conversation.value,
                additionalPrompt,
                targetTokens,
                keepRecentMessages
            ).onFailure {
                chatService.addError(it, title = context.getString(R.string.error_title_compress_conversation))
            }
        }
    }

    suspend fun forkMessage(message: UIMessage): Conversation {
        return chatService.forkConversationAtMessage(_conversationId, message.id)
    }

    fun deleteMessage(message: UIMessage) {
        viewModelScope.launch {
            chatService.deleteMessage(_conversationId, message)
        }
    }

    fun showDeleteBlockedWhileGeneratingError() {
        chatService.addError(
            error = IllegalStateException("请先停止生成再删除消息"),
            conversationId = _conversationId,
            title = context.getString(R.string.error_title_operation)
        )
    }

    fun regenerateAtMessage(
        message: UIMessage,
        regenerateAssistantMsg: Boolean = true
    ) {
        analytics.logEvent("ai_regenerate_at_message")
        chatService.regenerateAtMessage(_conversationId, message, regenerateAssistantMsg)
    }

    fun handleToolApproval(
        toolCallId: String,
        approved: Boolean,
        reason: String = ""
    ) {
        analytics.logEvent("ai_tool_approval")
        chatService.handleToolApproval(_conversationId, toolCallId, approved, reason)
    }

    fun handleToolAnswer(
        toolCallId: String,
        answer: String,
        attachments: List<UIMessagePart> = emptyList(),
    ): Boolean {
        analytics.logEvent("ai_tool_answer")
        return chatService.handleToolApproval(_conversationId, toolCallId, approved = true, answer = answer,
            answerAttachments = attachments)
    }

    fun stopGeneration() {
        viewModelScope.launch {
            chatService.stopGeneration(_conversationId)
        }
    }

    fun saveConversationAsync() {
        viewModelScope.launch {
            chatService.saveConversation(_conversationId, conversation.value)
        }
    }

    fun updateTitle(title: String) {
        viewModelScope.launch {
            val updatedConversation = conversation.value.copy(title = title)
            chatService.saveConversation(_conversationId, updatedConversation)
        }
    }

    fun deleteConversation(conversation: Conversation): Job =
        viewModelScope.launch {
            if (temporaryChatMode.value.isTemporary && conversation.id == _conversationId) {
                leaveTemporaryChat()
            } else {
                chatService.stopGeneration(conversation.id)
                conversationRepo.deleteConversation(conversation)
            }
        }

    fun updatePinnedStatus(conversation: Conversation) {
        viewModelScope.launch {
            chatService.toggleConversationPinned(conversation.id)
        }
    }

    fun moveConversationToAssistant(conversation: Conversation, targetAssistantId: Uuid) {
        viewModelScope.launch {
            chatService.moveConversationToAssistant(conversation.id, targetAssistantId)
            if (conversation.id == _conversationId) {
                settingsStore.selectAssistant(targetAssistantId)
            }
        }
    }

    fun translateMessage(message: UIMessage, targetLanguage: Locale) {
        chatService.translateMessage(_conversationId, message, targetLanguage)
    }

    fun generateTitle(conversation: Conversation, force: Boolean = false) {
        viewModelScope.launch {
            val conversationFull = conversationRepo.getConversationById(conversation.id) ?: return@launch
            chatService.generateTitle(_conversationId, conversationFull, force)
        }
    }

    fun generateSuggestion(conversation: Conversation) {
        viewModelScope.launch {
            chatService.generateSuggestion(_conversationId, conversation)
        }
    }

    fun clearTranslationField(messageId: Uuid) {
        chatService.clearTranslationField(_conversationId, messageId)
    }

    fun updateConversation(newConversation: Conversation) {
        chatService.updateConversationState(_conversationId) { current ->
            // The files sheet only changes cwd; its remembered conversation can predate a slider update.
            if (current.config?.workspaceId == newConversation.config?.workspaceId) {
                current.copy(workspaceCwd = newConversation.workspaceCwd)
            } else current
        }
    }

    fun toggleMessageFavorite(node: MessageNode) {
        if (temporaryChatMode.value.isTemporary) {
            chatService.addError(IllegalStateException("临时聊天不会保存到收藏，请使用分享"), _conversationId)
            return
        }
        viewModelScope.launch {
            val currentlyFavorited = favoriteRepository.isNodeFavorited(_conversationId, node.id)
            if (currentlyFavorited) {
                favoriteRepository.removeNodeFavorite(_conversationId, node.id)
            } else {
                favoriteRepository.addNodeFavorite(
                    NodeFavoriteTarget(
                        conversationId = _conversationId,
                        conversationTitle = conversation.value.title,
                        nodeId = node.id,
                        node = node
                    )
                )
            }

            chatService.updateConversationState(_conversationId) { currentConversation ->
                currentConversation.copy(
                    messageNodes = currentConversation.messageNodes.map { existingNode ->
                        if (existingNode.id == node.id) {
                            existingNode.copy(isFavorite = !currentlyFavorited)
                        } else {
                            existingNode
                        }
                    }
                )
            }
        }
    }

}
