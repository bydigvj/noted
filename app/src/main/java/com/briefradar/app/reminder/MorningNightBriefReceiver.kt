package com.briefradar.app.reminder

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.briefradar.app.R
import com.briefradar.app.data.db.BriefRadarDatabase
import com.briefradar.app.flow.RoutinePrefs
import com.briefradar.app.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Fires lightweight Morning (7:30 AM) and Night (9:00 PM) BriefRadar sitrep notifications
 * using indexed Room SQL queries inside goAsync() without waking or loading local LLMs.
 */
class MorningNightBriefReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != ACTION_MORNING_BRIEF && action != ACTION_NIGHT_BRIEF) return

        val pendingResult = goAsync()
        val appContext = context.applicationContext

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val settings = EventReminderPrefs.load(appContext)
                if (!settings.morningNightBriefEnabled) return@launch

                // Schedule next day's trigger right away
                syncSchedule(appContext)

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val granted = ContextCompat.checkSelfPermission(
                        appContext,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) == PackageManager.PERMISSION_GRANTED
                    if (!granted) return@launch
                }

                val now = System.currentTimeMillis()
                val db = BriefRadarDatabase.getInstance(appContext)
                val open = db.briefItemDao().getAllOpenItems()
                val important = db.briefItemDao().getFutureImportantActive(now)
                val freeWin = RoutinePrefs.load(appContext)
                val freeStr = "${RoutinePrefs.formatMinutesOfDay(freeWin.freeStartMinutes)}–${RoutinePrefs.formatMinutesOfDay(freeWin.freeEndMinutes)}"

                val isMorning = action == ACTION_MORNING_BRIEF
                val title = if (isMorning) {
                    "Morning Sitrep · ${important.size} important, ${open.size} open"
                } else {
                    "Tomorrow Prep · ${important.size} upcoming priority items"
                }
                val topLine = important.firstOrNull()?.let { "${it.summary} (${it.timePhrase ?: "scheduled"})" }
                    ?: open.firstOrNull()?.summary
                    ?: "No urgent deadlines pending."
                val body = "$topLine · Free window $freeStr."

                EventReminderScheduler.ensureChannel(appContext)
                val openIntent = Intent(appContext, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                }
                val pi = PendingIntent.getActivity(
                    appContext,
                    if (isMorning) REQ_MORNING else REQ_NIGHT,
                    openIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )

                val notif = NotificationCompat.Builder(appContext, EventReminderScheduler.CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_stat_briefradar)
                    .setContentTitle(title)
                    .setContentText(body)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .build()

                runCatching {
                    NotificationManagerCompat.from(appContext).notify(
                        if (isMorning) NOTIF_MORNING_ID else NOTIF_NIGHT_ID,
                        notif
                    )
                }
            } catch (_: SecurityException) {
            } catch (_: Exception) {
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_MORNING_BRIEF = "com.briefradar.app.reminder.ACTION_MORNING_BRIEF"
        const val ACTION_NIGHT_BRIEF = "com.briefradar.app.reminder.ACTION_NIGHT_BRIEF"
        private const val REQ_MORNING = 9801
        private const val REQ_NIGHT = 9802
        private const val NOTIF_MORNING_ID = 9851
        private const val NOTIF_NIGHT_ID = 9852

        fun syncSchedule(context: Context) {
            val settings = EventReminderPrefs.load(context)
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

            val morningPi = pendingIntentFor(context, ACTION_MORNING_BRIEF, REQ_MORNING)
            val nightPi = pendingIntentFor(context, ACTION_NIGHT_BRIEF, REQ_NIGHT)

            am.cancel(morningPi)
            am.cancel(nightPi)
            if (!settings.morningNightBriefEnabled) {
                morningPi.cancel()
                nightPi.cancel()
                return
            }

            scheduleNextDaily(am, LocalTime.of(7, 30), morningPi)
            scheduleNextDaily(am, LocalTime.of(21, 0), nightPi)
        }

        private fun scheduleNextDaily(am: AlarmManager, time: LocalTime, pi: PendingIntent) {
            val zone = ZoneId.systemDefault()
            val now = ZonedDateTime.now(zone)
            var next = ZonedDateTime.of(LocalDate.now(zone), time, zone)
            if (!next.isAfter(now.plusMinutes(1))) {
                next = next.plusDays(1)
            }
            val triggerMs = next.toInstant().toEpochMilli()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
            }
        }

        private fun pendingIntentFor(context: Context, action: String, reqCode: Int): PendingIntent {
            val i = Intent(context, MorningNightBriefReceiver::class.java).apply { this.action = action }
            return PendingIntent.getBroadcast(
                context,
                reqCode,
                i,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }
}
