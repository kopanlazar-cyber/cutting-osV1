package gr.cuttingos.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import android.view.ViewGroup
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.lifecycleScope
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/** Ανοίγει το CUTTING OS και του δίνει τα βήματα και τον ύπνο του κινητού. */
class MainActivity : ComponentActivity() {
    private companion object {
        const val ORIGIN = "https://kopanlazar-cyber.github.io"
        const val HOME = "$ORIGIN/cutting-osV1/"
    }

    private lateinit var web: WebView
    private val health by lazy { Health(this) }
    private var reply: JavaScriptReplyProxy? = null

    private var pickCb: ValueCallback<Array<Uri>>? = null
    private var photo: Uri? = null
    private var camera: PermissionRequest? = null
    private var saveText: String? = null
    private var go: String? = null   // ποια ειδοποίηση πατήθηκε, μέχρι να είναι έτοιμη η σελίδα

    private val pick = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val shot = photo.also { photo = null }
        val got = if (r.resultCode != RESULT_OK) null else WebChromeClient.FileChooserParams.parseResult(r.resultCode, r.data) ?: shot?.let { arrayOf(it) }
        pickCb?.onReceiveValue(got); pickCb = null
    }
    private val askCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        camera?.run { if (ok) grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE)) else deny() }; camera = null
    }
    private val askNote = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        // Αν το Android δεν ξαναρωτά, η άδεια δίνεται μόνο από τις ρυθμίσεις
        if (!ok && Build.VERSION.SDK_INT >= 33 && !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) noteSettings()
        remStatus()
    }
    private val askSteps = registerForActivityResult(ActivityResultContracts.RequestPermission()) { askHealth() }
    private val askHC = registerForActivityResult(PermissionController.createRequestPermissionResultContract()) { sync(7, true) }
    private val create = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val text = saveText.also { saveText = null }
        lifecycleScope.launch {
            val ok = uri != null && text != null && withContext(Dispatchers.IO) {
                runCatching { contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray()) } }.isSuccess
            }
            send(JSONObject().put("t", "saved").put("ok", ok))
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        web = WebView(this)
        web.setBackgroundColor(0xFF0B0F19.toInt())
        val root = FrameLayout(this).apply { addView(web, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT) }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, i ->
            val b = i.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
            v.setPadding(b.left, b.top, b.right, b.bottom)
            WindowInsetsCompat.CONSUMED
        }
        setContentView(root)

        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true   // εδώ μένουν οι καταγραφές
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
        }
        web.webViewClient = Client()
        web.webChromeClient = Chrome()

        // Η γέφυρα υπάρχει μόνο για τη δική μας σελίδα
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER))
            WebViewCompat.addWebMessageListener(web, "cosNative", setOf(ORIGIN)) { _, msg, _, main, proxy ->
                if (main) { reply = proxy; msg.data?.let { d -> runCatching { JSONObject(d) }.getOrNull()?.let(::onMessage) } }
            }

        onBackPressedDispatcher.addCallback(this) {
            web.evaluateJavascript("window.cosBack ? cosBack() : false") { if (it != "true") moveTaskToBack(true) }
        }
        if (state == null) take(intent)
        web.loadUrl(HOME)
    }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); take(i); deliver() }

    private fun take(i: Intent?) {
        if (i == null || i.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        go = i.getStringExtra("go")?.takeIf { it in Reminders.IDS && it != "test" } ?: go
        i.removeExtra("go")
    }

    private fun deliver() { val id = go ?: return; if (reply != null) { go = null; send(JSONObject().put("t", "go").put("id", id)) } }

    private fun remStatus() = send(JSONObject().put("t", "rem").put("ok", Reminders.allowed(this)))

    private fun noteSettings() = open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))

    override fun onDestroy() { web.destroy(); super.onDestroy() }

    private fun send(o: JSONObject) { runCatching { reply?.postMessage(o.toString()) } }

    private fun onMessage(m: JSONObject) {
        when (m.optString("t")) {
            "sync" -> sync(m.optInt("days", 7), m.optBoolean("asked"))
            "ask" ->
                if (Build.VERSION.SDK_INT >= 29) askSteps.launch(Manifest.permission.ACTIVITY_RECOGNITION) else askHealth()
            "rem" -> { Reminders.update(this, m); remStatus(); deliver() }
            "remAsk" -> when {
                Reminders.allowed(this) -> remStatus()
                Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED ->
                    askNote.launch(Manifest.permission.POST_NOTIFICATIONS)
                else -> noteSettings()
            }
            "remTest" -> Reminders.later(this, "test", 10_000)
            "appInfo" -> open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            "open" -> open(Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS))
            "install" -> open(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${Health.PROVIDER}")))
            "save" -> { saveText = m.optString("text"); runCatching { create.launch(m.optString("name", "cutting-os.json")) }.onFailure { saveText = null; send(JSONObject().put("t", "saved").put("ok", false)) } }
        }
    }

    private fun askHealth() {
        if (health.status() == "ok") runCatching { askHC.launch(setOf(Health.STEPS, Health.SLEEP)) }.onFailure { sync(7, true) }
        else sync(7, true)
    }

    private fun sync(days: Int, asked: Boolean) {
        lifecycleScope.launch { send(withContext(Dispatchers.IO) { health.read(days.coerceIn(1, 30)) }.put("asked", asked)) }
    }

    private fun open(i: Intent) = try { startActivity(i) } catch (_: ActivityNotFoundException) { }

    private inner class Client : WebViewClient() {
        // Αν το Android κλείσει τη σελίδα για μνήμη, ξανάνοιξέ την αντί να πέσει η εφαρμογή. Οι καταγραφές είναι ήδη αποθηκευμένες
        override fun onRenderProcessGone(v: WebView, d: RenderProcessGoneDetail): Boolean {
            reply = null; (v.parent as? ViewGroup)?.removeView(v); recreate(); return true
        }

        override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
            val u = r.url
            if (u.scheme == "https" && "https://${u.host}" == ORIGIN) return false
            if (u.scheme == "https" || u.scheme == "http" || u.scheme == "mailto") open(Intent(Intent.ACTION_VIEW, u))
            return true
        }

        override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) {
            // Μετά το πρώτο άνοιγμα δουλεύει χωρίς ίντερνετ, οπότε αυτό φαίνεται μόνο την πρώτη φορά
            if (r.isForMainFrame) v.loadDataWithBaseURL(null, OFFLINE, "text/html", "utf-8", null)
        }
    }

    private inner class Chrome : WebChromeClient() {
        override fun onPermissionRequest(r: PermissionRequest) {
            val ours = r.origin.toString().trimEnd('/') == ORIGIN && r.resources.contentEquals(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE))
            if (!ours) return r.deny()
            if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) r.grant(r.resources)
            else { camera = r; askCamera.launch(Manifest.permission.CAMERA) }
        }

        override fun onPermissionRequestCanceled(r: PermissionRequest) { if (camera === r) camera = null }

        override fun onShowFileChooser(v: WebView, cb: ValueCallback<Array<Uri>>, p: FileChooserParams): Boolean {
            pickCb?.onReceiveValue(null); pickCb = cb
            // Οι διαχειριστές αρχείων συχνά δεν αναγνωρίζουν το .json, άρα δείξε τα όλα και το ελέγχει η σελίδα
            val image = p.acceptTypes.any { it.startsWith("image/") }
            val files = Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType(if (image) "image/*" else "*/*")
            val i = if (image && p.isCaptureEnabled && cameraReady()) shoot() else files
            return runCatching { pick.launch(i) }.recoverCatching { pick.launch(files) }.onFailure { pickCb = null; photo = null }.isSuccess
        }

        // Αφού η εφαρμογή δηλώνει CAMERA, το ACTION_IMAGE_CAPTURE χωρίς άδεια πετάει SecurityException
        private fun cameraReady() = ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

        private fun shoot(): Intent {
            val f = File(cacheDir, "photo").apply { mkdirs() }.resolve("shot.jpg").apply { delete() }
            val u = FileProvider.getUriForFile(this@MainActivity, "$packageName.files", f).also { photo = it }
            return Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, u)
                .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}

private const val OFFLINE = """<body style="background:#0b0f19;color:#e5e7eb;font:18px sans-serif;padding:40px 24px">
<h2>Χρειάζεται ίντερνετ</h2><p>Μόνο για το πρώτο άνοιγμα. Μετά το CUTTING OS δουλεύει και χωρίς σύνδεση.</p>
<a href="https://kopanlazar-cyber.github.io/cutting-osV1/" style="color:#34d399">Δοκίμασε ξανά</a></body>"""
