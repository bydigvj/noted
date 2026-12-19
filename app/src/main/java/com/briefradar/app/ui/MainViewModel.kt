package com.briefradar.app.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.briefradar.app.ai.CapabilityDetector
import com.briefradar.app.ai.DeviceCapabilities
import com.briefradar.app.ai.LocalModelSpec
import com.briefradar.app.ai.ModelDownloadWorker
import com.briefradar.app.ai.ModelRegistry
import com.briefradar.app.assistant.AssistantAction
import com.briefradar.app.assistant.AssistantCommandEngine
import com.briefradar.app.assistant.DailyBriefEngine
import com.briefradar.app.assistant.DailyBriefSummary
import com.briefradar.app.assistant.DeviceActionExecutor
import com.briefradar.app.assistant.MemorySearchEngine
import com.briefradar.app.capture.BriefRadarNotificationService
import com.briefradar.app.capture.ReplyActionCache
import com.briefradar.app.capture.SendReplyResult
import com.briefradar.app.capture.SilentCapturePrefs
import com.briefradar.app.data.db.BriefBucket
import com.briefradar.app.data.db.BriefItemEntity
import com.briefradar.app.data.db.BriefStatus
import com.briefradar.app.data.db.ChatRuleEntity
import com.briefradar.app.data.db.ContactMemoryEntity
import com.briefradar.app.data.db.ContactTier
import com.briefradar.app.data.db.InferenceTier
import com.briefradar.app.data.db.RawNotificationEntity
import com.briefradar.app.data.db.SelfProfileEntity
import com.briefradar.app.data.db.TelemetryEntity
import com.briefradar.app.data.repository.AliasPrefs
import com.briefradar.app.data.repository.BriefRepository
import com.briefradar.app.data.repository.PendingIntentCache
import com.briefradar.app.flow.CalendarReader
import com.briefradar.app.flow.ExternalCalendarEvent
import com.briefradar.app.flow.FlowScheduler
import com.briefradar.app.flow.OsActionIntents
import com.briefradar.app.flow.RoutinePrefs
import com.briefradar.app.flow.RoutineWindow
import com.briefradar.app.flow.ScheduleCollision
import com.briefradar.app.flow.TaskExtractor
import com.briefradar.app.reminder.EventReminderPrefs
import com.briefradar.app.reminder.EventReminderScheduler
import com.briefradar.app.reminder.EventReminderSettings
import com.briefradar.app.reminder.MorningNightBriefReceiver
import com.briefradar.app.ui.theme.AppThemeMode
import com.briefradar.app.widget.NotedWidgetUpdater
import com.briefradar.app.ui.theme.ThemePrefs
import com.briefradar.app.worker.TriageRunSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

data class FocusTimerState(
    val activeTaskId: Long? = null,
    val totalSeconds: Int = 0,
    val remainingSeconds: Int = 0,
    val isRunning: Boolean = false,
    val customLabel: String? = null
)

sealed interface ModelDownloadUiState {
    data object Idle : ModelDownloadUiState
    data class Downloading(
        val modelId: String,
        val percent: Int,
        val downloadedMb: Int,
        val totalMb: Int,
        val isQueued: Boolean = false
    ) : ModelDownloadUiState
    data class Failed(
        val modelId: String,
        val reason: String
    ) : ModelDownloadUiState
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = BriefRepository(application)

    val inboxItems: StateFlow<List<BriefItemEntity>> = repo.observeInboxItems()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val flowItems: StateFlow<List<BriefItemEntity>> = repo.observeFlowItems()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val importantItems: StateFlow<List<BriefItemEntity>> = repo.observeImportantItems(
        minEventMillis = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val completedItems: StateFlow<List<BriefItemEntity>> = repo.observeCompletedItems()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val recentRawNotifications: StateFlow<List<RawNotificationEntity>> = repo.observeRecentRaw()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val pendingCount: StateFlow<Int> = repo.observePendingCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val profile: StateFlow<SelfProfileEntity?> = repo.observeProfile()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val enabledPackages: StateFlow<Set<String>> = profile
        .map { BriefRepository.parseEnabledPackages(it?.enabledPackagesCsv) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), com.briefradar.app.capture.SupportedApps.DEFAULT_PACKAGES)

