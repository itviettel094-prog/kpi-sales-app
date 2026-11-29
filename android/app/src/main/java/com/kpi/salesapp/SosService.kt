package com.kpi.salesapp

import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject
import kotlin.coroutines.resume

// Phát chuông khẩn cấp qua luồng BÁO THỨC: vẫn kêu khi máy im lặng / rung, tự bật to hết cỡ
class SosService : Service() {

    private var player: MediaPlayer? = null
    private var am: AudioManager? = null
    private var oldVol = -1
    private val handler = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    // Báo trạng thái chuông lên server: "ringing" hoặc "stopped"
    private fun reportRing(state: String) {
        val ctx = applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val url = ctx.getString(R.string.exec_url)
                val params = JSONObject().put("state", state)
                var res = ApiClient.call(url, "sosRing", SessionManager.getIdToken(ctx), params)
                if (res.optString("error").startsWith("Phiên đăng nhập")) {
                    val t = silentToken(ctx)
                    if (t != null) {
                        SessionManager.saveLogin(ctx, t, SessionManager.getEmail(ctx) ?: "")
                        res = ApiClient.call(url, "sosRing", t, params)
                    }
                }
            } catch (e: Exception) { }
        }
    }

    // Token Google chỉ sống ~1 giờ nên làm mới ngầm khi token đã lưu bị hết hạn
    private suspend fun silentToken(ctx: android.content.Context): String? =
        suspendCancellableCoroutine { cont ->
            try {
                val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                    .requestIdToken(ctx.getString(R.string.web_client_id))
                    .requestEmail().build()
                GoogleSignIn.getClient(ctx, gso).silentSignIn()
                    .addOnSuccessListener { cont.resume(it.idToken) }
                    .addOnFailureListener { cont.resume(null) }
            } catch (e: Exception) { cont.resume(null) }
        }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }

        val title = intent?.getStringExtra("title") ?: "🚨 KHẨN CẤP"
        val body = intent?.getStringExtra("body") ?: "Liên hệ admin ngay!"
        PushChannels.ensure(this)

        val flagsPi = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val stopPi = PendingIntent.getService(
            this, 1, Intent(this, SosService::class.java).setAction(ACTION_STOP), flagsPi)
        val openPi = PendingIntent.getActivity(
            this, 2,
            Intent(this, LoginActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), flagsPi)

        val n = NotificationCompat.Builder(this, PushChannels.SOS)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setFullScreenIntent(openPi, true)
            .setContentIntent(openPi)
            .addAction(0, "TẮT CHUÔNG", stopPi)
            .build()

        if (Build.VERSION.SDK_INT >= 29)
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        else startForeground(NOTIF_ID, n)

        startAlarm()
        reportRing("ringing")
        handler.removeCallbacksAndMessages(null)
        // Không tự động tắt — chuông kêu liên tục cho đến khi người dùng bấm "TẮT CHUÔNG"
        return START_NOT_STICKY
    }

    private fun startAlarm() {
        try {
            am = getSystemService(AUDIO_SERVICE) as AudioManager
            try {
                if (oldVol < 0) oldVol = am!!.getStreamVolume(AudioManager.STREAM_ALARM)
                am!!.setStreamVolume(AudioManager.STREAM_ALARM, am!!.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
            } catch (e: Exception) { }

            player?.release()
            var id = resources.getIdentifier("sos", "raw", packageName)
            if (id == 0) id = resources.getIdentifier("lio", "raw", packageName)
            if (id == 0) id = R.raw.sup_ton_cuoi

            val afd = resources.openRawResourceFd(id)
            val p = MediaPlayer()
            p.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            p.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            afd.close()
            // Không dùng p.isLooping = true: với một số file mp3/m4a (VBR) và một số dòng máy,
            // MediaPlayer lặp nội bộ không đáng tin cậy — phát hết file rồi dừng im lặng.
            // Tự bắt sự kiện phát xong rồi seek về đầu và phát lại để đảm bảo kêu liên tục mãi.
            p.setOnCompletionListener { mp ->
                try {
                    mp.seekTo(0)
                    mp.start()
                } catch (e: Exception) { }
            }
            p.prepare()
            p.start()
            player = p
        } catch (e: Exception) { }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        reportRing("stopped")
        try { player?.stop() } catch (e: Exception) { }
        player?.release()
        player = null
        try { if (oldVol >= 0) am?.setStreamVolume(AudioManager.STREAM_ALARM, oldVol, 0) } catch (e: Exception) { }
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.kpi.salesapp.SOS_STOP"
        private const val NOTIF_ID = 3001
    }
}
