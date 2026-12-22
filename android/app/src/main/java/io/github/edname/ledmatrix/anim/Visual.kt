package io.github.edname.ledmatrix.anim

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * Pictures that move with the music. Every frame uses at most four colours (1 low, 2 middle, 3 high, 4 accent) on
 * black, because each colour costs one BLE packet per update.
 */
class Visuals(private val w: Int, private val h: Int, private val random: Random = Random.Default) {
    enum class Kind(val label: String) {
        BARS("Bars"), MIRROR("Mirror"), WAVE("Wave"), RIVER("River"), HEART("Hearts"), DANCE("Dance"), SPARKS("Sparks"), AUTO("Auto")
    }

    private var f = ByteArray(w * h)
    private val peaks = FloatArray(w / 4)
    private val peakHold = FloatArray(w / 4)
    private val history = FloatArray(w)
    private var historyTime = 0f
    private var pose = 0
    private var hop = 0f
    private class Spark(var x: Float, var y: Float, val vx: Float, var vy: Float, var life: Float, val c: Int)
    private val sparks = ArrayList<Spark>()
    private var autoTime = 0f
    private var autoKind = 0

    fun render(kind: Kind, s: Sound, dt: Float): ByteArray {
        f = ByteArray(w * h)
        when (kind) {
            Kind.BARS -> bars(s, dt)
            Kind.MIRROR -> mirror(s)
            Kind.WAVE -> wave(s)
            Kind.RIVER -> river(s, dt)
            Kind.HEART -> hearts(s)
            Kind.DANCE -> dance(s, dt)
            Kind.SPARKS -> sparks(s, dt)
            Kind.AUTO -> {
                autoTime += dt
                // Change on a beat, so it feels like part of the music.
                if (autoTime > AUTO_SECONDS && s.beat || autoTime > AUTO_SECONDS * 1.5f) { autoTime = 0f; autoKind = (autoKind + 1) % (Kind.entries.size - 1) }
                return render(Kind.entries[autoKind], s, dt)
            }
        }
        return f
    }

    private fun set(x: Int, y: Int, c: Int) { if (x in 0 until w && y in 0 until h) f[y * w + x] = c.toByte() }
    private fun zone(v: Float) = if (v < 0.5f) 1 else if (v < 0.8f) 2 else 3

    /** Band value at 0..1 of the spectrum, interpolated. */
    private fun at(s: Sound, p: Float): Float {
        val i = p * (s.bands.size - 1); val a = i.toInt(); val b = min(a + 1, s.bands.size - 1)
        return s.bands[a] + (s.bands[b] - s.bands[a]) * (i - a)
    }

    private fun bars(s: Sound, dt: Float) {
        for (i in peaks.indices) {
            val v = at(s, i / (peaks.size - 1f))
            val top = (v * h).roundToInt()
            for (y in 0 until top) for (x in 0..2) set(i * 4 + x, h - 1 - y, zone(y / h.toFloat()))
            if (v >= peaks[i]) { peaks[i] = v; peakHold[i] = 0.35f }
            else if (peakHold[i] > 0) peakHold[i] -= dt
            else peaks[i] = max(v, peaks[i] - 0.9f * dt)
            val p = (peaks[i] * h).roundToInt()
            if (p > 0) for (x in 0..2) set(i * 4 + x, max(0, h - 1 - p), 4)
        }
    }

    /** Bass in the middle, treble at both ends, growing up and down from the centre line. */
    private fun mirror(s: Sound) {
        val n = w / 2 / 3
        for (i in 0 until n) {
            val half = (at(s, i / (n - 1f)) * h / 2).roundToInt()
            for (d in 0 until half) for (x in 0..1) {
                val c = zone(d / (h / 2f))
                for (px in intArrayOf(w / 2 + i * 3 + x, w / 2 - 1 - i * 3 - x)) { set(px, h / 2 + d, c); set(px, h / 2 - 1 - d, c) }
            }
        }
    }

    private fun wave(s: Sound) {
        val mid = (h - 1) / 2f
        var prev = -1
        for (x in 0 until w) {
            val v = s.wave[x * s.wave.size / w]
            val y = (mid - (if (v < 0) -1 else 1) * abs(v).pow(0.6f) * mid).roundToInt()      // quiet parts stay visible
            val from = if (prev < 0) y else prev
            for (yy in min(from, y)..max(from, y)) set(x, yy, zone(abs(yy - mid) / mid))
            prev = y
        }
    }

    /** The loudness flows from right to left. */
    private fun river(s: Sound, dt: Float) {
        historyTime += dt
        while (historyTime >= RIVER_STEP) {
            historyTime -= RIVER_STEP
            System.arraycopy(history, 1, history, 0, w - 1)
            history[w - 1] = (s.level * 0.5f + s.bass * 0.6f).coerceIn(0f, 1f)
        }
        for (x in 0 until w) for (d in 0 until (history[x] * h / 2).roundToInt()) {
            val c = zone(d / (h / 2f))
            set(x, h / 2 + d, c); set(x, h / 2 - 1 - d, c)
        }
    }

