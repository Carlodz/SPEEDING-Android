package app.speeding.android

import android.Manifest
import android.app.DownloadManager
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.core.view.WindowInsetsControllerCompat
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.webkit.WebViewAssetLoader
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : AppCompatActivity() {
    private lateinit var web: WebView
    private lateinit var ytb: YtBrowser
    @Volatile private var shared = ""

    private val scanner = registerForActivityResult(ScanContract()) { r ->
        val text = r.contents
        if (text != null) linkAsync(text)
    }

    /** files picked on the phone to send to the PC */
    private val picker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        for (u in uris) Lan.upload(this, u)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        web = WebView(this)
        applyTheme()
        val root = FrameLayout(this)
        root.addView(web, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        ytb = YtBrowser(this, root)

        val s = web.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.allowFileAccess = false
        s.allowContentAccess = false

        // the screens are plain web pages inside the app (assets/www), served from a private https address
        val loader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                return loader.shouldInterceptRequest(request.url)
            }
        }
        web.addJavascriptInterface(Native(), "Native")
        web.loadUrl("https://appassets.androidplatform.net/assets/www/index.html")

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (ytb.back()) return
                moveTaskToBack(true)
            }
        })
        addOnNewIntentListener { i -> handleIntent(i) }
        askPermissions()
        handleIntent(intent)
    }

    /** dark / light: the colors behind the page and the system bars follow the app's look */
    private fun applyTheme() {
        val light = Store.theme == "light"
        val c = if (light) Color.parseColor("#EFEFF3") else Color.parseColor("#050505")
        web.setBackgroundColor(c)
        window.decorView.setBackgroundColor(c)
        window.statusBarColor = c
        window.navigationBarColor = c
        val ctl = WindowInsetsControllerCompat(window, window.decorView)
        ctl.isAppearanceLightStatusBars = light
        ctl.isAppearanceLightNavigationBars = light
    }

    override fun onDestroy() {
        ytb.destroy()
        super.onDestroy()
    }

    override fun onStart() {
        super.onStart()
        Relay.start()
        Lan.start()
    }

    override fun onStop() {
        Relay.stop()
        Lan.stop()
        super.onStop()
    }

    private fun askPermissions() {
        val need = ArrayList<String>()
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (Build.VERSION.SDK_INT < 29 && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        if (need.isNotEmpty()) requestPermissions(need.toTypedArray(), 7)
    }

    /** a link shared from another app, or a speeding://pair... link opened from the camera */
    private fun handleIntent(i: Intent?) {
        if (i == null) return
        if (i.action == Intent.ACTION_SEND || i.action == Intent.ACTION_SEND_MULTIPLE) {
            // files shared from the gallery / Files app go straight to the PC (when the PC file transfer is linked)
            val uris = ArrayList<Uri>()
            val many: ArrayList<Uri>?
            val one: Uri?
            if (Build.VERSION.SDK_INT >= 33) {
                many = i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                one = i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                many = i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
                @Suppress("DEPRECATION")
                one = i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
            }
            if (many != null) uris.addAll(many)
            if (one != null) uris.add(one)
            if (uris.isNotEmpty()) {
                if (Store.lanLinked) {
                    for (u in uris) Lan.upload(this, u)
                    Toasts.push("lansent")
                } else {
                    Toasts.push("lanfirst")
                }
                return
            }
            val text = i.getStringExtra(Intent.EXTRA_TEXT) ?: ""
            val m = Regex("https?://\\S+").find(text)
            if (m != null) shared = m.value
        } else if (i.action == Intent.ACTION_VIEW) {
            val d = i.dataString ?: ""
            if (d.startsWith("speeding://")) linkAsync(d)
        }
    }

    private fun linkAsync(text: String) {
        Thread {
            // ONE code from Windows: speeding://pair?id=..&k=..&s=..&h=ip:port&t=token
            // (id/k/s = link through the website, h/t = file transfer over the same Wi-Fi).
            // An old code that is only a local address (http://...) still works.
            val t = text.trim()
            if (t.startsWith("http://")) {
                val e = Lan.link(t)
                Toasts.push(if (e.isEmpty()) "lanlinked" else e)
            } else {
                var lan = ""
                try {
                    val u = Uri.parse(t)
                    val h = u.getQueryParameter("h") ?: ""
                    val k = u.getQueryParameter("t") ?: ""
                    if (h.isNotEmpty() && k.isNotEmpty()) lan = "http://" + h + "/?t=" + k
                    val wm = Wol.clean(u.getQueryParameter("m") ?: "")   // the PC's MAC address, to turn it on later
                    if (wm.isNotEmpty()) Store.wolMac = wm
                } catch (e: Exception) {
                    // no Wi-Fi part in the code
                }
                val r = Relay.link(t)
                val l = if (lan.isEmpty()) "" else Lan.link(lan)
                Toasts.push(
                    when {
                        r.isEmpty() && l.isEmpty() -> "linked"
                        r.isEmpty() -> "linked"          // linked to the PC; only the Wi-Fi part failed (other network)
                        lan.isNotEmpty() && l.isEmpty() -> "lanlinked"   // website unreachable, Wi-Fi works
                        else -> r
                    }
                )
            }
        }.start()
    }

    private fun openSaved(id: String) {
        val j = JobManager.find(id) ?: return
        try {
            val u = Uri.parse(j.saved)
            val type = contentResolver.getType(u) ?: "*/*"
            val v = Intent(Intent.ACTION_VIEW)
            v.setDataAndType(u, type)
            v.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(v)
        } catch (e: Exception) {
            try {
                startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e2: Exception) {
                Toasts.push("noopen")
            }
        }
    }

    /** what the page can ask the app to do (the page asks for the whole picture every second) */
    inner class Native {
        @JavascriptInterface
        fun state(): String {
            val o = JSONObject()
            o.put("engine", JSONObject().put("ready", Engine.ready).put("failed", Engine.failed).put("msg", Engine.msg).put("version", Engine.version).put("updating", Engine.updating))
            val a = JSONArray()
            for (j in JobManager.list()) a.put(JobManager.json(j))
            o.put("jobs", a)
            o.put("pc", JSONObject().put("linked", Store.linked).put("name", Relay.pcName).put("online", Relay.pcOnline).put("waiting", Relay.waiting).put("err", Relay.err))
            o.put("remote", Relay.snapshot())
            o.put("lan", Lan.json())
            o.put("settings", JSONObject().put("threads", Store.threads).put("limit", Store.limit).put("jobs", Store.jobs).put("lang", Store.lang).put("accent", Store.accent).put("theme", Store.theme).put("wolmac", Wol.pretty(Store.wolMac)).put("wolhost", Store.wolHost).put("wolport", Store.wolPort))
            val t = JSONArray()
            while (true) {
                val x = Toasts.q.poll() ?: break
                t.put(x)
            }
            o.put("speed", SpeedTest.json())
            o.put("toasts", t)
            o.put("shared", shared)
            shared = ""
            return o.toString()
        }

        /** download here, on the phone */
        @JavascriptInterface
        fun add(url: String, mode: String): Boolean = JobManager.add(url, mode)

        /** send to the PC (the answer comes back as a message on the next refresh) */
        @JavascriptInterface
        fun sendPc(url: String, mode: String) {
            Thread {
                val u = url.trim()
                if (!Regex("^(https?://|magnet:\\?)\\S+$", RegexOption.IGNORE_CASE).matches(u)) {
                    Toasts.push("badlink")
                    return@Thread
                }
                val e = Relay.send(u, mode, "")
                Toasts.push(if (e.isEmpty()) "sent" else e)
            }.start()
        }

        @JavascriptInterface
        fun act(id: String, a: String) {
            when (a) {
                "pause" -> JobManager.pause(id)
                "resume" -> JobManager.resume(id)
                "remove" -> JobManager.remove(id)
                "open" -> openSaved(id)
            }
        }

        @JavascriptInterface
        fun remoteAct(rid: String, a: String) {
            Thread { Relay.act(rid, a) }.start()
        }

        @JavascriptInterface
        fun scan() {
            runOnUiThread {
                val o = ScanOptions()
                o.setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                o.setBeepEnabled(false)
                o.setPrompt("")
                scanner.launch(o)
            }
        }

        /** turn on the PC: sends the Wake-on-LAN signal (at home and, when a home address is set, from outside) */
        @JavascriptInterface
        fun wake() {
            Thread { Toasts.push(Wol.wake()) }.start()
        }

        @JavascriptInterface
        fun unlink() {
            Relay.unlink()
        }

        /** choose files on the phone and send them to the PC over Wi-Fi */
        @JavascriptInterface
        fun lanPick() {
            runOnUiThread { picker.launch(arrayOf("*/*")) }
        }

        @JavascriptInterface
        fun lanDownload(id: String) {
            Lan.download(this@MainActivity, id)
        }

        @JavascriptInterface
        fun lanClear(id: String) {
            Lan.remove(id)
        }

        @JavascriptInterface
        fun lanUnlink() {
            Lan.unlink()
        }

        @JavascriptInterface
        fun setSettings(json: String) {
            try {
                val o = JSONObject(json)
                if (o.has("threads")) Store.threads = o.getInt("threads")
                if (o.has("limit")) Store.limit = o.getInt("limit")
                if (o.has("jobs")) Store.jobs = o.getInt("jobs")
                if (o.has("lang")) Store.lang = o.getString("lang")
                if (o.has("wolmac")) {
                    val raw = o.getString("wolmac").trim()
                    if (raw.isEmpty()) Store.wolMac = ""
                    else {
                        val m = Wol.clean(raw)
                        if (m.isEmpty()) Toasts.push("wakebadmac") else Store.wolMac = m
                    }
                }
                if (o.has("wolhost")) {
                    val (h, p) = Wol.splitHost(o.getString("wolhost"))
                    Store.wolHost = h.take(100)
                    if (p != null) Store.wolPort = p
                }
                if (o.has("wolport") && !(o.has("wolhost") && Wol.splitHost(o.getString("wolhost")).second != null)) Store.wolPort = o.getInt("wolport")
                if (o.has("accent")) Store.accent = o.getString("accent")
                if (o.has("theme")) {
                    Store.theme = o.getString("theme")
                    runOnUiThread { applyTheme() }
                }
                JobManager.pump()
            } catch (e: Exception) {
                // ignore a malformed message
            }
        }

        @JavascriptInterface
        fun paste(): String {
            return try {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.primaryClip?.getItemAt(0)?.coerceToText(this@MainActivity)?.toString() ?: ""
            } catch (e: Exception) {
                ""
            }
        }

        @JavascriptInterface
        fun systemLang(): String = resources.configuration.locales[0].language

        @JavascriptInterface
        fun speedStart() = SpeedTest.start()

        @JavascriptInterface
        fun speedStop() = SpeedTest.stop()

        /** pick a video site (YouTube, Dailymotion, Vimeo, Internet Archive) and open it inside the app (a browser with download buttons); mode = the quality / format chosen on the Downloads page */
        @JavascriptInterface
        fun ytOpen(mode: String) {
            runOnUiThread { ytb.choose(mode) }
        }

        /** open the site picked in the page's own list (index follows the order in YtBrowser) */
        @JavascriptInterface
        fun ytOpenSite(mode: String, index: Int) {
            runOnUiThread { ytb.open(mode, index) }
        }

        @JavascriptInterface
        fun ytSearch(mode: String, query: String) {
            runOnUiThread { ytb.search(mode, query) }
        }

        @JavascriptInterface
        fun updateEngine() {
            Thread { Toasts.push(Engine.update(this@MainActivity)) }.start()
        }
    }
}
