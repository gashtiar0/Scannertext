package com.gashtiar.ahmadburhan

import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Keeps a live connection to the post topic and puts every new post on the screen at once. */
class ListenerService : Service() {
    @Volatile private var running = false
    private var conn: HttpURLConnection? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("live", "ئامادەیی بۆ پۆست", NotificationManager.IMPORTANCE_MIN))
        val n = Notification.Builder(this, "live")
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle("ئەحمەد بورهان")
            .setContentText("پۆستە نوێکان یەکسەر لەسەر شاشە دەردەکەون")
            .setOngoing(true)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(1, n)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Store.bool("live", true)) { stopSelf(); return START_NOT_STICKY }
        if (!running) { running = true; Thread { loop() }.start() }
        return START_STICKY
    }

    override fun onDestroy() { running = false; try { conn?.disconnect() } catch (_: Exception) {}; super.onDestroy() }

    private fun loop() {
        var wait = 3000L
        while (running) {
            try {
                val last = Store.str("lastId")
                val q = if (last.isNotEmpty()) "?since=$last" else "?since=12h"
                val c = URL("${Posts.SERVER}/${Posts.TOPIC}/json$q").openConnection() as HttpURLConnection
                c.connectTimeout = 15000; c.readTimeout = 120000
                conn = c
                val first = last.isEmpty()
                c.inputStream.bufferedReader().useLines { lines ->
                    for (line in lines) {
                        if (!running) break
                        wait = 3000L
                        val ev = try { JSONObject(line) } catch (_: Exception) { continue }
                        if (ev.optString("event") != "message") continue
                        Store.put("lastId", ev.optString("id"))
                        val p = Posts.handle(this, ev) ?: continue
                        // on the very first start, older posts are only saved, not popped up
                        if (!first || System.currentTimeMillis() - p.time < 10 * 60_000) show(this, p)
                    }
                }
            } catch (_: Exception) {}
            try { conn?.disconnect() } catch (_: Exception) {}
            if (!running) break
            try { Thread.sleep(wait) } catch (_: InterruptedException) { break }
            wait = (wait * 2).coerceAtMost(60_000L)
        }
    }

    companion object {
        fun start(ctx: Context) {
            Store.init(ctx)
            if (!Store.bool("live", true)) return
            try { ctx.startForegroundService(Intent(ctx, ListenerService::class.java)) } catch (_: Exception) {}
        }
        fun stop(ctx: Context) = ctx.stopService(Intent(ctx, ListenerService::class.java))

        /** Opens the post full screen right away and wakes the screen. */
        fun show(ctx: Context, p: Post) {
            try {
                @Suppress("DEPRECATION")
                ctx.getSystemService(android.os.PowerManager::class.java)
                    .newWakeLock(android.os.PowerManager.SCREEN_BRIGHT_WAKE_LOCK or android.os.PowerManager.ACQUIRE_CAUSES_WAKEUP, "ab:post")
                    .acquire(5000)
            } catch (_: Exception) {}
            try {
                ctx.startActivity(Intent(ctx, PostActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    .putExtra("id", p.id).putExtra("fresh", true))
            } catch (_: Exception) {}
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) = ListenerService.start(ctx)
}
