package com.aiinbox.assistant

import android.app.Application
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import java.time.ZoneId
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aiinbox.core.ai.OpenAiCompatibleAnalyzer
import com.aiinbox.core.ai.SettingsBackupCodec
import kotlinx.coroutines.sync.withLock
import com.aiinbox.core.contract.*
import java.time.LocalDate
import com.aiinbox.core.database.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*

enum class PriorityFilter(val priority: String? = null) {
    ALL, P0("P0"), P1("P1"), P2("P2"), P3("P3"), PENDING;

    fun count(counts: PriorityCounts) = when (this) {
        ALL -> counts.allCount
        P0 -> counts.p0Count
        P1 -> counts.p1Count
        P2 -> counts.p2Count
        P3 -> counts.p3Count
        PENDING -> counts.pendingOrIncompleteCount
    }
}

enum class SourceFilter {
    ALL, WECHAT, WECOM, QQ, DINGTALK, DISCORD, GITHUB, QQ_MAIL, GMAIL, FEISHU, SLACK, OUTLOOK, CUSTOM, SELF_TEST;

    val source get() = name.takeUnless { this == ALL }
    val label get() = source?.let(::sourceName) ?: "全部来源"
}

sealed interface Feedback {
    data class Notice(val text: String) : Feedback
    data class Share(val intent: Intent) : Feedback
}

