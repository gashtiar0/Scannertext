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
                        val tags = o.optJSONArray("tags")
                        val snd = (0 until (tags?.length() ?: 0)).map { tags!!.optString(it) }.firstOrNull { it.startsWith("snd-") }?.removePrefix("snd-") ?: "alarm"
                        val att = o.optJSONObject("attachment")?.optString("url") ?: ""
                        val p = Post(o.optString("id"), o.optLong("time") * 1000, o.optString("title"), o.optString("message").trim(),
                            o.optString("click"), if (snd == "none") "" else snd, att)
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

        /** Puts the post on the screen right away as a full-screen page (no notification). */
        fun show(ctx: Context, p: Post) {
            // wake the screen if it is off
            try {
                val pm = ctx.getSystemService(android.os.PowerManager::class.java)
                @Suppress("DEPRECATION")
                pm.newWakeLock(android.os.PowerManager.SCREEN_BRIGHT_WAKE_LOCK or android.os.PowerManager.ACQUIRE_CAUSES_WAKEUP, "posttest:post")
                    .acquire(5000)
            } catch (_: Exception) {}
            val open = Intent(ctx, PostActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra("id", p.id).putExtra("fresh", true)
            // "display over other apps" lets the app open its page from the background
            try { ctx.startActivity(open) } catch (_: Exception) {}
        }
    }
}
