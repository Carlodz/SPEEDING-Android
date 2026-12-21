package app.speeding.android

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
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
import org.json.JSONArray
import org.json.JSONObject

/**
 * Video sites inside the app, like a browser: YouTube, Dailymotion, Vimeo, Internet Archive, TED, Twitch, ARTE, PBS, DW, Al Jazeera (free / licensed content).
 * A WebView with a bar on top. Browse, search and open any video; the bar's buttons download the video that is open
 * (on the phone, or send it to the PC) with the quality / format chosen on the Downloads page.
 */
class YtBrowser(private val act: AppCompatActivity, private val root: FrameLayout) {
    private var panel: LinearLayout? = null
    private var wv: WebView? = null
    private var title: TextView? = null
    private var bar: LinearLayout? = null
    private var bDl: TextView? = null
    private var bPc: TextView? = null
    private var mode = "auto"
    private var video = ""

    private class Site(val name: String, val home: String, val hosts: List<String>, val video: List<Regex>, val canon: (MatchResult) -> String)

    private val V1 = Regex("^https?://(?:www\\.|m\\.|music\\.)?youtube\\.com/(?:watch\\?(?:[^#]*&)?v=|shorts/|live/)([A-Za-z0-9_-]{6,20})")
    private val V2 = Regex("^https?://youtu\\.be/([A-Za-z0-9_-]{6,20})")
    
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

    private fun shape(fill: Int, stroke: Int = 0): GradientDrawable {
        val g = GradientDrawable()
        g.cornerRadius = dp(22).toFloat()
        g.setColor(fill)
        if (stroke != 0) g.setStroke(dp(1), stroke)
        return g
    }