@OptIn(ExperimentalCoroutinesApi::class)
class UiViewModel(app: Application) : AndroidViewModel(app) {
    private val container = (app as AiInboxApplication).container
    private val repo = container.repository
    private val started = SharingStarted.WhileSubscribed(5_000)
    private val output = Channel<Feedback>(Channel.BUFFERED)
    val feedback = output.receiveAsFlow()
    val permissions = MutableStateFlow(NotificationAccessHelper.read(app))
    val syncManager = container.syncManager
    val syncSettings = container.syncPreferences.settings
    val settings = container.prefs.settings
    val stats = repo.observeStats().stateIn(viewModelScope, started, MessageStats())
    val events = repo.observeEvents().stateIn(viewModelScope, started, emptyList())
    val priorityFilter = MutableStateFlow(PriorityFilter.ALL)
    val sourceFilter = MutableStateFlow(SourceFilter.ALL)
    val focusMode = MutableStateFlow(true)
    val groupByPriority = MutableStateFlow(false)
    val priorityCounts = sourceFilter.flatMapLatest { repo.observePriorityCounts(it.source) }
        .stateIn(viewModelScope, started, PriorityCounts())
    val query = MutableStateFlow("")
    val messages = combine(priorityFilter, sourceFilter, query) { priority, source, text ->
        Triple(priority, source, text.trim().ifEmpty { null })
    }.flatMapLatest { (priority, source, text) ->
        repo.observeMessagesWithAnalysis(source.source, priority.priority, priority == PriorityFilter.PENDING, text)
    }.stateIn(viewModelScope, started, emptyList())
    val busy = MutableStateFlow(false)
    val ai = container.ai
    val keyStatus = MutableStateFlow(container.vault.maskedPreview())
    val connection = MutableStateFlow<String?>(null)
    val selected = MutableStateFlow<Long?>(null)
    val detail = selected.flatMapLatest { id ->
        if (id == null) flowOf(null) else repo.observeMessage(id).onEach {
            if (it == null && selected.compareAndSet(id, null)) notice("消息已删除或过期")
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val chats = repo.observeChatRules().stateIn(viewModelScope, started, emptyList())
    val keywords = repo.observeKeywordRules().stateIn(viewModelScope, started, emptyList())
    val recent = repo.observeRecentConversations().stateIn(viewModelScope, started, emptyList())
    private val today = flow {
        while (true) {
            emit(LocalDate.now().atStartOfDay(ZoneId.systemDefault()))
            delay(60_000)
        }
    }.distinctUntilChanged()
    val todayDashboard = today.flatMapLatest { repo.observeTodayDashboard(it.toInstant().toEpochMilli()) }
        .stateIn(viewModelScope, started, TodayDashboardStats())
    val usage = today.flatMapLatest { repo.observeUsageStats(it.toLocalDate().toString()) }
        .stateIn(viewModelScope, started, AiUsageStats())
    val openTodos = repo.observeTodosByStatus("OPEN").stateIn(viewModelScope, started, emptyList())
    val snoozedTodos = repo.observeTodosByStatus("SNOOZED").stateIn(viewModelScope, started, emptyList())
    val doneTodos = repo.observeTodosByStatus("DONE").stateIn(viewModelScope, started, emptyList())
    val activeTodos = repo.observeActiveTodos().stateIn(viewModelScope, started, emptyList())
    val selectedTodoId = MutableStateFlow<Long?>(null)
    val latestBriefing = repo.observeLatestBriefing().stateIn(viewModelScope, started, null)
    val recentBriefings = repo.observeRecentBriefings(14).stateIn(viewModelScope, started, emptyList())
    val corrections = repo.observeRecentCorrections(100).stateIn(viewModelScope, started, emptyList())

    private fun runIoAction(block: suspend () -> Unit) = runAction {
        withContext(Dispatchers.IO) { block() }
    }

    fun generateBriefing(force: Boolean = true) = runIoAction {
        container.briefingManager.generateToday(force)
        notice("今日简报已更新")
    }

    fun checkTodoRemindersNow() = runIoAction {
        val count = container.todoReminderRunner.runOnce()
        notice("已检查待办提醒，新发送 $count 条")
    }

    suspend fun checkTodoExists(id: Long) {
        if (repo.findTodoById(id) == null && selectedTodoId.compareAndSet(id, null)) notice("待办已删除")
    }

    fun createManualTodo(title: String, priority: PriorityLevel, deadlineText: String?) = runIoAction {
        if (title.isBlank()) return@runIoAction notice("请填写待办标题")
        repo.createManualTodo(title, priority, deadlineText)
        notice("已加入待办")
    }

    fun createTodoFromMessage(messageId: Long) = runIoAction {
        val id = repo.createTodoFromMessage(messageId)
        notice(if (id == null) "该消息已在待办列表中" else "已加入待办")
    }

    fun updateTodo(todo: TodoEntity, title: String, priority: PriorityLevel, deadlineText: String?) = runIoAction {
        if (title.isBlank()) return@runIoAction notice("请填写待办标题")
        notice(if (repo.editTodo(todo.id, title, priority, deadlineText)) "待办已更新" else "待办已删除")
    }

    fun toggleTodoDone(todo: TodoEntity) = runIoAction {
        val now = System.currentTimeMillis()
        if (todo.status == TodoStatus.DONE.name) repo.reopen(todo.id, now)
        else {
            repo.markDone(todo.id, now)
            container.notifier.cancelTodo(todo.id)
        }
    }

    fun snoozeTodo(todoId: Long, untilMillis: Long) = runIoAction {
        val now = System.currentTimeMillis()
        if (untilMillis <= now) return@runIoAction notice("请选择未来的时间")
        repo.snooze(todoId, untilMillis, now)
        container.notifier.cancelTodo(todoId)
        notice("已延迟待办")
    }

    fun deleteTodo(todoId: Long) = runIoAction {
        repo.deleteTodo(todoId)
        container.notifier.cancelTodo(todoId)
        notice("待办已删除")
    }

    fun correctPriority(messageId: Long, priority: PriorityLevel, note: String? = null) = runIoAction {
        container.coordinator.applyUserCorrection(messageId, priority, note)
        notice("已纠正为 ${priority.name}，后续将参考此偏好")
    }

    fun deleteCorrection(id: Long) = runIoAction { repo.deleteCorrection(id) }
    fun clearCorrections() = runIoAction { repo.clearCorrections() }

    fun saveBatchAndEscalation(enabled: Boolean, windowSeconds: Int, escalationModel: String, threshold: Double) =
        runIoAction {
            if (windowSeconds !in 3..60 || threshold !in 0.1..0.95 || escalationModel.any { it.isWhitespace() }) {
                return@runIoAction notice("请检查批量窗口、置信度和模型名，模型名不能含空白")
            }
            val config = ai.config.value
            if (escalationModel.isNotEmpty() && container.vault.hasApiKey()) {
                val key = container.vault.getApiKey(config.baseUrl)
                    ?: return@runIoAction notice("无法校验密钥，请先检查模型与密钥")
                if (escalationModel.contains(key)) return@runIoAction notice("请勿将密钥填入模型名")
            }
            ai.save(config.copy(batchAnalysisEnabled = enabled, batchWindowSeconds = windowSeconds,
                escalationModel = escalationModel, escalationConfidenceThreshold = threshold))
            notice("批量与进阶策略已保存")
        }

    fun saveDnd(schedule: DndSchedule) = runIoAction { ai.saveDnd(schedule) }
    fun saveDailyBriefing(settings: DailyBriefingSettings) = runIoAction { ai.saveDailyBriefing(settings) }
    fun saveTodoReminder(policy: TodoReminderPolicy) = runIoAction { ai.saveTodoReminder(policy) }

    fun reanalyze(id: Long) = runAction {
        withContext(Dispatchers.IO) { container.coordinator.reanalyzeMessage(id) }
        notice("分析状态已更新")
    }

    fun delete(id: Long) = runAction {
        selected.value = null
        withContext(Dispatchers.IO) { container.coordinator.delete(id) }
        notice("消息已删除")
    }

    fun setConversationRule(value: String, action: RuleAction?, target: RuleMatchTarget, source: String?) = runAction {
        if (value.isBlank()) return@runAction
        repo.setConversationRule(value, action, target, source)
        container.syncPreferences.markRulesEdited()
        notice(when (action) {
            RuleAction.WHITELIST -> "已设为重要白名单"
            RuleAction.KEYWORDS_ONLY -> "已设为仅看关键词"
            RuleAction.BLACKLIST -> "已屏蔽该会话"
            null -> "已恢复默认规则"
        })
    }

    fun saveGroupNoise(policy: GroupNoisePolicy) = ai.saveGroupNoise(policy)

    fun addGroupMuteKeyword(word: String) = appendMuteWords(listOf(word))
    fun addGroupMutePack(pack: GroupNoiseLifePack) = appendMuteWords(pack.keywords)

    private fun appendMuteWords(words: List<String>) {
        val policy = ai.groupNoise.value
        saveGroupNoise(policy.copy(customMuteKeywords = policy.customMuteKeywords + words))
        val count = ai.groupNoise.value.customMuteKeywords.size - policy.customMuteKeywords.size
        notice(when {
            count == 0 -> "屏蔽词已存在"
            !policy.enabled -> "已添加 $count 个屏蔽词，开启群聊注水屏蔽后生效"
            else -> "已添加 $count 个群聊屏蔽词"
        })
    }

    fun removeGroupMuteKeyword(word: String) {
        val policy = ai.groupNoise.value
        saveGroupNoise(policy.copy(customMuteKeywords = policy.customMuteKeywords - word))
    }

    private fun changeRules(change: suspend () -> Unit) = runAction {
        change()
        container.syncPreferences.markRulesEdited()
    }

    fun removeRule(id: Long) = changeRules { repo.deleteChatRule(id) }
    fun addKeyword(word: String) = changeRules {
        if (word.isNotBlank()) repo.insertKeywords(listOf(KeywordRuleEntity(keyword = word.trim())))
    }
    fun removeKeyword(id: Long) = changeRules { repo.deleteKeywordRule(id) }
    fun resetKeywords() = changeRules { repo.resetDefaultKeywords() }

    val keywordSuggestions = MutableStateFlow<KeywordGenerationResult?>(null)

    fun generateKeywords(profileText: String) = runAction {
        ai.saveUserProfile(profileText, ai.useProfileInAi.value)
        val profile = ai.userStatusProfile.value
        val config = ai.config.value
        keywordSuggestions.value = null
        keywordSuggestions.value = withContext(Dispatchers.IO) {
            fun offline(note: String) = StatusKeywordPresets.generateOffline(profile).copy(note = note)
            if (!config.enabled) return@withContext offline("AI 未启用")
            if (profile.isBlank()) return@withContext offline("未填写状态")
            val key = container.vault.getApiKey(config.baseUrl)
                ?: return@withContext offline("未配置有效密钥")
            try {
                container.analyzer.generateKeywords(config, key, profile)
            } catch (_: AiException) {
                offline("AI 生成失败，已切换到本地")
            }
        }
    }

    fun applyGeneratedKeywords(selected: List<String>, replace: Boolean) = runAction {
        if (selected.none { it.isNotBlank() }) return@runAction
        repo.applyKeywords(selected, replace)
        container.syncPreferences.markRulesEdited()
        keywordSuggestions.value = null
        notice(if (replace) "已替换关键词" else "已追加关键词，重复项已跳过")
    }

    fun cleanup(days: Int? = null) = runAction {
        if (days != null) ai.setRetention(days)
        val count = withContext(Dispatchers.IO) { container.coordinator.runRetentionCleanupIfNeeded(true) }
        notice("已删除 $count 条过期消息")
    }

    fun saveAi(config: AiConfig, secret: String, testAfterSave: Boolean = false) = runAction {
        val vault = container.vault
        if (runCatching { OpenAiCompatibleAnalyzer.endpoint(config.baseUrl) }.isFailure ||
            config.model.isBlank() || config.model.any { it.isWhitespace() }) {
            notice("请检查 HTTPS 地址和模型名")
            return@runAction
        }
        val old = ai.config.value
        val saved = withContext(Dispatchers.IO) { vault.getApiKey(old.baseUrl) }
        if (listOfNotNull(saved, secret.takeIf { it.isNotBlank() }).any {
                config.model.contains(it) || config.baseUrl.contains(it) || config.escalationModel.contains(it)
            }) {
            notice("请勿将密钥填入地址或模型名")
            return@runAction
        }
        if (secret.isBlank() && vault.hasApiKey() && old.baseUrl != config.baseUrl) {
            notice("切换地址时请填写新密钥或先清除旧密钥")
            return@runAction
        }
        if (config.enabled && secret.isBlank() && saved == null) {
            notice("请先保存 API Key")
            return@runAction
        }
        if (secret.isNotBlank()) withContext(Dispatchers.IO) { vault.saveApiKey(secret, config.baseUrl) }
        ai.save(config)
        keyStatus.value = vault.maskedPreview()
        connection.value = null
        notice("AI 设置已保存")
        if (testAfterSave) testSavedConnection()
    }

    fun clearKey() = runAction {
        ai.save(ai.config.value.copy(enabled = false))
        withContext(Dispatchers.IO) { container.vault.clearApiKey() }
        keyStatus.value = container.vault.maskedPreview()
        connection.value = null
        notice("密钥已清除，AI 已关闭")
    }

    fun probe() = runAction { testSavedConnection() }

    private suspend fun testSavedConnection() {
        connection.value = "测试中…"
        val config = ai.config.value
        connection.value = withContext(Dispatchers.IO) {
            val key = container.vault.getApiKey(config.baseUrl) ?: return@withContext "请先保存有效密钥"
            container.analyzer.testConnection(config, key).message
        }
    }

    fun refresh() { permissions.value = NotificationAccessHelper.read(getApplication()) }
    fun save(value: ListenerSettings) = container.prefs.save(value)
    fun notice(text: String) { output.trySend(Feedback.Notice(text)) }

    fun rebind() {
        val requested = ListenerRuntimeState.request(getApplication(), container)
        notice(if (requested) "已请求系统重连" else "请检查通知使用权，重连间隔至少 10 秒")
    }

    private fun runAction(block: suspend () -> Unit) {
        if (busy.value) return
        busy.value = true
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                notice("操作失败，请检查权限、通知渠道或可用空间")
            } finally {
                busy.value = false
            }
        }
    }

