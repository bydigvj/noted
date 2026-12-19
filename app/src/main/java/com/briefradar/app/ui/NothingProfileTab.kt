package com.briefradar.app.ui

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.briefradar.app.BuildConfig
import com.briefradar.app.ai.DeviceCapabilities
import com.briefradar.app.ai.LocalModelSpec
import com.briefradar.app.ai.ModelRegistry
import com.briefradar.app.capture.SupportedApps
import com.briefradar.app.data.db.ChatRuleEntity
import com.briefradar.app.data.db.TelemetryEntity
import com.briefradar.app.flow.RoutinePrefs
import com.briefradar.app.flow.RoutineWindow
import com.briefradar.app.reminder.EventReminderSettings
import com.briefradar.app.ui.theme.AppThemeMode
import com.briefradar.app.ui.theme.InfoHintIcon
import com.briefradar.app.ui.theme.NothingMonoNumberStyle
import com.briefradar.app.ui.theme.NothingPillButton
import com.briefradar.app.ui.theme.NothingSectionHeaderStyle
import com.briefradar.app.ui.theme.NothingSegmentedProgressBar
import com.briefradar.app.ui.theme.NothingTagStyle
import com.briefradar.app.ui.theme.NothingTheme
import com.briefradar.app.ui.theme.nothingCard
import com.briefradar.app.ui.theme.nothingPill
import com.briefradar.app.ui.theme.nothingSwitchColors
import com.briefradar.app.ui.theme.nothingTextFieldColors
import java.util.Locale

