package cz.audioreplay.service

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import cz.audioreplay.*
import cz.audioreplay.core.*
import kotlinx.coroutines.*
import java.time.*

object ScheduleAlarms {
    private const val BOUNDARY = "cz.audioreplay.SCHEDULE_BOUNDARY"
    private const val CHANNEL = "schedule"
    private const val NOTICE = 2
    private const val RETRY_INTERVAL_MS = 15 * 60 * 1000L
    private const val RETRY = "cz.audioreplay.SCHEDULE_RECOVERY"
    private var scheduledAt: Long? = null
    private var retryAt: Long? = null
    fun canSchedule(context: Context): Boolean = Build.VERSION.SDK_INT < 31 || context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
    private fun pending(context: Context) = PendingIntent.getBroadcast(context,92,Intent(context,ScheduleReceiver::class.java).setAction(BOUNDARY),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    private fun retryPending(context: Context) = PendingIntent.getBroadcast(context,93,Intent(context,ScheduleReceiver::class.java).setAction(RETRY),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    @Synchronized fun refresh(context: Context, config: ScheduleConfig) {
        val now = Instant.now()
        val decision = ScheduleClock.evaluate(config,now,ZoneId.systemDefault())
        val next = decision.nextChange?.toEpochMilli()
        val alarms = context.getSystemService(AlarmManager::class.java)
        if (next == null || !canSchedule(context)) {
            alarms.cancel(pending(context)); scheduledAt = null
        } else if (scheduledAt != next) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,next,pending(context)); scheduledAt = next
        }
        val today = now.atZone(ZoneId.systemDefault()).toLocalDate()
        if (config.enabled && decision.record && config.manualPauseDate != today && canSchedule(context)) {
            val remaining = decision.nextChange?.toEpochMilli()?.minus(now.toEpochMilli())
            val retryDelay = remaining?.let { minOf(RETRY_INTERVAL_MS,it - 30_000L) } ?: RETRY_INTERVAL_MS
            if (retryDelay < 60_000L) {
                alarms.cancel(retryPending(context)); retryAt = null
            } else if (retryAt == null || retryAt!! <= now.toEpochMilli()) {
                val retry = now.toEpochMilli() + retryDelay
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,retry,retryPending(context)); retryAt = retry
            }
        } else {
            alarms.cancel(retryPending(context)); retryAt = null
        }
        if (!config.enabled) clearNotice(context)
    }
    @Synchronized fun invalidate() { scheduledAt = null; retryAt = null }
    fun clearNotice(context: Context) { context.getSystemService(NotificationManager::class.java).cancel(NOTICE) }
    fun activationNotice(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL,"Plánování záznamu",NotificationManager.IMPORTANCE_DEFAULT))
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context,Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val open = PendingIntent.getForegroundService(context,82,Intent(context,ReplayService::class.java).setAction(ReplayService.ARM_SCHEDULE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        manager.notify(NOTICE,NotificationCompat.Builder(context,CHANNEL).setSmallIcon(R.drawable.ic_replay)
            .setContentTitle("AudioReplay · Aktivujte plán")
            .setContentText("Automatický pokus o spuštění nevyšel. Klepnutím plán aktivujete.")
            .setContentIntent(open).setAutoCancel(true).setOnlyAlertOnce(true).build())
    }
}

class ScheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context,intent: Intent) {
        val result = goAsync()
        val g = context.graph
        g.scope.launch {
            try {
                g.scheduleReady.await()
                val config = g.schedules.value
                ScheduleAlarms.invalidate(); ScheduleAlarms.refresh(context,config)
                if (!config.enabled) return@launch
                val now = Instant.now()
                val decision = ScheduleClock.evaluate(config,now,ZoneId.systemDefault())
                val today = now.atZone(ZoneId.systemDefault()).toLocalDate()
                val service = ReplayService.instance
                if (service != null && g.state.value.planArmed) service.onScheduledAlarm()
                else if (decision.record && config.manualPauseDate != today) {
                    try {
                        ContextCompat.startForegroundService(context,Intent(context,ReplayService::class.java).setAction(ReplayService.ARM_SCHEDULE))
                    } catch (e: Exception) {
                        ScheduleAlarms.activationNotice(context)
                        ScheduleAlarms.refresh(context,config)
                        g.message("Automatické obnovení mikrofonu čeká na další pokus: ${e.localizedMessage}")
                    }
                } else if (intent.action != "cz.audioreplay.SCHEDULE_BOUNDARY" && intent.action != "cz.audioreplay.SCHEDULE_RECOVERY")
                    ScheduleAlarms.activationNotice(context)
            } catch (e: Exception) { g.message("Plánování: ${e.localizedMessage}") }
            finally { result.finish() }
        }
    }
}
