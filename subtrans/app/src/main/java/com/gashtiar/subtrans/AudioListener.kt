package com.gashtiar.subtrans

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.annotation.RequiresApi
import java.io.OutputStream

/**
 * Listens to the sound the video is playing (not the microphone) and turns
 * speech into text with Android's speech recogniser. Android 13+ only, since
 * that is when the recogniser accepts an external audio stream.
 */
@RequiresApi(33)
class AudioListener(
    private val context: Context,
    private val projection: MediaProjection,
    /** BCP-47 language of the speech, e.g. "en-US". */
    private val language: () -> String,
    private val onText: (String) -> Unit,
    private val onFatal: (String) -> Unit,
) {
    companion object {
        private const val RATE = 16000

        fun supported(c: Context) = Build.VERSION.SDK_INT >= 33 &&
            SpeechRecognizer.isRecognitionAvailable(c)
    }

    private val main = Handler(Looper.getMainLooper())
    private var record: AudioRecord? = null
    private var thread: Thread? = null
    @Volatile private var running = false
    @Volatile private var out: OutputStream? = null
    private var recognizer: SpeechRecognizer? = null
    private var readEnd: ParcelFileDescriptor? = null
    private var sessionLanguage = ""

    @SuppressLint("MissingPermission")
    fun start() {
        val config = AudioPlaybackCaptureConfiguration.Builder(projection)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
            .build()
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(RATE)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .build()
        val rec = AudioRecord.Builder()
            .setAudioFormat(format)
            .setBufferSizeInBytes(RATE * 2)
            .setAudioPlaybackCaptureConfig(config)
            .build()
        rec.startRecording()
        record = rec
        running = true
        thread = Thread {
            val buf = ByteArray(3200) // 100 ms
            while (running) {
                val n = try { rec.read(buf, 0, buf.size) } catch (_: Throwable) { break }
                if (n > 0) {
                    try {
                        out?.write(buf, 0, n)
                    } catch (_: Exception) {
                    }
                }
            }
        }.also { it.start() }
        recognizer = SpeechRecognizer.createSpeechRecognizer(context).also { it.setRecognitionListener(listener) }
        startSession()
    }

    fun stop() {
        running = false
        main.removeCallbacksAndMessages(null)
        runCatching { recognizer?.cancel() }
        runCatching { recognizer?.destroy() }
        recognizer = null
        runCatching { out?.close() }
        out = null
        runCatching { readEnd?.close() }
        readEnd = null
        runCatching { record?.stop() }
        runCatching { record?.release() }
        record = null
    }

    /** Restart with a new language if it changed in the settings. */
    fun checkLanguage() {
        if (running && language() != sessionLanguage) {
            runCatching { recognizer?.cancel() }
            restart(200)
        }
    }

    private fun startSession() {
        if (!running) return
        val pipe = ParcelFileDescriptor.createPipe()
        val old = out
        val oldRead = readEnd
        out = ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])
        readEnd = pipe[0]
        runCatching { old?.close() }
        runCatching { oldRead?.close() }
        sessionLanguage = language()
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, sessionLanguage)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, pipe[0])
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, RATE)
            putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        }
        try {
            recognizer?.startListening(intent)
        } catch (e: Throwable) {
            restart(3000)
        }
    }

    private fun restart(delay: Long) {
        main.removeCallbacksAndMessages(null)
        main.postDelayed({ startSession() }, delay)
    }

    private fun deliver(b: Bundle?) {
        val text = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
        if (!text.isNullOrEmpty()) onText(text)
    }

    private var fatalShown = false

    private val listener = object : RecognitionListener {
        override fun onSegmentResults(segmentResults: Bundle) = deliver(segmentResults)
        override fun onResults(results: Bundle?) {
            deliver(results)
            restart(100)
        }
        override fun onEndOfSegmentedSession() = restart(100)
        override fun onError(error: Int) {
            when (error) {
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> fatal("ڕێگەی دەنگ نەدراوە")
                SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
                SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> {
                    fatal("ناسینەوەی دەنگ بۆ ئەم زمانە لە مۆبایلەکەتدا نییە")
                    restart(15000)
                }
                else -> restart(if (error == SpeechRecognizer.ERROR_NO_MATCH ||
                    error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) 150 else 1500)
            }
        }
        private fun fatal(msg: String) {
            if (!fatalShown) {
                fatalShown = true
                onFatal(msg)
            }
        }
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onPartialResults(partialResults: Bundle?) {}
        override fun onEvent(eventType: Int, params: Bundle?) {}
    }
}
