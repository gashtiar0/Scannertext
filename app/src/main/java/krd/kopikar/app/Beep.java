package krd.kopikar.app;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.util.Log;

/** The double "toot toot" of a shop scanner. */
final class Beep {
    private static final int RATE = 44100;
    private static AudioTrack track;
    private Beep() {}

    static short[] samples() {
        int on = RATE * 75 / 1000, gap = RATE * 55 / 1000, fade = RATE * 4 / 1000;
        short[] s = new short[on * 2 + gap];
        for (int k = 0; k < 2; k++) for (int i = 0; i < on; i++) {
            double env = Math.min(1, Math.min(i, on - 1 - i) / (double) fade);
            s[k * (on + gap) + i] = (short) (Math.sin(2 * Math.PI * 2730 * i / RATE) * env * 24000);
        }
        return s;
    }

    static synchronized void play(Context c) {
        if (!Store.prefs(c).getBoolean("beep", true)) return;
        try {
            if (track == null) {
                short[] s = samples();
                track = new AudioTrack.Builder()
                        .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                        .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                        .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(s.length * 2).build();
                track.write(s, 0, s.length);
            } else {
                track.stop();
                track.reloadStaticData();
            }
            track.play();
        } catch (RuntimeException e) { Log.e("Kopikar", "beep", e); track = null; }
    }
}
