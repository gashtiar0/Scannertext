package com.gashtiar.dubra

import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.util.Base64
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

/** Posts signed by the shop owner. Only messages with a valid signature are ever shown. */
object Posts {
    const val SERVER = "https://ntfy.sh"
    const val TOPIC = "dubra-0117a396cb820305d907b2d9"
    private const val PUBKEY = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAETPW5i+/9mlgwISPAg89GopaM1BReI1Mw9DC4XCRjQQAZ7+HlL56t7hv1HRctk+fve4NKCt47cqLl7+63OLaPBA=="
    private val pub by lazy { KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.decode(PUBKEY, Base64.DEFAULT))) }
    private fun payload(o: JSONObject) = listOf("ts", "k", "t", "b", "l", "snd", "h", "p", "a").joinToString("\n") { o.optString(it) }.toByteArray()
    fun verify(message: String): JSONObject? = runCatching {
        val o = JSONObject(message)
        val s = Signature.getInstance("SHA256withECDSA"); s.initVerify(pub); s.update(payload(o))
        if (s.verify(Base64.decode(o.getString("s"), Base64.DEFAULT))) o else null
    }.getOrNull()
    fun prefs(c: Context) = c.getSharedPreferences("posts", Context.MODE_PRIVATE)
    fun live(c: Context) = prefs(c).getBoolean("live", true)
    fun markShown(c: Context, id: String) { val p = prefs(c); val s = p.getStringSet("shown", emptySet())!!; p.edit().putStringSet("shown", (s.toList().takeLast(200) + id).toSet()).apply() }
    fun wasShown(c: Context, id: String) = id in prefs(c).getStringSet("shown", emptySet())!!
}

/** One sound at a time; the same post never rings twice. Plays as an alarm (heard even on silent). */
object Sounds {
    private var player: MediaPlayer? = null
    private var lastKey = ""; private var lastAt = 0L
    @Synchronized fun play(ctx: Context, sound: String, key: String = "") {
        if (sound.isEmpty()) return
        val now = System.currentTimeMillis()
        if (key.isNotEmpty() && key == lastKey && now - lastAt < 120_000) return
        lastKey = key; lastAt = now
        stop()
        Thread {
            runCatching {
                val uri: Uri = when (sound) {
                    "ring" -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                    "notif" -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                    else -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                } ?: return@Thread
                val mp = MediaPlayer()
                mp.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                mp.setDataSource(ctx, uri); mp.isLooping = sound != "notif"
                mp.prepare(); mp.start()
                synchronized(this) { player = mp }
                Thread.sleep(30_000)
                synchronized(this) { if (player === mp) stop() }
            }
        }.start()
    }
    @Synchronized fun stop() { runCatching { player?.stop() }; runCatching { player?.release() }; player = null }
}

/** Listens for the shop's new posts and puts each one on the screen right away, even when the app is closed. */
class ListenerService : Service() {
    @Volatile private var running = false
    private var conn: HttpURLConnection? = null
    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("live", "پۆستی نوێ", NotificationManager.IMPORTANCE_MIN))
        val n = Notification.Builder(this, "live").setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("دووبرا").setContentText("پۆستە نوێکان یەکسەر دەردەکەون").setOngoing(true)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(9, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(9, n)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Posts.live(this)) { stopSelf(); return START_NOT_STICKY }
        if (!running) { running = true; Thread { loop() }.start() }
        return START_STICKY
    }
    override fun onDestroy() { running = false; runCatching { conn?.disconnect() }; super.onDestroy() }

    private fun loop() {
        var wait = 3000L
        while (running) {
            runCatching {
                val c = URL("${Posts.SERVER}/${Posts.TOPIC}/json?since=10m").openConnection() as HttpURLConnection
                c.connectTimeout = 15000; c.readTimeout = 120000; conn = c
                c.inputStream.bufferedReader().useLines { lines ->
                    for (line in lines) {
                        if (!running) break
                        wait = 3000L
                        val ev = runCatching { JSONObject(line) }.getOrNull() ?: continue
                        if (ev.optString("event") != "message") continue
                        val o = Posts.verify(ev.optString("message")) ?: continue
                        if (o.optString("k") != "post") continue
                        // only brand-new posts, each one once
                        val age = System.currentTimeMillis() - (o.optString("ts").toLongOrNull() ?: 0)
                        val id = ev.optString("id")
                        if (age < 15 * 60_000 && !Posts.wasShown(this, id)) { Posts.markShown(this, id); show(this, ev.toString(), o.optString("snd"), id) }
                    }
                }
            }
            runCatching { conn?.disconnect() }
            if (!running) break
            try { Thread.sleep(wait) } catch (_: InterruptedException) { break }
            wait = (wait * 2).coerceAtMost(60_000L)
        }
    }

    companion object {
        fun start(ctx: Context) { if (Posts.live(ctx)) runCatching { ctx.startForegroundService(Intent(ctx, ListenerService::class.java)) } }
        fun stop(ctx: Context) = ctx.stopService(Intent(ctx, ListenerService::class.java))
        fun show(ctx: Context, ev: String, sound: String, id: String) {
            runCatching {
                @Suppress("DEPRECATION")
                ctx.getSystemService(android.os.PowerManager::class.java)
                    .newWakeLock(android.os.PowerManager.SCREEN_BRIGHT_WAKE_LOCK or android.os.PowerManager.ACQUIRE_CAUSES_WAKEUP, "dubra:post").acquire(5000)
            }
            Sounds.play(ctx, sound, id)
            runCatching {
                ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra("post", ev))
            }
        }
    }
}

class BootReceiver : BroadcastReceiver() { override fun onReceive(ctx: Context, intent: Intent) = ListenerService.start(ctx) }
