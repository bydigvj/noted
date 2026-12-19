package com.briefradar.app.ui

import android.os.Build
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.briefradar.app.capture.SupportedApps
import com.briefradar.app.flow.RoutinePrefs
import com.briefradar.app.flow.RoutineWindow
import com.briefradar.app.ui.theme.InfoHintIcon
import com.briefradar.app.ui.theme.NothingMonoNumberStyle
import com.briefradar.app.ui.theme.NothingPillButton
import com.briefradar.app.ui.theme.NothingSectionHeaderStyle
import com.briefradar.app.ui.theme.NothingTagStyle
import com.briefradar.app.ui.theme.NothingTheme
import com.briefradar.app.ui.theme.nothingCard
import com.briefradar.app.ui.theme.nothingTextFieldColors

@Composable
fun OnboardingScreen(
    listenerGranted: Boolean,
    notifPermissionGranted: Boolean,
    exactAlarmsAllowed: Boolean,
    batteryOptimizationIgnored: Boolean,
    initialAliases: String,
    initialRoutineWindow: RoutineWindow,
    onOpenListenerSettings: () -> Unit,
    onRequestNotifAndExactAlerts: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onComplete: (aliases: String, freeStartMinutes: Int, freeEndMinutes: Int, packages: Set<String>) -> Unit
) {
    val c = NothingTheme.colors
    var step by remember { mutableIntStateOf(0) }
    var aliases by remember(initialAliases) { mutableStateOf(initialAliases) }
    var freeStartMin by remember(initialRoutineWindow) { mutableIntStateOf(initialRoutineWindow.freeStartMinutes) }
    var freeEndMin by remember(initialRoutineWindow) { mutableIntStateOf(initialRoutineWindow.freeEndMinutes) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.canvas)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // Top bar: NOTED. + step counter + Skip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "NOTED.",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.6.sp
                        ),
                        color = c.textPrimary
                    )
                    Text(
                        text = "STEP ${step + 1} / 3",
                        style = NothingTagStyle,
                        color = c.textMuted
                    )
                }
                Text(
                    text = "Skip",
                    style = MaterialTheme.typography.labelLarge,
                    color = c.textSecondary,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .clickable {
                            onComplete(aliases, freeStartMin, freeEndMin, SupportedApps.DEFAULT_PACKAGES)
                        }
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                )
            }

            // Segmented 3-step indicator
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                repeat(3) { idx ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(3.dp)
                            .clip(RoundedCornerShape(50))
                            .background(if (idx <= step) c.accentRed else c.innerControl)
                    )
                }
            }

            when (step) {
                0 -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("PRIVACY & PURPOSE", style = NothingSectionHeaderStyle, color = c.textSecondary)
                        Text(
                            text = "Distill chat clutter into calm action.",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = c.textPrimary
                        )
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .nothingCard(cornerRadius = 22.dp)
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        OnboardingBulletRow(
                            icon = Icons.Outlined.Lock,
                            title = "Offline on-device processing",
                            subtitle = "All parsing, scheduling, and reminders stay locally on your phone."
                        )
                        OnboardingBulletRow(
                            icon = Icons.Outlined.CloudOff,
                            title = "No cloud servers or tracking",
                            subtitle = "Zero telemetry, zero external APIs, zero recurring costs."
                        )
                        OnboardingBulletRow(
                            icon = Icons.Outlined.AutoAwesome,
                            title = "Turns chat clutter into clear schedules & replies",
                            subtitle = "Extracts deadlines, shifts, and asks from WhatsApp, Instagram DMs, Gmail & Outlook."
                        )
                    }
                }

                1 -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("PERMISSIONS CHECKLIST", style = NothingSectionHeaderStyle, color = c.textSecondary)
                        Text(
                            text = "Enable local capture & timely alerts.",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = c.textPrimary
                        )
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .nothingCard(cornerRadius = 22.dp)
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        OnboardingPermissionRow(
                            icon = Icons.Outlined.NotificationsActive,
                            title = "Notification Access",
                            subtitle = "Required to capture WhatsApp, Instagram DMs, Gmail & Outlook alerts locally.",
                            granted = listenerGranted,
                            actionLabel = if (listenerGranted) "Granted" else "Enable",
                            onClick = onOpenListenerSettings
                        )

                        val alertsReady = notifPermissionGranted && (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || exactAlarmsAllowed)
                        OnboardingPermissionRow(
                            icon = Icons.Outlined.Notifications,
                            title = "Notifications & Exact Alerts",
                            subtitle = "Delivers deadline heads-up and morning/evening sitreps on time.",
                            granted = alertsReady,
                            actionLabel = if (alertsReady) "Granted" else "Enable",
                            onClick = onRequestNotifAndExactAlerts
                        )

                        OnboardingPermissionRow(
                            icon = Icons.Outlined.BatteryChargingFull,
                            title = "Unrestricted Battery (Optional)",
                            subtitle = "Keeps background listener reliable on One UI & MIUI.",
                            granted = batteryOptimizationIgnored,
                            actionLabel = if (batteryOptimizationIgnored) "Granted" else "Enable",
                            onClick = onOpenBatterySettings
                        )
                    }
                }

                else -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("PERSONALIZE", style = NothingSectionHeaderStyle, color = c.textSecondary)
                        Text(
                            text = "Tune mentions & daily free hours.",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = c.textPrimary
                        )
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .nothingCard(cornerRadius = 22.dp)
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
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
                        OutlinedTextField(
                            value = aliases,
                            onValueChange = { aliases = it },
                            placeholder = { Text("e.g. Alex, Sam") },
                            singleLine = true,
                            colors = nothingTextFieldColors(),
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text("FREE WINDOW", style = NothingSectionHeaderStyle, color = c.textSecondary)
                            InfoHintIcon(
                                title = "FREE WINDOW",
                                description = "Your open hours outside fixed events. Tasks without a set clock time are auto-slotted here, and you can start a focus session right from this block."
                            )
                        }
                        OnboardingTimeStepperRow(
                            label = "Start",
                            minutes = freeStartMin,
                            onMinus = { freeStartMin = (freeStartMin - 30).coerceAtLeast(6 * 60) },
                            onPlus = { freeStartMin = (freeStartMin + 30).coerceAtMost(freeEndMin - 60) }
                        )
                        OnboardingTimeStepperRow(
                            label = "End",
                            minutes = freeEndMin,
                            onMinus = { freeEndMin = (freeEndMin - 30).coerceAtLeast(freeStartMin + 60) },
                            onPlus = { freeEndMin = (freeEndMin + 30).coerceAtMost(23 * 60 + 30) }
                        )
                        Text(
                            text = "Free ${RoutinePrefs.formatMinutesOfDay(freeStartMin)} – ${RoutinePrefs.formatMinutesOfDay(freeEndMin)}",
                            style = NothingMonoNumberStyle,
                            color = c.textMuted
                        )
                    }
                }
            }
        }

        // Bottom navigation row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (step > 0) {
                NothingPillButton(
                    text = "Back",
                    onClick = { step = (step - 1).coerceAtLeast(0) },
                    backgroundColor = c.innerControl,
                    textColor = c.textPrimary,
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 13.dp)
                )
            }
            NothingPillButton(
                text = if (step < 2) "Continue" else "Enter Noted",
                onClick = {
                    if (step < 2) {
                        step++
                    } else {
                        onComplete(aliases, freeStartMin, freeEndMin, SupportedApps.DEFAULT_PACKAGES)
                    }
                },
                modifier = Modifier.weight(1f),
                backgroundColor = c.primaryButtonBg,
                textColor = c.primaryButtonText,
                fontWeight = FontWeight.SemiBold,
                contentPadding = PaddingValues(vertical = 13.dp)
            )
        }
    }
}

