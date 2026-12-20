package com.kpi.salesapp

import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat

// Phát giọng nhắc (nhập Tồn đầu / kết thúc ca) qua luồng BÁO THỨC, ép âm lượng tối đa,
// kêu cả khi tắt màn hình / im lặng / rung. Phát REPEAT lần rồi tự dừng.
class RemindService : Service() {

    private var player: MediaPlayer? = null
    private var am: AudioManager? = null
    private var oldVol = -1
    private var plays = 0
    private var rid = ""
    private var wl: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }

        val title = intent?.getStringExtra("title") ?: "⏰ Nhắc nhở"
        val body = intent?.getStringExtra("body") ?: ""
        val kind = intent?.getStringExtra("kind") ?: "open"
        rid = intent?.getStringExtra("rid") ?: ""
        PushChannels.ensure(this)

        val fl = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val openPi = PendingIntent.getActivity(
            this, 5001,
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra("openView", "stock"), fl)
        val stopPi = PendingIntent.getService(
            this, 5002, Intent(this, RemindService::class.java).setAction(ACTION_STOP), fl)

        val n = NotificationCompat.Builder(this, PushChannels.REMIND)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setFullScreenIntent(openPi, true)
            .setContentIntent(openPi)
            .addAction(0, "TẮT", stopPi)
            .build()

        try {
            if (Build.VERSION.SDK_INT >= 29)
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            else startForeground(NOTIF_ID, n)
        } catch (e: Exception) { stopSelf(); return START_NOT_STICKY }

        try {
            @Suppress("DEPRECATION")
            wl = (getSystemService(POWER_SERVICE) as PowerManager).newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "kpi:remind")
            wl?.acquire(8000L)
        } catch (e: Exception) { }

        plays = 0
        startSound(kind)
        return START_NOT_STICKY
    }

    private fun startSound(kind: String) {
        try {
            am = getSystemService(AUDIO_SERVICE) as AudioManager
            try {
                if (oldVol < 0) oldVol = am!!.getStreamVolume(AudioManager.STREAM_ALARM)
                am!!.setStreamVolume(AudioManager.STREAM_ALARM, am!!.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
            } catch (e: Exception) { }

            val name = if (kind == "close") "ketthuccalamviec" else "yeucaunhaptondauca"
            val id = resources.getIdentifier(name, "raw", packageName)
            if (id == 0) { stopSelf(); return }

            player?.release()
            val afd = resources.openRawResourceFd(id)
            val p = MediaPlayer()
            p.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            p.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            afd.close()
            p.setWakeMode(applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
            p.setOnCompletionListener { mp ->
                plays++
                if (plays < REPEAT) {
                    try { mp.seekTo(0); mp.start() } catch (e: Exception) { stopSelf() }
                } else stopSelf()
            }
            p.prepare()
            p.start()
            player = p
            RemindAck.send(this, rid, "rang")
        } catch (e: Exception) { stopSelf() }
    }

    override fun onDestroy() {
        try { player?.stop() } catch (e: Exception) { }
        player?.release()
        player = null
        try { if (oldVol >= 0) am?.setStreamVolume(AudioManager.STREAM_ALARM, oldVol, 0) } catch (e: Exception) { }
        try { if (wl?.isHeld == true) wl?.release() } catch (e: Exception) { }
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.kpi.salesapp.REMIND_STOP"
        private const val NOTIF_ID = 3002
        private const val REPEAT = 2   // số lần phát lại, đổi tuỳ ý
    }
}
