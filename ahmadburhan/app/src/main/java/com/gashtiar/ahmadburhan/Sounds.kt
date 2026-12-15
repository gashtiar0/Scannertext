package com.gashtiar.ahmadburhan

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import java.io.File

/** Plays the sound the owner chose when a post pops up (stops on "I understood" or after 40 s). */
object Sounds {
    private var player: MediaPlayer? = null

    val CHOICES = listOf(
        "alarm" to "⏰ ئەلارم",
        "ring" to "📞 زەنگ",
        "notif" to "🔔 ئاگاداری",
        "custom" to "🎵 دەنگی خۆم",
        "" to "🔇 بێ دەنگ",
    )

    fun play(ctx: Context, sound: String, file: File? = null) {
        stop()
        if (sound.isEmpty() || Store.bool("mute", false)) return
        Thread {
            try {
                val own = file ?: Posts.customSound(ctx)
                val uri: Uri = when {
                    sound == "custom" && own.exists() -> Uri.fromFile(own)
                    sound == "ring" -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                    sound == "notif" -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                    else -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                } ?: return@Thread
                val mp = MediaPlayer()
                mp.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                mp.setDataSource(ctx, uri)
                mp.isLooping = sound == "alarm" || sound == "ring"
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
