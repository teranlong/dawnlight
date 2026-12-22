package com.dawnlight.smartalarm.phone

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.dawnlight.smartalarm.sync.BackupPlanner
import com.dawnlight.smartalarm.sync.RingEvent
import com.dawnlight.smartalarm.sync.RingStatus

/** Arms the single next phone backup alarm. */
object Backup {
    const val EXTRA_ID = "alarm_id"
    const val EXTRA_DATE = "date"

    fun next(data: PhoneData, now: Long = System.currentTimeMillis()) =
        BackupPlanner.next(data.alarms, data.synced, data.events, now)

    fun reschedule(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java)
        val backup = next(PhoneStore.get(context).current)
        val intent = Intent(context, BackupReceiver::class.java)
            .putExtra(EXTRA_ID, backup?.alarmId ?: 0).putExtra(EXTRA_DATE, backup?.date.orEmpty())
        val pi = PendingIntent.getBroadcast(context, 1, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        if (backup == null) {
            am.cancel(pi)
            return
        }
        val show = PendingIntent.getActivity(context, 2, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        try {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(backup.at, show), pi)
        } catch (e: SecurityException) {
            Log.e("Backup", "Exact alarms refused", e)
        }
    }
}

class BackupReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        ContextCompat.startForegroundService(context, Intent(context, BackupRingService::class.java).putExtras(intent))
        Backup.reschedule(context)
    }
}

class RearmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Backup.reschedule(context)
    }
}

class BackupRingService : Service() {
    private var player: MediaPlayer? = null
    private val handler = Handler(Looper.getMainLooper())
    private var step = 0
    private var alarmId = 0
    private var date = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISMISS -> {
                record(RingStatus.DISMISSED, 0L)
                stopSelf()
            }
            ACTION_SNOOZE -> {
                // The planner adds its grace period to a snooze, so take it off here.
                record(RingStatus.SNOOZED, System.currentTimeMillis() + SNOOZE_MILLIS - BackupPlanner.GRACE_MILLIS)
                stopSelf()
            }
            else -> {
                if (active != null) return START_NOT_STICKY
                alarmId = intent?.getIntExtra(Backup.EXTRA_ID, 0) ?: 0
                date = intent?.getStringExtra(Backup.EXTRA_DATE).orEmpty()
                active = this
                ServiceCompat.startForeground(this, 1, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
                ring()
            }
        }
        return START_NOT_STICKY
    }

    private fun record(status: RingStatus, until: Long) {
        val event = RingEvent(alarmId, date, status, System.currentTimeMillis(), until)
        PhoneStore.get(this).update { it.copy(phoneEvents = (it.phoneEvents + event).takeLast(20)) }
        Backup.reschedule(this)
    }

    private fun ring() {
        val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
        player = try {
            MediaPlayer().apply {
                setAudioAttributes(attributes)
                setDataSource(this@BackupRingService, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM))
                isLooping = true
                setVolume(0.1f, 0.1f)
                prepare()
                start()
            }
        } catch (e: Exception) {
            Log.w("BackupRing", "No alarm sound, vibration only", e)
            null
        }
        getSystemService(Vibrator::class.java).vibrate(
            VibrationEffect.createWaveform(longArrayOf(0, 500, 500), 0),
            VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM),
        )
        handler.post(object : Runnable {
            override fun run() {
                step++
                val volume = (step / 6f).coerceAtMost(1f)
                player?.setVolume(volume, volume)
                if (step < 6) handler.postDelayed(this, 5_000)
            }
        })
        handler.postDelayed({ stopSelf() }, MAX_RING_MILLIS)
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Backup alarm", NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null) },
        )
        val full = PendingIntent.getActivity(this, 3, Intent(this, BackupRingActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        fun action(code: Int, name: String) = PendingIntent.getService(
            this, code, Intent(this, BackupRingService::class.java).setAction(name), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle("Wake up: backup alarm")
            .setContentText("Your watch alarm was not dismissed")
            .setCategory(Notification.CATEGORY_ALARM)
            .setFullScreenIntent(full, true)
            .setContentIntent(full)
            .setOngoing(true)
            .setLocalOnly(true)
            .addAction(Notification.Action.Builder(null, "Snooze", action(4, ACTION_SNOOZE)).build())
            .addAction(Notification.Action.Builder(null, "Dismiss", action(5, ACTION_DISMISS)).build())
            .build()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        player?.release()
        player = null
        getSystemService(Vibrator::class.java).cancel()
        active = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_DISMISS = "dismiss"
        const val ACTION_SNOOZE = "snooze"
        private const val CHANNEL = "backup"
        private const val SNOOZE_MILLIS = 9 * 60_000L
        private const val MAX_RING_MILLIS = 10 * 60_000L

        @Volatile private var active: BackupRingService? = null

        fun stopIfDismissed(dismissed: List<RingEvent>) {
            val ringing = active ?: return
            if (dismissed.any { it.alarmId == ringing.alarmId && it.date == ringing.date }) ringing.stopSelf()
        }
    }
}
