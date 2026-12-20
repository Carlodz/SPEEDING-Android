package app.speeding.android

import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Video sites inside the app, like a browser: YouTube, Dailymotion, Vimeo, Internet Archive, TED, Twitch, ARTE, PBS, DW, Al Jazeera (free / licensed content).
 * A WebView with a bar on top. Browse, search and open any video; the bar's buttons download the video that is open
 * (on the phone, or send it to the PC) with the quality / format chosen on the Downloads page.
 */
class YtBrowser(private val act: AppCompatActivity, private val root: FrameLayout) {
    private var panel: LinearLayout? = null
    private var wv: WebView? = null
    private var title: TextView? = null
    private var bDl: TextView? = null
    private var bPc: TextView? = null
    private var mode = "auto"
    private var video = ""

    private class Site(val name: String, val home: String, val hosts: List<String>, val video: List<Regex>, val canon: (MatchResult) -> String)

    private val V1 = Regex("^https?://(?:www\\.|m\\.|music\\.)?youtube\\.com/(?:watch\\?(?:[^#]*&)?v=|shorts/|live/)([A-Za-z0-9_-]{6,20})")
    private val V2 = Regex("^https?://youtu\\.be/([A-Za-z0-9_-]{6,20})")
    private val accent = Color.parseColor("#a099ff")

    private val sites = listOf(
        Site("YouTube", "https://m.youtube.com/", listOf("youtube.com", "youtu.be", "google.com", "gstatic.com"), listOf(V1, V2)) {
            "https://www.youtube.com/watch?v=" + it.groupValues[1]
        },
        Site(
            "Dailymotion", "https://www.dailymotion.com/", listOf("dailymotion.com", "dai.ly"),
            listOf(Regex("^https?://(?:www\\.)?dailymotion\\.com/video/([A-Za-z0-9]+)"), Regex("^https?://dai\\.ly/([A-Za-z0-9]+)"))
        ) { "https://www.dailymotion.com/video/" + it.groupValues[1] },
        Site(
            "Vimeo", "https://vimeo.com/", listOf("vimeo.com"),
            listOf(Regex("^https?://(?:www\\.)?vimeo\\.com/(?:channels/[^/]+/|groups/[^/]+/videos/)?(\\d{5,12})(?:[/?#]|$)"))
        ) { "https://vimeo.com/" + it.groupValues[1] },
        Site(
            "Internet Archive", "https://archive.org/details/movies", listOf("archive.org"),
            listOf(Regex("^https?://archive\\.org/details/(?!(?:movies|audio|texts|software|image|etree|prelinger)(?:[/?#]|$))([A-Za-z0-9_.\\-]+)"))
        ) { "https://archive.org/details/" + it.groupValues[1] },
        Site(
            "TED", "https://www.ted.com/talks", listOf("ted.com"),
            listOf(Regex("^https?://(?:www\\.)?ted\\.com/talks/[A-Za-z0-9_]+"))
        ) { it.value },
        Site(
            "Twitch", "https://m.twitch.tv/", listOf("twitch.tv"),
            listOf(
                Regex("^https?://(?:www\\.|m\\.)?twitch\\.tv/videos/\\d+"),
                Regex("^https?://clips\\.twitch\\.tv/[A-Za-z0-9_-]+"),
                Regex("^https?://(?:www\\.|m\\.)?twitch\\.tv/[^/?#]+/clip/[A-Za-z0-9_-]+")
            )
        ) { it.value },
        Site(
            "ARTE", "https://www.arte.tv/ar/", listOf("arte.tv"),
            listOf(Regex("^https?://(?:www\\.)?arte\\.tv/(?:en|fr|de|es|it|pl|ar)/videos/\\d{6}-\\d{3}-[AF]"))
        ) { it.value },
        Site(
            "PBS", "https://www.pbs.org/video/", listOf("pbs.org"),
            listOf(Regex("^https?://(?:www\\.)?pbs\\.org/video/[A-Za-z0-9-]+"))
        ) { it.value },
        Site(
            "DW", "https://www.dw.com/ar/", listOf("dw.com"),
            listOf(Regex("^https?://(?:www\\.)?dw\\.com/[a-z]{2}/[^/?#]+/(?:av|video)-\\d+"))
        ) { it.value },
        Site(
            "Al Jazeera", "https://www.aljazeera.net/", listOf("aljazeera.net", "aljazeera.com"),
            listOf(Regex("^https?://(?:www\\.)?aljazeera\\.(?:com|net)/(?:programs?/[^/]+|(?:feature|video|new)s?)/\\d{4}/\\d{1,2}/\\d{1,2}/[^/?&#]+"))
        ) { it.value }
    )
    private var site = sites[0]

    val visible: Boolean get() = panel?.visibility == View.VISIBLE

    private fun dp(v: Int) = (v * act.resources.displayMetrics.density).toInt()

    private fun lang(): String {
        val l = Store.lang.ifEmpty { act.resources.configuration.locales[0].language }
        return if (l == "ar" || l == "fr") l else "en"
    }

    private fun say(en: String, ar: String, fr: String) {
        val m = when (lang()) { "ar" -> ar; "fr" -> fr; else -> en }
        act.runOnUiThread { Toast.makeText(act, m, Toast.LENGTH_SHORT).show() }
    }