@Composable
fun NothingProfileTab(
    themeMode: AppThemeMode,
    routineWindow: RoutineWindow,
    eventReminderSettings: EventReminderSettings,
    calendarPermissionGranted: Boolean,
    listenerGranted: Boolean,
    batteryOptimizationIgnored: Boolean,
    exactAlarmsAllowed: Boolean,
    dndPolicyGranted: Boolean,
    capabilities: DeviceCapabilities?,
    aliasesCsv: String,
    tier1Downloaded: Boolean,
    tier1SizeMb: Long,
    tier2Downloaded: Boolean,
    tier2SizeMb: Long,
    customModelSpec: LocalModelSpec?,
    customModelSizeMb: Long,
    activeModelId: String?,
    modelDownloadState: ModelDownloadUiState,
    totalCaptured: Int,
    totalFiltered: Int,
    latestRun: TelemetryEntity?,
    storageStats: Pair<Long, Long>,
    silentCaptureGroups: Set<String>,
    chatRules: List<ChatRuleEntity>,
    enabledPackages: Set<String>,
    onSetThemeMode: (AppThemeMode) -> Unit,
    onToggleMonitoredPackage: (String, Boolean) -> Unit,
    onSaveAliases: (String) -> Unit,
    onSaveRoutine: (startMinutes: Int, endMinutes: Int, calendarEnabled: Boolean) -> Unit,
    onUpdateReminderSettings: (EventReminderSettings) -> Unit,
    onRequestCalendarPermission: () -> Unit,
    onOpenListenerSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onOpenDndSettings: () -> Unit,
    onEditProfile: () -> Unit,
    onAddSilentGroup: (String) -> Unit,
    onRemoveSilentGroup: (String) -> Unit,
    onToggleMuteRule: (ChatRuleEntity, Boolean) -> Unit,
    onDownloadModel: (String) -> Unit,
    onCancelDownload: () -> Unit,
    onImportCustomModel: () -> Unit,
    onSelectActiveModel: (String) -> Unit,
    onDeleteModel: (String) -> Unit,
    onExportBackup: () -> Unit,
    onWipeAllData: () -> Unit,
    onBack: (() -> Unit)? = null
) {
    val c = NothingTheme.colors
    var showResetConfirm by remember { mutableStateOf(false) }
    var aliasesInput by remember(aliasesCsv) { mutableStateOf(aliasesCsv) }
    var startMin by remember(routineWindow) { mutableIntStateOf(routineWindow.freeStartMinutes) }
    var endMin by remember(routineWindow) { mutableIntStateOf(routineWindow.freeEndMinutes) }
    var calEnabled by remember(routineWindow) { mutableStateOf(routineWindow.calendarReadEnabled) }
    var newSilentGroup by remember { mutableStateOf("") }

    val (dbBytes, modelBytes) = storageStats
    val dbKb = dbBytes / 1024L
    val modelMb = modelBytes / (1024L * 1024L)
    val filterPct = if (totalCaptured > 0) ((totalFiltered * 100) / totalCaptured).coerceAtMost(100) else 0

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        if (onBack != null) {
            item(key = "profile_top_bar") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "PROFILE & AI",
                        style = NothingSectionHeaderStyle,
                        color = c.textPrimary
                    )
                    NothingPillButton(
                        text = "Done",
                        onClick = onBack,
                        backgroundColor = c.primaryButtonBg,
                        textColor = c.primaryButtonText,
                        fontWeight = FontWeight.SemiBold,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }
        }
        // 1. Appearance (System | Dark | Light) — Highlights stick out, text stays centered
        item(key = "appearance_card") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .nothingCard(cornerRadius = 22.dp)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("APPEARANCE", style = NothingSectionHeaderStyle, color = c.textSecondary)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .nothingPill(backgroundColor = c.innerControl, borderColor = c.border)
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    AppThemeMode.entries.forEach { mode ->
                        val selected = themeMode == mode
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .nothingPill(backgroundColor = if (selected) c.primaryButtonBg else Color.Transparent)
                                .clickable { onSetThemeMode(mode) }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (selected) c.primaryButtonText else c.textSecondary,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // 1b. My Name / Aliases (for Group Mentions)
        item(key = "aliases_card") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .nothingCard(cornerRadius = 22.dp)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text("MY NAME / ALIASES", style = NothingSectionHeaderStyle, color = c.textSecondary)
                    InfoHintIcon(
                        title = "MY NAME / ALIASES",
                        description = "Names or nicknames people call you in group chats. Noted uses these to catch group messages meant for you while ignoring chatter aimed at others."
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = aliasesInput,
                        onValueChange = { aliasesInput = it },
                        placeholder = { Text("e.g. Alex, Sam") },
                        singleLine = true,
                        colors = nothingTextFieldColors(),
                        modifier = Modifier.weight(1f)
                    )
                    NothingPillButton(
                        text = "Save",
                        onClick = { onSaveAliases(aliasesInput) },
                        backgroundColor = c.primaryButtonBg,
                        textColor = c.primaryButtonText,
                        fontWeight = FontWeight.SemiBold,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
                    )
                }
            }
        }

        // 2. Daily Free Window
        item(key = "routine_card") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .nothingCard(cornerRadius = 22.dp)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text("DAILY FREE WINDOW", style = NothingSectionHeaderStyle, color = c.textSecondary)
                    InfoHintIcon(
                        title = "FREE WINDOW",
                        description = "Your open hours outside fixed events. Tasks without a set clock time are auto-slotted here, and you can start a focus session right from this block."
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Start", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                        Text(
                            text = RoutinePrefs.formatMinutesOfDay(startMin),
                            style = NothingMonoNumberStyle.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                            color = c.textPrimary,
                            maxLines = 1
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NothingPillButton("-30m", onClick = { startMin = (startMin - 30).coerceAtLeast(6 * 60) })
                        NothingPillButton("+30m", onClick = { startMin = (startMin + 30).coerceAtMost(endMin - 60) })
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("End", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                        Text(
                            text = RoutinePrefs.formatMinutesOfDay(endMin),
                            style = NothingMonoNumberStyle.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                            color = c.textPrimary,
                            maxLines = 1
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NothingPillButton("-30m", onClick = { endMin = (endMin - 30).coerceAtLeast(startMin + 60) })
                        NothingPillButton("+30m", onClick = { endMin = (endMin + 30).coerceAtMost(23 * 60 + 30) })
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Calendar Collision Sync", style = MaterialTheme.typography.bodyMedium, color = c.textPrimary)
                        Text(
                            text = if (calendarPermissionGranted) "Reading today's events locally" else "Optional READ_CALENDAR access",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textSecondary
                        )
                    }
                    Switch(
                        checked = calEnabled && calendarPermissionGranted,
                        colors = nothingSwitchColors(),
                        onCheckedChange = { want ->
                            if (want && !calendarPermissionGranted) {
                                onRequestCalendarPermission()
                                calEnabled = true
                            } else {
                                calEnabled = want
                            }
                        }
                    )
                }

                NothingPillButton(
                    text = "Save Routine",
                    onClick = { onSaveRoutine(startMin, endMin, calEnabled) },
                    modifier = Modifier.fillMaxWidth(),
                    backgroundColor = c.primaryButtonBg,
                    textColor = c.primaryButtonText,
                    fontWeight = FontWeight.SemiBold,
                    contentPadding = PaddingValues(vertical = 11.dp)
                )
            }
        }

        // 3. On-Device AI / Local LLM
        item(key = "ai_llm_card") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .nothingCard(cornerRadius = 22.dp)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text("ON-DEVICE AI", style = NothingSectionHeaderStyle, color = c.textSecondary)
                    InfoHintIcon(
                        title = "ON-DEVICE AI",
                        description = "Runs locally on your phone with zero cloud uploads. Used only on demand for Command Bar actions, memory search, and reply drafts."
                    )
                }

                val statusLine = when {
                    modelDownloadState is ModelDownloadUiState.Downloading &&
                        modelDownloadState.modelId == ModelRegistry.TIER1_ID ->
                        if (modelDownloadState.isQueued) "Queued Fast AI..." else "Downloading Fast AI (${modelDownloadState.percent}%)..."
                    modelDownloadState is ModelDownloadUiState.Downloading &&
                        modelDownloadState.modelId == ModelRegistry.TIER2_ID ->
                        if (modelDownloadState.isQueued) "Queued Enhanced AI..." else "Downloading Enhanced AI (${modelDownloadState.percent}%)..."
                    activeModelId == ModelRegistry.TIER1_ID ->
                        "Active: ${ModelRegistry.TIER1_FAST.displayName}"
                    activeModelId == ModelRegistry.TIER2_ID ->
                        "Active: ${ModelRegistry.TIER2_ENHANCED.displayName}"
                    activeModelId == ModelRegistry.CUSTOM_ID && customModelSpec != null ->
                        "Active: ${customModelSpec.displayName}"
                    else ->
                        capabilities?.reason ?: "Active: Hinglish Rule Engine · Instant offline"
                }

                val ramStr = capabilities?.let { String.format(Locale.US, "%.1f GB RAM", it.totalRamGb) } ?: "Detecting..."
                Text(
                    text = statusLine,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = c.textPrimary
                )
                Text(
                    text = "$ramStr · Battery ${capabilities?.batteryPercent ?: 100}% · Models: $modelMb MB",
                    style = NothingMonoNumberStyle,
                    color = c.textSecondary
                )
                Text(
                    text = "Notifications triage 100% offline via rules (0 MB RAM). Local LLM powers Command Bar, Memory Q&A & Smart Replies; auto-setup runs when connected.",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textMuted
                )

                val availableSwitcherSpecs = buildList {
                    if (tier1Downloaded) add(ModelRegistry.TIER1_FAST)
                    if (tier2Downloaded) add(ModelRegistry.TIER2_ENHANCED)
                    if (customModelSpec != null) add(customModelSpec)
                }

                if (availableSwitcherSpecs.size >= 2) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .nothingCard(cornerRadius = 16.dp, backgroundColor = c.innerControl, borderColor = c.border)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "ACTIVE MODEL",
                            style = NothingSectionHeaderStyle,
                            color = c.textSecondary
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            availableSwitcherSpecs.forEach { tierSpec ->
                                val selected = activeModelId == tierSpec.id
                                NothingPillButton(
                                    text = tierSpec.shortLabel,
                                    onClick = { onSelectActiveModel(tierSpec.id) },
                                    modifier = Modifier.weight(1f),
                                    backgroundColor = if (selected) c.primaryButtonBg else c.card,
                                    textColor = if (selected) c.primaryButtonText else c.textSecondary,
                                    borderColor = if (selected) null else c.border,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }

                customModelSpec?.let { spec ->
                    val isActive = activeModelId == spec.id
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .nothingCard(cornerRadius = 16.dp, backgroundColor = c.innerControl, borderColor = c.border)
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = spec.displayName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = c.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "$customModelSizeMb MB · Imported .litertlm",
                                    style = NothingMonoNumberStyle,
                                    color = c.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = if (isActive) "ACTIVE" else "READY",
                                style = NothingTagStyle,
                                color = if (isActive) c.accentRed else c.textSecondary,
                                maxLines = 1
                            )
                        }
                        Text(spec.subtitle, style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (!isActive) {
                                NothingPillButton(
                                    text = "Use Custom",
                                    onClick = { onSelectActiveModel(spec.id) },
                                    backgroundColor = c.primaryButtonBg,
                                    textColor = c.primaryButtonText,
                                    fontWeight = FontWeight.SemiBold,
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                                )
                            }
                            NothingPillButton(
                                text = "Delete",
                                onClick = { onDeleteModel(spec.id) },
                                backgroundColor = c.card,
                                textColor = c.accentRed,
                                borderColor = c.accentRed,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                            )
                        }
                    }
                }

                ModelRegistry.CATALOG.forEach { spec ->
                    val isDownloaded = if (spec.id == ModelRegistry.TIER1_ID) tier1Downloaded else tier2Downloaded
                    val downloadedMb = if (spec.id == ModelRegistry.TIER1_ID) tier1SizeMb else tier2SizeMb
                    val isActive = isDownloaded && activeModelId == spec.id
                    val isDownloading = modelDownloadState is ModelDownloadUiState.Downloading &&
                        modelDownloadState.modelId == spec.id
                    val isFailed = modelDownloadState is ModelDownloadUiState.Failed &&
                        modelDownloadState.modelId == spec.id

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .nothingCard(cornerRadius = 16.dp, backgroundColor = c.innerControl, borderColor = c.border)
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = spec.displayName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = c.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val metaLabel = when {
                                    isDownloaded && downloadedMb > 0L -> "$downloadedMb MB · Ungated .litertlm"
                                    spec.id == ModelRegistry.TIER1_ID -> "Default Built-In Tier · Auto-setup"
                                    else -> "Optional Upgrade · Size via Content-Length"
                                }
                                Text(
                                    text = metaLabel,
                                    style = NothingMonoNumberStyle,
                                    color = c.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (isActive) {
                                Text("ACTIVE", style = NothingTagStyle, color = c.accentRed, maxLines = 1)
                            } else if (isDownloaded) {
                                Text("READY", style = NothingTagStyle, color = c.textSecondary, maxLines = 1)
                            }
                        }

                        Text(spec.subtitle, style = MaterialTheme.typography.bodySmall, color = c.textMuted)

                        when {
                            isDownloading -> {
                                val st = modelDownloadState
                                NothingSegmentedProgressBar(
                                    progress = st.percent / 100f,
                                    segments = 10,
                                    activeColor = c.textPrimary,
                                    trackColor = c.card
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val sizeProgress = when {
                                        st.isQueued -> "Queued · Waiting for network..."
                                        st.totalMb > 0 -> "${st.percent}% · ${st.downloadedMb}/${st.totalMb} MB"
                                        else -> "Downloading · ${st.downloadedMb} MB"
                                    }
                                    Text(
                                        text = sizeProgress,
                                        style = NothingMonoNumberStyle,
                                        color = c.textPrimary,
                                        maxLines = 1
                                    )
                                    NothingPillButton(
                                        text = "Cancel",
                                        onClick = onCancelDownload,
                                        backgroundColor = c.accentRed,
                                        textColor = c.onAccentRed,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }
                            }

                            isFailed -> {
                                val st = modelDownloadState
                                Text(
                                    text = "FAILED · ${st.reason}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                    color = c.accentRed
                                )
                                NothingPillButton(
                                    text = "Retry",
                                    onClick = { onDownloadModel(spec.id) },
                                    backgroundColor = c.primaryButtonBg,
                                    textColor = c.primaryButtonText,
                                    fontWeight = FontWeight.SemiBold,
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                                )
                            }

                            isDownloaded -> {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (!isActive) {
                                        NothingPillButton(
                                            text = "Use ${spec.shortLabel}",
                                            onClick = { onSelectActiveModel(spec.id) },
                                            backgroundColor = c.primaryButtonBg,
                                            textColor = c.primaryButtonText,
                                            fontWeight = FontWeight.SemiBold,
                                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                                        )
                                    }
                                    NothingPillButton(
                                        text = "Delete",
                                        onClick = { onDeleteModel(spec.id) },
                                        backgroundColor = c.card,
                                        textColor = c.accentRed,
                                        borderColor = c.accentRed,
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                                    )
                                }
                            }

                            else -> {
                                NothingPillButton(
                                    text = "Download",
                                    onClick = { onDownloadModel(spec.id) },
                                    backgroundColor = c.primaryButtonBg,
                                    textColor = c.primaryButtonText,
                                    fontWeight = FontWeight.SemiBold,
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }

                NothingPillButton(
                    text = "Import Custom .litertlm",
                    onClick = onImportCustomModel,
                    modifier = Modifier.fillMaxWidth(),
                    backgroundColor = c.innerControl,
                    textColor = c.textPrimary,
                    borderColor = c.border,
                    fontWeight = FontWeight.Medium,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                )
            }
        }

        // 4. Event Alerts
        item(key = "event_alerts_card") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .nothingCard(cornerRadius = 22.dp)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("EVENT ALERTS", style = NothingSectionHeaderStyle, color = c.textSecondary)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Important Event Alerts", style = MaterialTheme.typography.bodyMedium, color = c.textPrimary)
                        Text(
                            text = "Exams, deadlines, shifts & starred items",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textSecondary
                        )
                    }
                    Switch(
                        checked = eventReminderSettings.alertsEnabled,
                        colors = nothingSwitchColors(),
                        onCheckedChange = { enabled ->
                            onUpdateReminderSettings(eventReminderSettings.copy(alertsEnabled = enabled))
                        }
                    )
                }

                Text("LEAD TIME", style = NothingSectionHeaderStyle, color = c.textSecondary)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .nothingPill(backgroundColor = c.innerControl, borderColor = c.border)
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf(30 to "30m", 60 to "1h", 120 to "2h").forEach { (mins, label) ->
                        val selected = eventReminderSettings.leadMinutes == mins
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .nothingPill(backgroundColor = if (selected) c.primaryButtonBg else Color.Transparent)
                                .clickable {
                                    onUpdateReminderSettings(eventReminderSettings.copy(leadMinutes = mins))
                                }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (selected) c.primaryButtonText else c.textSecondary,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Night-Before Summary", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                        Text(
                            text = eventReminderSettings.formatNightBefore(),
                            style = NothingMonoNumberStyle.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                            color = c.textPrimary,
                            maxLines = 1
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NothingPillButton(
                            text = "-30m",
                            onClick = {
                                val totalMin = (eventReminderSettings.nightBeforeHour * 60 + eventReminderSettings.nightBeforeMinute - 30)
                                    .coerceAtLeast(17 * 60)
                                onUpdateReminderSettings(
                                    eventReminderSettings.copy(nightBeforeHour = totalMin / 60, nightBeforeMinute = totalMin % 60)
                                )
                            }
                        )
                        NothingPillButton(
                            text = "+30m",
                            onClick = {
                                val totalMin = (eventReminderSettings.nightBeforeHour * 60 + eventReminderSettings.nightBeforeMinute + 30)
                                    .coerceAtMost(22 * 60 + 30)
                                onUpdateReminderSettings(
                                    eventReminderSettings.copy(nightBeforeHour = totalMin / 60, nightBeforeMinute = totalMin % 60)
                                )
                            }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Morning & Night Brief", style = MaterialTheme.typography.bodyMedium, color = c.textPrimary)
                        Text(
                            text = "7:30 AM sitrep & 9:00 PM tomorrow prep",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textSecondary
                        )
                    }
                    Switch(
                        checked = eventReminderSettings.morningNightBriefEnabled,
                        colors = nothingSwitchColors(),
                        onCheckedChange = { enabled ->
                            onUpdateReminderSettings(eventReminderSettings.copy(morningNightBriefEnabled = enabled))
                        }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Auto-Read on Headphones", style = MaterialTheme.typography.bodyMedium, color = c.textPrimary)
                        Text(
                            text = "Speak Daily Brief aloud when headset connected",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textSecondary
                        )
                    }
                    Switch(
                        checked = eventReminderSettings.autoReadOnHeadphones,
                        colors = nothingSwitchColors(),
                        onCheckedChange = { enabled ->
                            onUpdateReminderSettings(eventReminderSettings.copy(autoReadOnHeadphones = enabled))
                        }
                    )
                }
            }
        }

        // 5. Permissions & Health — Strict left alignment (no bullet indents)
        item(key = "permissions_health_card") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .nothingCard(cornerRadius = 22.dp)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("PERMISSIONS & HEALTH", style = NothingSectionHeaderStyle, color = c.textSecondary)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Notification Access",
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.textPrimary,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    NothingPillButton(
                        text = if (listenerGranted) "Granted" else "Enable →",
                        onClick = onOpenListenerSettings,
                        textColor = if (listenerGranted) c.textPrimary else c.accentRed,
                        borderColor = if (listenerGranted) null else c.accentRed
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Battery Optimization",
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.textPrimary,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    NothingPillButton(
                        text = if (batteryOptimizationIgnored) "Unrestricted" else "Fix →",
                        onClick = onOpenBatterySettings,
                        textColor = if (batteryOptimizationIgnored) c.textPrimary else c.accentRed,
                        borderColor = if (batteryOptimizationIgnored) null else c.accentRed
                    )
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !exactAlarmsAllowed) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Exact Alerts",
                            style = MaterialTheme.typography.bodyMedium,
                            color = c.textPrimary,
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        )
                        NothingPillButton(
                            text = "Allow Exact Alerts",
                            onClick = onOpenExactAlarmSettings,
                            textColor = c.accentRed,
                            borderColor = c.accentRed
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Focus DND Access",
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.textPrimary,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    NothingPillButton(
                        text = if (dndPolicyGranted) "Granted" else "Allow Focus DND",
                        onClick = onOpenDndSettings,
                        textColor = if (dndPolicyGranted) c.textPrimary else c.accentRed,
                        borderColor = if (dndPolicyGranted) null else c.accentRed
                    )
                }

                Text("SILENT-CAPTURE GROUPS", style = NothingSectionHeaderStyle, color = c.textSecondary)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = newSilentGroup,
                        onValueChange = { newSilentGroup = it },
                        label = { Text("Exact group name") },
                        singleLine = true,
                        colors = nothingTextFieldColors(),
                        modifier = Modifier.weight(1f)
                    )
                    NothingPillButton(
                        text = "Add",
                        onClick = {
                            if (newSilentGroup.isNotBlank()) {
                                onAddSilentGroup(newSilentGroup)
                                newSilentGroup = ""
                            }
                        }
                    )
                }
                silentCaptureGroups.sorted().forEach { group ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = group,
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        )
                        Text(
                            text = "Remove",
                            style = MaterialTheme.typography.labelMedium,
                            color = c.accentRed,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.clickable { onRemoveSilentGroup(group) }
                        )
                    }
                }

                Text(
                    text = "0 B cloud · $totalCaptured captured · $filterPct% dropped · DB $dbKb KB" +
                        (latestRun?.let { " · ${it.durationMs}ms" } ?: ""),
                    style = NothingMonoNumberStyle,
                    color = c.textMuted,
                    modifier = Modifier.fillMaxWidth()
                )

                NothingPillButton(
                    text = "Edit Identity",
                    onClick = onEditProfile,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Monitored Apps Card
        item(key = "monitored_apps_card") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .nothingCard(cornerRadius = 22.dp)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "MONITORED APPS",
                    style = NothingSectionHeaderStyle,
                    color = c.textSecondary
                )
                SupportedApps.ALL.forEach { app ->
                    val isEnabled = app.packageName in enabledPackages
                    val subtitle = when {
                        SupportedApps.isInstagramApp(app.packageName) -> "DMs only · likes & reels filtered"
                        app.isEmail -> "Email triage"
                        else -> "Chats & groups"
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                            Text(
                                text = app.displayName,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = c.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = c.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Switch(
                            checked = isEnabled,
                            colors = nothingSwitchColors(),
                            onCheckedChange = { checked -> onToggleMonitoredPackage(app.packageName, checked) }
                        )
                    }
                }
            }
        }

        if (chatRules.isNotEmpty()) {
            item(key = "muted_groups_header") {
                Text("MONITORED GROUPS (${chatRules.size})", style = NothingSectionHeaderStyle, color = c.textSecondary)
            }
            items(chatRules, key = { "prof_rule_${it.chatKey}" }) { rule ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .nothingCard(cornerRadius = 18.dp)
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = rule.displayTitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    Switch(
                        checked = !rule.isMuted,
                        colors = nothingSwitchColors(),
                        onCheckedChange = { enabled -> onToggleMuteRule(rule, !enabled) }
                    )
                }
            }
        }

        // About & Privacy Card (Bottom of Profile)
        item(key = "about_privacy_card") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .nothingCard(cornerRadius = 22.dp)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("ABOUT & PRIVACY", style = NothingSectionHeaderStyle, color = c.textSecondary)
                    Text(
                        text = "v${BuildConfig.VERSION_NAME}",
                        style = NothingTagStyle,
                        color = c.textMuted,
                        maxLines = 1
                    )
                }

                Text(
                    text = "Noted processes all notifications, schedules, and backups 100% locally on your device. Zero personal messages or contacts ever leave your phone.",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textSecondary
                )

                Text(
                    text = "Local DB: $dbKb KB · AI Models: $modelMb MB · 0 B cloud",
                    style = NothingMonoNumberStyle,
                    color = c.textMuted,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    NothingPillButton(
                        text = "Export Backup (JSON)",
                        onClick = onExportBackup,
                        modifier = Modifier.weight(1f),
                        backgroundColor = c.innerControl,
                        textColor = c.textPrimary,
                        borderColor = c.border
                    )
                    NothingPillButton(
                        text = "Reset Data",
                        onClick = { showResetConfirm = true },
                        textColor = c.accentRed,
                        borderColor = c.accentRed
                    )
                }

                if (showResetConfirm) {
                    AlertDialog(
                        onDismissRequest = { showResetConfirm = false },
                        containerColor = c.card,
                        titleContentColor = c.textPrimary,
                        textContentColor = c.textSecondary,
                        title = { Text("Reset Captured Data?") },
                        text = {
                            Text(
                                "This wipes all captured notifications, Inbox items, Calendar events, cached Daily Briefs, and pending reminders. Downloaded local AI models stay safe."
                            )
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    showResetConfirm = false
                                    onWipeAllData()
                                }
                            ) {
                                Text("Reset Captured Data", color = c.accentRed, maxLines = 1, softWrap = false)
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { showResetConfirm = false }) {
                                Text("Cancel", color = c.textPrimary, maxLines = 1, softWrap = false)
                            }
                        }
                    )
                }
            }
        }

        item(key = "profile_bottom_spacer") { Spacer(Modifier.height(24.dp)) }
    }
}