    val chatRules: StateFlow<List<ChatRuleEntity>> = repo.observeChatRules()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val contactMemories: StateFlow<List<ContactMemoryEntity>> = repo.observeContactMemories()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val vipSenderKeys: StateFlow<Set<String>> = contactMemories
        .map { list -> list.filter { it.tier == ContactTier.VIP }.map { it.senderKey }.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    val contactTierMap: StateFlow<Map<String, ContactTier>> = contactMemories
        .map { list -> list.associate { it.senderKey to it.tier } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val activeReplyKeys: StateFlow<Set<String>> = ReplyActionCache.activeReplyKeys

    val totalCaptured: StateFlow<Int> = repo.observeTotalCaptured()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val totalFiltered: StateFlow<Int> = repo.observeTotalFiltered()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val latestRun: StateFlow<TelemetryEntity?> = repo.observeLatestRun()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val modelDownloadState: StateFlow<ModelDownloadUiState> = WorkManager.getInstance(application)
        .getWorkInfosForUniqueWorkFlow(ModelDownloadWorker.UNIQUE_WORK_NAME)
        .map { infos ->
            val info = infos.firstOrNull()
            when (info?.state) {
                WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> {
                    val mId = info.progress.getString(ModelDownloadWorker.KEY_MODEL_ID)
                        ?.takeIf { it.isNotEmpty() }
                        ?: ModelDownloadWorker.extractModelIdFromTags(info.tags).orEmpty()
                    val pct = info.progress.getInt(ModelDownloadWorker.KEY_PROGRESS, 0)
                    val dlMb = (info.progress.getLong(ModelDownloadWorker.KEY_DOWNLOADED_BYTES, 0L) / (1024L * 1024L)).toInt()
                    val totMb = (info.progress.getLong(ModelDownloadWorker.KEY_TOTAL_BYTES, 0L) / (1024L * 1024L)).toInt()
                    ModelDownloadUiState.Downloading(mId, pct, dlMb, totMb, isQueued = true)
                }
                WorkInfo.State.RUNNING -> {
                    val mId = info.progress.getString(ModelDownloadWorker.KEY_MODEL_ID)
                        ?.takeIf { it.isNotEmpty() }
                        ?: ModelDownloadWorker.extractModelIdFromTags(info.tags).orEmpty()
                    val pct = info.progress.getInt(ModelDownloadWorker.KEY_PROGRESS, 0)
                    val dlMb = (info.progress.getLong(ModelDownloadWorker.KEY_DOWNLOADED_BYTES, 0L) / (1024L * 1024L)).toInt()
                    val totMb = (info.progress.getLong(ModelDownloadWorker.KEY_TOTAL_BYTES, 0L) / (1024L * 1024L)).toInt()
                    ModelDownloadUiState.Downloading(mId, pct, dlMb, totMb, isQueued = false)
                }
                WorkInfo.State.FAILED -> {
                    val mId = info.outputData.getString(ModelDownloadWorker.KEY_MODEL_ID)
                        ?.takeIf { it.isNotEmpty() }
                        ?: ModelDownloadWorker.extractModelIdFromTags(info.tags).orEmpty()
                    val err = info.outputData.getString(ModelDownloadWorker.KEY_ERROR) ?: "Download failed"
                    ModelDownloadUiState.Failed(mId, err)
                }
                WorkInfo.State.SUCCEEDED -> {
                    ModelDownloadUiState.Idle
                }
                else -> ModelDownloadUiState.Idle
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ModelDownloadUiState.Idle)

    private val _themeMode = MutableStateFlow(ThemePrefs.load(application))
    val themeMode: StateFlow<AppThemeMode> = _themeMode.asStateFlow()

    private val _tier1Downloaded = MutableStateFlow(false)
    val tier1Downloaded: StateFlow<Boolean> = _tier1Downloaded.asStateFlow()

    private val _tier1SizeMb = MutableStateFlow(0L)
    val tier1SizeMb: StateFlow<Long> = _tier1SizeMb.asStateFlow()

    private val _tier2Downloaded = MutableStateFlow(false)
    val tier2Downloaded: StateFlow<Boolean> = _tier2Downloaded.asStateFlow()

    private val _tier2SizeMb = MutableStateFlow(0L)
    val tier2SizeMb: StateFlow<Long> = _tier2SizeMb.asStateFlow()

    private val _activeModelId = MutableStateFlow<String?>(null)
    val activeModelId: StateFlow<String?> = _activeModelId.asStateFlow()

    private val _customModelSpec = MutableStateFlow<LocalModelSpec?>(null)
    val customModelSpec: StateFlow<LocalModelSpec?> = _customModelSpec.asStateFlow()

    private val _customModelSizeMb = MutableStateFlow(0L)
    val customModelSizeMb: StateFlow<Long> = _customModelSizeMb.asStateFlow()

    private val _aliasesCsv = MutableStateFlow(AliasPrefs.loadAliasesCsv(application))
    val aliasesCsv: StateFlow<String> = _aliasesCsv.asStateFlow()

    private val _eventReminderSettings = MutableStateFlow(EventReminderPrefs.load(application))
    val eventReminderSettings: StateFlow<EventReminderSettings> = _eventReminderSettings.asStateFlow()

    private val _exactAlarmsAllowed = MutableStateFlow(EventReminderScheduler.canScheduleExactAlarms(application))
    val exactAlarmsAllowed: StateFlow<Boolean> = _exactAlarmsAllowed.asStateFlow()

    private val _shouldPromptNotifPerm = MutableStateFlow(false)
    val shouldPromptNotifPerm: StateFlow<Boolean> = _shouldPromptNotifPerm.asStateFlow()

    private val _dndPolicyGranted = MutableStateFlow(DeviceActionExecutor.isDndPolicyGranted(application))
    val dndPolicyGranted: StateFlow<Boolean> = _dndPolicyGranted.asStateFlow()

    private val _dailyBrief = MutableStateFlow<DailyBriefSummary?>(null)
    val dailyBrief: StateFlow<DailyBriefSummary?> = _dailyBrief.asStateFlow()

    private val _undoEvent = MutableSharedFlow<BriefItemEntity>(extraBufferCapacity = 4)
    val undoEvent = _undoEvent.asSharedFlow()

    private val _isSpeakingBrief = MutableStateFlow(false)
    val isSpeakingBrief: StateFlow<Boolean> = _isSpeakingBrief.asStateFlow()

    private val _assistantState = MutableStateFlow(AssistantUiState())
    val assistantState: StateFlow<AssistantUiState> = _assistantState.asStateFlow()

    private val _replyDrafts = MutableStateFlow<Pair<String, String>?>(null)
    val replyDrafts: StateFlow<Pair<String, String>?> = _replyDrafts.asStateFlow()

    private val _replyDraftsLoading = MutableStateFlow(false)
    val replyDraftsLoading: StateFlow<Boolean> = _replyDraftsLoading.asStateFlow()

    private var tts: TextToSpeech? = null
    private var headphoneAutoReadDone = false

    private val _calendarEvents = MutableStateFlow<List<ExternalCalendarEvent>>(emptyList())
    val collisions: StateFlow<List<ScheduleCollision>> = combine(flowItems, _calendarEvents) { tasks, calEvents ->
        FlowScheduler.detectCollisions(tasks, calEvents)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _listenerGranted = MutableStateFlow(BriefRadarNotificationService.isNotificationAccessGranted(application))
    val listenerGranted: StateFlow<Boolean> = _listenerGranted.asStateFlow()

    private val _batteryOptimizationIgnored = MutableStateFlow(true)
    val batteryOptimizationIgnored: StateFlow<Boolean> = _batteryOptimizationIgnored.asStateFlow()

    private val _calendarGranted = MutableStateFlow(CalendarReader.hasReadPermission(application))
    val calendarGranted: StateFlow<Boolean> = _calendarGranted.asStateFlow()

    private val _routineWindow = MutableStateFlow(RoutinePrefs.load(application))
    val routineWindow: StateFlow<RoutineWindow> = _routineWindow.asStateFlow()

    private val _silentCaptureGroups = MutableStateFlow<Set<String>>(emptySet())
    val silentCaptureGroups: StateFlow<Set<String>> = _silentCaptureGroups.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _capabilities = MutableStateFlow<DeviceCapabilities?>(null)
    val capabilities: StateFlow<DeviceCapabilities?> = _capabilities.asStateFlow()

    private val _storageStats = MutableStateFlow(0L to 0L)
    val storageStats: StateFlow<Pair<Long, Long>> = _storageStats.asStateFlow()

    private val _focusTimer = MutableStateFlow(FocusTimerState())
    val focusTimer: StateFlow<FocusTimerState> = _focusTimer.asStateFlow()

    private val _selectedDateFilter = MutableStateFlow<LocalDate?>(null)
    val selectedDateFilter: StateFlow<LocalDate?> = _selectedDateFilter.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _showCompletedInPreview = MutableStateFlow(false)
    val showCompletedInPreview: StateFlow<Boolean> = _showCompletedInPreview.asStateFlow()

    private var timerJob: Job? = null

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            ModelRegistry.ensureTier1FromAssetsIfPresent(ctx)
            if (!ModelRegistry.isModelDownloaded(ctx, ModelRegistry.TIER1_FAST)) {
                ModelDownloadWorker.enqueueAutoTier1Setup(ctx)
            }
        }
        viewModelScope.launch(Dispatchers.Default) {
            combine(importantItems, flowItems, inboxItems, collisions, _routineWindow) { imp, flow, inbox, cols, window ->
                DailyBriefEngine.getOrGenerateBrief(
                    context = getApplication(),
                    importantItems = imp,
                    flowItems = flow,
                    inboxItems = inbox,
                    collisions = cols,
                    routineWindow = window,
                    contactMemories = contactMemories.value
                )
            }.collect { summary ->
                _dailyBrief.value = summary
            }
        }
        viewModelScope.launch {
            var wasDownloading = false
            modelDownloadState.collect { st ->
                if (st is ModelDownloadUiState.Downloading) {
                    wasDownloading = true
                } else if (wasDownloading) {
                    wasDownloading = false
                    refreshSystemState()
                }
            }
        }
        refreshSystemState()
    }

    fun refreshSystemState() {
        val ctx = getApplication<Application>()
        _listenerGranted.value = BriefRadarNotificationService.isNotificationAccessGranted(ctx)
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
        _batteryOptimizationIgnored.value = pm.isIgnoringBatteryOptimizations(ctx.packageName)
        _calendarGranted.value = CalendarReader.hasReadPermission(ctx)
        _routineWindow.value = RoutinePrefs.load(ctx)
        _silentCaptureGroups.value = SilentCapturePrefs.getSilentGroups(ctx)
        _eventReminderSettings.value = EventReminderPrefs.load(ctx)
        _exactAlarmsAllowed.value = EventReminderScheduler.canScheduleExactAlarms(ctx)
        _dndPolicyGranted.value = DeviceActionExecutor.isDndPolicyGranted(ctx)
        BriefRadarNotificationService.ensureRebind(ctx)
        NotedWidgetUpdater.updateAll(ctx)
        refreshDailyBrief()

        viewModelScope.launch(Dispatchers.IO) {
            _capabilities.value = CapabilityDetector.detect(ctx, isManualUserTriggered = false)
            _tier1Downloaded.value = ModelRegistry.isModelDownloaded(ctx, ModelRegistry.TIER1_FAST)
            _tier1SizeMb.value = ModelRegistry.modelSizeMb(ctx, ModelRegistry.TIER1_FAST)
            _tier2Downloaded.value = ModelRegistry.isModelDownloaded(ctx, ModelRegistry.TIER2_ENHANCED)
            _tier2SizeMb.value = ModelRegistry.modelSizeMb(ctx, ModelRegistry.TIER2_ENHANCED)
            val customSpec = ModelRegistry.getCustomSpec(ctx)
            _customModelSpec.value = customSpec
            _customModelSizeMb.value = customSpec?.let { ModelRegistry.modelSizeMb(ctx, it) } ?: 0L
            _activeModelId.value = ModelRegistry.resolveActiveModel(ctx)?.first?.id
            val prefsAliases = AliasPrefs.loadAliasesCsv(ctx)
            if (prefsAliases.isNotBlank()) {
                _aliasesCsv.value = prefsAliases
            } else {
                profile.value?.aliasesCsv?.takeIf { it.isNotBlank() }?.let { _aliasesCsv.value = it }
            }
            _storageStats.value = repo.databaseSizeBytes() to ModelRegistry.totalModelsSizeBytes(ctx)
            _calendarEvents.value = if (_routineWindow.value.calendarReadEnabled && _calendarGranted.value) {
                CalendarReader.readTodayEvents(ctx)
            } else {
                emptyList()
            }
        }
    }

    fun saveOnboarding(
        displayName: String,
        aliasesCsv: String,
        emailsCsv: String,
        enabledPackages: Set<String>
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            repo.saveProfile(
                displayName = displayName,
                aliasesCsv = aliasesCsv,
                emailsCsv = emailsCsv,
                enabledPackages = enabledPackages,
                onboardingComplete = true
            )
            refreshSystemState()
        }
    }

    fun toggleMonitoredPackage(packageName: String, enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            repo.setPackageEnabled(packageName, enabled)
        }
    }