    fun updateRingtone(priority: PriorityLevel, uri: Uri?) = runAction {
        val notifier = container.notifier
        val default = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val value = if (uri == default) null else uri?.toString().orEmpty()
        val title = withContext(Dispatchers.IO) { notifier.resolveRingtoneTitle(uri) }
        val old = ai.alertSounds.value
        if (value == old.uri(priority)) return@runAction
        val version = old.version(priority) + 1
        val next = when (priority) {
            PriorityLevel.P0 -> old.copy(p0Uri = value, p0Title = title, p0ChannelVersion = version)
            PriorityLevel.P1 -> old.copy(p1Uri = value, p1Title = title, p1ChannelVersion = version)
            else -> return@runAction
        }
        updateChannels(old, next, ai.config.value.alertVibrate)
        notice("$priority 已切换为$title")
    }

    fun updateAlertVibrate(enabled: Boolean) = runAction {
        if (enabled == ai.config.value.alertVibrate) return@runAction
        val old = ai.alertSounds.value
        updateChannels(old, old.copy(p0ChannelVersion = old.p0ChannelVersion + 1,
            p1ChannelVersion = old.p1ChannelVersion + 1), enabled)
        notice("两个提醒渠道的震动设置已更新")
    }

    private suspend fun updateChannels(old: AlertSoundSettings, next: AlertSoundSettings, vibrate: Boolean) =
        withContext(Dispatchers.IO) {
            synchronized(container.notifier) {
                for (level in listOf(PriorityLevel.P0, PriorityLevel.P1)) {
                    if (next.version(level) != old.version(level)) {
                        container.notifier.recreateChannel(level, old.version(level), next.version(level),
                            next.uri(level), vibrate)
                    }
                }
                ai.saveSounds(next, vibrate)
            }
        }

