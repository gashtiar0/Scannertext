package com.gashtiar.fastget

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

/** Built-in player for downloaded video and audio. */
class PlayerActivity : ComponentActivity() {
    private var player: ExoPlayer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent.data ?: run { finish(); return }
        val p = ExoPlayer.Builder(this).build()
        player = p
        val view = PlayerView(this).apply { this.player = p; keepScreenOn = true }
        setContentView(view)
        p.setMediaItem(MediaItem.fromUri(uri))
        p.prepare()
        p.seekTo(savedInstanceState?.getLong("pos") ?: 0L)
        p.playWhenReady = true
    }

    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); player?.let { outState.putLong("pos", it.currentPosition) } }
    override fun onStop() { super.onStop(); player?.pause() }
    override fun onDestroy() { player?.release(); player = null; super.onDestroy() }
}
