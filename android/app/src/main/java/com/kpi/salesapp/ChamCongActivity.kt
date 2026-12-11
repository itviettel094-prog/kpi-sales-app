package com.kpi.salesapp

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.print.PrintAttributes
import android.print.PrintManager
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import org.json.JSONObject

private const val CC_URL = "https://itviettel094-prog.github.io/Chamconghabeco/"

// Tự đăng nhập, hỗ trợ tải file, in và mở link ngoài
private const val CC_JS = """
(function () {
  if (window.__ccApp) return;
  window.__ccApp = true;
  var A = window.AndroidChamCong, TOKEN = __TOKEN__, EMAIL = __EMAIL__;

  var blobs = {}, taoUrl = URL.createObjectURL.bind(URL);
  URL.createObjectURL = function (b) {
    var u = taoUrl(b);
    if (!/^image\//.test(b.type || '')) blobs[u] = b;
    return u;
  };
  function luu(a) {
    var b = a.download && blobs[a.href];
    if (!b) return false;
    var ten = a.download, r = new FileReader();
    r.onload = function () { A.saveFile(ten, b.type || 'application/octet-stream', String(r.result).split(',')[1]); };
    r.readAsDataURL(b);
    return true;
  }
  var bam = HTMLElement.prototype.click, gui = EventTarget.prototype.dispatchEvent;
  HTMLAnchorElement.prototype.click = function () { if (!luu(this)) bam.call(this); };
  HTMLAnchorElement.prototype.dispatchEvent = function (e) {
    if (e && e.type === 'click' && luu(this)) return true;
    return gui.call(this, e);
  };
  window.print = function () { A.print(); };
  window.open = function (u) {
    if (u) { A.openUrl(String(u)); return {}; }
    return { close: function () {}, location: { set href(v) { A.openUrl(String(v)); } } };
  };

  var daThu = false;
  function dangNhap() {
    if (daThu || !TOKEN || typeof xuLyGoogle !== 'function') return;
    daThu = true;
    var o = document.getElementById('loginOverlay');
    if (o) { o.classList.remove('an'); o.style.display = 'flex'; }
    var g = document.getElementById('gsiBtn');
    if (g) g.style.display = 'none';
    xuLyGoogle({ credential: TOKEN });
  }
  window.hienManHinhDangNhap = dangNhap;

  var em = (localStorage.getItem('cc_email') || '').toLowerCase();
  if (localStorage.getItem('cc_ut') && em && EMAIL && em !== EMAIL) {
    localStorage.removeItem('cc_ut');
    localStorage.removeItem('cc_email');
    location.reload();
    return;
  }
  if (!localStorage.getItem('cc_ut')) dangNhap();
})();
"""

class ChamCongActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private var idToken = ""
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var pendingBytes: ByteArray? = null

    private val chooser = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        fileCallback?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(r.resultCode, r.data))
        fileCallback = null
    }

    private val saver = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val uri = r.data?.data
        val bytes = pendingBytes
        pendingBytes = null
        if (uri != null && bytes != null) {
            try {
                contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                Toast.makeText(this, "Đã lưu file.", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(this, "Không lưu được: " + e.message, Toast.LENGTH_LONG).show()
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        webView = WebView(this)
        webView.fitsSystemWindows = true
        setContentView(webView)
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.addJavascriptInterface(Bridge(), "AndroidChamCong")

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val u = request?.url ?: return false
                if (!request.isForMainFrame || u.host == "itviettel094-prog.github.io") return false
                openLink(u.toString())
                return true
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (url == null || !url.startsWith(CC_URL)) return
                val email = (SessionManager.getEmail(this@ChamCongActivity) ?: "").lowercase()
                val js = CC_JS
                    .replace("__TOKEN__", JSONObject.quote(idToken))
                    .replace("__EMAIL__", JSONObject.quote(email))
                view?.evaluateJavascript(js, null)
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                view: WebView?, callback: ValueCallback<Array<Uri>>?, params: FileChooserParams?
            ): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = callback
                return try {
                    chooser.launch(params!!.createIntent())
                    true
                } catch (e: Exception) {
                    fileCallback = null
                    false
                }
            }
        }

        // Lấy token mới rồi mới mở trang
        val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestIdToken(getString(R.string.web_client_id))
            .requestEmail()
            .build()
        GoogleSignIn.getClient(this, gso).silentSignIn().addOnCompleteListener { task ->
            idToken = (if (task.isSuccessful) task.result?.idToken else null)
                ?: SessionManager.getIdToken(this) ?: ""
            webView.loadUrl(CC_URL)
        }
    }

    private fun openLink(url: String) {
        if (!url.startsWith("http")) return
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (e: Exception) { }
    }

    inner class Bridge {
        @JavascriptInterface
        fun openUrl(url: String) {
            runOnUiThread { openLink(url) }
        }

        @JavascriptInterface
        fun saveFile(name: String, mime: String, base64: String) {
            runOnUiThread {
                try {
                    pendingBytes = Base64.decode(base64, Base64.DEFAULT)
                    saver.launch(
                        Intent(Intent.ACTION_CREATE_DOCUMENT)
                            .addCategory(Intent.CATEGORY_OPENABLE)
                            .setType(mime)
                            .putExtra(Intent.EXTRA_TITLE, name)
                    )
                } catch (e: Exception) {
                    Toast.makeText(this@ChamCongActivity, "Không lưu được: " + e.message, Toast.LENGTH_LONG).show()
                }
            }
        }

        @JavascriptInterface
        fun print() {
            runOnUiThread {
                val pm = getSystemService(PRINT_SERVICE) as PrintManager
                pm.print("ChamCong", webView.createPrintDocumentAdapter("ChamCong"), PrintAttributes.Builder().build())
            }
        }
    }
}