    fun previewRingtone(priority: PriorityLevel) {
        val value = ai.alertSounds.value.uri(priority)
        if (!container.notifier.previewRingtone(value)) {
            notice(if (value == "") "$priority 已设为静音" else "无法试听，请重新选择铃声或检查通知音量")
        }
    }

    fun testPopup(priority: PriorityLevel) = runAction {
        if (!NotificationAccessHelper.isPostNotificationsGranted(getApplication())) {
            notice("请先开启允许通知权限")
            return@runAction
        }
        val sent = container.notifier.sendTestAlert(priority, ai.config.value.alertVibrate, ai.alertSounds.value)
        notice(if (sent) "已提交 $priority 测试通知，请核对横幅、提示音和震动"
            else "请开启应用通知和 $priority 通知渠道，可点「系统渠道设置」检查")
    }

    fun openChannel(channelId: String) = runAction {
        container.notifier.ensureChannels(ai.config.value.alertVibrate, ai.alertSounds.value)
        if (!NotificationAccessHelper.channelSettings(getApplication(), channelId)) {
            notice("无法打开渠道设置，请在系统应用信息中检查通知")
        }
    }

    fun test() = runAction {
        SelfTestNotificationHelper.post(getApplication())
        notice("已发送 5 次，请在消息页筛选自测")
    }