@Composable
private fun OnboardingBulletRow(
    icon: ImageVector,
    title: String,
    subtitle: String
) {
    val c = NothingTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(icon, contentDescription = null, tint = c.textPrimary, modifier = Modifier.size(20.dp))
        Column(verticalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = c.textPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        }
    }
}

@Composable
private fun OnboardingPermissionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    granted: Boolean,
    actionLabel: String,
    onClick: () -> Unit
) {
    val c = NothingTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = if (granted) Icons.Outlined.CheckCircle else icon,
            contentDescription = null,
            tint = if (granted) c.textPrimary else c.accentRed,
            modifier = Modifier.size(20.dp)
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = c.textPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        }
        NothingPillButton(
            text = actionLabel,
            onClick = onClick,
            backgroundColor = if (granted) c.innerControl else c.primaryButtonBg,
            textColor = if (granted) c.textSecondary else c.primaryButtonText,
            fontWeight = FontWeight.SemiBold,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun OnboardingTimeStepperRow(
    label: String,
    minutes: Int,
    onMinus: () -> Unit,
    onPlus: () -> Unit
) {
    val c = NothingTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = NothingTagStyle, color = c.textSecondary)
            Text(
                text = RoutinePrefs.formatMinutesOfDay(minutes),
                style = NothingMonoNumberStyle,
                color = c.textPrimary
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NothingPillButton(
                text = "-30m",
                onClick = onMinus,
                backgroundColor = c.innerControl,
                textColor = c.textPrimary,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            )
            NothingPillButton(
                text = "+30m",
                onClick = onPlus,
                backgroundColor = c.innerControl,
                textColor = c.textPrimary,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            )
        }
    }
}
