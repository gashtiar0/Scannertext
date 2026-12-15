package com.gashtiar.posttest

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import java.io.File
import java.net.URL

/** Plays the sound the sender chose when a post pops up (stops on "I understood" or after 40 s). */
object Sounds {
    private var player: MediaPlayer? = null

    val CHOICES = listOf(
        "alarm" to "⏰ دەنگی ئەلارم (بەهێز)",
        "ring" to "📞 دەنگی زەنگی مۆبایل",
        "notif" to "🔔 دەنگی ئاگادارکردنەوە",
        "file" to "🎵 دەنگێکی خۆم (فایل)",
        "" to "🔇 بێ دەنگ",
    )

    fun play(ctx: Context, sound: String, url: String = "", localFile: File? = null) {
        stop()
        if (sound.isEmpty()) return
        Thread {
            try {
                val uri: Uri? = when (sound) {
                    "file" -> {
                        val f = localFile ?: if (url.isNotEmpty()) File(ctx.cacheDir, "snd_" + url.hashCode()).also { f ->
                            if (!f.exists()) URL(url).openStream().use { i -> f.outputStream().use { i.copyTo(it) } }
                        } else null
                        f?.let { Uri.fromFile(it) } ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                    }
                    "ring" -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                    "notif" -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                    else -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                        ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                }
                if (uri == null) return@Thread
                val mp = MediaPlayer()
                mp.setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                mp.setDataSource(ctx, uri)
                mp.isLooping = sound != "notif" && sound != "file"
                mp.prepare(); mp.start()
                synchronized(this) { player = mp }
                Thread.sleep(40_000)
                synchronized(this) { if (player === mp) stop() }
            } catch (_: Exception) {}
        }.start()
    }

    @Synchronized fun stop() {
        try { player?.stop() } catch (_: Exception) {}
        try { player?.release() } catch (_: Exception) {}
        player = null
    }
}
