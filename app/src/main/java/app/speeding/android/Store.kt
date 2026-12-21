package app.speeding.android

import android.content.Context
import android.content.SharedPreferences
import java.util.concurrent.ConcurrentLinkedQueue

/** Messages for the screen: the page picks them up on its next refresh and shows them translated. */
object Toasts {
    val q = ConcurrentLinkedQueue<String>()
    fun push(key: String) {
        q.add(key)
    }
}

/** Settings and the link to the PC, kept on the phone. */
object Store {
    const val DEFAULT_SITE = "https://speeding-carlo.onrender.com"
    private lateinit var sp: SharedPreferences

    fun init(c: Context) {
        sp = c.getSharedPreferences("speeding", Context.MODE_PRIVATE)
    }

    var threads: Int
        get() = sp.getInt("threads", 8)
        set(v) = sp.edit().putInt("threads", v.coerceIn(1, 16)).apply()

    /** speed limit in MB/s, 0 = none */
    var limit: Int
        get() = sp.getInt("limit", 0)
        set(v) = sp.edit().putInt("limit", v.coerceIn(0, 100)).apply()

    /** downloads at the same time */
    var jobs: Int
        get() = sp.getInt("jobs", 2)
        set(v) = sp.edit().putInt("jobs", v.coerceIn(1, 4)).apply()

    /** "" = follow the phone's language */
    var lang: String
        get() = sp.getString("lang", "") ?: ""
        set(v) = sp.edit().putString("lang", v).apply()

    /** look of the app: dark | light */
    var theme: String
        get() = (sp.getString("theme", "dark") ?: "dark").let { if (it == "light") it else "dark" }
        set(v) = sp.edit().putString("theme", v).apply()

    /** accent color of the app: violet | blue | green | orange | pink | red */
    var accent: String
        get() = (sp.getString("accent", "violet") ?: "violet").let { if (it in listOf("violet", "blue", "green", "orange", "pink", "red")) it else "violet" }
        set(v) = sp.edit().putString("accent", v).apply()

    var lastEngineCheck: Long
        get() = sp.getLong("engchk", 0L)
        set(v) = sp.edit().putLong("engchk", v).apply()

    // ---- link to the PC ----
    var pcId: String
        get() = sp.getString("pcid", "") ?: ""
        set(v) = sp.edit().putString("pcid", v).apply()
    var pcKey: String
        get() = sp.getString("pckey", "") ?: ""
        set(v) = sp.edit().putString("pckey", v).apply()
    var site: String
        get() = sp.getString("site", DEFAULT_SITE) ?: DEFAULT_SITE
        set(v) = sp.edit().putString("site", v).apply()
    var pcName: String
        get() = sp.getString("pcname", "") ?: ""
        set(v) = sp.edit().putString("pcname", v).apply()
    var sent: String
        get() = sp.getString("sent", "[]") ?: "[]"
        set(v) = sp.edit().putString("sent", v).apply()

    // ---- file transfer over the same Wi-Fi (PC address from the Windows "File transfer" QR code) ----
    var lanBase: String
        get() = sp.getString("lanbase", "") ?: ""
        set(v) = sp.edit().putString("lanbase", v).apply()
    var lanKey: String
        get() = sp.getString("lankey", "") ?: ""
        set(v) = sp.edit().putString("lankey", v).apply()
    var lanHost: String
        get() = sp.getString("lanhost", "") ?: ""
        set(v) = sp.edit().putString("lanhost", v).apply()
    val lanLinked: Boolean get() = lanBase.isNotEmpty() && lanKey.isNotEmpty()

    fun clearLan() {
        sp.edit().remove("lanbase").remove("lankey").remove("lanhost").apply()
    }

    // ---- turn on the PC (Wake-on-LAN) ----
    var wolMac: String
        get() = sp.getString("wolmac", "") ?: ""
        set(v) = sp.edit().putString("wolmac", v).apply()
    var wolHost: String
        get() = sp.getString("wolhost", "") ?: ""
        set(v) = sp.edit().putString("wolhost", v).apply()
    var wolPort: Int
        get() = sp.getInt("wolport", 9)
        set(v) = sp.edit().putInt("wolport", v.coerceIn(1, 65535)).apply()

    val linked: Boolean get() = pcId.isNotEmpty() && pcKey.isNotEmpty()

    fun clearPair() {
        sp.edit().remove("pcid").remove("pckey").remove("pcname").putString("sent", "[]").apply()
    }
}
