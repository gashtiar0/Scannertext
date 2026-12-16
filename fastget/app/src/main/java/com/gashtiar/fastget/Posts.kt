package com.gashtiar.fastget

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
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

/** Posts signed by the owner. Only messages with a valid signature are ever shown. */
object Posts {
    const val SERVER = "https://ntfy.sh"
    const val TOPIC = "kurdfast-9bd4fca25ac166142c7354d7"
    private const val PUBKEY = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEQIDRCp7YhKohqtNfTKgeaSycgrU4QDLBMtrOIh2aqUQ+Abt45SJZO4JBazPZjeu3zbBxkac8Ppv5VzcslRG5mw=="
    private val pub by lazy { KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.decode(PUBKEY, Base64.DEFAULT))) }
    private fun payload(o: JSONObject) = listOf("ts", "k", "t", "b", "l", "snd", "h").joinToString("\n") { o.optString(it) }.toByteArray()
    fun verify(message: String): JSONObject? = runCatching {
        val o = JSONObject(message)
        val s = Signature.getInstance("SHA256withECDSA"); s.initVerify(pub); s.update(payload(o))
        if (s.verify(Base64.decode(o.getString("s"), Base64.DEFAULT))) o else null
    }.getOrNull()
    fun sha256(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    fun prefs(c: Context) = c.getSharedPreferences("posts", Context.MODE_PRIVATE)
    fun live(c: Context) = prefs(c).getBoolean("live", true)
    fun ownSound(c: Context) = File(c.filesDir, "own_sound.wav")
}

/** Plays the sound the owner chose (stops on «تێگەیشتم» or after 40 s). Plays as an alarm. */
object Sounds {
    private var player: MediaPlayer? = null
    private var lastKey = ""; private var lastAt = 0L
    /** key = the post id: the same post never rings twice (site + background listener both ask). */
    @Synchronized fun play(ctx: Context, sound: String, key: String = "") {
        if (sound.isEmpty()) return
        val now = System.currentTimeMillis()
        if (key.isNotEmpty() && key == lastKey && now - lastAt < 120_000) return
        lastKey = key; lastAt = now
        stop()
        Thread {
            runCatching {
                val own = Posts.ownSound(ctx)
                val uri: Uri = when {
                    sound == "custom" && own.exists() -> Uri.fromFile(own)
                    sound == "ring" -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                    sound == "notif" -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                    else -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                } ?: return@Thread
                val mp = MediaPlayer()
                mp.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                mp.setDataSource(ctx, uri); mp.isLooping = sound == "alarm" || sound == "ring"
                mp.prepare(); mp.start()
                synchronized(this) { player = mp }
                Thread.sleep(40_000)
                synchronized(this) { if (player === mp) stop() }
            }
        }.start()
    }
    @Synchronized fun stop() { runCatching { player?.stop() }; runCatching { player?.release() }; player = null }
}

/** Keeps a live connection to the post topic and puts every new post on the screen at once, even when the app is closed. */
class ListenerService : Service() {
    @Volatile private var running = false
    private var conn: HttpURLConnection? = null
    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("live", "ئامادەیی بۆ پۆست", NotificationManager.IMPORTANCE_MIN))
        val n = Notification.Builder(this, "live").setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Kurdfast").setContentText("پۆستە نوێکان یەکسەر لەسەر شاشە دەردەکەون").setOngoing(true)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(7, n)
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
                val p = Posts.prefs(this); val last = p.getString("lastId", "") ?: ""
                val first = last.isEmpty()
                val c = URL("${Posts.SERVER}/${Posts.TOPIC}/json" + if (first) "?since=12h" else "?since=$last").openConnection() as HttpURLConnection
                c.connectTimeout = 15000; c.readTimeout = 120000; conn = c
                c.inputStream.bufferedReader().useLines { lines ->
                    for (line in lines) {
                        if (!running) break
                        wait = 3000L
                        val ev = runCatching { JSONObject(line) }.getOrNull() ?: continue
                        if (ev.optString("event") != "message") continue
                        p.edit().putString("lastId", ev.optString("id")).apply()
                        val o = Posts.verify(ev.optString("message")) ?: continue
                        when (o.optString("k")) {
                            "sound" -> saveSound(ev, o)
                            "post" -> {
                                // only brand-new posts ring, and each post only once — never old ones again
                                val age = System.currentTimeMillis() - (o.optString("ts").toLongOrNull() ?: 0)
                                val id = ev.optString("id")
                                val shown = p.getStringSet("shown", emptySet())!!
                                if (age < 15 * 60_000 && id !in shown) {
                                    p.edit().putStringSet("shown", (shown.toList().takeLast(200) + id).toSet()).apply()
                                    show(this, ev.toString(), o.optString("snd"), id)
                                }
                            }
                        }
                    }
                }
            }
            runCatching { conn?.disconnect() }
            if (!running) break
            try { Thread.sleep(wait) } catch (_: InterruptedException) { break }
            wait = (wait * 2).coerceAtMost(60_000L)
        }
    }

    private fun saveSound(ev: JSONObject, o: JSONObject) { runCatching {
        val url = ev.optJSONObject("attachment")?.optString("url") ?: return
        val bytes = URL(url).openStream().use { it.readBytes() }
        if (Posts.sha256(bytes) == o.optString("h")) Posts.ownSound(this).writeBytes(bytes)
    } }

    companion object {
        fun start(ctx: Context) { if (Posts.live(ctx)) runCatching { ctx.startForegroundService(Intent(ctx, ListenerService::class.java)) } }
        fun stop(ctx: Context) = ctx.stopService(Intent(ctx, ListenerService::class.java))
        /** Wake the screen and open the post full screen right away. */
        fun show(ctx: Context, ev: String, sound: String, id: String) {
            runCatching {
                @Suppress("DEPRECATION")
                ctx.getSystemService(android.os.PowerManager::class.java)
                    .newWakeLock(android.os.PowerManager.SCREEN_BRIGHT_WAKE_LOCK or android.os.PowerManager.ACQUIRE_CAUSES_WAKEUP, "kf:post").acquire(5000)
            }
            Sounds.play(ctx, sound, id)
            runCatching {
                ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra("post", ev))
            }
        }
    }
}

class BootReceiver : BroadcastReceiver() { override fun onReceive(ctx: Context, intent: Intent) = ListenerService.start(ctx) }
