package app.speeding.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat

object Notifier {
    const val CH_RUN = "speeding_run"
    const val CH_DONE = "speeding_done"

    fun channels(c: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = c.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CH_RUN, "Downloads in progress", NotificationManager.IMPORTANCE_LOW))
            nm.createNotificationChannel(NotificationChannel(CH_DONE, "Finished downloads", NotificationManager.IMPORTANCE_DEFAULT))
        }
    }

    fun open(c: Context): PendingIntent =
        PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun tr(en: String, ar: String, fr: String): String {
        val l = Store.lang.ifEmpty { java.util.Locale.getDefault().language }
        return when (l) { "ar" -> ar; "fr" -> fr; else -> en }
    }

    fun color(): Int = android.graphics.Color.parseColor(when (Store.accent) {
        "blue" -> "#6aa8ff"
        "green" -> "#5fd68a"
        "orange" -> "#ffa35f"
        "pink" -> "#ff7ab8"
        "red" -> "#ff6b6b"
        else -> "#a099ff"
    })

    fun cardId(j: Job) = ("card" + j.id).hashCode()

    private fun action(c: Context, what: String, id: String): PendingIntent {
        val i = Intent(c, DownloadService::class.java).setAction(what).putExtra("job", id)
        val f = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val code = (what + id).hashCode()
        return if (Build.VERSION.SDK_INT >= 26) PendingIntent.getForegroundService(c, code, i, f) else PendingIntent.getService(c, code, i, f)
    }

    /** the card of one download: name, progress bar, speed, time left, and two buttons */
    fun card(c: Context, j: Job): Notification {
        val paused = j.state == "paused"
        val pct = j.pct.toInt().coerceIn(0, 100)
        val info = ArrayList<String>()
        info.add("$pct%")
        if (paused) info.add(tr("Paused", "متوقف مؤقتاً", "En pause"))
        else {
            info.add("\u2066" + String.format(java.util.Locale.US, "%.1f MB/s", j.speed / 1048576.0) + "\u2069")
            if (j.eta >= 0) info.add(String.format(java.util.Locale.US, "%d:%02d", j.eta / 60, j.eta % 60))
        }
        val b = NotificationCompat.Builder(c, CH_RUN)
            .setSmallIcon(if (paused) android.R.drawable.ic_media_pause else android.R.drawable.stat_sys_download)
            .setColor(color())
            .setContentTitle(j.name)
            .setContentText(info.joinToString("  ·  "))
            .setProgress(100, pct, !paused && pct == 0)
            .setOngoing(!paused)
            .setOnlyAlertOnce(true)
            .setContentIntent(open(c))
        val toggle = if (paused) tr("Resume", "استئناف", "Reprendre") else tr("Pause", "إيقاف مؤقت", "Pause")
        val cancel = tr("Cancel", "إلغاء", "Annuler")
        val pic = rounded(j.thumb ?: BitmapFactory.decodeResource(c.resources, R.mipmap.ic_launcher))
        fun view(layout: Int): RemoteViews {
            val v = RemoteViews(c.packageName, layout)
            v.setImageViewBitmap(R.id.nc_bg, pic)
            v.setTextViewText(R.id.nc_title, j.name)
            v.setTextViewText(R.id.nc_info, info.joinToString("  ·  "))
            v.setProgressBar(R.id.nc_bar, 100, pct, false)
            if (Build.VERSION.SDK_INT >= 31) v.setColorStateList(R.id.nc_bar, "setProgressTintList", ColorStateList.valueOf(color()))
            return v
        }
        val big = view(R.layout.notif_card)
        big.setTextViewText(R.id.nc_toggle, toggle)
        big.setTextViewText(R.id.nc_cancel, cancel)
        big.setOnClickPendingIntent(R.id.nc_toggle, action(c, if (paused) "resume" else "pause", j.id))
        big.setOnClickPendingIntent(R.id.nc_cancel, action(c, "cancel", j.id))
        if (Build.VERSION.SDK_INT >= 31) big.setColorStateList(R.id.nc_toggle, "setBackgroundTintList", ColorStateList.valueOf(color()))
        b.setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(view(R.layout.notif_card_small))
            .setCustomBigContentView(big)
        return b.build()
    }

    /** centre square of the picture with rounded corners */
    private fun rounded(src: Bitmap): Bitmap {
        val side = minOf(src.width, src.height)
        val out = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val canvas = Canvas(out)
        canvas.drawRoundRect(RectF(0f, 0f, 192f, 192f), 40f, 40f, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        val x = (src.width - side) / 2
        val y = (src.height - side) / 2
        canvas.drawBitmap(src, Rect(x, y, x + side, y + side), Rect(0, 0, 192, 192), paint)
        return out
    }

    fun done(j: Job) {
        try {
            val c = JobManager.app
            channels(c)
            val n = NotificationCompat.Builder(c, CH_DONE)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setColor(color())
                .setContentTitle(tr("Download finished", "اكتمل التنزيل", "Téléchargement terminé"))
                .setContentText(j.name)
                .setContentIntent(open(c))
                .setAutoCancel(true)
                .build()
            c.getSystemService(NotificationManager::class.java).notify(j.id.hashCode(), n)
        } catch (e: Throwable) {
            // no notification permission: nothing to do
        }
    }
}

