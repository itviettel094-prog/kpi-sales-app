package com.kpi.salesapp

import android.content.Context
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject
import kotlin.coroutines.resume

// Báo lên server: máy này đã nhận / đã đổ chuông lệnh nhắc (state = "received" | "rang")
object RemindAck {
    fun send(ctx: Context, rid: String, state: String) {
        if (rid.isEmpty()) return
        val app = ctx.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val url = app.getString(R.string.exec_url)
                val params = JSONObject().put("id", rid).put("state", state)
                var res = ApiClient.call(url, "remindAck", SessionManager.getIdToken(app), params)
                if (res.optString("error").startsWith("Phiên đăng nhập")) {
                    val t = silentToken(app)
                    if (t != null) {
                        SessionManager.saveLogin(app, t, SessionManager.getEmail(app) ?: "")
                        ApiClient.call(url, "remindAck", t, params)
                    }
                }
            } catch (e: Exception) { }
        }
    }

    private suspend fun silentToken(ctx: Context): String? = suspendCancellableCoroutine { cont ->
        try {
            val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                .requestIdToken(ctx.getString(R.string.web_client_id)).requestEmail().build()
            GoogleSignIn.getClient(ctx, gso).silentSignIn()
                .addOnSuccessListener { cont.resume(it.idToken) }
                .addOnFailureListener { cont.resume(null) }
        } catch (e: Exception) { cont.resume(null) }
    }
}
