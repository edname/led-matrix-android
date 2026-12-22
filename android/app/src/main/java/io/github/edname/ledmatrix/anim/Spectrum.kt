package io.github.edname.ledmatrix.anim

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** What the visuals react to; every value is 0..1 ([wave]: -1..1). */
class Sound(val bands: FloatArray, val level: Float, val bass: Float, val beat: Boolean, val wave: FloatArray)

/**
 * Turns microphone samples into [Sound]: an FFT in logarithmic bands, an automatic volume (quiet and loud music both
 * fill the picture), fast rise and slower fall, and a simple beat detector on the bass. Plain Kotlin.
 */
class Spectrum(private val rate: Int, private val waveSize: Int = 96) {
    /** Peak level in dBFS below which the automatic volume stops amplifying, so a silent room stays dark. */
    @Volatile var gateDb = -50f

    private val ring = FloatArray(N)
    private val window = FloatArray(N) { (0.5 - 0.5 * cos(2 * PI * it / (N - 1))).toFloat() }
    private val re = FloatArray(N)
    private val im = FloatArray(N)
    private val edges = FloatArray(BANDS + 1) { F_LOW * (F_HIGH / F_LOW).pow(it / BANDS.toFloat()) }
    private val smooth = FloatArray(BANDS)
    private var refDb = -120f
    private var bassAvg = 0f
    private var sinceBeat = 1f
    private var wavePeak = 0f

    fun feed(samples: ShortArray, n: Int = samples.size): Sound {
        val k = min(n, N)
        System.arraycopy(ring, k, ring, 0, N - k)
        for (i in 0 until k) ring[N - k + i] = samples[n - k + i] / 32768f
        val dt = n / rate.toFloat()

        for (i in 0 until N) { re[i] = ring[i] * window[i]; im[i] = 0f }
        fft(re, im)
        val db = FloatArray(BANDS) { b ->
            val lo = (edges[b] * N / rate).toInt().coerceAtLeast(1)
            val hi = max(lo, (edges[b + 1] * N / rate).toInt() - 1)
            var m = 0f
            for (i in lo..hi) m = max(m, re[i] * re[i] + im[i] * im[i])
            // Full-scale sine = 0 dB; music gets quieter towards the treble, so lift it by 3 dB per octave.
            20 * log10(sqrt(m) * 4 / N + 1e-9f) + 3f * (ln(edges[b] / 1000f) / LN2)
        }
        refDb = max(max(db.max(), refDb - 4f * dt), gateDb)
        val raw = FloatArray(BANDS) { ((db[it] - refDb) / RANGE_DB + 1f).coerceIn(0f, 1f) }
        for (b in 0 until BANDS) smooth[b] = if (raw[b] > smooth[b]) smooth[b] + (raw[b] - smooth[b]) * 0.8f
            else max(raw[b], smooth[b] - FALL * dt)

        val bass = raw.take(BASS_BANDS).average().toFloat()
        sinceBeat += dt
        val beat = bass > 0.25f && bass > bassAvg + 0.10f && sinceBeat > MIN_BEAT
        if (beat) sinceBeat = 0f
        bassAvg += (bass - bassAvg) * min(1f, dt / 0.35f)
        return Sound(smooth.copyOf(), min(1f, smooth.average().toFloat() * 1.5f), smooth.take(BASS_BANDS).average().toFloat(), beat, wave(dt))
    }

    /** About 9 ms of the signal, starting at a rising zero crossing so the picture does not jump around. */
    private fun wave(dt: Float): FloatArray {
        val step = 4
        val span = waveSize * step
        var start = N - span - 1
        for (i in N - span - 1 downTo max(1, N - span - rate / 60)) if (ring[i - 1] < 0 && ring[i] >= 0) { start = i; break }
        var peak = 0f
        for (i in start until start + span) peak = max(peak, abs(ring[i]))
        wavePeak = max(max(peak, wavePeak * (1 - 0.8f * dt)), 10f.pow((gateDb + 12) / 20))
        return FloatArray(waveSize) { (ring[start + it * step] / wavePeak).coerceIn(-1f, 1f) }
    }

    companion object {
        const val N = 2048
        const val BANDS = 32
        const val BASS_BANDS = 7                 // about 60–190 Hz
        private const val F_LOW = 60f
        private const val F_HIGH = 12000f
        private const val RANGE_DB = 35f
        private const val FALL = 2.2f            // full scale per second
        private const val MIN_BEAT = 0.25f
        private val LN2 = ln(2f)

        /** In-place radix-2 FFT; the size must be a power of two. */
        fun fft(re: FloatArray, im: FloatArray) {
            val n = re.size
            var j = 0
            for (i in 1 until n) {
                var bit = n shr 1
                while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
                j = j or bit
                if (i < j) { val r = re[i]; re[i] = re[j]; re[j] = r; val m = im[i]; im[i] = im[j]; im[j] = m }
            }
            var len = 2
            while (len <= n) {
                val half = len / 2
                for (k in 0 until half) {
                    val a = -2 * PI * k / len
                    val c = cos(a).toFloat(); val s = sin(a).toFloat()
                    var i = k
                    while (i < n) {
                        val q = i + half
                        val tr = re[q] * c - im[q] * s; val ti = re[q] * s + im[q] * c
                        re[q] = re[i] - tr; im[q] = im[i] - ti
                        re[i] += tr; im[i] += ti
                        i += len
                    }
                }
                len *= 2
            }
        }
    }
}