    fun clear() = runAction {
        withContext(Dispatchers.IO) {
            syncManager.logout(revoke = false)
            container.coordinator.clearAll()
            container.prefs.save(ListenerSettings())
            DiagnosticExporter.clearCache(getApplication())
        }
        keyStatus.value = container.vault.maskedPreview()
        connection.value = null
        query.value = ""
        priorityFilter.value = PriorityFilter.ALL
        sourceFilter.value = SourceFilter.ALL
        groupByPriority.value = false
        focusMode.value = true
        keywordSuggestions.value = null
        notice("数据与密钥已清空，已恢复默认设置")
    }

    suspend fun buildSettingsBackupJson(): String = container.gate.withLock {
        val rules = repo.filterContext(ai.policy.value, ai.groupNoise.value)
        val daily = ai.dailyBriefing.value
        val listener = settings.value
        val data = SettingsBackupData(
            outboundPolicy = rules.policy, groupNoisePolicy = rules.groupNoise, keywords = rules.keywordRules,
            chatRules = rules.chatRules, dndSchedule = ai.dnd.value, dailyBriefingEnabled = daily.enabled,
            dailyBriefingHour = daily.hour, dailyBriefingMinute = daily.minute, dailyBriefingNotify = daily.notifyOnGenerate,
            todoReminderPolicy = ai.todoReminder.value, retentionDays = ai.retentionDays.value,
            userStatusProfile = ai.userStatusProfile.value, useProfileInAi = ai.useProfileInAi.value,
            themePreset = ai.themePreset.value.name, darkMode = ai.darkMode.value.name,
            enabledSources = SourceType.entries.filter { it.packageName != null }.associate { it.name to listener.enabled(it) }
        )
        val json = SettingsBackupCodec.encode(data)
        // Check for an accidental paste into a free-text setting as well.
        if (container.vault.hasApiKey()) {
            val key = requireNotNull(container.vault.getApiKey(ai.config.value.baseUrl))
            require(sequenceOf(data.userStatusProfile).plus(data.keywords.map { it.keyword })
                .plus(data.chatRules.map { it.value }).plus(data.groupNoisePolicy.customMuteKeywords)
                .none { it.contains(key) })
        }
        repo.recordEvent(ListenerEventType.SETTINGS_BACKUP, "已生成规则与设置备份")
        json
    }