    private fun button(text: String, size: Float, w: Int): TextView {
        val b = TextView(act)
        b.text = text
        b.textSize = size
        b.typeface = Typeface.DEFAULT_BOLD
        b.setTextColor(accent)
        b.gravity = Gravity.CENTER
        b.minWidth = dp(w)
        b.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT)
        b.setPadding(dp(8), 0, dp(8), 0)
        return b
    }

    private fun build() {
        val p = LinearLayout(act)
        p.orientation = LinearLayout.VERTICAL
        p.setBackgroundColor(Color.parseColor("#07060f"))
        p.visibility = View.GONE
        ViewCompat.setOnApplyWindowInsetsListener(p) { v, i ->
            val b = i.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(0, b.top, 0, b.bottom)
            i
        }

        val bar = LinearLayout(act)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setBackgroundColor(Color.parseColor("#0d0c18"))
        val close = button("✕", 20f, 44)
        close.setOnClickListener { close() }
        val t = TextView(act)
        t.setTextColor(Color.WHITE)
        t.textSize = 13f
        t.maxLines = 1
        t.ellipsize = TextUtils.TruncateAt.END
        t.text = "YouTube"
        t.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        val dl = button("↓", 24f, 44)
        dl.setOnClickListener { download() }
        val pc = button("PC", 14f, 44)
        pc.setOnClickListener { sendPc() }
        bar.addView(close)
        bar.addView(t)
        bar.addView(dl)
        bar.addView(pc)
        p.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)))

        val w = WebView(act)
        w.setBackgroundColor(Color.BLACK)
        val s = w.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.allowFileAccess = false
        s.allowContentAccess = false
        CookieManager.getInstance().setAcceptCookie(true)
        w.webChromeClient = object : WebChromeClient() {
            override fun onReceivedTitle(view: WebView, tt: String?) {
                if (!tt.isNullOrBlank()) t.text = tt.removeSuffix(" - YouTube")
                else t.text = site.name
            }
        }
        w.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                if (!req.isForMainFrame) return false
                val u = req.url
                val h = u.host ?: ""
                val ok = u.scheme == "https" && site.hosts.any { d -> h == d || h.endsWith(".$d") }
                return !ok   // stay on the chosen site: other sites and app links (vnd.youtube:, intent:) are blocked
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                onUrl(url ?: "")
            }
        }
        p.addView(w, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(p, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        panel = p
        wv = w
        title = t
        bDl = dl
        bPc = pc
        onUrl("")
    }

    /** the address changed (YouTube changes pages without reloading): is a video open now? */
    private fun onUrl(url: String) {
        var m: MatchResult? = null
        for (r in site.video) {
            m = r.find(url)
            if (m != null) break
        }
        video = if (m != null) site.canon(m) else ""
        val a = if (video.isEmpty()) 0.35f else 1f
        bDl?.alpha = a
        bPc?.alpha = a
    }

    /** the YouTube icon: pick a site, then it opens inside the app */
    fun choose(m: String) {
        val l = lang()
        val head = when (l) { "ar" -> "اختر موقعاً"; "fr" -> "Choisir un site"; else -> "Choose a site" }
        AlertDialog.Builder(act)
            .setTitle(head)
            .setItems(sites.map { it.name }.toTypedArray()) { _, i -> open(m, i) }
            .show()
    }

    fun open(m: String, index: Int) {
        mode = m.ifEmpty { "auto" }
        site = sites[index.coerceIn(0, sites.size - 1)]
        if (panel == null) build()
        title?.text = site.name
        onUrl("")
        panel?.visibility = View.VISIBLE
        val w = wv ?: return
        w.onResume()
        val u = w.url
        if (u == null || u == "about:blank") w.loadUrl(site.home)
    }

    fun close() {
        panel?.visibility = View.GONE
        wv?.loadUrl("about:blank")   // stops the sound
        wv?.clearHistory()
        wv?.onPause()
        video = ""
    }

    /** the Back button: a page back inside YouTube, then close. Returns false when the browser is not open. */
    fun back(): Boolean {
        if (!visible) return false
        val w = wv ?: return false
        val l = w.copyBackForwardList()
        val i = l.currentIndex
        if (i > 0 && l.getItemAtIndex(i - 1).url != "about:blank") w.goBack() else close()
        return true
    }

    fun destroy() {
        wv?.destroy()
        wv = null
    }

    private fun download() {
        if (video.isEmpty()) {
            say("Open a video first", "افتح فيديو أولاً", "Ouvrez d’abord une vidéo")
            return
        }
        if (JobManager.add(video, mode)) say("Download started", "بدأ التنزيل", "Téléchargement lancé")
        else say("Already downloading", "قيد التنزيل بالفعل", "Déjà en cours")
    }

    private fun sendPc() {
        if (video.isEmpty()) {
            say("Open a video first", "افتح فيديو أولاً", "Ouvrez d’abord une vidéo")
            return
        }
        if (!Store.linked) {
            say("Link a PC first (PC tab)", "اربط حاسوباً أولاً (تبويب الحاسوب)", "Liez d’abord un PC (onglet PC)")
            return
        }
        val v = video
        val m = mode
        Thread {
            val e = Relay.send(v, m, "")
            if (e.isEmpty()) say("Sent to the PC", "أُرسل إلى الحاسوب", "Envoyé au PC")
            else say("Could not send to the PC", "تعذّر الإرسال إلى الحاسوب", "Envoi au PC impossible")
        }.start()
    }
}
