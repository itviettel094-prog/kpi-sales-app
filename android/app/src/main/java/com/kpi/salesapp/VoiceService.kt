package com.kpi.salesapp

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Base64
import androidx.core.app.NotificationCompat
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.File
import kotlin.coroutines.resume

// Gọi API có tự làm mới token (dùng cho service chạy nền)
object VoiceApi {
    suspend fun call(ctx: Context, action: String, params: JSONObject): JSONObject {
        val app = ctx.applicationContext
        val url = app.getString(R.string.exec_url)
        var res = ApiClient.call(url, action, SessionManager.getIdToken(app), params)
        if (res.optString("error").startsWith("Phiên đăng nhập")) {
            val t = silentToken(app)
            if (t != null) {
                SessionManager.saveLogin(app, t, SessionManager.getEmail(app) ?: "")
                res = ApiClient.call(url, action, t, params)
            }
        }
        return res
    }

    // state: "received" | "played"
    fun ack(ctx: Context, id: String, state: String) {
        if (id.isEmpty()) return
        val app = ctx.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try { call(app, "voiceAck", JSONObject().put("id", id).put("state", state)) } catch (e: Exception) { }
        }
    }

    fun tempFile(ctx: Context, b64: String, mime: String, id: String): File {
        val ext = when {
            mime.contains("webm") -> ".webm"
            mime.contains("ogg") -> ".ogg"
            mime.contains("mpeg") -> ".mp3"
            mime.contains("3gpp") -> ".3gp"
            else -> ".m4a"
        }
        val f = File(ctx.cacheDir, "ptt_in_$id$ext")
        f.writeBytes(Base64.decode(b64, Base64.DEFAULT))
        return f
    }

    private suspend fun silentToken(ctx: Context): String? = suspendCancellableCoroutine { cont ->
        try {
            val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                .requestIdToken(ctx.getString(R.string.web_client_id)).requestEmail().build()
            GoogleSignIn.getClient(ctx, gso).silentSignIn()
                .addOnSuccessListener { if (cont.isActive) cont.resume(it.idToken) }
                .addOnFailureListener { if (cont.isActive) cont.resume(null) }
        } catch (e: Exception) { if (cont.isActive) cont.resume(null) }
    }
}

// Bấm "Nghe lại" trong app (phát bình thường, không ép âm lượng)
object VoicePlayer {
    private var p: MediaPlayer? = null

    fun stop() {
        try { p?.stop() } catch (e: Exception) { }
        p?.release(); p = null
    }

    fun playB64(ctx: Context, b64: String, mime: String, id: String) {
        try {
            stop()
            val f = VoiceApi.tempFile(ctx, b64, mime, id)
            val mp = MediaPlayer()
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            mp.setDataSource(f.absolutePath)
            mp.setOnCompletionListener {
                it.release(); if (p === it) p = null
                f.delete()
                VoiceApi.ack(ctx, id, "played")
            }
            mp.prepare(); mp.start()
            p = mp
        } catch (e: Exception) { }
    }
}

// Nhận tin thoại từ FCM: tải về và tự phát to bằng luồng BÁO THỨC (kêu cả khi tắt màn hình)
// Nhiều tin đến liên tiếp thì xếp hàng phát lần lượt.
class VoiceService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val lock = Mutex()
    private var pending = 0
    private var player: MediaPlayer? = null
    private var am: AudioManager? = null
    private var oldVol = -1

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }

        val vid = intent?.getStringExtra("vid") ?: ""
        val title = intent?.getStringExtra("title") ?: "🎙️ Bộ đàm"
        val body = intent?.getStringExtra("body") ?: ""
        PushChannels.ensure(this)

        val fl = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val openPi = PendingIntent.getActivity(
            this, 6001,
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), fl)
        val stopPi = PendingIntent.getService(
            this, 6002, Intent(this, VoiceService::class.java).setAction(ACTION_STOP), fl)

        val n = NotificationCompat.Builder(this, PushChannels.VOICE)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setContentIntent(openPi)
            .addAction(0, "TẮT", stopPi)
            .build()
        try {
            if (Build.VERSION.SDK_INT >= 29)
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            else startForeground(NOTIF_ID, n)
        } catch (e: Exception) { stopSelf(); return START_NOT_STICKY }

        if (vid.isEmpty()) { stopSelf(); return START_NOT_STICKY }

        pending++
        scope.launch {
            try { lock.withLock { playOne(vid) } } catch (e: Exception) { }
            pending--
            if (pending <= 0) stopSelf()
        }
        return START_NOT_STICKY
    }

    private suspend fun playOne(vid: String) {
        val res = VoiceApi.call(this, "getVoice", JSONObject().put("id", vid))   // server tự ghi nhận "đã nhận"
        if (!res.optBoolean("ok")) return
        val b64 = res.optString("b64")
        if (b64.isEmpty()) return
        val mime = res.optString("mime", "audio/mp4")
        val file = withContext(Dispatchers.IO) { VoiceApi.tempFile(this@VoiceService, b64, mime, vid) }

        try {
            am = getSystemService(AUDIO_SERVICE) as AudioManager
            try {
                if (oldVol < 0) oldVol = am!!.getStreamVolume(AudioManager.STREAM_ALARM)
                am!!.setStreamVolume(AudioManager.STREAM_ALARM, am!!.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
            } catch (e: Exception) { }

            suspendCancellableCoroutine<Unit> { cont ->
                val p = MediaPlayer()
                player = p
                p.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                p.setDataSource(file.absolutePath)
                p.setWakeMode(applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
                p.setOnCompletionListener { if (cont.isActive) cont.resume(Unit) }
                p.setOnErrorListener { _, _, _ -> if (cont.isActive) cont.resume(Unit); true }
                p.prepare()
                p.start()
                cont.invokeOnCancellation { try { p.stop() } catch (e: Exception) { } }
            }
            VoiceApi.ack(this, vid, "played")
        } finally {
            try { player?.release() } catch (e: Exception) { }
            player = null
            file.delete()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        try { player?.stop() } catch (e: Exception) { }
        player?.release(); player = null
        try { if (oldVol >= 0) am?.setStreamVolume(AudioManager.STREAM_ALARM, oldVol, 0) } catch (e: Exception) { }
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.kpi.salesapp.VOICE_STOP"
        private const val NOTIF_ID = 3003
    }
}