    suspend fun restoreSettingsBackupJson(json: String) {
        val data = SettingsBackupCodec.decode(json)
        container.gate.withLock {
            repo.replaceRules(data)
            container.syncPreferences.markRulesEdited()
            ai.keywordsSeeded = true
            ai.setPolicy(data.outboundPolicy)
            ai.saveGroupNoise(data.groupNoisePolicy)
            ai.saveDnd(data.dndSchedule)
            ai.saveDailyBriefing(DailyBriefingSettings(data.dailyBriefingEnabled, data.dailyBriefingHour,
                data.dailyBriefingMinute, data.dailyBriefingNotify))
            ai.saveTodoReminder(data.todoReminderPolicy)
            ai.setRetention(data.retentionDays)
            ai.saveUserProfile(data.userStatusProfile, data.useProfileInAi)
            ai.setThemePreset(UiThemePreset.fromName(data.themePreset))
            ai.setDarkMode(UiDarkMode.fromName(data.darkMode))
            save(settings.value.withSources(data.enabledSources))
            keywordSuggestions.value = null
            repo.recordEvent(ListenerEventType.SETTINGS_RESTORE, "已恢复规则与设置")
        }
    }

    fun exportSettings(uri: Uri) = runIoAction {
        val json = try {
            buildSettingsBackupJson()
        } catch (_: IllegalArgumentException) {
            return@runIoAction notice("配置包含疑似密钥或无效内容，请检查个人状态和规则")
        }
        val resolver = getApplication<Application>().contentResolver
        checkNotNull(resolver.openOutputStream(uri, "wt")).bufferedWriter().use { it.write(json) }
        notice("已导出规则与设置")
    }

    fun importSettings(uri: Uri) = runIoAction {
        val resolver = getApplication<Application>().contentResolver
        try {
            val bytes = ByteArray(SettingsBackupCodec.MAX_BYTES + 1)
            var size = 0
            checkNotNull(resolver.openInputStream(uri)).use { input ->
                while (size < bytes.size) {
                    val count = input.read(bytes, size, bytes.size - size)
                    if (count < 0) break
                    require(count > 0)
                    size += count
                }
            }
            require(size <= SettingsBackupCodec.MAX_BYTES)
            restoreSettingsBackupJson(bytes.decodeToString(0, size, throwOnInvalidSequence = true))
            notice("已恢复规则与设置")
        } catch (_: IllegalArgumentException) {
            notice("配置文件无效、版本不支持或超过 1 MB")
        }
    }

    fun export(redacted: Boolean = true) = runAction {
        val chooser = withContext(Dispatchers.IO) {
            val intent = DiagnosticExporter.prepare(getApplication(), repo.exportSnapshot(), redacted)
            repo.recordEvent(ListenerEventType.EXPORT, if (redacted) "已生成脱敏报告" else "已生成完整报告")
            intent
        }
        output.send(Feedback.Share(chooser))
    }
}