    private fun button(text: String, size: Float, w: Int): TextView {
        val b = TextView(act)
        b.text = text
        b.textSize = size
        b.typeface = Typeface.DEFAULT_BOLD
        b.gravity = Gravity.CENTER
        b.minWidth = dp(w)
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40))
        lp.marginStart = dp(8)
        b.layoutParams = lp
        b.setPadding(dp(12), 0, dp(12), 0)
        return b
    }

    private fun accentHex(): String = when (Store.accent) {
        "blue" -> "#6aa8ff"
        "green" -> "#5fd68a"
        "orange" -> "#ffa35f"
        "pink" -> "#ff7ab8"
        "red" -> "#ff6b6b"
        else -> "#a099ff"
    }

    /** colours and texts of the top bar follow the app's accent and language (they can change between openings) */
    private fun paintBar() {
        val c = Color.parseColor(accentHex())
        val l = lang()
        bar?.layoutDirection = if (l == "ar") View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        bDl?.text = when (l) { "ar" -> "↓ تنزيل"; "fr" -> "↓ Télécharger"; else -> "↓ Download" }
        bDl?.setTextColor(Color.parseColor("#0b0b10"))
        bDl?.background = shape(c)
        bPc?.text = "PC"
        bPc?.setTextColor(c)
        bPc?.background = shape(Color.TRANSPARENT, c)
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
        bar.setBackgroundColor(Color.parseColor("#141416"))
        bar.setPadding(dp(10), 0, dp(10), 0)
        val close = button("✕", 18f, 40)
        close.setTextColor(Color.WHITE)
        close.background = shape(Color.parseColor("#26262b"))
        (close.layoutParams as LinearLayout.LayoutParams).marginStart = 0
        close.setPadding(0, 0, 0, 0)
        close.setOnClickListener { close() }
        val t = TextView(act)
        t.setTextColor(Color.WHITE)
        t.textSize = 14f
        t.setPadding(dp(10), 0, dp(4), 0)
        t.maxLines = 1
        t.ellipsize = TextUtils.TruncateAt.END
        t.text = "YouTube"
        t.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        val dl = button("", 14f, 72)
        dl.setOnClickListener { download() }
        val pc = button("", 13f, 48)
        pc.setOnClickListener { sendPc() }
        bar.addView(close)
        bar.addView(t)
        bar.addView(pc)
        bar.addView(dl)
        p.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(64)))

        val w = WebView(act)
        w.setBackgroundColor(Color.BLACK)
        val s = w.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.allowFileAccess = false
        s.allowContentAccess = false
        w.addJavascriptInterface(Bridge(), "SpeedingDl")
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
                inject(view)
            }

            override fun onPageFinished(view: WebView, url: String?) {
                inject(view)
            }
        }
        p.addView(w, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(p, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        panel = p
        this.bar = bar
        wv = w
        title = t
        bDl = dl
        bPc = pc
        onUrl("")
    }

    /** called by the page script when a download button on a result is tapped */
    private inner class Bridge {
        @JavascriptInterface
        fun dl(href: String): String {
            val u = href.trim()
            for (r in site.video) {
                val m = r.find(u) ?: continue
                return if (JobManager.add(site.canon(m), mode)) {
                    say("Download started", "بدأ التنزيل", "Téléchargement lancé")
                    "ok"
                } else {
                    say("Already downloading", "قيد التنزيل بالفعل", "Déjà en cours")
                    "dup"
                }
            }
            return "bad"
        }
    }

    /** puts a download button on every video thumbnail of the page (search results, home, related videos) */
    private fun inject(v: WebView) {
        if (panel?.visibility != View.VISIBLE) return
        val pats = JSONArray()
        site.video.forEach { pats.put(it.pattern) }
        val js = SCAN_JS
            .replace("%RES%", pats.toString())
            .replace("%COLOR%", JSONObject.quote(accentHex()))
        v.evaluateJavascript(js, null)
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
        paintBar()
        onUrl("")
        panel?.visibility = View.VISIBLE
        val w = wv ?: return
        w.onResume()
        val u = w.url
        if (u == null || u == "about:blank") w.loadUrl(site.home)
    }

    /** open YouTube on the results of a search typed in the app */
    fun search(m: String, q: String) {
        open(m, 0)
        wv?.loadUrl("https://m.youtube.com/results?search_query=" + Uri.encode(q))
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

    private val SCAN_JS = """
(function(){
  var S = window.__spd = window.__spd || {};
  S.res = %RES%.map(function(x){ return new RegExp(x); });
  S.color = %COLOR%;
  if (S.on) { S.scan(); return; }
  S.on = true;
  var st = document.createElement('style');
  st.textContent = '.spd-dl{position:absolute;top:6px;right:6px;z-index:2147483000;min-width:34px;height:34px;padding:0 10px;box-sizing:border-box;border-radius:17px;font:700 16px/34px sans-serif;text-align:center;color:#0b0b10;box-shadow:0 2px 8px rgba(0,0,0,.55);-webkit-tap-highlight-color:transparent;pointer-events:auto}.spd-dl.done{opacity:.75}';
  document.head.appendChild(st);
  function isVid(h){ for (var i=0;i<S.res.length;i++){ if (S.res[i].test(h)) return true; } return false; }
  S.scan = function(){
    var as = document.querySelectorAll('a[href]');
    var seen = {};
    for (var i=0;i<as.length;i++){
      var a = as[i];
      var old = a.querySelector('.spd-dl');
      if (old) { old.style.background = S.color; continue; }
      var h = a.href;
      if (!h || !isVid(h)) continue;
      if (!(a.querySelector('img,canvas,[class*="thumbnail"]') || /thumbnail/i.test(a.className))) continue;
      var r = a.getBoundingClientRect();
      if (r.width < 90 || r.height < 50) continue;
      var key = h + '@' + Math.round(r.top + window.scrollY);
      if (seen[key]) continue;
      seen[key] = 1;
      if (getComputedStyle(a).position === 'static') a.style.position = 'relative';
      var b = document.createElement('div');
      b.className = 'spd-dl';
      b.textContent = '\u2193';
      b.style.background = S.color;
      b.setAttribute('data-href', h);
      a.appendChild(b);
    }
  };
  window.addEventListener('click', function(e){
    var b = e.target && e.target.closest ? e.target.closest('.spd-dl') : null;
    if (!b) return;
    e.preventDefault();
    e.stopImmediatePropagation();
    var res = 'bad';
    try { res = window.SpeedingDl.dl(b.getAttribute('data-href')); } catch (x) {}
    b.textContent = (res === 'bad') ? '!' : '\u2713';
    b.classList.add('done');
  }, true);
  var t = null;
  function later(){ if (t) return; t = setTimeout(function(){ t = null; S.scan(); }, 300); }
  new MutationObserver(later).observe(document.documentElement, {childList:true, subtree:true});
  window.addEventListener('scroll', later, {passive:true});
  S.scan();
})();
    """
}
