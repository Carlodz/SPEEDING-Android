package app.speeding.android

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

/**
 * File transfer with SPEEDING for Windows over the same Wi-Fi (no website, no internet needed).
 * The PC shows a QR code with its address (http://192.168.x.x:port/?t=secret). After scanning it:
 *  - files the PC shared appear here and can be downloaded to Downloads/Speeding;
 *  - files picked on the phone (or shared to SPEEDING from another app) are sent to the PC.
 */
object Lan {
    class Tr(val id: String, val up: Boolean, val name: String) {
        @Volatile var size = 0L
        @Volatile var got = 0L
        @Volatile var state = "run"      // run | done | fail
        @Volatile var msg = ""
        val t = System.currentTimeMillis()
    }

    private val BASE = Regex("^http://(10\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}|192\\.168\\.\\d{1,3}\\.\\d{1,3}|172\\.(1[6-9]|2\\d|3[01])\\.\\d{1,3}\\.\\d{1,3}|100\\.(6[4-9]|[7-9]\\d|1[01]\\d|12[0-7])\\.\\d{1,3}\\.\\d{1,3}):\\d{2,5}$")
    private val KEY = Regex("^[a-f0-9]{32}$")

    private val trs = ArrayList<Tr>()
    private var files = JSONArray()
    @Volatile var online = false
    @Volatile var host = ""
    @Volatile private var running = false
    private var thread: Thread? = null

    private class Res(val code: Int, val json: JSONObject?)

    private fun open(path: String, method: String, ms: Int): HttpURLConnection {
        val c = URL(Store.lanBase + path + (if (path.contains("?")) "&" else "?") + "t=" + Store.lanKey).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = ms
        c.readTimeout = ms
        return c
    }

    private fun getJson(path: String, ms: Int): Res {
        val c = open(path, "GET", ms)
        try {
            val code = c.responseCode
            val text = (if (code >= 400) c.errorStream else c.inputStream)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            return Res(code, try { JSONObject(text) } catch (e: Exception) { null })
        } finally {
            c.disconnect()
        }
    }

    /** the text of the PC's file-transfer QR code; returns "" when linked, else an error word for the screen */
    fun link(text: String): String {
        val u = try { Uri.parse(text.trim()) } catch (e: Exception) { return "badqr" }
        if (u.scheme != "http" || u.host == null || u.port <= 0) return "badqr"
        val base = "http://" + u.host + ":" + u.port
        val key = u.getQueryParameter("t") ?: ""
        if (!BASE.matches(base) || !KEY.matches(key)) return "badqr"
        Store.lanBase = base
        Store.lanKey = key
        return try {
            val r = getJson("/api/list", 6000)
            if (r.code != 200 || r.json == null) {
                Store.clearLan()
                if (r.code == 401) "badqr" else "lanfail"
            } else {
                host = r.json.optString("host")
                Store.lanHost = host
                files = r.json.optJSONArray("files") ?: JSONArray()
                online = true
                start()
                ""
            }
        } catch (e: Exception) {
            Store.clearLan()
            "lanfail"
        }
    }

    fun unlink() {
        Store.clearLan()
        online = false
        host = ""
        files = JSONArray()
        stop()
    }

    fun start() {
        if (running || !Store.lanLinked) return
        running = true
        val t = Thread {
            while (running && Store.lanLinked) {
                poll()
                try { Thread.sleep(3000) } catch (e: InterruptedException) { break }
            }
            running = false
        }
        t.isDaemon = true
        thread = t
        t.start()
    }

    fun stop() {
        running = false
        thread?.interrupt()
    }

    private fun poll() {
        try {
            val r = getJson("/api/list", 5000)
            if (r.code == 200 && r.json != null) {
                online = true
                host = r.json.optString("host", host)
                files = r.json.optJSONArray("files") ?: JSONArray()
            } else {
                online = false
            }
        } catch (e: Exception) {
            online = false
        }
    }

