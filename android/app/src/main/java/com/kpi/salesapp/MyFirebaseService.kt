package com.kpi.salesapp

import android.Manifest
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import me.leolin.shortcutbadger.ShortcutBadger

// Nhận thông báo đẩy FCM kể cả khi app đã đóng / tắt màn hình.
// Server gửi tin "data-only" nên hàm onMessageReceived luôn chạy và tự hiện thông báo kèm âm thanh riêng.
// Tránh phát 2 lần khi cả thông báo đẩy và màn hình web cùng báo
object LockSound {
    private var lastName = ""
    private var lastAt = 0L

    @Synchronized
    fun shouldPlay(name: String): Boolean {
        val now = android.os.SystemClock.elapsedRealtime()
        if (name == lastName && now - lastAt < 60_000L) return false
        lastName = name
        lastAt = now
        return true
    }
}

class MyFirebaseService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        // Token mới sẽ được gửi lên server ở lần mở app kế tiếp (MainActivity.registerPushToken)
        getSharedPreferences("session", MODE_PRIVATE).edit().putString("fcmToken", token).apply()
    }

    override fun onMessageReceived(msg: RemoteMessage) {
        val d = msg.data
        val type = d["type"] ?: "open"

        if (type == "locreq") {
            requestLocationNow()
            return
        }
        val title = d["title"] ?: msg.notification?.title ?: "KPI Bán Hàng"
        val body = d["body"] ?: msg.notification?.body ?: ""

        PushChannels.ensure(this)
                if (type == "remind") {
            RemindAck.send(this, d["rid"] ?: "", "received")
            ContextCompat.startForegroundService(
                this,
                Intent(this, RemindService::class.java)
                    .putExtra("title", title)
                    .putExtra("body", body)
                    .putExtra("kind", d["kind"] ?: "open")
                    .putExtra("rid", d["rid"] ?: "")
            )
            return
        }
        if (type == "voice") { ContextCompat.startForegroundService(this, Intent(this, VoiceService::class.java).putExtra("vid", d["vid"] ?: "").putExtra("title", title).putExtra("body", body)); return }; if (type == "update") { showUpdateNotif(title, body, d["code"]); return }
        if (type == "sos") {
            requestLocationNow()
            ContextCompat.startForegroundService(
                this,
                Intent(this, SosService::class.java).putExtra("title", title).putExtra("body", body)
            )
            return
        }
        val isClose = type == "close"
        val lioId = resources.getIdentifier("lio", "raw", packageName)
        val channel = when {
            type == "missing" -> PushChannels.MISSING
            isClose -> PushChannels.CLOSE
            else -> PushChannels.OPEN
        }
        val raw = when {
            type == "missing" && lioId != 0 -> lioId
            type == "missing" -> R.raw.sup_ton_cuoi
            type == "anom" && lioId != 0 -> lioId
            isClose || type == "anom" -> R.raw.sup_ton_cuoi
            else -> R.raw.sup_ton_dau_ca
        }

        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return

        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra("openView", d["openView"] ?: (if (type == "anom") "history" else if (isClose || type == "open") "report" else ""))
            .putExtra("openStore", d["openStore"] ?: "")
            .putExtra("openMode", d["openMode"] ?: (if (isClose) "close" else if (type == "open") "open" else ""))
        val pi = PendingIntent.getActivity(
            this, (System.currentTimeMillis() and 0x7fffffff).toInt(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val sp = getSharedPreferences("session", MODE_PRIVATE)
        val unread = sp.getInt("unread", 0) + 1

        val oldLines = (sp.getString("notif_lines", "") ?: "")
            .split("\u0001").filter { it.isNotBlank() }.toMutableList()
        oldLines.add(body)
        while (oldLines.size > 5) oldLines.removeAt(0)

        sp.edit()
            .putInt("unread", unread)
            .putString("notif_lines", oldLines.joinToString("\u0001"))
            .apply()

        val inbox = NotificationCompat.InboxStyle()
            .setBigContentTitle("$title ($unread tin nhắn)")
        for (line in oldLines) inbox.addLine(line)

        val n = NotificationCompat.Builder(this, channel)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)   // nên thay bằng icon riêng (trắng, nền trong suốt)
            .setContentTitle(title)
            .setContentText("($unread tin nhắn) " + oldLines.lastOrNull().orEmpty())
            .setStyle(inbox)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setSound(null)
            .setDefaults(NotificationCompat.DEFAULT_VIBRATE)
            .setAutoCancel(true)
            .setNumber(unread)
            .setBadgeIconType(NotificationCompat.BADGE_ICON_SMALL)
            .setContentIntent(pi)
            .build()

        NotificationManagerCompat.from(this).notify(NOTIF_ID, n)
        ShortcutBadger.applyCount(this, unread)
        if (type == "lock" || type == "unlock") {
            val name = if (type == "lock") "phongtoa" else "gophongtoa"
            val soundId = resources.getIdentifier(name, "raw", packageName)
            if (soundId != 0 && LockSound.shouldPlay(name)) PushChannels.play(this, soundId)
            return
        }
        PushChannels.play(this, raw)
    }
    // Thông báo có phiên bản mới: hiện riêng, phát giọng nói update_moi.mp3
    private fun showUpdateNotif(title: String, body: String, code: String?) {
        val cur = try {
            androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(packageManager.getPackageInfo(packageName, 0))
        } catch (e: Exception) { 0L }
        val newCode = code?.toLongOrNull() ?: 0L
        if (newCode in 1..cur) return   // máy đã ở bản mới rồi thì không báo
        if (newCode > 0) getSharedPreferences("session", MODE_PRIVATE).edit().putLong("latestCode", newCode).apply()
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val pi = PendingIntent.getActivity(
            this, 4001,
            Intent(this, LoginActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(this, PushChannels.UPDATE)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setSound(null)
            .setDefaults(NotificationCompat.DEFAULT_VIBRATE)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .setNumber(1)
            .setBadgeIconType(NotificationCompat.BADGE_ICON_SMALL)
            .build()
        NotificationManagerCompat.from(this).notify(UPDATE_NOTIF_ID, n)
        ShortcutBadger.applyCount(this, getSharedPreferences("session", MODE_PRIVATE).getInt("unread", 0) + 1)
        @Suppress("DEPRECATION")
        getSystemService(android.os.PowerManager::class.java)
            .newWakeLock(android.os.PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
                android.os.PowerManager.ACQUIRE_CAUSES_WAKEUP, "kpi:update")
            .acquire(5000L)
        val raw = resources.getIdentifier("update_moi", "raw", packageName)
        if (raw != 0) PushChannels.play(this, raw)
    }
    private fun requestLocationNow() {
        if (SessionManager.getIdToken(this) == null) return
        try {
            ContextCompat.startForegroundService(
                this,
                Intent(this, LocationService::class.java).setAction(LocationService.ACTION_PING)
            )
        } catch (e: Exception) {
            // Android 12+ có thể chặn start foreground service từ nền; bỏ qua
            android.util.Log.w("MyFirebaseService", "Không khởi động được LocationService từ locreq: ${e.message}")
        }
    }

    companion object {
        private const val NOTIF_ID = 2001; private const val UPDATE_NOTIF_ID = 2002
    }
}