    private fun hearts(s: Sound) {
        val treble = s.bands.drop(s.bands.size * 2 / 3).average().toFloat()
        val middle = s.bands.slice(s.bands.size / 3 until s.bands.size * 2 / 3).average().toFloat()
        heart(w / 2f, 0.45f + 0.55f * s.bass, 3)
        for (side in intArrayOf(-1, 1)) {
            heart(w / 2f + side * w * 0.23f, 0.42f + 0.5f * middle, 2)
            heart(w / 2f + side * w * 0.41f, 0.38f + 0.45f * treble, 1)
        }
    }

    private fun heart(cx: Float, size: Float, c: Int) {
        val r = h / 2f * size.coerceIn(0f, 1f) * 0.86f
        for (y in 0 until h) for (x in 0 until w) {
            val a = (x + 0.5f - cx) / r; val b = (h / 2f - y - 0.5f) / r + 0.1f
            val q = a * a + b * b - 1
            if (q * q * q - a * a * b * b * b <= 0) set(x, y, c)
        }
    }

    /** A row of little people: a new pose on every beat, standing still when it is quiet. */
    private fun dance(s: Sound, dt: Float) {
        if (s.beat) { pose = (pose + 1 + random.nextInt(POSES.size - 2)) % (POSES.size - 1); hop = 0.14f }
        hop = max(0f, hop - dt)
        val n = max(1, w / 19)
        for (i in 0 until n) {
            val p = if (s.level < 0.05f) POSES.last() else POSES[(pose + i % 2) % (POSES.size - 1)]
            val flip = if (i % 2 == 0) 1 else -1
            val x = (w * (2 * i + 1)) / (2 * n)
            val top = (h - 18) / 2 + if (hop > 0) 0 else 1
            val c = i % 4 + 1
            for (dy in 0..3) for (dx in -1..2) if (!((dy == 0 || dy == 3) && (dx == -1 || dx == 2))) set(x + dx, top + dy, c)
            line(x, top + 4, x, top + 10, c); line(x + 1, top + 4, x + 1, top + 10, c)
            for (side in 0..1) {
                val dir = if (side == 0) -1 else 1
                val k = if (flip * dir < 0) 0 else 1
                val o = x + side
                line(o, top + 6, o + dir * p[k * 4], top + 6 + p[k * 4 + 1], c)
                line(o, top + 10, o + dir * p[k * 4 + 2], top + p[k * 4 + 3], c)
            }
        }
    }

    private fun line(x0: Int, y0: Int, x1: Int, y1: Int, c: Int) {
        val n = max(1, max(abs(x1 - x0), abs(y1 - y0)))
        for (i in 0..n) set((x0 + (x1 - x0) * i / n.toFloat()).roundToInt(), (y0 + (y1 - y0) * i / n.toFloat()).roundToInt(), c)
    }

    /** Fireworks: a burst on every beat, small sparks from below while the music is loud. */
    private fun sparks(s: Sound, dt: Float) {
        if (s.beat) {
            val cx = random.nextInt(w / 8, w * 7 / 8).toFloat(); val cy = random.nextInt(h / 4, h * 2 / 3).toFloat()
            val c = random.nextInt(1, 5)
            val n = 16
            repeat(n) { i ->
                val a = 2 * PI.toFloat() * i / n; val v = (12 + 14 * s.bass) * (0.6f + 0.4f * random.nextFloat())
                sparks += Spark(cx, cy, v * cos(a), v * sin(a), 0.9f, c)
            }
        }
        if (random.nextFloat() < s.level * dt * 14) {
            sparks += Spark(random.nextInt(w).toFloat(), h - 1f, random.nextFloat() * 6 - 3, -14 - 16 * s.level, 1.1f, random.nextInt(1, 5))
        }
        for (p in sparks) { p.x += p.vx * dt; p.y += p.vy * dt; p.vy += 18 * dt; p.life -= dt }
        sparks.removeAll { it.life <= 0 || it.y > h }
        for (p in sparks) { set(p.x.roundToInt(), p.y.roundToInt(), p.c); if (p.life > 0.45f) set(p.x.roundToInt() + 1, p.y.roundToInt(), p.c) }
    }

    companion object {
        const val AUTO_SECONDS = 15f
        private const val RIVER_STEP = 0.05f
        /** Per side (left, right): hand dx, hand dy from the shoulder, foot dx, foot y from the top. The last one stands still. */
        private val POSES = arrayOf(
            intArrayOf(5, -5, 3, 17, 5, -5, 3, 17),
            intArrayOf(5, -5, 2, 17, 5, 3, 5, 16),
            intArrayOf(6, 0, 5, 17, 6, 0, 1, 17),
            intArrayOf(4, 4, 1, 17, 5, -5, 5, 14),
            intArrayOf(6, -2, 4, 17, 6, 2, 4, 17),
            intArrayOf(3, 5, 2, 17, 3, 5, 2, 17),
        )
    }
}
