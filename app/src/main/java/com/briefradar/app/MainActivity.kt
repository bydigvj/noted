package com.briefradar.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.briefradar.app.assistant.BriefRadarTileService
import com.briefradar.app.data.db.BriefItemEntity
import com.briefradar.app.data.db.ContactTier
import com.briefradar.app.data.repository.BriefRepository
import com.briefradar.app.reminder.EventReminderScheduler
import com.briefradar.app.ui.theme.AppThemeMode
import com.briefradar.app.ui.theme.NothingTagStyle
import com.briefradar.app.ui.theme.NothingTheme
import com.briefradar.app.widget.NotedFlowWidget
import com.briefradar.app.widget.NotedWidgetHelpers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate

private enum class MainTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    HOME("Brief", Icons.Filled.Home, Icons.Outlined.Home),
    CALENDAR("Calendar", Icons.Filled.CalendarToday, Icons.Outlined.CalendarToday),
    INBOX("Inbox", Icons.Filled.Inbox, Icons.Outlined.Inbox)
}

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    private var pendingOpenTab: MainTab? = null
    private var pendingOpenCalendarSubTab: CalendarSubTab? = null
    private var pendingOpenAssistant: Boolean = false
    private var pendingStart25mFocus: Boolean = false
    private var pendingAddReminder: Boolean = false
    private var speechRecognizer: SpeechRecognizer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        consumeShareIntent(intent)
        consumeNavigationIntent(intent)

        setContent {
            val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
            val systemDark = isSystemInDarkTheme()
            val isDark = when (themeMode) {
                AppThemeMode.SYSTEM -> systemDark
                AppThemeMode.DARK -> true
                AppThemeMode.LIGHT -> false
            }

            SideEffect {
                enableEdgeToEdge(
                    statusBarStyle = if (isDark) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    },
                    navigationBarStyle = if (isDark) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    }
                )
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !isDark
                    isAppearanceLightNavigationBars = !isDark
                }
            }

            NothingTheme(themeMode = themeMode) {
                val c = NothingTheme.colors
                val profile by viewModel.profile.collectAsStateWithLifecycle()
                val listenerGranted by viewModel.listenerGranted.collectAsStateWithLifecycle()
                val batteryIgnored by viewModel.batteryOptimizationIgnored.collectAsStateWithLifecycle()
                val calendarGranted by viewModel.calendarGranted.collectAsStateWithLifecycle()
                val routineWindow by viewModel.routineWindow.collectAsStateWithLifecycle()
                val silentGroups by viewModel.silentCaptureGroups.collectAsStateWithLifecycle()

                val flowItems by viewModel.flowItems.collectAsStateWithLifecycle()
                val importantItems by viewModel.importantItems.collectAsStateWithLifecycle()
                val inboxItems by viewModel.inboxItems.collectAsStateWithLifecycle()
                val completedItems by viewModel.completedItems.collectAsStateWithLifecycle()
                val rawFeed by viewModel.recentRawNotifications.collectAsStateWithLifecycle()
                val collisions by viewModel.collisions.collectAsStateWithLifecycle()
                val focusTimer by viewModel.focusTimer.collectAsStateWithLifecycle()
                val eventReminderSettings by viewModel.eventReminderSettings.collectAsStateWithLifecycle()
                val exactAlarmsAllowed by viewModel.exactAlarmsAllowed.collectAsStateWithLifecycle()
                val dndPolicyGranted by viewModel.dndPolicyGranted.collectAsStateWithLifecycle()
                val shouldPromptNotifPerm by viewModel.shouldPromptNotifPerm.collectAsStateWithLifecycle()
                val dailyBrief by viewModel.dailyBrief.collectAsStateWithLifecycle()
                val isSpeakingBrief by viewModel.isSpeakingBrief.collectAsStateWithLifecycle()
                val vipSenderKeys by viewModel.vipSenderKeys.collectAsStateWithLifecycle()
                val contactTierMap by viewModel.contactTierMap.collectAsStateWithLifecycle()
                val activeReplyKeys by viewModel.activeReplyKeys.collectAsStateWithLifecycle()
                val assistantState by viewModel.assistantState.collectAsStateWithLifecycle()
                val replyDrafts by viewModel.replyDrafts.collectAsStateWithLifecycle()
                val replyDraftsLoading by viewModel.replyDraftsLoading.collectAsStateWithLifecycle()
                val pendingCount by viewModel.pendingCount.collectAsStateWithLifecycle()
                val isScanning by viewModel.isScanning.collectAsStateWithLifecycle()
                val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
                val capabilities by viewModel.capabilities.collectAsStateWithLifecycle()
                val aliasesCsv by viewModel.aliasesCsv.collectAsStateWithLifecycle()
                val tier1Downloaded by viewModel.tier1Downloaded.collectAsStateWithLifecycle()
                val tier1SizeMb by viewModel.tier1SizeMb.collectAsStateWithLifecycle()
                val tier2Downloaded by viewModel.tier2Downloaded.collectAsStateWithLifecycle()
                val tier2SizeMb by viewModel.tier2SizeMb.collectAsStateWithLifecycle()
                val customModelSpec by viewModel.customModelSpec.collectAsStateWithLifecycle()
                val customModelSizeMb by viewModel.customModelSizeMb.collectAsStateWithLifecycle()
                val activeModelId by viewModel.activeModelId.collectAsStateWithLifecycle()
                val modelDownloadState by viewModel.modelDownloadState.collectAsStateWithLifecycle()
                val customModelPicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument()
                ) { uri ->
                    if (uri != null) viewModel.importCustomModel(uri)
                }
                val backupExportLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.CreateDocument("application/json")
                ) { uri ->
                    if (uri != null) viewModel.exportBackupToUri(uri)
                }
                val totalCaptured by viewModel.totalCaptured.collectAsStateWithLifecycle()
                val totalFiltered by viewModel.totalFiltered.collectAsStateWithLifecycle()
                val latestRun by viewModel.latestRun.collectAsStateWithLifecycle()
                val storageStats by viewModel.storageStats.collectAsStateWithLifecycle()
                val chatRules by viewModel.chatRules.collectAsStateWithLifecycle()
                val enabledPackages by viewModel.enabledPackages.collectAsStateWithLifecycle()

                val localDateSaver = remember {
                    Saver<LocalDate, String>(
                        save = { it.toString() },
                        restore = { runCatching { LocalDate.parse(it) }.getOrElse { LocalDate.now() } }
                    )
                }
                var showOnboarding by rememberSaveable { mutableStateOf(false) }
                var showProfileScreen by rememberSaveable { mutableStateOf(false) }
                var selectedTab by rememberSaveable { mutableStateOf(pendingOpenTab ?: MainTab.HOME) }
                var selectedCalendarSubTab by rememberSaveable { mutableStateOf(pendingOpenCalendarSubTab ?: CalendarSubTab.SCHEDULE) }
                var selectedCalendarDate by rememberSaveable(stateSaver = localDateSaver) { mutableStateOf(LocalDate.now()) }
                var showAddSheet by rememberSaveable { mutableStateOf(false) }
                var addSheetInitialBucket by rememberSaveable { mutableStateOf(com.briefradar.app.data.db.BriefBucket.DEADLINE) }
                var snoozeTarget by remember { mutableStateOf<BriefItemEntity?>(null) }
                var detailTarget by remember { mutableStateOf<BriefItemEntity?>(null) }
                var showAssistantSheet by rememberSaveable { mutableStateOf(pendingOpenAssistant) }
                var assistantInitialPrompt by rememberSaveable { mutableStateOf("") }
                var replyTarget by remember { mutableStateOf<BriefItemEntity?>(null) }
                val snackbarHostState = remember { SnackbarHostState() }

                LaunchedEffect(Unit) {
                    viewModel.undoEvent.collectLatest { archived ->
                        snackbarHostState.currentSnackbarData?.dismiss()
                        val res = withTimeoutOrNull(4_000L) {
                            snackbarHostState.showSnackbar(
                                message = "Archived \"${archived.summary}\"",
                                actionLabel = "Undo",
                                duration = SnackbarDuration.Indefinite
                            )
                        }
                        snackbarHostState.currentSnackbarData?.dismiss()
                        if (res == SnackbarResult.ActionPerformed) {
                            viewModel.undoArchive(archived)
                        }
                    }
                }

                BackHandler(enabled = showProfileScreen && !showOnboarding) {
                    showProfileScreen = false
                }

                val notifPermLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) {
                    viewModel.refreshSystemState()
                }

                val micPermLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { granted ->
                    if (granted) {
                        startVoiceCapture()
                    } else {
                        viewModel.setAssistantListening(false)
                    }
                }

                fun triggerVoiceCapture() {
                    val granted = ContextCompat.checkSelfPermission(
                        this,
                        Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                    if (granted) {
                        runCatching { startVoiceCapture() }
                    } else {
                        runCatching { micPermLauncher.launch(Manifest.permission.RECORD_AUDIO) }
                    }
                }

                LaunchedEffect(shouldPromptNotifPerm) {
                    if (shouldPromptNotifPerm) {
                        viewModel.consumeNotifPermissionPrompt()
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            runCatching { notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
                        }
                    }
                }

                LaunchedEffect(pendingOpenTab, pendingOpenCalendarSubTab, pendingOpenAssistant, pendingStart25mFocus, pendingAddReminder) {
                    pendingOpenTab?.let {
                        selectedTab = it
                        pendingOpenTab = null
                    }
                    pendingOpenCalendarSubTab?.let {
                        selectedCalendarSubTab = it
                        pendingOpenCalendarSubTab = null
                    }
                    if (pendingOpenAssistant) {
                        showAssistantSheet = true
                        pendingOpenAssistant = false
                    }
                    if (pendingStart25mFocus) {
                        selectedTab = MainTab.HOME
                        showProfileScreen = false
                        viewModel.startQuick25mFocus()
                        pendingStart25mFocus = false
                    }
                    if (pendingAddReminder) {
                        selectedTab = MainTab.HOME
                        showProfileScreen = false
                        addSheetInitialBucket = com.briefradar.app.data.db.BriefBucket.REMINDER
                        showAddSheet = true
                        pendingAddReminder = false
                    }
                }

                val calendarPermLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { granted ->
                    if (granted) {
                        viewModel.saveRoutineWindow(
                            routineWindow.freeStartMinutes,
                            routineWindow.freeEndMinutes,
                            calendarEnabled = true
                        )
                    }
                    viewModel.refreshSystemState()
                }

                val notifPermGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                    ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

                val needsOnboarding = showOnboarding || (profile != null && !profile!!.onboardingComplete) || profile == null

                if ((needsOnboarding && profile?.onboardingComplete != true) || showOnboarding) {
                    OnboardingScreen(
                        listenerGranted = listenerGranted,
                        notifPermissionGranted = notifPermGranted,
                        exactAlarmsAllowed = exactAlarmsAllowed,
                        batteryOptimizationIgnored = batteryIgnored,
                        initialAliases = aliasesCsv,
                        initialRoutineWindow = routineWindow,
                        onOpenListenerSettings = viewModel::openNotificationListenerSettings,
                        onRequestNotifAndExactAlerts = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notifPermGranted) {
                                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                viewModel.openExactAlarmSettings()
                            }
                        },
                        onOpenBatterySettings = viewModel::openBatteryOptimizationSettings,
                        onComplete = { aliases, freeStartMin, freeEndMin, packages ->
                            viewModel.saveOnboarding("", aliases, "", packages)
                            viewModel.saveUserAliases(aliases)
                            viewModel.saveRoutineWindow(freeStartMin, freeEndMin, routineWindow.calendarReadEnabled)
                            showOnboarding = false
                        }
                    )
                } else {
                    Scaffold(
                        containerColor = c.canvas,
                        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                        floatingActionButton = {
                            if (!showProfileScreen && selectedTab == MainTab.HOME) {
                                FloatingActionButton(
                                    onClick = {
                                        addSheetInitialBucket = com.briefradar.app.data.db.BriefBucket.DEADLINE
                                        showAddSheet = true
                                    },
                                    shape = CircleShape,
                                    containerColor = c.primaryButtonBg,
                                    contentColor = c.primaryButtonText,
                                    elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp)
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = "Add Task")
                                }
                            }
                        },
                        bottomBar = {
                            if (!showProfileScreen) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(c.card)
                                        .navigationBarsPadding()
                                ) {
                                    HorizontalDivider(thickness = 1.dp, color = c.border)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 8.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceAround,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        MainTab.entries.forEach { tab ->
                                            val isSelected = selectedTab == tab
                                            val tint = if (isSelected) c.textPrimary else c.textMuted
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(3.dp),
                                                modifier = Modifier
                                                    .clickable { selectedTab = tab }
                                                    .padding(horizontal = 14.dp, vertical = 4.dp)
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = if (isSelected) tab.selectedIcon else tab.unselectedIcon,
                                                        contentDescription = tab.label,
                                                        tint = tint,
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                    if (tab == MainTab.INBOX && inboxItems.isNotEmpty()) {
                                                        Text(
                                                            text = "${inboxItems.size}",
                                                            style = NothingTagStyle,
                                                            color = c.accentRed,
                                                            maxLines = 1,
                                                            softWrap = false
                                                        )
                                                    }
                                                }
                                                Text(
                                                    text = tab.label,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                                    color = tint,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    ) { innerPadding ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(c.canvas)
                                .statusBarsPadding()
                                .padding(bottom = innerPadding.calculateBottomPadding())
                        ) {
                            if (showProfileScreen) {
                                NothingProfileTab(
                                    themeMode = themeMode,
                                    routineWindow = routineWindow,
                                    eventReminderSettings = eventReminderSettings,
                                    calendarPermissionGranted = calendarGranted,
                                    listenerGranted = listenerGranted,
                                    batteryOptimizationIgnored = batteryIgnored,
                                    exactAlarmsAllowed = exactAlarmsAllowed,
                                    dndPolicyGranted = dndPolicyGranted,
                                    capabilities = capabilities,
                                    aliasesCsv = aliasesCsv,
                                    tier1Downloaded = tier1Downloaded,
                                    tier1SizeMb = tier1SizeMb,
                                    tier2Downloaded = tier2Downloaded,
                                    tier2SizeMb = tier2SizeMb,
                                    customModelSpec = customModelSpec,
                                    customModelSizeMb = customModelSizeMb,
                                    activeModelId = activeModelId,
                                    modelDownloadState = modelDownloadState,
                                    totalCaptured = totalCaptured,
                                    totalFiltered = totalFiltered,
                                    latestRun = latestRun,
                                    storageStats = storageStats,
                                    silentCaptureGroups = silentGroups,
                                    chatRules = chatRules,
                                    enabledPackages = enabledPackages,
                                    onSetThemeMode = viewModel::setThemeMode,
                                    onToggleMonitoredPackage = viewModel::toggleMonitoredPackage,
                                    onSaveAliases = viewModel::saveUserAliases,
                                    onSaveRoutine = viewModel::saveRoutineWindow,
                                    onUpdateReminderSettings = viewModel::updateEventReminderSettings,
                                    onRequestCalendarPermission = {
                                        runCatching { calendarPermLauncher.launch(Manifest.permission.READ_CALENDAR) }
                                    },
                                    onOpenListenerSettings = viewModel::openNotificationListenerSettings,
                                    onOpenBatterySettings = viewModel::openBatteryOptimizationSettings,
                                    onOpenExactAlarmSettings = viewModel::openExactAlarmSettings,
                                    onOpenDndSettings = viewModel::openDndPolicySettings,
                                    onEditProfile = { showOnboarding = true },
                                    onAddSilentGroup = viewModel::addSilentCaptureGroup,
                                    onRemoveSilentGroup = viewModel::removeSilentCaptureGroup,
                                    onToggleMuteRule = { rule, mute -> viewModel.muteChat(rule.chatKey, mute) },
                                    onDownloadModel = viewModel::downloadTierBModel,
                                    onCancelDownload = viewModel::cancelModelDownload,
                                    onImportCustomModel = { runCatching { customModelPicker.launch(arrayOf("*/*")) } },
                                    onSelectActiveModel = viewModel::selectActiveModel,
                                    onDeleteModel = viewModel::deleteModel,
                                    onExportBackup = { runCatching { backupExportLauncher.launch("noted_backup_${LocalDate.now()}.json") } },
                                    onWipeAllData = { viewModel.wipeAllData(deleteModels = false) },
                                    onBack = { showProfileScreen = false }
                                )
                            } else when (selectedTab) {
                                MainTab.HOME -> NothingHomeTab(
                                    flowItems = flowItems,
                                    inboxItems = inboxItems,
                                    completedItems = completedItems,
                                    focusTimer = focusTimer,
                                    routineWindow = routineWindow,
                                    totalCaptured = totalCaptured,
                                    listenerGranted = listenerGranted,
                                    batteryIgnored = batteryIgnored,
                                    statusBanner = statusBanner,
                                    dailyBrief = dailyBrief,
                                    isSpeakingBrief = isSpeakingBrief,
                                    vipSenderKeys = vipSenderKeys,
                                    activeReplyKeys = activeReplyKeys,
                                    onOpenAssistant = { startVoice ->
                                        showAssistantSheet = true
                                        if (startVoice) triggerVoiceCapture()
                                    },
                                    onToggleListenBrief = viewModel::toggleDailyBriefSpeech,
                                    onOpenReply = { item ->
                                        replyTarget = item
                                        viewModel.loadReplyDraftsFor(item)
                                    },
                                    onFixListener = viewModel::openNotificationListenerSettings,
                                    onFixBattery = viewModel::openBatteryOptimizationSettings,
                                    onDismissBanner = viewModel::dismissBanner,
                                    onStart25m = viewModel::startQuick25mFocus,
                                    onStartFocusItem = viewModel::startFocusFlow,
                                    onStopFocus = viewModel::stopFocusFlow,
                                    onDoneItem = viewModel::completeActiveFlow,
                                    onRipple15m = viewModel::rippleShift15Min,
                                    onAutoSlotItem = viewModel::autoSlotFromInbox,
                                    onToggleImportant = viewModel::toggleImportant,
                                    onAddManualClick = {
                                        addSheetInitialBucket = com.briefradar.app.data.db.BriefBucket.DEADLINE
                                        showAddSheet = true
                                    },
                                    onAddReminderClick = {
                                        addSheetInitialBucket = com.briefradar.app.data.db.BriefBucket.REMINDER
                                        showAddSheet = true
                                    },
                                    onViewReminders = {
                                        selectedCalendarSubTab = CalendarSubTab.REMINDERS
                                        selectedTab = MainTab.CALENDAR
                                    },
                                    onViewAllInbox = { selectedTab = MainTab.INBOX },
                                    onOpenProfile = { showProfileScreen = true },
                                    onOpenTaskDetail = { detailTarget = it }
                                )

                                MainTab.CALENDAR -> NothingCalendarTab(
                                    flowItems = flowItems,
                                    inboxItems = inboxItems,
                                    importantItems = importantItems,
                                    collisions = collisions,
                                    routineWindow = routineWindow,
                                    reminderSettings = eventReminderSettings,
                                    contactTierMap = contactTierMap,
                                    activeReplyKeys = activeReplyKeys,
                                    selectedSubTab = selectedCalendarSubTab,
                                    onSelectSubTab = { selectedCalendarSubTab = it },
                                    selectedDate = selectedCalendarDate,
                                    onSelectDate = { selectedCalendarDate = it },
                                    onRescheduleCollision = viewModel::rescheduleCollision,
                                    onKeepBothCollision = viewModel::keepBothCollision,
                                    onSetAlarm = viewModel::launchSetAlarm,
                                    onAddCalendar = viewModel::launchInsertCalendar,
                                    onRipple15m = viewModel::rippleShift15Min,
                                    onOpenSnooze = { snoozeTarget = it },
                                    onOpenReply = { item ->
                                        replyTarget = item
                                        viewModel.loadReplyDraftsFor(item)
                                    },
                                    onOpenDetail = { detailTarget = it },
                                    onToggleImportant = viewModel::toggleImportant,
                                    onToggleReminderMuted = viewModel::toggleReminderMuted,
                                    onSetContactTier = viewModel::setContactTier,
                                    onDone = viewModel::markDone,
                                    onDismiss = viewModel::dismissItem,
                                    onOpenInbox = { selectedTab = MainTab.INBOX },
                                    onAddReminderClick = {
                                        addSheetInitialBucket = com.briefradar.app.data.db.BriefBucket.REMINDER
                                        showAddSheet = true
                                    }
                                )

                                MainTab.INBOX -> NothingInboxTab(
                                    inboxItems = inboxItems,
                                    rawNotifications = rawFeed,
                                    pendingQueueCount = pendingCount,
                                    isScanning = isScanning,
                                    contactTierMap = contactTierMap,
                                    activeReplyKeys = activeReplyKeys,
                                    onRefresh = viewModel::scanNow,
                                    onAutoSlot = viewModel::autoSlotFromInbox,
                                    onAutoSlotAll = viewModel::autoSlotAllInbox,
                                    onDone = viewModel::markDone,
                                    onDismiss = viewModel::dismissItem,
                                    onToggleImportant = viewModel::toggleImportant,
                                    onOpenReply = { item ->
                                        replyTarget = item
                                        viewModel.loadReplyDraftsFor(item)
                                    },
                                    onSetContactTier = viewModel::setContactTier,
                                    onMuteChat = { item -> viewModel.muteChat(item.chatKey, true) }
                                )
                            }
                        }

                        detailTarget?.let { target ->
                            val senderKey = BriefRepository.buildSenderKey(target.sender, target.chatKey)
                            val tier = contactTierMap[senderKey] ?: ContactTier.NORMAL
                            TaskDetailBottomSheet(
                                item = target,
                                currentTier = tier,
                                canReply = target.chatKey in activeReplyKeys,
                                onDismiss = { detailTarget = null },
                                onStartFocus = { viewModel.startFocusFlow(target) },
                                onDone = { viewModel.completeActiveFlow(target) },
                                onSnooze = { snoozeTarget = target },
                                onSetAlarm = { viewModel.launchSetAlarm(target) },
                                onAddCalendar = { viewModel.launchInsertCalendar(target) },
                                onOpenReply = {
                                    replyTarget = target
                                    viewModel.loadReplyDraftsFor(target)
                                },
                                onToggleImportant = {
                                    viewModel.toggleImportant(target)
                                    detailTarget = target.copy(isImportant = !target.isImportant)
                                },
                                onSetContactTier = { newTier ->
                                    viewModel.setContactTier(target.sender, target.chatKey, newTier)
                                }
                            )
                        }

                        if (showAddSheet) {
                            AddTaskBottomSheet(
                                initialBucket = addSheetInitialBucket,
                                onDismiss = { showAddSheet = false },
                                onAddManualTask = viewModel::addManualTask
                            )
                        }

                        if (snoozeTarget != null) {
                            SnoozeBottomSheet(
                                item = snoozeTarget!!,
                                onDismiss = { snoozeTarget = null },
                                onTonight8Pm = { viewModel.snoozeTonight8Pm(snoozeTarget!!) },
                                onTomorrow8Am = { viewModel.snoozeTomorrow8Am(snoozeTarget!!) },
                                onPlus2Hours = { viewModel.snoozePlus2Hours(snoozeTarget!!) }
                            )
                        }

                        if (showAssistantSheet) {
                            AssistantCommandSheet(
                                state = assistantState,
                                initialCommand = assistantInitialPrompt,
                                onDismiss = {
                                    showAssistantSheet = false
                                    assistantInitialPrompt = ""
                                    viewModel.setAssistantListening(false)
                                },
                                onSubmitCommand = viewModel::submitAssistantCommand,
                                onMicClick = { triggerVoiceCapture() },
                                onConfirmSendDraft = viewModel::confirmAssistantDraftReply,
                                onClearPendingDraft = viewModel::clearAssistantPendingDraft
                            )
                        }

                        replyTarget?.let { target ->
                            QuickReplyBottomSheet(
                                item = target,
                                drafts = replyDrafts,
                                isLoadingDrafts = replyDraftsLoading,
                                onDismiss = { replyTarget = null },
                                onSendReply = { replyText -> viewModel.sendQuickReply(target, replyText) }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeShareIntent(intent)
        consumeNavigationIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshSystemState()
    }

    private fun consumeShareIntent(incoming: Intent?) {
        if (incoming?.action == Intent.ACTION_SEND) {
            viewModel.handleIncomingShareIntent(incoming)
            incoming.action = null
        }
    }

    private fun consumeNavigationIntent(incoming: Intent?) {
        when (incoming?.getStringExtra(EventReminderScheduler.EXTRA_OPEN_TAB)) {
            "CALENDAR" -> {
                pendingOpenTab = MainTab.CALENDAR
                when (incoming.getStringExtra(EventReminderScheduler.EXTRA_CALENDAR_SUBTAB)) {
                    "IMPORTANT" -> pendingOpenCalendarSubTab = CalendarSubTab.IMPORTANT
                    "REMINDERS" -> pendingOpenCalendarSubTab = CalendarSubTab.REMINDERS
                }
            }
            "INBOX" -> pendingOpenTab = MainTab.INBOX
        }
        if (incoming?.getBooleanExtra(BriefRadarTileService.EXTRA_OPEN_ASSISTANT, false) == true) {
            pendingOpenAssistant = true
            incoming.removeExtra(BriefRadarTileService.EXTRA_OPEN_ASSISTANT)
        }
        if (incoming?.getBooleanExtra(NotedFlowWidget.EXTRA_START_25M_FOCUS, false) == true) {
            pendingStart25mFocus = true
            incoming.removeExtra(NotedFlowWidget.EXTRA_START_25M_FOCUS)
        }
        if (incoming?.getBooleanExtra(NotedWidgetHelpers.EXTRA_ADD_REMINDER, false) == true) {
            pendingAddReminder = true
            incoming.removeExtra(NotedWidgetHelpers.EXTRA_ADD_REMINDER)
        }
    }

    private fun startVoiceCapture() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            viewModel.setAssistantListening(false)
            return
        }
        speechRecognizer?.destroy()
        val sr = SpeechRecognizer.createSpeechRecognizer(this)
        speechRecognizer = sr
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                viewModel.setAssistantListening(true)
            }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {
                viewModel.setAssistantListening(false)
            }
            override fun onError(error: Int) {
                viewModel.setAssistantListening(false)
            }
            override fun onResults(results: Bundle?) {
                val best = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                viewModel.setAssistantListening(false, best)
                if (!best.isNullOrBlank()) {
                    viewModel.submitAssistantCommand(best)
                }
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (!partial.isNullOrBlank()) {
                    viewModel.setAssistantListening(true, partial)
                }
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val recIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }
        viewModel.setAssistantListening(true)
        sr.startListening(recIntent)
    }

    override fun onDestroy() {
        speechRecognizer?.destroy()
        speechRecognizer = null
        super.onDestroy()
    }
}
