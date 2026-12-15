package com.gashtiar.posttest

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import androidx.core.app.NotificationCompat
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Keeps a live connection to the post topic and shows every new post full screen at once. */
class PostService : Service() {
    @Volatile private var running = false
    private var worker: Thread? = null
    private var conn: HttpURLConnection? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        channels(this)
        val n = NotificationCompat.Builder(this, CH_SERVICE)
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle("پۆستی خێرا چالاکە")
            .setContentText("پۆستە نوێکان یەکسەر لەسەر شاشە دەردەکەون")
            .setOngoing(true)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, n)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!running) {
            running = true
            worker = Thread { loop() }.also { it.start() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        try { conn?.disconnect() } catch (_: Exception) {}
        worker?.interrupt()
        super.onDestroy()
    }

    private fun loop() {
        var wait = 2000L
        while (running) {
            try {
                val last = Posts.lastId(this)
                val q = if (last.isNotEmpty()) "?since=$last" else "?since=1m"
                val c = URL("${Posts.SERVER}/${Posts.TOPIC}/json$q").openConnection() as HttpURLConnection
                c.connectTimeout = 15000; c.readTimeout = 120000   // the server sends a keepalive every ~45 s
                conn = c
                c.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                    for (line in lines) {
                        if (!running) break
                        wait = 2000L
                        val o = try { JSONObject(line) } catch (_: Exception) { continue }
                        if (o.optString("event") != "message") continue
                        val p = Post(o.optString("id"), o.optLong("time") * 1000, o.optString("title"), o.optString("message"))
                        Posts.setLastId(this, p.id)
                        if (Posts.add(this, p)) show(this, p)
                    }
                }
            } catch (_: Exception) {}
            try { conn?.disconnect() } catch (_: Exception) {}
            if (!running) break
            try { Thread.sleep(wait) } catch (_: InterruptedException) { break }
            wait = (wait * 2).coerceAtMost(60000L)
        }
    }

    companion object {
        const val CH_SERVICE = "service"
        const val CH_POST = "posts"

        fun start(ctx: Context) {
            Posts.setEnabled(ctx, true)
            val i = Intent(ctx, PostService::class.java)
            try { if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i) } catch (_: Exception) {}
        }

        fun stop(ctx: Context) {
            Posts.setEnabled(ctx, false)
            ctx.stopService(Intent(ctx, PostService::class.java))
        }

        fun channels(ctx: Context) {
            if (Build.VERSION.SDK_INT < 26) return
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CH_SERVICE, "پەیوەندی", NotificationManager.IMPORTANCE_MIN))
            nm.createNotificationChannel(NotificationChannel(CH_POST, "پۆستەکان", NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(true)
            })
        }

        /** Puts the post on the screen right away: full-screen page + a heads-up notification. */
        fun show(ctx: Context, p: Post) {
            val open = Intent(ctx, PostActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra("id", p.id)
            val pi = PendingIntent.getActivity(ctx, p.id.hashCode(), open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            channels(ctx)
            val n = NotificationCompat.Builder(ctx, CH_POST)
                .setSmallIcon(android.R.drawable.ic_dialog_email)
                .setContentTitle(p.title.ifBlank { "پۆستی نوێ" })
                .setContentText(p.text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(p.text))
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .setFullScreenIntent(pi, true)
                .build()
            try { ctx.getSystemService(NotificationManager::class.java).notify(p.id.hashCode(), n) } catch (_: Exception) {}
            // With "display over other apps" allowed, Android lets us open the page directly.
            if (Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(ctx)) {
                try { ctx.startActivity(open) } catch (_: Exception) {}
            }
        }
    }
}