/** Keeps the app (and its downloads) alive while the screen is off or the app is in the background. */
class DownloadService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var lock: PowerManager.WakeLock? = null

    private val shown = HashSet<Int>()
    private val pausedShown = HashSet<Int>()

    private val tick = object : Runnable {
        override fun run() {
            val main = sync()
            if (JobManager.activeCount() == 0 && JobManager.waitingCount() == 0) {
                stopForeground(true)
                stopSelf()
                return
            }
            getSystemService(NotificationManager::class.java).notify(ID, main)
            handler.postDelayed(this, 1000)
        }
    }

    /** updates the other cards and returns the one of the foreground notification (the first running download) */
    private fun sync(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        val jobs = JobManager.list()
        val running = jobs.filter { it.active && it.state == "run" }
        val extra = HashSet<Int>()
        for (j in running.drop(1)) {
            nm.notify(Notifier.cardId(j), Notifier.card(this, j))
            extra.add(Notifier.cardId(j))
        }
        for (j in jobs) {
            val id = Notifier.cardId(j)
            if (j.state == "paused") {
                if (pausedShown.add(id)) nm.notify(id, Notifier.card(this, j))
            } else {
                pausedShown.remove(id)
                if (id !in extra) nm.cancel(id)
            }
        }
        // cards of downloads that were removed from the list
        val alive = jobs.map { Notifier.cardId(it) }.toSet()
        for (id in shown) if (id !in alive) nm.cancel(id)
        shown.clear()
        shown.addAll(alive)
        val first = running.firstOrNull()
        if (first != null) return Notifier.card(this, first)
        return NotificationCompat.Builder(this, Notifier.CH_RUN)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setColor(Notifier.color())
            .setContentTitle("SPEEDING")
            .setContentText(Notifier.tr("Waiting...", "في الانتظار...", "En attente..."))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(Notifier.open(this))
            .build()
    }

    private fun foreground() {
        val n = sync()
        if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(ID, n)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Notifier.channels(this)
        foreground()
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            lock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "speeding:downloads")
            lock?.acquire(6 * 3600 * 1000L)
        } catch (e: Throwable) {
            lock = null
        }
        handler.postDelayed(tick, 1000)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        foreground()
        val id = intent?.getStringExtra("job")
        if (id != null) {
            val nm = getSystemService(NotificationManager::class.java)
            val card = ("card" + id).hashCode()
            when (intent?.action) {
                "pause" -> JobManager.pause(id)
                "resume" -> { pausedShown.remove(card); nm.cancel(card); JobManager.resume(id) }
                "cancel" -> { JobManager.remove(id); pausedShown.remove(card); nm.cancel(card) }
            }
            if (JobManager.find(id) == null) nm.cancel(card)
            handler.removeCallbacks(tick)
            handler.post(tick)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        try {
            if (lock?.isHeld == true) lock?.release()
        } catch (e: Throwable) {
        }
        super.onDestroy()
    }

    companion object {
        const val ID = 4711
    }
}