    fun saveRoutineWindow(startMinutes: Int, endMinutes: Int, calendarEnabled: Boolean) {
        val ctx = getApplication<Application>()
        RoutinePrefs.save(ctx, startMinutes, endMinutes, calendarEnabled)
        NotedWidgetUpdater.updateAll(ctx)
        refreshSystemState()
    }

    fun scanNow() {
        if (_isScanning.value) return
        viewModelScope.launch(Dispatchers.IO) {
            _isScanning.value = true
            try {
                val summary: TriageRunSummary = repo.runManualScan()
                _statusBanner.value = if (summary.pendingRead == 0) {
                    "Up to date — queue clear."
                } else {
                    val itemWord = if (summary.newBriefItemsCreated == 1) "item" else "items"
                    "Scanned ${summary.pendingRead} · ${summary.newBriefItemsCreated} new $itemWord in Inbox."
                }
                refreshSystemState()
            } finally {
                _isScanning.value = false
            }
        }
    }

    fun autoSlotFromInbox(item: BriefItemEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            val outcome = repo.autoSlotItem(item)
            if (outcome.warningMessage != null) {
                _statusBanner.value = outcome.warningMessage
            }
        }
    }

    fun autoSlotAllInbox() {
        viewModelScope.launch(Dispatchers.IO) {
            val (count, warning) = repo.autoSlotAllInbox()
            val itemWord = if (count == 1) "item" else "items"
            _statusBanner.value = warning ?: "Slotted $count Inbox $itemWord into Flow."
        }
    }

    fun startFocusFlow(item: BriefItemEntity) {
        startCountdown(taskId = item.id, minutes = item.estimatedMinutes.coerceAtLeast(5), customLabel = null, useDnd = false)
    }

    fun startQuick25mFocus() {
        val topTask = flowItems.value.firstOrNull()
        if (topTask != null) {
            startCountdown(taskId = topTask.id, minutes = 25, customLabel = null, useDnd = false)
        } else {
            startCountdown(taskId = -1L, minutes = 25, customLabel = "25m Deep Focus", useDnd = false)
        }
    }

    private fun startCountdown(taskId: Long, minutes: Int, customLabel: String?, useDnd: Boolean) {
        timerJob?.cancel()
        if (useDnd) {
            DeviceActionExecutor.enablePriorityDnd(getApplication())
        }
        val totalSeconds = minutes * 60
        _focusTimer.value = FocusTimerState(
            activeTaskId = taskId,
            totalSeconds = totalSeconds,
            remainingSeconds = totalSeconds,
            isRunning = true,
            customLabel = customLabel
        )
        timerJob = viewModelScope.launch {
            while (_focusTimer.value.isRunning && _focusTimer.value.remainingSeconds > 0) {
                delay(1_000L)
                val curr = _focusTimer.value
                if (!curr.isRunning) break
                _focusTimer.value = curr.copy(remainingSeconds = (curr.remainingSeconds - 1).coerceAtLeast(0))
            }
            if (_focusTimer.value.remainingSeconds == 0) {
                DeviceActionExecutor.restoreDndIfActive(getApplication())
            }
        }
    }

    fun selectCalendarDate(date: LocalDate?) {
        _selectedDateFilter.value = if (_selectedDateFilter.value == date) null else date
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun toggleShowCompleted() {
        _showCompletedInPreview.value = !_showCompletedInPreview.value
    }

    fun addManualTask(
        title: String,
        bucket: BriefBucket,
        timeHint: String?,
        location: String?,
        estimatedMinutes: Int
    ) {
        if (title.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            val outcome = repo.addManualTask(title, bucket, timeHint, location, estimatedMinutes)
            val imp = TaskExtractor.assessImportance(bucket, title, title)
            if (imp.isImportant) {
                requestNotifPermissionIfUnprompted()
            }
            _statusBanner.value = outcome.warningMessage ?: "Added \"$title\" to Flow."
        }
    }

    fun toggleImportant(item: BriefItemEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            val nowImportant = repo.toggleImportant(item)
            if (nowImportant) {
                requestNotifPermissionIfUnprompted()
            }
            _statusBanner.value = if (nowImportant) {
                "Pinned to Calendar → Important."
            } else {
                "Removed from Important alerts."
            }
        }
    }

    fun toggleReminderMuted(item: BriefItemEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            val muted = repo.toggleReminderMuted(item)
            _statusBanner.value = if (muted) {
                "Muted alerts for \"${item.summary}\"."
            } else {
                requestNotifPermissionIfUnprompted()
                "Alerts active (${_eventReminderSettings.value.formatLeadLabel()})."
            }
        }
    }

    fun updateEventReminderSettings(settings: EventReminderSettings) {
        val ctx = getApplication<Application>()
        EventReminderPrefs.save(ctx, settings)
        _eventReminderSettings.value = settings
        if (settings.alertsEnabled || settings.morningNightBriefEnabled) {
            _shouldPromptNotifPerm.value = true
        }
        viewModelScope.launch(Dispatchers.IO) {
            repo.rescheduleAllImportantReminders()
            MorningNightBriefReceiver.syncSchedule(ctx)
        }
    }

    fun openDndPolicySettings() {
        DeviceActionExecutor.openDndPolicySettings(getApplication())
    }

    fun setContactTier(sender: String, chatKey: String, tier: ContactTier) {
        viewModelScope.launch(Dispatchers.IO) {
            repo.setContactTier(sender, chatKey, tier)
            refreshDailyBrief()
            _statusBanner.value = when (tier) {
                ContactTier.VIP -> "Marked $sender as VIP."
                ContactTier.LOW_PRIORITY -> "Muted priority for $sender."
                ContactTier.NORMAL -> "Reset $sender to Normal."
            }
        }
    }

    fun refreshDailyBrief() {
        val ctx = getApplication<Application>()
        viewModelScope.launch(Dispatchers.Default) {
            val summary = DailyBriefEngine.getOrGenerateBrief(
                context = ctx,
                importantItems = importantItems.value,
                flowItems = flowItems.value,
                inboxItems = inboxItems.value,
                collisions = collisions.value,
                routineWindow = _routineWindow.value,
                contactMemories = contactMemories.value
            )
            _dailyBrief.value = summary
            if (!headphoneAutoReadDone &&
                _eventReminderSettings.value.autoReadOnHeadphones &&
                DeviceActionExecutor.isHeadsetConnected(ctx) &&
                summary.text.isNotBlank()
            ) {
                headphoneAutoReadDone = true
                speakText(summary.text)
            }
        }
    }

    fun toggleDailyBriefSpeech() {
        if (_isSpeakingBrief.value) {
            tts?.stop()
            _isSpeakingBrief.value = false
        } else {
            val text = _dailyBrief.value?.text ?: return
            speakText(text)
        }
    }

    private fun speakText(text: String) {
        val ctx = getApplication<Application>()
        val existing = tts
        if (existing != null) {
            _isSpeakingBrief.value = true
            existing.speak(text, TextToSpeech.QUEUE_FLUSH, null, "briefradar_daily_brief")
            return
        }
        var engine: TextToSpeech? = null
        engine = TextToSpeech(ctx) { status ->
            if (status == TextToSpeech.SUCCESS) {
                engine?.language = java.util.Locale.Builder().setLanguage("en").setRegion("IN").build()
                engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) {
                        _isSpeakingBrief.value = false
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        _isSpeakingBrief.value = false
                    }
                })
                _isSpeakingBrief.value = true
                engine?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "briefradar_daily_brief")
            } else {
                _isSpeakingBrief.value = false
            }
        }
        tts = engine
    }

    fun setAssistantListening(listening: Boolean, partialText: String? = null) {
        _assistantState.value = _assistantState.value.copy(
            isListening = listening,
            lastQuery = partialText ?: _assistantState.value.lastQuery
        )
    }

    fun submitAssistantCommand(command: String) {
        val text = command.trim()
        if (text.isEmpty() || _assistantState.value.isProcessing) return
        viewModelScope.launch(Dispatchers.Default) {
            _assistantState.value = AssistantUiState(
                isProcessing = true,
                isListening = false,
                lastQuery = text
            )
            val ctx = getApplication<Application>()
            val upcoming = (importantItems.value + flowItems.value).distinctBy { it.id }.take(8)
            val action = AssistantCommandEngine.routeCommand(ctx, text, upcoming)

            when (action) {
                is AssistantAction.SetAlarm -> {
                    val ok = DeviceActionExecutor.executeSetAlarm(ctx, action.hour, action.minute, action.label)
                    _assistantState.value = AssistantUiState(
                        lastQuery = text,
                        replyText = if (ok) action.reply else "Could not open Clock app."
                    )
                }

                is AssistantAction.StartFocus -> {
                    startCountdown(-1L, action.minutes, "Focus · ${action.minutes}m", useDnd = action.enableDnd)
                    val dndNote = if (action.enableDnd && !DeviceActionExecutor.isDndPolicyGranted(ctx)) {
                        " (Enable Focus DND in Profile for silent notifications.)"
                    } else ""
                    _assistantState.value = AssistantUiState(
                        lastQuery = text,
                        replyText = action.reply + dndNote
                    )
                }

                is AssistantAction.Reschedule -> {
                    val updated = repo.shiftOrRescheduleByQuery(action.taskQuery, action.shiftMinutes, action.newTimeHint)
                    refreshDailyBrief()
                    _assistantState.value = AssistantUiState(
                        lastQuery = text,
                        replyText = if (updated != null) {
                            "${action.reply} (${updated.summary} → ${updated.timePhrase ?: "updated"})"
                        } else {
                            "No matching upcoming task found to reschedule."
                        }
                    )
                }

                is AssistantAction.AddTask -> {
                    repo.addManualTask(action.headline, action.bucket, action.timeHint, null, 30)
                    if (action.isImportant) requestNotifPermissionIfUnprompted()
                    refreshDailyBrief()
                    _assistantState.value = AssistantUiState(
                        lastQuery = text,
                        replyText = action.reply
                    )
                }

                is AssistantAction.DraftReply -> {
                    val hook = ReplyActionCache.findHookByContact(action.contactQuery)
                        ?: inboxItems.value.firstOrNull {
                            action.contactQuery.isNotBlank() &&
                                (it.sender.contains(action.contactQuery, true) || it.chatTitle.contains(action.contactQuery, true))
                        }?.let { ReplyActionCache.getActiveHook(it.chatKey) }

                    val senderLabel = hook?.senderName ?: action.contactQuery.ifBlank { "Contact" }
                    val incomingText = hook?.let {
                        inboxItems.value.firstOrNull { b -> b.chatKey == it.conversationKey }?.originalQuote
                    } ?: action.intent
                    val (d1, d2) = AssistantCommandEngine.generateReplyDrafts(
                        context = ctx,
                        senderName = senderLabel,
                        incomingMessage = incomingText,
                        userIntent = action.intent
                    )
                    _assistantState.value = AssistantUiState(
                        lastQuery = text,
                        replyText = action.reply,
                        pendingDraft = PendingAssistantDraft(
                            conversationKey = hook?.conversationKey.orEmpty(),
                            recipientName = senderLabel,
                            draft1 = d1,
                            draft2 = d2,
                            canDirectReply = hook != null
                        )
                    )
                }

                is AssistantAction.AskMemory -> {
                    val rag = MemorySearchEngine.answerQuestion(ctx, text, action.searchTerms)
                    _assistantState.value = AssistantUiState(
                        lastQuery = text,
                        replyText = rag.answer,
                        sources = rag.sources
                    )
                }
            }
        }
    }

    fun confirmAssistantDraftReply(conversationKey: String, replyText: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = ReplyActionCache.sendReply(getApplication(), conversationKey, replyText)
            when (res) {
                SendReplyResult.Sent -> {
                    val sender = _assistantState.value.pendingDraft?.recipientName.orEmpty()
                    repo.markChatReplied(conversationKey, sender)
                    refreshDailyBrief()
                    _assistantState.value = _assistantState.value.copy(
                        replyText = "Reply sent to $sender.",
                        pendingDraft = null
                    )
                }
                is SendReplyResult.Failed -> {
                    _assistantState.value = _assistantState.value.copy(
                        replyText = res.message,
                        pendingDraft = null
                    )
                }
            }
        }
    }

    fun clearAssistantPendingDraft() {
        _assistantState.value = _assistantState.value.copy(pendingDraft = null)
    }

    fun loadReplyDraftsFor(item: BriefItemEntity) {
        _replyDrafts.value = null
        _replyDraftsLoading.value = true
        viewModelScope.launch(Dispatchers.Default) {
            try {
                _replyDrafts.value = AssistantCommandEngine.generateReplyDrafts(
                    context = getApplication(),
                    senderName = item.sender,
                    incomingMessage = item.originalQuote
                )
            } finally {
                _replyDraftsLoading.value = false
            }
        }
    }

    fun sendQuickReply(item: BriefItemEntity, replyText: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = ReplyActionCache.sendReply(getApplication(), item.chatKey, replyText)
            when (res) {
                SendReplyResult.Sent -> {
                    repo.markItemReplied(item)
                    refreshDailyBrief()
                    _statusBanner.value = "Reply sent to ${item.sender}."
                }
                is SendReplyResult.Failed -> {
                    _statusBanner.value = res.message
                }
            }
        }
    }

    override fun onCleared() {
        tts?.stop()
        tts?.shutdown()
        tts = null
        super.onCleared()
    }

    fun consumeNotifPermissionPrompt() {
        EventReminderPrefs.markRequestedNotificationPermission(getApplication())
        _shouldPromptNotifPerm.value = false
    }

    private fun requestNotifPermissionIfUnprompted() {
        val ctx = getApplication<Application>()
        if (_eventReminderSettings.value.alertsEnabled &&
            !EventReminderPrefs.hasRequestedNotificationPermission(ctx)
        ) {
            _shouldPromptNotifPerm.value = true
        }
    }

    fun openExactAlarmSettings() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            val ctx = getApplication<Application>()
            val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = Uri.parse("package:${ctx.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { ctx.startActivity(intent) }
        }
    }

    fun stopFocusFlow() {
        timerJob?.cancel()
        _focusTimer.value = FocusTimerState()
        DeviceActionExecutor.restoreDndIfActive(getApplication())
    }

    fun completeActiveFlow(item: BriefItemEntity) {
        stopFocusFlow()
        markDone(item)
    }

    fun rippleShift15Min(item: BriefItemEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            val shiftedCount = repo.rippleShiftActive(item, deltaMinutes = 15)
            val curr = _focusTimer.value
            if (curr.activeTaskId == item.id) {
                _focusTimer.value = curr.copy(remainingSeconds = curr.remainingSeconds + 15 * 60)
            }
            _statusBanner.value = "Added +15m · shifted $shiftedCount later flexible task(s)."
        }
    }

    fun deferToTomorrow(item: BriefItemEntity) {
        if (_focusTimer.value.activeTaskId == item.id) {
            stopFocusFlow()
        }
        viewModelScope.launch(Dispatchers.IO) {
            repo.deferToTomorrow(item)
            _statusBanner.value = "Deferred \"${item.summary}\" to tomorrow's free window."
        }
    }

    fun rescheduleCollision(collision: ScheduleCollision) {
        viewModelScope.launch(Dispatchers.IO) {
            repo.rescheduleCollidingTask(collision)
            _statusBanner.value = "Rescheduled flexible task to next open slot."
        }
    }

    fun keepBothCollision(collision: ScheduleCollision) {
        viewModelScope.launch(Dispatchers.IO) {
            repo.keepBothOnConflict(collision)
        }
    }

    fun snoozeTonight8Pm(item: BriefItemEntity) {
        val zone = ZoneId.systemDefault()
        val nowZdt = ZonedDateTime.now(zone)
        var target = ZonedDateTime.of(nowZdt.toLocalDate(), LocalTime.of(20, 0), zone)
        if (!target.isAfter(nowZdt.plusMinutes(10))) {
            target = target.plusDays(1)
        }
        snoozeUntil(item, target.toInstant().toEpochMilli(), "Tonight 8:00 PM")
    }

    fun snoozeTomorrow8Am(item: BriefItemEntity) {
        val zone = ZoneId.systemDefault()
        val tmrw = LocalDate.now(zone).plusDays(1)
        val target = ZonedDateTime.of(tmrw, LocalTime.of(8, 0), zone).toInstant().toEpochMilli()
        snoozeUntil(item, target, "Tomorrow 8:00 AM")
    }

    fun snoozePlus2Hours(item: BriefItemEntity) {
        val target = System.currentTimeMillis() + 2L * 60 * 60_000L
        snoozeUntil(item, target, "+2 Hours")
    }

    private fun snoozeUntil(item: BriefItemEntity, wakeAtMillis: Long, label: String) {
        if (_focusTimer.value.activeTaskId == item.id) stopFocusFlow()
        viewModelScope.launch(Dispatchers.IO) {
            repo.snoozeItem(item, wakeAtMillis)
            _statusBanner.value = "Snoozed until $label."
        }
    }

    fun dismissBanner() {
        _statusBanner.value = null
    }

    fun markDone(item: BriefItemEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            repo.markBriefStatus(item, BriefStatus.DONE)
            _undoEvent.tryEmit(item)
        }
    }

    fun dismissItem(item: BriefItemEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            repo.markBriefStatus(item, BriefStatus.DISMISSED)
            _undoEvent.tryEmit(item)
        }
    }

    fun undoArchive(previous: BriefItemEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            repo.restoreArchivedItem(previous)
            _statusBanner.value = "Restored \"${previous.summary}\"."
        }
    }

    fun muteChat(chatKey: String, muted: Boolean) {
        viewModelScope.launch(Dispatchers.IO) { repo.muteChat(chatKey, muted) }
    }

    fun openSourceChat(item: BriefItemEntity) {
        val ctx = getApplication<Application>()
        val cachedPi = PendingIntentCache.get(item.chatKey)
        if (cachedPi != null && runCatching { cachedPi.send() }.isSuccess) return
        val pkg = item.chatKey.substringBefore("::")
        val launch = ctx.packageManager.getLaunchIntentForPackage(pkg)
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(launch)
        }
    }

    fun launchSetAlarm(item: BriefItemEntity) {
        if (!OsActionIntents.launchSetAlarm(getApplication(), item)) {
            _statusBanner.value = "No Clock app found to set alarm."
        }
    }

    fun launchInsertCalendar(item: BriefItemEntity) {
        if (!OsActionIntents.launchInsertCalendar(getApplication(), item)) {
            _statusBanner.value = "No Calendar app found."
        }
    }

    fun openNotificationListenerSettings() {
        val ctx = getApplication<Application>()
        ctx.startActivity(
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
    }

    fun openBatteryOptimizationSettings() {
        val ctx = getApplication<Application>()
        val directIntent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${ctx.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val launched = runCatching { ctx.startActivity(directIntent) }.isSuccess
        if (!launched) {
            ctx.startActivity(
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        }
    }

    fun addSilentCaptureGroup(groupName: String) {
        val ctx = getApplication<Application>()
        SilentCapturePrefs.addSilentGroup(ctx, groupName)
        _silentCaptureGroups.value = SilentCapturePrefs.getSilentGroups(ctx)
    }

    fun removeSilentCaptureGroup(groupName: String) {
        val ctx = getApplication<Application>()
        SilentCapturePrefs.removeSilentGroup(ctx, groupName)
        _silentCaptureGroups.value = SilentCapturePrefs.getSilentGroups(ctx)
    }

    fun handleIncomingShareIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        if (_isScanning.value) return
        viewModelScope.launch(Dispatchers.IO) {
            _isScanning.value = true
            try {
                val result = repo.importSharedWhatsAppChat(intent)
                _statusBanner.value = if (result == null) {
                    "Could not parse WhatsApp export messages."
                } else {
                    val (parsedCount, summary) = result
                    "Imported $parsedCount chat msgs · ${summary.newBriefItemsCreated} new items in Inbox."
                }
                refreshSystemState()
            } finally {
                _isScanning.value = false
            }
        }
    }

    fun setThemeMode(mode: AppThemeMode) {
        ThemePrefs.save(getApplication(), mode)
        _themeMode.value = mode
    }

    fun downloadTierBModel(modelId: String) {
        ModelDownloadWorker.enqueueDownload(getApplication(), modelId)
    }

    fun cancelModelDownload() {
        ModelDownloadWorker.cancel(getApplication())
    }

    fun selectActiveModel(modelId: String) {
        ModelRegistry.setPreferredModelId(getApplication(), modelId)
        refreshSystemState()
    }

    fun saveUserAliases(aliasesCsv: String) {
        viewModelScope.launch(Dispatchers.IO) {
            repo.saveUserAliases(aliasesCsv)
            _aliasesCsv.value = aliasesCsv.trim()
            _statusBanner.value = "Aliases saved for group mention matching."
        }
    }

    fun importCustomModel(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val imported = ModelRegistry.importCustomModel(getApplication(), uri)
            _statusBanner.value = if (imported != null) {
                "Imported & activated ${imported.displayName}"
            } else {
                "Import failed — select a valid .litertlm model file (>1 MB)."
            }
            refreshSystemState()
        }
    }

    fun deleteModel(modelId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            ModelRegistry.deleteModel(getApplication(), modelId)
            refreshSystemState()
        }
    }

    fun deleteDownloadedModels() {
        viewModelScope.launch(Dispatchers.IO) {
            ModelRegistry.deleteAllModels(getApplication())
            refreshSystemState()
        }
    }

    fun exportBackupToUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val result = runCatching {
                val json = repo.exportBackupJson()
                getApplication<Application>().contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(json.toByteArray(Charsets.UTF_8))
                } ?: error("Cannot open output stream")
            }
            _statusBanner.value = if (result.isSuccess) {
                "Backup JSON exported locally."
            } else {
                "Backup export failed."
            }
        }
    }

    fun wipeAllData(deleteModels: Boolean) {
        stopFocusFlow()
        viewModelScope.launch(Dispatchers.IO) {
            repo.wipeAllLocalData(deleteDownloadedModels = deleteModels)
            DailyBriefEngine.clearCache(getApplication())
            _dailyBrief.value = null
            _statusBanner.value = "Cleared all captured notifications, tasks, and reminders."
            refreshSystemState()
        }
    }
}
