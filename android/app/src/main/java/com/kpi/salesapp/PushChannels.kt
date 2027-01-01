package com.kpi.salesapp

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build

object PushChannels {
    const val OPEN = "sup_open_v2"
    const val CLOSE = "sup_close_v2"
    const val SOS = "sos_v1"
    const val VOICE = "voice_v1"; const val MISSING = "missing_v1"; const val UPDATE = "update_v1"; const val REMIND = "remind_v1"

    private var player: android.media.MediaPlayer? = null

    // Tự phát âm thanh bằng MediaPlayer: kêu hết file, không bị chạm màn hình cắt ngang
    fun play(ctx: Context, raw: Int) {
        try {
            player?.release()
            player = null
            val afd = ctx.resources.openRawResourceFd(raw)
            val p = android.media.MediaPlayer()
            p.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            )
            p.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            afd.close()
            p.setOnCompletionListener { it.release(); if (player === it) player = null }
            p.setWakeMode(ctx.applicationContext, android.os.PowerManager.PARTIAL_WAKE_LOCK)
            p.prepare()
            p.start()
            player = p
        } catch (e: Exception) { }
    }

    fun playFd(ctx: Context, afd: android.content.res.AssetFileDescriptor) { try { player?.release(); player = null; val p = android.media.MediaPlayer(); p.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()); p.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length); afd.close(); p.setOnCompletionListener { it.release(); if (player === it) player = null }; p.setWakeMode(ctx.applicationContext, android.os.PowerManager.PARTIAL_WAKE_LOCK); p.prepare(); p.start(); player = p } catch (e: Exception) { } }; fun soundUri(ctx: Context, raw: Int): Uri =
        Uri.parse("android.resource://${ctx.packageName}/$raw")

    // Tạo kênh thông báo (an toàn khi gọi nhiều lần). Âm thanh của kênh chỉ đặt được 1 lần,
    // muốn đổi âm thì đổi ID (vd. sup_open_v2).
    fun ensure(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val attr = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        fun ch(id: String, name: String, raw: Int) {
            val c = NotificationChannel(id, name, NotificationManager.IMPORTANCE_HIGH)
            c.setSound(null, null)   // im lặng: âm thanh do app tự phát bằng MediaPlayer
            c.enableVibration(true)
            c.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            nm.createNotificationChannel(c)
        }
        nm.deleteNotificationChannel("sup_open_v1")
        nm.deleteNotificationChannel("sup_close_v1")
        ch(OPEN, "Báo cáo tồn đầu ca", R.raw.sup_ton_dau_ca)
        ch(CLOSE, "Báo cáo tồn cuối ca", R.raw.sup_ton_cuoi)
        val sos = NotificationChannel(SOS, "Báo động khẩn cấp", NotificationManager.IMPORTANCE_HIGH)
        sos.setSound(null, null)
        sos.enableVibration(true)
        sos.vibrationPattern = longArrayOf(0, 800, 400, 800, 400, 800)
        sos.setBypassDnd(true)
        sos.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        nm.createNotificationChannel(sos)

        val missing = NotificationChannel(MISSING, "Cảnh báo mất liên lạc", NotificationManager.IMPORTANCE_HIGH)
        missing.setSound(null, null)   // âm thanh do app tự phát bằng MediaPlayer (giống các loại khác)
        missing.enableVibration(true)
        missing.vibrationPattern = longArrayOf(0, 500, 200, 500)
        missing.setBypassDnd(true)   // cũng cần vượt DND vì đây là tình huống khẩn
        missing.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        nm.createNotificationChannel(missing); ch(UPDATE, "Cập nhật ứng dụng", 0); val rm = NotificationChannel(REMIND, "Nhắc nhập tồn / kết ca", NotificationManager.IMPORTANCE_HIGH); rm.setSound(null, null); rm.enableVibration(true); rm.setBypassDnd(true); rm.lockscreenVisibility = Notification.VISIBILITY_PUBLIC; nm.createNotificationChannel(rm); val vc = NotificationChannel(VOICE, "Bộ đàm", NotificationManager.IMPORTANCE_HIGH); vc.setSound(null, null); vc.enableVibration(true); vc.setBypassDnd(true); vc.lockscreenVisibility = Notification.VISIBILITY_PUBLIC; nm.createNotificationChannel(vc)
    }
}
