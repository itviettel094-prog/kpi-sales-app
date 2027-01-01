package com.kpi.salesapp

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.Toast
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInClient
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ResolvableApiException
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.LocationSettingsRequest
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import me.leolin.shortcutbadger.ShortcutBadger
import org.json.JSONObject
import kotlin.coroutines.resume

// Đoạn JS này được chèn vào index.html để thay thế google.script.run (chỉ chạy được trong Apps Script)
private const val SHIM_JS = """
(function () {
  var pending = {}, seq = 0;
  // Trong app: không cho trang tự phát/mở khoá Audio (tránh ngắt tiếng thông báo). Âm thanh do AndroidBridge.playNativeSound phát.
  window.Audio = function () {
    return { play: function () { return Promise.resolve(); }, pause: function () {}, load: function () {},
             muted: false, paused: true, currentTime: 0, preload: 'auto', onended: null, onerror: null };
  };
  window.__nativeResult = function (id, json) {
    var cb = pending[id]; if (!cb) return; delete pending[id];
    cb(JSON.parse(json));
  };
  function nativeCall(action, params) {
    return new Promise(function (resolve) {
      var id = ++seq; pending[id] = resolve;
      AndroidBridge.call(id, action, JSON.stringify(params || {}));
    });
  }
  var D = 'direct', V = 'data';
  var API = { getAppUpdate: ['getAppUpdate', D, function (a) { return {}; }],
    getInitData:        ['getInitData', V, function (a) { return { date: a[0] }; }],
    getSalesUsed:       ['getSalesUsed', V, function (a) { return { date: a[0] }; }],
    getStockBundle:     ['getStockBundle', V, function (a) { return { date: a[0] }; }],
    getHistoryBundle:   ['getHistoryBundle', V, function (a) { return {}; }],
    getStockHistory:    ['getStockHistory', V, function (a) { return {}; }],
    getPresence:        ['getPresence', V, function (a) { return {}; }],
    getStoreInfo:       ['getStoreInfo', V, function (a) { return {}; }],
    addNewStore:        ['addNewStore', V, function (a) { return { name: a[0] }; }],
    addNewProduct:      ['addNewProduct', V, function (a) { return { name: a[0] }; }],
    updateSales:        ['updateSales', V, function (a) { return { rowIndex: a[0], rec: a[1] }; }],
    deleteSales:        ['deleteSales', V, function (a) { return { rowIndex: a[0] }; }],
    updateStock:        ['updateStock', V, function (a) { return { rowIndex: a[0], rec: a[1] }; }],
    deleteStock:        ['deleteStock', V, function (a) { return { rowIndex: a[0] }; }],
    submitSalesBatch:   ['submitSalesBatch', D, function (a) { return a[0]; }],
    submitStockBatch:   ['submitStockBatch', D, function (a) { return a[0]; }],
    adminSetDelay:      ['adminSetDelay', D, function (a) { return { minutes: a[0] }; }],
    adminSetSalesAllowedEmails: ['adminSetSalesAllowedEmails', D, function (a) { return { text: a[0] }; }],
    adminGetSalesAllowedEmails: ['adminGetSalesAllowedEmails', D, function (a) { return {}; }],
    adminSetViewScope:  ['adminSetViewScope', D, function (a) { return { viewOwn: a[0], supOwn: a[1] }; }],
    adminSetSupLinkVisible: ['adminSetSupLinkVisible', D, function (a) { return { on: a[0] }; }],
    adminSetSupSlideVisible: ['adminSetSupSlideVisible', D, function (a) { return { on: a[0] }; }],
    adminSetSupOpenEnabled: ['adminSetSupOpenEnabled', D, function (a) { return { on: a[0] }; }],
    adminSetSupCloseEnabled: ['adminSetSupCloseEnabled', D, function (a) { return { on: a[0] }; }],
    adminSetReportVisibleToStaff: ['adminSetReportVisibleToStaff', D, function (a) { return { on: a[0] }; }],
    adminSetShowTonDauInClose: ['adminSetShowTonDauInClose', D, function (a) { return { on: a[0] }; }],
    adminSetSupEditEnabled: ['adminSetSupEditEnabled', D, function (a) { return { on: a[0] }; }],
    adminSetSchedule:   ['adminSetSchedule', D, function (a) { return { sched: a[0] }; }],
    adminRenameCatalog: ['adminRenameCatalog', D, function (a) { return { type: a[0], oldName: a[1], newName: a[2] }; }],
    adminDeleteCatalog: ['adminDeleteCatalog', D, function (a) { return { type: a[0], name: a[1] }; }],
    adminGetSyncStatus: ['adminGetSyncStatus', D, function (a) { return { date: a[0] }; }],
    adminSetStoreInfo:  ['adminSetStoreInfo', D, function (a) { return { store: a[0], info: a[1] }; }],
    adminSyncStore:     ['adminSyncStore', D, function (a) { return { date: a[0], store: a[1] }; }],
    adminDeleteSync:    ['adminDeleteSync', D, function (a) { return { date: a[0], store: a[1] }; }],
    saveShiftTime:      ['saveShiftTime', V, function (a) { return { store: a[0], from: a[1], to: a[2] }; }],
    adminSendSOS:       ['adminSendSOS', D, function (a) { return { message: a[0] }; }],
    adminRequestLocation: ['adminRequestLocation', D, function (a) { return { targetEmail: a[0] }; }],
    checkLocationRequest: ['checkLocationRequest', D, function (a) { return {}; }],
    webHeartbeat: ['heartbeat', D, function (a) { return { loc: a[0] }; }],
    adminSetMapVisible: ['adminSetMapVisible', D, function (a) { return { on: a[0] }; }],
    adminSetGpsRequired: ['adminSetGpsRequired', D, function (a) { return { on: a[0] }; }],
    adminSetMissingAlertEnabled: ['adminSetMissingAlertEnabled', D, function (a) { return { on: a[0] }; }],
    adminSetMissingAlertMin: ['adminSetMissingAlertMin', D, function (a) { return { minutes: a[0] }; }],
    adminSetMaxQuaLon: ['adminSetMaxQuaLon', D, function (a) { return { n: a[0] }; }],
    adminSetSosEnabled: ['adminSetSosEnabled', D, function (a) { return { on: a[0] }; }],
    adminSetPgSalesVisible: ['adminSetPgSalesVisible', D, function (a) { return { on: a[0] }; }],
    adminSetPgCloseEnabled: ['adminSetPgCloseEnabled', D, function (a) { return { on: a[0] }; }],
    adminSetSosSchedule: ['adminSetSosSchedule', D, function (a) { return { sched: a[0] }; }],
    adminGetSlSheets:   ['adminGetSlSheets', D, function (a) { return {}; }],
    adminRemind:        ['adminRemind', D, function (a) { return { kind: a[0], emails: a[1] }; }],
    adminGetRemindCandidates: ['adminGetRemindCandidates', D, function (a) { return { kind: a[0] }; }],     adminGetRemindStatus: ['adminGetRemindStatus', D, function (a) { return {}; }],
    adminGetDevices:    ['adminGetDevices', D, function (a) { return {}; }],
    logBlockedAttempt: ['logBlockedAttempt', D, function (a) { return a[0]; }],
    adminGetLocLog:     ['adminGetLocLog', D, function (a) { return { date: a[0] }; }], sendVoice: ['sendVoice', D, function (a) { return { b64: a[0], mime: a[1], dur: a[2], to: a[3] }; }], getVoice: ['getVoice', D, function (a) { return { id: a[0] }; }], checkVoice: ['checkVoice', D, function (a) { return { since: a[0] }; }], voiceAck: ['voiceAck', D, function (a) { return { id: a[0], state: a[1] }; }], getVoiceStatus: ['getVoiceStatus', D, function (a) { return { id: a[0] }; }], getVoiceContacts: ['getVoiceContacts', D, function (a) { return {}; }],
    adminSetPttEnabled: ['adminSetPttEnabled', D, function (a) { return { on: a[0] }; }],
    checkMyLock: ['checkMyLock', D, function (a) { return {}; }],
    adminGetSosTargets: ['adminGetSosTargets', D, function (a) { return {}; }],
    adminSendSOSTo: ['adminSendSOSTo', D, function (a) { return { emails: a[0], message: a[1] }; }],
    adminGetLockList: ['adminGetLockList', D, function (a) { return {}; }],
    adminSetLocked: ['adminSetLocked', D, function (a) { return { email: a[0], on: a[1] }; }],
    adminNhapHoList: ['adminNhapHoList', D, function (a) { return {}; }],
    adminNhapHoXem: ['adminNhapHoXem', D, function (a) { return { date: a[0], store: a[1] }; }],
    adminNhapHo: ['adminNhapHo', D, function (a) { return { p: a[0] }; }],
    getPublicHistory: ['getPublicHistory', D, function (a) { return { keys: a[0] }; }],
    adminGetAudit: ['adminGetAudit', D, function (a) { return {}; }], adminGetWriteList: ['adminGetWriteList', D, function (a) { return {}; }], adminSetWriteList: ['adminSetWriteList', D, function (a) { return { on: a[0], text: a[1], editText: a[2] }; }],
    adminSetSlLink: ['adminSetSlLink', D, function (a) { return { link: a[0] }; }],
    adminSetSlConfig:   ['adminSetSlConfig', D, function (a) { return { cfg: a[0] }; }],
    adminSyncAll:       ['adminSyncAll', D, function (a) { return { date: a[0], sheet: a[1] }; }],
    getSosMap:          ['getSosMap', V, function (a) { return {}; }],
    endSos:             ['endSos', D, function (a) { return {}; }],
    sendSOS:            ['sendSOS', D, function (a) {
      var loc = a[1] || null;
      var dev = a[2] || null;
      if (window.__nativeDevice) dev = Object.assign({}, dev, window.__nativeDevice);
      return { message: a[0], loc: loc, deviceInfo: dev, ipInfo: a[3] || null };
    }]
  };
  function run(name, args, ok, fail) {
    ok = ok || function () {};
    fail = fail || function (e) { console.error(e); };
    if (name === 'adminLogout') { ok('OK'); return; }
    if (name === 'requestAdminOtp' || name === 'verifyAdminOtp') {
      ok({ ok: false, error: 'Trong app, quyền admin được xác định theo email Google đã đăng nhập.' });
      return;
    }
    var spec = API[name];
    if (!spec) { fail(new Error('Chưa hỗ trợ trong app: ' + name)); return; }
    nativeCall(spec[0], spec[2](args)).then(function (res) {
      if (spec[1] === 'direct') ok(res);
      else if (res && res.ok) ok(res.data);
      else fail(new Error((res && res.error) || 'Lỗi không xác định'));
    });
  }
  function makeRunner(ok, fail) {
    return new Proxy({}, {
      get: function (t, name) {
        if (name === 'withSuccessHandler') return function (f) { return makeRunner(f, fail); };
        if (name === 'withFailureHandler') return function (f) { return makeRunner(ok, f); };
        return function () { run(name, Array.prototype.slice.call(arguments), ok, fail); };
      }
    });
  }
  window.google = { script: { run: makeRunner(null, null) } };
  window.addEventListener('load', function () {
    nativeCall('isAdmin', {}).then(function (r) {
      if (r && r.ok && r.isAdmin && typeof setAdmin === 'function') setAdmin(true, 'native');
    });
  });
})();
"""

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var execUrl: String
    private var mediaPlayer: MediaPlayer? = null
    private lateinit var googleClient: GoogleSignInClient
    private var idToken: String = ""
    private var tokenTime: Long = 0L

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        execUrl = getString(R.string.exec_url)
        idToken = SessionManager.getIdToken(this) ?: run { goLogin(); return }

        val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestIdToken(getString(R.string.web_client_id))
            .requestEmail()
            .build()
        googleClient = GoogleSignIn.getClient(this, gso)

        webView = WebView(this)
        webView.fitsSystemWindows = true
        webView.keepScreenOn = true   // giữ màn hình sáng khi đang mở app
        setContentView(webView)

        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.mediaPlaybackRequiresUserGesture = false   // cho phép phát tiếng không cần chạm

        webView.webViewClient = object : WebViewClient() {
            // Phục vụ file âm thanh nằm trong assets/sounds/ cho trang web trong app
            override fun shouldInterceptRequest(view: WebView?, request: android.webkit.WebResourceRequest?): android.webkit.WebResourceResponse? {
                val u = request?.url
                val path = u?.path
                if (u != null && u.host == "appassets.local" && path != null && path.startsWith("/sounds/")) {
                    // 1) tìm trong assets/sounds/  2) không có thì tìm trong res/raw (đổi "-" thành "_")
                    try {
                        return android.webkit.WebResourceResponse("audio/mpeg", null, assets.open(path.trimStart('/')))
                    } catch (e: Exception) { }
                    try {
                        val resName = path.removePrefix("/sounds/").substringBeforeLast('.').replace('-', '_')
                        val id = resources.getIdentifier(resName, "raw", packageName)
                        if (id != 0) return android.webkit.WebResourceResponse("audio/mpeg", null, resources.openRawResource(id))
                    } catch (e: Exception) { }
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                pageLoaded = true
                pendingJs?.let { js ->
                    pendingJs = null
                    webView.postDelayed({ webView.evaluateJavascript(js, null) }, 800)
                }
            }

            override fun shouldOverrideUrlLoading(view: WebView?, request: android.webkit.WebResourceRequest?): Boolean {
                val url = request?.url ?: return false
                if (url.host == "appassets.local") return false
                try { startActivity(Intent(Intent.ACTION_VIEW, url)) } catch (e: Exception) { }
                return true
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onGeolocationPermissionsShowPrompt(origin: String?, callback: android.webkit.GeolocationPermissions.Callback?) {
                callback?.invoke(origin, hasLocPerm(), false)
            }

            override fun onJsAlert(view: WebView?, url: String?, message: String?, result: JsResult): Boolean {
                AlertDialog.Builder(this@MainActivity).setMessage(message)
                    .setPositiveButton("OK") { _, _ -> result.confirm() }
                    .setOnCancelListener { result.cancel() }.show()
                return true
            }

            override fun onJsConfirm(view: WebView?, url: String?, message: String?, result: JsResult): Boolean {
                AlertDialog.Builder(this@MainActivity).setMessage(message)
                    .setPositiveButton("OK") { _, _ -> result.confirm() }
                    .setNegativeButton("Huỷ") { _, _ -> result.cancel() }
                    .setOnCancelListener { result.cancel() }.show()
                return true
            }

            override fun onJsPrompt(view: WebView?, url: String?, message: String?, defaultValue: String?, result: JsPromptResult): Boolean {
                val input = EditText(this@MainActivity)
                input.setText(defaultValue ?: "")
                AlertDialog.Builder(this@MainActivity).setMessage(message).setView(input)
                    .setPositiveButton("OK") { _, _ -> result.confirm(input.text.toString()) }
                    .setNegativeButton("Huỷ") { _, _ -> result.cancel() }
                    .setOnCancelListener { result.cancel() }.show()
                return true
            }
        }
        webView.addJavascriptInterface(Bridge(), "AndroidBridge")

        val deviceInfoJs = """
            window.__nativeDevice = {
              summary: ${JSONObject.quote(
                "Điện thoại | " + Build.MANUFACTURER + " " + Build.MODEL +
                " | Android " + Build.VERSION.RELEASE + " (SDK " + Build.VERSION.SDK_INT + ")"
            )},
              manufacturer: ${JSONObject.quote(Build.MANUFACTURER ?: "")},
              model: ${JSONObject.quote(Build.MODEL ?: "")},
              androidVersion: ${JSONObject.quote(Build.VERSION.RELEASE ?: "")}
            };
        """.trimIndent()

        val html = assets.open("index.html").bufferedReader().use { it.readText() }
            .replace("<script src=\"https://accounts.google.com/gsi/client\" async defer></script>", "")
            .replaceFirst("<head>", "<head><script>$SHIM_JS</script><script>$deviceInfoJs</script>")
        webView.loadDataWithBaseURL("https://appassets.local/", html, "text/html", "UTF-8", null)
        handleOpenIntent(intent)

        askLocationConsent()
        askBadgePermission()
        requestDndAccessIfNeeded()
    }
    // ===== MỞ ĐÚNG MÀN HÌNH KHI BẤM THÔNG BÁO =====
    private var pageLoaded = false
    private var pendingJs: String? = null

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleOpenIntent(intent)
    }

    private fun handleOpenIntent(i: Intent?) {
        if (i == null) return
        val view = i.getStringExtra("openView") ?: return
        if (view.isEmpty()) return
        val store = i.getStringExtra("openStore") ?: ""
        val mode = i.getStringExtra("openMode") ?: ""
        i.removeExtra("openView"); i.removeExtra("openStore"); i.removeExtra("openMode")
        val safeView = view.filter { it.isLetter() }
        var js = ""
        if (mode == "open" || mode == "close") js += "try{setReportMode('" + mode + "');}catch(e){}"
        if (store.isNotEmpty()) js += "reportStore=" + JSONObject.quote(store) + ";_rsKey='';"
        js = "try{openFromNotif('" + safeView + "'," + JSONObject.quote(store) + ",'" + mode.filter { it.isLetter() } + "');}catch(e){}"
        if (::webView.isInitialized && pageLoaded) {
            webView.postDelayed({ webView.evaluateJavascript(js, null) }, 300)
        } else {
            pendingJs = js
        }
    }

    // ===== CẬP NHẬT APP =====
    private var updateDialogShown = false
    private var updateDialog: AlertDialog? = null
    private var dlReceiver: android.content.BroadcastReceiver? = null
    private var downloadId = -1L
    private var pendingApk: java.io.File? = null

    private fun appVersionCode(): Long = try {
        androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(packageManager.getPackageInfo(packageName, 0))
    } catch (e: Exception) { 0L }

    private fun appVersionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: ""
    } catch (e: Exception) { "" }

    private var installDialog: AlertDialog? = null
    private var lastAutoInstall = 0L

    private fun updateApkFile() =
        java.io.File(getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS), "kpi-update.apk")

    // Mã bản của file APK đã tải xong; 0 = chưa có, tải dở hoặc đã cài rồi
    private fun readyApkCode(): Long {
        val f = updateApkFile()
        if (!f.exists()) return 0L
        val info = packageManager.getPackageArchiveInfo(f.absolutePath, 0) ?: return 0L
        val code = androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(info)
        return if (info.packageName == packageName && code > appVersionCode()) code else 0L
    }

    private fun showInstallPrompt() {
        if (readyApkCode() == 0L || !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) return
        updateDialog?.dismiss()
        if (installDialog?.isShowing != true) {
            installDialog = AlertDialog.Builder(this)
                .setTitle("Bản mới đã tải xong")
                .setMessage("Bạn chưa cài đặt. Bấm Cài đặt ngay để tiếp tục.")
                .setCancelable(false)
                .setPositiveButton("Cài đặt ngay") { _, _ -> installApk(updateApkFile()) }
                .show()
        }
        // Tự mở trình cài đặt, cách nhau ít nhất 60 giây để không bị lặp chớp màn hình
        val now = System.currentTimeMillis()
        if (now - lastAutoInstall > 60_000L) {
            lastAutoInstall = now
            installApk(updateApkFile())
        }
    }

    @SuppressLint("MissingPermission")
    private fun showUpdateBadge() {
        val latest = getSharedPreferences("session", MODE_PRIVATE).getLong("latestCode", 0L)
        if (latest <= appVersionCode()) return
        try {
            val nm = androidx.core.app.NotificationManagerCompat.from(this)
            if (Build.VERSION.SDK_INT >= 26) {
                val ch = android.app.NotificationChannel("app_update", "Cập nhật ứng dụng",
                    android.app.NotificationManager.IMPORTANCE_DEFAULT)
                ch.setShowBadge(true)
                getSystemService(android.app.NotificationManager::class.java).createNotificationChannel(ch)
            }
            val open = android.app.PendingIntent.getActivity(this, 0,
                Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                android.app.PendingIntent.FLAG_IMMUTABLE)
            nm.notify(2002, androidx.core.app.NotificationCompat.Builder(this, "app_update")
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("Có phiên bản mới")
                .setContentText("Bấm vào để cập nhật KPI Bán Hàng.")
                .setNumber(1)
                .setSilent(true)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build())
            ShortcutBadger.applyCount(this, 1)
        } catch (e: Exception) { }
    }

    override fun onStop() {
        super.onStop()
        showUpdateBadge()
    }

    private fun canInstallApk(): Boolean =
        Build.VERSION.SDK_INT < 26 || packageManager.canRequestPackageInstalls()

    private fun checkAppUpdate() {
        // Đã tải xong từ trước nhưng đang chờ người dùng cấp quyền "cài app lạ" -> cài tiếp
        pendingApk?.let { if (canInstallApk()) { pendingApk = null; installApk(it); return } }
        if (updateDialogShown || updateDialog?.isShowing == true || progressJob?.isActive == true) return
        lifecycleScope.launch {
            try {
                val r = ApiClient.call(execUrl, "getAppUpdate", freshToken(), JSONObject())
                if (!r.optBoolean("ok")) return@launch
                val cur = appVersionCode()
                val latest = r.optLong("latestCode")
                val url = r.optString("url")
                getSharedPreferences("session", MODE_PRIVATE).edit().putLong("latestCode", latest).apply()
                if (url.isEmpty() || latest <= cur) return@launch
                if (readyApkCode() >= latest) { showInstallPrompt(); return@launch }
                val force = r.optLong("minCode") > cur
                // nhac lai moi lan mo app
                val notes = r.optString("notes")
                val b = AlertDialog.Builder(this@MainActivity)
                    .setTitle(if (force) "⚠️ BẮT BUỘC CẬP NHẬT" else "Có phiên bản mới " + r.optString("latestName"))
                    .setMessage((if (notes.isNotEmpty()) notes + "\n\n" else "") +
                        "Bạn đang dùng bản " + appVersionName() + "." +
                        (if (force) " Phiên bản này đã quá cũ và KHÔNG thể tiếp tục sử dụng. Bạn bắt buộc phải cập nhật." else " Bấm Cập nhật, app sẽ tải bản mới ở nền rồi mở màn hình cài đặt."))
                    .setPositiveButton("Cập nhật ngay") { _, _ -> startUpdateDownload(url) }
                    .setCancelable(!force)
                if (!force) b.setNegativeButton("Để sau", null)
                updateDialog = b.show()
                if (force) {
                    updateDialog?.setOnKeyListener { _, keyCode, _ ->
                        if (keyCode == android.view.KeyEvent.KEYCODE_BACK) { finishAffinity(); true } else false
                    }
                }
                Bridge().playNativeSound("updateNew")
            } catch (e: Exception) { }
        }
    }
        private var progressDialog: AlertDialog? = null
    private var progressJob: kotlinx.coroutines.Job? = null

    private fun startUpdateDownload(url: String) {
        try {
            val file = java.io.File(getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS), "kpi-update.apk")
            if (file.exists()) file.delete()
            val dm = getSystemService(DOWNLOAD_SERVICE) as android.app.DownloadManager
            val req = android.app.DownloadManager.Request(Uri.parse(url))
                .setTitle("Cập nhật KPI Bán Hàng")
                .setDescription("Đang tải bản mới...")
                .setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalFilesDir(this, android.os.Environment.DIRECTORY_DOWNLOADS, "kpi-update.apk")
            downloadId = dm.enqueue(req)
            showDownloadProgress(dm, downloadId, file)
        } catch (e: Exception) {
            Toast.makeText(this, "Không tải được: " + e.message, Toast.LENGTH_LONG).show()
            updateDialogShown = false
        }
    }

    // Hộp tiến trình: hỏi DownloadManager mỗi 0,5 giây để cập nhật %
    private fun showDownloadProgress(dm: android.app.DownloadManager, id: Long, file: java.io.File) {
        val pad = (20 * resources.displayMetrics.density).toInt()
        val bar = android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; isIndeterminate = true
        }
        val txt = android.widget.TextView(this).apply {
            text = "Đang kết nối..."; setPadding(0, pad / 2, 0, 0)
        }
        val box = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            addView(bar); addView(txt)
        }
        progressDialog?.dismiss()
        progressDialog = AlertDialog.Builder(this)
            .setTitle("Đang tải bản cập nhật")
            .setView(box)
            .setCancelable(false)
            .setNegativeButton("Chạy nền") { _, _ ->
                Toast.makeText(this, "Vẫn đang tải ở nền. Tải xong app sẽ tự mở màn hình cài đặt.", Toast.LENGTH_LONG).show()
            }
            .show()

        val mb = { b: Long -> String.format(java.util.Locale("vi"), "%.1f", b / 1048576.0) }
        progressJob?.cancel()
        progressJob = lifecycleScope.launch {
            while (true) {
                var status = -1; var done = 0L; var total = -1L
                try {
                    dm.query(android.app.DownloadManager.Query().setFilterById(id)).use { c ->
                        if (c.moveToFirst()) {
                            status = c.getInt(c.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_STATUS))
                            done = c.getLong(c.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                            total = c.getLong(c.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                        }
                    }
                } catch (e: Exception) { }

                when (status) {
                    android.app.DownloadManager.STATUS_SUCCESSFUL -> {
                        bar.isIndeterminate = false; bar.progress = 100
                        txt.text = "Tải xong! Đang mở màn hình cài đặt..."
                        delay(600)
                        progressDialog?.dismiss()
                        installApk(file)
                        return@launch
                    }
                    android.app.DownloadManager.STATUS_FAILED, -1 -> {
                        progressDialog?.dismiss()
                        Toast.makeText(this@MainActivity, "Tải bản cập nhật thất bại, lần mở app sau sẽ thử lại.", Toast.LENGTH_LONG).show()
                        updateDialogShown = false
                        return@launch
                    }
                    android.app.DownloadManager.STATUS_PAUSED -> {
                        txt.text = "Đang chờ mạng... (" + mb(done) + " MB)"
                    }
                    else -> {
                        if (total > 0) {
                            val pct = (done * 100 / total).toInt()
                            bar.isIndeterminate = false
                            bar.progress = pct
                            txt.text = pct.toString() + "% • " + mb(done) + " / " + mb(total) + " MB"
                        } else {
                            txt.text = "Đang tải... " + mb(done) + " MB"
                        }
                    }
                }
                delay(500)
            }
        }
    }
    private fun installApk(file: java.io.File) {
        if (!file.exists()) return; if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) { pendingApk = file; return }
        if (!canInstallApk()) {
            pendingApk = file
            Toast.makeText(this, "Hãy bật \"Cho phép từ nguồn này\" rồi quay lại app để cài tiếp.", Toast.LENGTH_LONG).show()
            try {
                startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            } catch (e: Exception) { }
            return
        }
        try {
            val uri = androidx.core.content.FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            startActivity(Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            Toast.makeText(this, "Không mở được trình cài đặt: " + e.message, Toast.LENGTH_LONG).show()
        }
    }
    // ===== THÔNG BÁO ĐẨY (FCM) =====
    private val notifPermLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private fun setupPush() {
        PushChannels.ensure(this)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun registerPushToken() {
        FirebaseMessaging.getInstance().token.addOnSuccessListener { t ->
            lifecycleScope.launch {
                try { ApiClient.call(execUrl, "registerPush", freshToken(), JSONObject().put("token", t).put("ver", appVersionName()).put("code", appVersionCode())) } catch (e: Exception) { }
            }
        }
    }

    inner class Bridge {
        @JavascriptInterface
        fun openExternal(url: String) {
            runOnUiThread {
                                if (url.contains("/Chamconghabeco")) {
                    startActivity(Intent(this@MainActivity, ChamCongActivity::class.java))
                    return@runOnUiThread
                }
                try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (e: Exception) { }
            }
        }
        @JavascriptInterface
        fun getAppVersionCode(): Int = appVersionCode().toInt()
        @JavascriptInterface fun startVoiceRecord(): Boolean = voiceStart()
        @JavascriptInterface fun stopVoiceRecord() { voiceStop() }
        @JavascriptInterface fun playVoiceB64(b64: String, mime: String, id: String) { runOnUiThread { VoicePlayer.playB64(this@MainActivity, b64, mime, id) } }

        @JavascriptInterface
        fun getAppVersionName(): String = appVersionName()

        @JavascriptInterface
        fun getIdToken(): String = kotlinx.coroutines.runBlocking { freshToken() ?: "" }

        @JavascriptInterface
        fun ensureGpsBeforeSos() {
            runOnUiThread { ensureGpsOn() }
        }

        // Web gọi trước khi lưu Tồn đầu / KPI: bật GPS (hộp gạt ngang) + lấy vị trí native
        @JavascriptInterface
        fun getLocationForSave(id: Int) {
            runOnUiThread { startLocForSave(id) }
        }

        @JavascriptInterface
        fun shareToZalo(text: String) {
            runOnUiThread {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, text)
                }
                try {
                    startActivity(Intent(send).setPackage("com.zing.zalo"))
                } catch (e: Exception) {
                    try { startActivity(Intent.createChooser(send, "Chia sẻ báo cáo")) } catch (e2: Exception) { }
                }
            }
        }

        @JavascriptInterface
        fun playNativeSound(name: String) {
            runOnUiThread {
                val assetPath = when (name) {
                    "pgOpen" -> "sounds/pg-ton-dau.mp3"
                    "pgClose" -> "sounds/pg-ton-cuoi.mp3"
                    "supOpen" -> "sounds/sup-ton-dau-ca.mp3"
                    "supClose" -> "sounds/sup-ton-cuoi.mp3"
                    "salesOk" -> "sounds/ok.mp3"
                    "anom" -> "sounds/lio.mp3"
                    "errStore" -> "sounds/err-chua-chon-cua-hang.mp3"
                    "errDate" -> "sounds/err-chua-chon-ngay.mp3"
                    "errKhach" -> "sounds/err-chua-nhap-khach.mp3"
                    "errSup" -> "sounds/err-chua-chon-sup.mp3"; "updateNew" -> "sounds/update-moi.mp3"; "updated" -> "sounds/cap-nhat-thanh-cong.mp3"
                    "phongtoa" -> "sounds/phongtoa.mp3"
                    "gophongtoa" -> "sounds/gophongtoa.mp3"
                    else -> return@runOnUiThread
                }
                if (name.endsWith("phongtoa") && !LockSound.shouldPlay(name)) return@runOnUiThread
                try {
                    mediaPlayer?.release()
                    mediaPlayer = MediaPlayer()
                    mediaPlayer?.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    val afd = try {
                        assets.openFd(assetPath)
                    } catch (e: Exception) {
                        val rid = resources.getIdentifier(
                            assetPath.substringAfterLast('/').substringBeforeLast('.').replace('-', '_'),
                            "raw", packageName)
                        resources.openRawResourceFd(rid)
                    }
                    mediaPlayer?.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                    afd.close()
                    mediaPlayer?.setOnCompletionListener { it.release() }
                    mediaPlayer?.prepare()
                    mediaPlayer?.start()
                } catch (e: Exception) { }
            }
        }

        @JavascriptInterface
        fun call(id: Int, action: String, paramsJson: String) {
            runOnUiThread {
                lifecycleScope.launch {
                    val token = freshToken()
                    if (token == null) {
                        Toast.makeText(this@MainActivity, "Phiên đăng nhập hết hạn, vui lòng đăng nhập lại.", Toast.LENGTH_LONG).show()
                        SessionManager.clear(this@MainActivity)
                        goLogin()
                        return@launch
                    }
                    var res: JSONObject = try {
                        ApiClient.call(execUrl, action, token, JSONObject(paramsJson))
                    } catch (e: Exception) {
                        JSONObject().put("ok", false).put("error", "Không kết nối được server: ${e.message}")
                    }
                    var needLogout = false
                    if (res.optString("error").startsWith("Phiên đăng nhập")) {
                        val t2 = freshToken(true)
                        if (t2 == null) {
                            needLogout = true
                        } else {
                            res = try {
                                ApiClient.call(execUrl, action, t2, JSONObject(paramsJson))
                            } catch (e: Exception) {
                                JSONObject().put("ok", false).put("error", "Không kết nối được server: ${e.message}")
                            }
                        }
                    }
                    if (needLogout) {
                        Toast.makeText(this@MainActivity, "Phiên đăng nhập hết hạn, vui lòng đăng nhập lại.", Toast.LENGTH_LONG).show()
                        SessionManager.clear(this@MainActivity)
                        goLogin()
                        return@launch
                    }
                    val quoted = JSONObject.quote(res.toString())
                        .replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")
                    webView.evaluateJavascript("window.__nativeResult($id, $quoted);", null)
                }
            }
        }
    }

        // ===== BỘ ĐÀM: GHI ÂM =====
    private var recorder: android.media.MediaRecorder? = null
    private var recFile: java.io.File? = null
    private var recStart = 0L
    private val micPermLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private fun voiceCleanup() {
        try { recorder?.release() } catch (e: Exception) { }
        recorder = null
    }

    @Suppress("DEPRECATION")
    private fun voiceStart(): Boolean {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            runOnUiThread { micPermLauncher.launch(Manifest.permission.RECORD_AUDIO) }
            return false
        }
        return try {
            voiceCleanup()
            VoicePlayer.stop()
            val f = java.io.File(cacheDir, "ptt_rec.m4a")
            if (f.exists()) f.delete()
            val r = if (Build.VERSION.SDK_INT >= 31) android.media.MediaRecorder(this) else android.media.MediaRecorder()
            r.setAudioSource(android.media.MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(android.media.MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(android.media.MediaRecorder.AudioEncoder.AAC)
            r.setAudioChannels(1)
            r.setAudioSamplingRate(16000)
            r.setAudioEncodingBitRate(32000)
            r.setMaxDuration(31000)
            r.setOutputFile(f.absolutePath)
            r.prepare()
            r.start()
            recorder = r; recFile = f; recStart = System.currentTimeMillis()
            true
        } catch (e: Exception) {
            voiceCleanup()
            false
        }
    }

    private fun voiceStop() {
        val r = recorder ?: return
        recorder = null
        val dur = Math.round((System.currentTimeMillis() - recStart) / 1000.0).toInt()
        var ok = true
        try { r.stop() } catch (e: Exception) { ok = false }
        try { r.release() } catch (e: Exception) { }
        val f = recFile
        if (!ok || f == null || !f.exists() || f.length() < 800 || dur < 1) {
            sendVoiceResult(JSONObject().put("ok", false).put("reason", "too_short"))
            return
        }
        Thread {
            try {
                val b64 = android.util.Base64.encodeToString(f.readBytes(), android.util.Base64.NO_WRAP)
                f.delete()
                sendVoiceResult(JSONObject().put("ok", true).put("b64", b64)
                    .put("mime", "audio/mp4").put("dur", dur.coerceIn(1, 30)))
            } catch (e: Exception) {
                sendVoiceResult(JSONObject().put("ok", false).put("reason", "error"))
            }
        }.start()
    }

    private fun sendVoiceResult(o: JSONObject) {
        runOnUiThread {
            val q = JSONObject.quote(o.toString())
            webView.evaluateJavascript("window.__voiceResult && window.__voiceResult($q);", null)
        }
    }
    private suspend fun freshToken(force: Boolean = false): String? {
        val now = System.currentTimeMillis()
        if (!force && idToken.isNotEmpty() && now - tokenTime < 40 * 60 * 1000L) return idToken

        var needReauth = false
        var gotToken: String? = null

        for (attempt in 1..3) {
            val result = suspendCancellableCoroutine<Result<String>> { cont ->
                googleClient.silentSignIn()
                    .addOnSuccessListener { acc ->
                        val t = acc.idToken
                        if (t != null) cont.resume(Result.success(t))
                        else cont.resume(Result.failure(Exception("idToken null")))
                    }
                    .addOnFailureListener { e -> cont.resume(Result.failure(e)) }
            }

            result.onSuccess { t ->
                gotToken = t
            }.onFailure { e ->
                val code = (e as? com.google.android.gms.common.api.ApiException)?.statusCode
                if (code == com.google.android.gms.common.api.CommonStatusCodes.SIGN_IN_REQUIRED) {
                    needReauth = true
                }
            }

            if (gotToken != null) break
            if (needReauth) break
            if (attempt < 3) delay(1500L * attempt)
        }

        if (gotToken != null) {
            idToken = gotToken!!
            tokenTime = now
            SessionManager.saveLogin(this, gotToken!!, SessionManager.getEmail(this) ?: "")
            return gotToken
        }

        return if (needReauth) null else idToken.ifEmpty { null }
    }

    // ===== ĐỊNH VỊ NỀN (LocationService gửi vị trí mỗi 60 giây, chạy cả khi tắt màn hình) =====
    private var pendingLocId: Int? = null      // id yêu cầu vị trí đang chờ (từ nút Lưu)
    private var gpsDialogOpen = false

    private val locPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        val id = pendingLocId
        if (id != null) {
            if (hasLocPerm()) startLocForSave(id)
            else { pendingLocId = null; sendLocResult(id, locFail("no_perm")) }
        } else ensureGpsOn()
        startLocationService()
    }

    private val gpsResolutionLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { r ->
        gpsDialogOpen = false
        val id = pendingLocId ?: return@registerForActivityResult
        if (r.resultCode == RESULT_OK) fetchLocForSave(id)
        else { pendingLocId = null; sendLocResult(id, locFail("gps_off")) }
    }

    private fun locFail(reason: String) = JSONObject().put("ok", false).put("reason", reason)

    private fun sendLocResult(id: Int, r: JSONObject) {
        runOnUiThread {
            val q = JSONObject.quote(r.toString())
            webView.evaluateJavascript("window.__locResult && window.__locResult($id, $q);", null)
        }
    }

    // B1: chưa có quyền -> xin quyền. B2: GPS tắt -> hiện ngay hộp "Bật vị trí" (gạt ngang). B3: lấy vị trí
    private fun startLocForSave(id: Int) {
        pendingLocId = id
        if (!hasLocPerm()) {
            locPermLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            return
        }
        val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 10_000L).build()
        val sReq = LocationSettingsRequest.Builder().addLocationRequest(req).setAlwaysShow(true).build()
        LocationServices.getSettingsClient(this).checkLocationSettings(sReq)
            .addOnSuccessListener { fetchLocForSave(id) }
            .addOnFailureListener { e ->
                if (e is ResolvableApiException) {
                    try {
                        gpsDialogOpen = true
                        gpsResolutionLauncher.launch(IntentSenderRequest.Builder(e.resolution).build())
                    } catch (ex: Exception) {
                        gpsDialogOpen = false; pendingLocId = null; sendLocResult(id, locFail("gps_off"))
                    }
                } else { pendingLocId = null; sendLocResult(id, locFail("gps_off")) }
            }
    }

        @SuppressLint("MissingPermission")
    private fun fetchLocForSave(id: Int) {
        pendingLocId = null
        val client = LocationServices.getFusedLocationProviderClient(this)
        var done = false
        var cb: com.google.android.gms.location.LocationCallback? = null
        val finish: (android.location.Location?) -> Unit = { l ->
            if (!done) {
                done = true
                cb?.let { client.removeLocationUpdates(it) }
                if (l != null) sendLocResult(id, JSONObject().put("ok", true)
                    .put("lat", l.latitude).put("lng", l.longitude).put("acc", l.accuracy.toDouble()))
                else sendLocResult(id, locFail("no_fix"))
            }
        }
        cb = object : com.google.android.gms.location.LocationCallback() {
            override fun onLocationResult(r: com.google.android.gms.location.LocationResult) {
                r.lastLocation?.let { finish(it) }
            }
        }
        // Bước 1: xin vị trí độ chính xác cao (GPS vệ tinh)
        val reqHigh = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1_000L).build()
        client.requestLocationUpdates(reqHigh, cb, mainLooper)

        // Bước 2: sau 12 giây nếu vẫn chưa có kết quả, xin thêm vị trí độ chính xác cân bằng
        // (Wi-Fi + mạng di động) chạy song song — nhanh hơn nhiều trong nhà / tín hiệu yếu.
        var cb2: com.google.android.gms.location.LocationCallback? = null
        lifecycleScope.launch {
            delay(12_000L)
            if (!done) {
                cb2 = object : com.google.android.gms.location.LocationCallback() {
                    override fun onLocationResult(r: com.google.android.gms.location.LocationResult) {
                        r.lastLocation?.let { finish(it) }
                    }
                }
                val reqBalanced = LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, 1_000L).build()
                try { client.requestLocationUpdates(reqBalanced, cb2!!, mainLooper) } catch (e: Exception) { }
            }
        }

        // Bước 3: hết hạn chờ (90 giây) -> dùng lastLocation nếu còn mới trong 15 phút, nới hơn trước
        lifecycleScope.launch {
            delay(90_000L)
            if (!done) {
                cb2?.let { try { client.removeLocationUpdates(it) } catch (e: Exception) { } }
                client.lastLocation
                    .addOnSuccessListener { ll -> finish(if (ll != null && System.currentTimeMillis() - ll.time < 15 * 60_000L) ll else null) }
                    .addOnFailureListener { finish(null) }
            }
        }
    }

    // Nếu GPS đang tắt thì hiện hộp "Bật vị trí" của hệ thống (bấm 1 lần là bật)
    private fun ensureGpsOn() {
        if (!hasLocPerm() || gpsDialogOpen) return
        val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 60_000L).build()
        val settingsReq = LocationSettingsRequest.Builder().addLocationRequest(req).setAlwaysShow(true).build()
        LocationServices.getSettingsClient(this).checkLocationSettings(settingsReq)
            .addOnFailureListener { e ->
                if (e is ResolvableApiException && !gpsDialogOpen) {
                    try {
                        gpsDialogOpen = true
                        gpsResolutionLauncher.launch(IntentSenderRequest.Builder(e.resolution).build())
                    } catch (ex: Exception) { gpsDialogOpen = false }
                }
            }
    }

    private fun startLocationService() {
        if (!hasLocPerm()) return
        try {
            ContextCompat.startForegroundService(this, Intent(this, LocationService::class.java))
        } catch (e: Exception) { }
    }

    private fun hasLocPerm(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun askLocationConsent() {
        if (hasLocPerm()) return
        val prefs = getSharedPreferences("session", MODE_PRIVATE)
        // BẮT BUỘC: hỏi lại mỗi lần cho tới khi cấp quyền vị trí
        AlertDialog.Builder(this)
            .setTitle("Chia sẻ hoạt động & vị trí")
            .setMessage("Khi bạn đang mở ứng dụng, quản lý sẽ thấy bạn đang online, vị trí gần nhất và thao tác cuối cùng của bạn. Vị trí được cập nhật liên tục cả khi ứng dụng chạy nền để phục vụ cầu cứu khẩn cấp (SOS).")
            .setPositiveButton("Đồng ý") { _, _ ->
                prefs.edit().putBoolean("locAsked", true).apply()
                locPermLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            }
            .setNegativeButton("Không") { _, _ -> prefs.edit().putBoolean("locAsked", true).apply() }
            .setCancelable(false)
            .show()
    }

    private fun askBadgePermission() {
        val prefs = getSharedPreferences("session", MODE_PRIVATE)
        if (prefs.getBoolean("badgeAsked", false)) return
        prefs.edit().putBoolean("badgeAsked", true).apply()
        AlertDialog.Builder(this)
            .setTitle("Hiện số thông báo trên icon")
            .setMessage("Để icon ứng dụng hiện số tin nhắn chưa đọc (giống Zalo), hãy bật mục \"Hiện số trên icon\" trong màn hình cài đặt sắp mở ra.")
            .setPositiveButton("Mở cài đặt") { _, _ -> openBadgeSettings() }
            .setNegativeButton("Để sau", null)
            .setCancelable(true)
            .show()
    }

    private fun openBadgeSettings() {
        val pkg = packageName
        val intents = listOf(
            Intent("miui.intent.action.APP_PERM_EDITOR").apply {
                setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity")
                putExtra("extra_pkgname", pkg)
            },
            Intent("android.settings.APP_NOTIFICATION_SETTINGS").apply {
                putExtra("android.provider.extra.APP_PACKAGE", pkg)
            },
            Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", pkg, null)
            }
        )
        for (i in intents) {
            try { startActivity(i); return } catch (e: Exception) { }
        }
    }

    // Quyền "Do Not Disturb access": bắt buộc để chuông SOS (kênh có setBypassDnd(true))
    // thật sự vượt qua được chế độ Không làm phiền / Tập trung của máy. Thiếu quyền này,
    // Android sẽ âm thầm bỏ qua cờ bypass dù code đã đặt đúng.
    // Vì đây là tính năng cứu người, KHÔNG lưu cờ "đã hỏi" — hỏi lại mỗi lần mở app
    // cho tới khi quyền thực sự được bật, để tránh trường hợp người dùng bấm "Để sau"
    // một lần rồi quên mất, khiến chuông SOS về sau không kêu được khi cần.
    private fun requestDndAccessIfNeeded() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as android.app.NotificationManager
        if (nm.isNotificationPolicyAccessGranted) return
        AlertDialog.Builder(this)
            .setTitle("Cho phép chuông SOS vượt chế độ im lặng")
            .setMessage("Để chuông cầu cứu khẩn cấp (SOS) kêu được cả khi máy đang ở chế độ Không làm phiền / Tập trung, vui lòng bật quyền cho ứng dụng trong màn hình sắp mở ra.\n\nTìm \"KPI Bán Hàng\" trong danh sách và bật \"Cho phép\".\n\nChưa bật quyền này, ứng dụng sẽ tiếp tục nhắc lại mỗi lần mở app vì đây là tính năng liên quan đến an toàn khẩn cấp.")
            .setPositiveButton("Mở cài đặt") { _, _ ->
                try {
                    startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                } catch (e: Exception) { }
            }
            .setNegativeButton("Để sau", null)
            .setCancelable(false)
            .show()
    }

    override fun onStart() {
        getSharedPreferences("session", MODE_PRIVATE).edit()
            .putInt("unread", 0)
            .remove("notif_lines")
            .apply()
        androidx.core.app.NotificationManagerCompat.from(this).cancelAll()
        stopService(Intent(this, SosService::class.java))
        lifecycleScope.launch {
            try { ApiClient.call(execUrl, "sosRing", freshToken(), JSONObject().put("state", "stopped")) } catch (e: Exception) { }
        }
        ShortcutBadger.removeCount(this)
        super.onStart()
        setupPush()
                registerPushToken(); checkAppUpdate()
        ensureGpsOn()
    }

    override fun onResume() {
        super.onResume()
        askLocationConsent()
        ensureGpsOn()
        pendingApk = null
        window.decorView.post { showInstallPrompt() }   // chạy sau khi màn hình đã RESUMED
    }

    override fun onDestroy() {
        super.onDestroy()
        mediaPlayer?.release()
                mediaPlayer = null; try { dlReceiver?.let { unregisterReceiver(it) } } catch (e: Exception) { }
    }

    private fun goLogin() {
        stopService(Intent(this, LocationService::class.java))
        startActivity(Intent(this, LoginActivity::class.java))
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (::webView.isInitialized && webView.canGoBack()) webView.goBack() else super.onBackPressed()
    }
}
