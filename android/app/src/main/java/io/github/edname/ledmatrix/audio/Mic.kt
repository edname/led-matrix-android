package io.github.edname.ledmatrix.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import io.github.edname.ledmatrix.anim.Sound
import io.github.edname.ledmatrix.anim.Spectrum

/**
 * Listens to the microphone on its own thread and reports a [Sound] about 43 times a second. Samples are analysed in
 * memory and dropped; nothing is recorded or sent anywhere.
 */
class Mic(private val context: Context, private val onSound: (Sound, Float) -> Unit) {
    val spectrum = Spectrum(RATE)
    @Volatile private var running: Thread? = null

    /** Needs the RECORD_AUDIO permission. @return false if the microphone cannot be opened */
    @SuppressLint("MissingPermission") // the caller asks for it first
    fun start(): Boolean {
        if (running != null) return true
        val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (min <= 0) return false
        // Unprocessed sound where the phone offers it: noise suppression would remove the music.
        val raw = context.getSystemService(AudioManager::class.java)
            .getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
        val source = if (raw) MediaRecorder.AudioSource.UNPROCESSED else MediaRecorder.AudioSource.VOICE_RECOGNITION
        val rec = runCatching {
            AudioRecord(source, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, HOP * 4))
        }.getOrNull() ?: return false
        if (rec.state != AudioRecord.STATE_INITIALIZED || runCatching { rec.startRecording() }.isFailure) { rec.release(); return false }
        running = Thread({ listen(rec) }, "mic").apply { priority = Thread.MAX_PRIORITY; start() }
        return true
    }

    fun stop() { running = null }

    private fun listen(rec: AudioRecord) {
        val buf = ShortArray(HOP)
        try {
            while (running === Thread.currentThread()) {
                val n = rec.read(buf, 0, HOP)
                if (n <= 0) break
                onSound(spectrum.feed(buf, n), n / RATE.toFloat())
            }
        } finally {
            runCatching { rec.stop() }
            rec.release()
        }
    }

    private companion object { const val RATE = 44100; const val HOP = 1024 }
}