    private fun safe(n: String): String {
        val s = n.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001f]"), "_").trimStart('.').trim()
        return if (s.isEmpty()) "file" else s.take(180)
    }

    private fun add(tr: Tr) {
        synchronized(trs) {
            trs.add(0, tr)
            while (trs.size > 30) trs.removeAt(trs.size - 1)
        }
    }

    fun remove(id: String) {
        synchronized(trs) { trs.removeAll { it.id == id && it.state != "run" } }
    }

    /** PC -> phone */
    fun download(ctx: Context, fileId: String) {
        if (!Store.lanLinked) return
        var name = "file"
        var size = 0L
        for (i in 0 until files.length()) {
            val o = files.optJSONObject(i) ?: continue
            if (o.optString("id") == fileId) {
                name = safe(o.optString("name"))
                size = o.optLong("size")
            }
        }
        val tr = Tr(UUID.randomUUID().toString(), false, name)
        tr.size = size
        add(tr)
        Thread {
            try {
                val c = open("/dl/" + URLEncoder.encode(fileId, "UTF-8"), "GET", 15000)
                try {
                    if (c.responseCode != 200) throw IOException("HTTP " + c.responseCode)
                    if (c.contentLengthLong > 0) tr.size = c.contentLengthLong
                    c.inputStream.use { inp -> saveStream(ctx, name, inp, tr) }
                } finally {
                    c.disconnect()
                }
                tr.state = "done"
            } catch (e: Exception) {
                tr.state = "fail"
                tr.msg = e.message ?: "error"
            }
        }.start()
    }

    private fun saveStream(ctx: Context, name: String, inp: java.io.InputStream, tr: Tr) {
        val ext = name.substringAfterLast('.', "").lowercase()
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
        val buf = ByteArray(256 * 1024)
        if (Build.VERSION.SDK_INT >= 29) {
            val cv = ContentValues()
            cv.put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            cv.put(MediaStore.MediaColumns.MIME_TYPE, mime)
            cv.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Speeding")
            cv.put(MediaStore.MediaColumns.IS_PENDING, 1)
            val cr = ctx.contentResolver
            val uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv) ?: throw IOException("Could not create the file in Downloads")
            try {
                val out = cr.openOutputStream(uri) ?: throw IOException("Could not write to Downloads")
                out.use { o ->
                    while (true) {
                        val n = inp.read(buf)
                        if (n < 0) break
                        o.write(buf, 0, n)
                        tr.got += n
                    }
                }
            } catch (e: Exception) {
                try { cr.delete(uri, null, null) } catch (x: Exception) { }
                throw e
            }
            val done = ContentValues()
            done.put(MediaStore.MediaColumns.IS_PENDING, 0)
            cr.update(uri, done, null, null)
        } else {
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Speeding")
            dir.mkdirs()
            val base = name.substringBeforeLast('.', name)
            var target = File(dir, name)
            var k = 1
            while (target.exists()) {
                target = File(dir, base + " (" + k + ")" + (if (ext.isEmpty()) "" else ".$ext"))
                k++
            }
            target.outputStream().use { o ->
                while (true) {
                    val n = inp.read(buf)
                    if (n < 0) break
                    o.write(buf, 0, n)
                    tr.got += n
                }
            }
            MediaScannerConnection.scanFile(ctx, arrayOf(target.absolutePath), null, null)
        }
    }

    /** phone -> PC */
    fun upload(ctx: Context, uri: Uri) {
        if (!Store.lanLinked) return
        var name = "file"
        var size = -1L
        try {
            ctx.contentResolver.query(uri, null, null, null, null)?.use { q ->
                if (q.moveToFirst()) {
                    val ni = q.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val si = q.getColumnIndex(OpenableColumns.SIZE)
                    if (ni >= 0 && !q.isNull(ni)) name = safe(q.getString(ni))
                    if (si >= 0 && !q.isNull(si)) size = q.getLong(si)
                }
            }
        } catch (e: Exception) {
            // keep the defaults
        }
        val tr = Tr(UUID.randomUUID().toString(), true, name)
        tr.size = if (size > 0) size else 0
        add(tr)
        Thread {
            try {
                val inp = ctx.contentResolver.openInputStream(uri) ?: throw IOException("Could not read the file")
                val c = open("/up?name=" + URLEncoder.encode(name, "UTF-8"), "PUT", 15000)
                try {
                    c.doOutput = true
                    c.readTimeout = 0
                    if (size >= 0) c.setFixedLengthStreamingMode(size) else c.setChunkedStreamingMode(256 * 1024)
                    c.setRequestProperty("content-type", "application/octet-stream")
                    inp.use { i ->
                        c.outputStream.use { o ->
                            val buf = ByteArray(256 * 1024)
                            while (true) {
                                val n = i.read(buf)
                                if (n < 0) break
                                o.write(buf, 0, n)
                                tr.got += n
                            }
                        }
                    }
                    if (c.responseCode != 200) throw IOException("HTTP " + c.responseCode)
                    if (tr.size == 0L) tr.size = tr.got
                } finally {
                    c.disconnect()
                }
                tr.state = "done"
            } catch (e: Exception) {
                tr.state = "fail"
                tr.msg = e.message ?: "error"
            }
        }.start()
    }

    fun json(): JSONObject {
        val o = JSONObject()
        o.put("linked", Store.lanLinked)
        o.put("online", online)
        o.put("host", if (host.isNotEmpty()) host else Store.lanHost)
        o.put("files", files)
        val a = JSONArray()
        synchronized(trs) {
            for (t in trs) {
                a.put(JSONObject().put("id", t.id).put("up", t.up).put("name", t.name).put("size", t.size).put("got", t.got).put("state", t.state).put("msg", t.msg))
            }
        }
        o.put("transfers", a)
        return o
    }
}
