package io.github.edname.ledmatrix.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.edname.ledmatrix.anim.GifReader
import io.github.edname.ledmatrix.proto.CoolLed
import io.github.edname.ledmatrix.proto.LiveDiff
import io.github.edname.ledmatrix.proto.Loy
import io.github.edname.ledmatrix.proto.Strip
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/**
 * BLE link to a strip: LOY SPACE, or CoolLEDU ([cool]), which has its own section below. All commands run one at a time on a single worker thread: a frame is split into
 * writes of ≤ 180 bytes (each waits for Android's write callback), then we wait for the strip's response with the
 * same SNO. Unsolicited device messages (TYPE 6) are only logged. MainActivity checks the runtime permissions.
 */
@SuppressLint("MissingPermission")
class LedLink(ctx: Context, private val listener: Listener) {

    enum class State { IDLE, SCANNING, CONNECTING, READY }

    interface Listener {
        fun onState(state: State, name: String?, info: Loy.DevInfo?)
        fun onProgress(done: Int, total: Int) {}
        fun onError(msg: String) {}
    }

    private val app = ctx.applicationContext
    private val adapter: BluetoothAdapter? = (app.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "led-ble").apply { isDaemon = true } }
    private val prefs = app.getSharedPreferences("led", Context.MODE_PRIVATE)

    private var gatt: BluetoothGatt? = null
    private var writeChar: BluetoothGattCharacteristic? = null
    private var mtu = 23
    private val writeDone = Semaphore(0)
    @Volatile private var writeOk = true
    private val frames = LinkedBlockingQueue<Loy.Frame>()
    private val assembler = Loy.Assembler()
    private var sno = 1

    @Volatile var state = State.IDLE; private set
    @Volatile var info: Loy.DevInfo? = null; private set
    @Volatile var deviceName: String? = null; private set
    private var strip: Strip? = null
    /**
     * The connected strip is a CoolLEDU: it shows whole uploaded pictures only (no single pixels, so drawings appear
     * after a short pause) and draws music levels in its own way.
     */
    @Volatile var cool = false; private set

    val bluetoothOn get() = adapter?.isEnabled == true

    private fun setState(s: State) {
        state = s
        val n = deviceName; val i = info
        main.post { listener.onState(s, n, i) }
    }

    private fun error(msg: String) { Log.w(TAG, msg); main.post { listener.onError(msg) } }

    // ---- scan and connect ----

    private var scanStarted = 0L

    private val scanCb = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, r: ScanResult) {
            if (state != State.SCANNING) return
            val strip = identify(r)?.takeIf { it.supported } ?: return
            // Prefer the strip we used last time during the first few seconds.
            val saved = prefs.getString("addr", null)
            if (saved != null && saved != r.device.address && System.currentTimeMillis() - scanStarted < 4000) return
            stopScan()
            connect(r.device, strip)
        }

        override fun onScanFailed(errorCode: Int) { error("Scan failed ($errorCode)"); setState(State.IDLE) }
    }

    fun start() {
        if (state != State.IDLE) return
        val sc = adapter?.bluetoothLeScanner ?: return error("Bluetooth is off")
        deviceName = null; info = null
        setState(State.SCANNING)
        scanStarted = System.currentTimeMillis()
        sc.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scanCb)
        main.postDelayed({
            if (state == State.SCANNING) {
                stopScan()
                error("No strip found. Is it powered on, and is no other app connected to it?")
                setState(State.IDLE)
            }
        }, 12_000)
    }

    private fun stopScan() { runCatching { adapter?.bluetoothLeScanner?.stopScan(scanCb) } }

    private fun identify(r: ScanResult): Strip? {
        val maker = r.scanRecord?.manufacturerSpecificData
        return Strip.identify(r.scanRecord?.deviceName ?: r.device.name, List(maker?.size() ?: 0) { maker!!.valueAt(it) })
    }

    // ---- list of strips nearby ----

    /** [seen] is what the strip told us the last time we were connected to it (LOY strips do not advertise it). */
    class Found(val strip: Strip, val rssi: Int, val seen: String?, internal val device: BluetoothDevice)

    private var finder: ScanCallback? = null

    /** Looks for strips of all known kinds without connecting; [onChange] gets the whole list, strongest signal first. */
    fun find(onChange: (List<Found>) -> Unit) {
        stopFinding()
        val sc = adapter?.bluetoothLeScanner ?: return error("Bluetooth is off")
        val all = LinkedHashMap<String, Found>()
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, r: ScanResult) {
                val s = identify(r) ?: return
                if (finder != this) return
                val a = r.device.address
                val old = all[a]
                // Name and size may come in two packets: keep the more complete description.
                val best = if (old?.strip?.size != null && s.size == null) old.strip else s
                all[a] = Found(best, r.rssi, prefs.getString("seen-$a", null), r.device)
                onChange(all.values.sortedByDescending { it.rssi })
            }

            override fun onScanFailed(errorCode: Int) = error("Scan failed ($errorCode)")
        }
        finder = cb
        sc.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cb)
    }

    fun stopFinding() {
        finder?.let { runCatching { adapter?.bluetoothLeScanner?.stopScan(it) } }
        finder = null
    }

    /** Leaves the current strip, if any, and connects to the chosen one. */
    fun connectTo(f: Found) {
        if (!f.strip.supported) return
        stopFinding()
        if (state != State.IDLE) stop()
        info = null
        connect(f.device, f.strip)
    }

    private fun connect(d: BluetoothDevice, s: Strip) {
        strip = s; cool = s.isCoolLedU
        coolAssembler = CoolLed.Assembler()
        deviceName = s.name
        setState(State.CONNECTING)
        gatt = d.connectGatt(app, false, gattCb, BluetoothDevice.TRANSPORT_LE)
    }

    fun stop() {
        stopFinding()
        stopScan()
        gatt?.let { runCatching { it.disconnect(); it.close() } }
        gatt = null; writeChar = null
        setState(State.IDLE)
    }

    private val gattCb = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
                g.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                runCatching { g.close() }
                if (gatt == g) { gatt = null; writeChar = null; writeDone.release(); setState(State.IDLE) }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            val svc = g.getService(UUID.fromString(Loy.SERVICE))
            if (svc == null) { error("This strip answers differently than expected (no FFF0 service)"); stop(); return }
            writeChar = svc.getCharacteristic(UUID.fromString(if (cool) CoolLed.CHAR else Loy.CHAR_WRITE))
            g.requestMtu(512)
        }

        override fun onMtuChanged(g: BluetoothGatt, m: Int, status: Int) {
            mtu = if (status == BluetoothGatt.GATT_SUCCESS) m else 23
            val n = g.getService(UUID.fromString(Loy.SERVICE)).getCharacteristic(UUID.fromString(Loy.CHAR_NOTIFY))
            g.setCharacteristicNotification(n, true)
            val d = n.getDescriptor(UUID.fromString(Loy.CCCD))
            if (Build.VERSION.SDK_INT >= 33) g.writeDescriptor(d, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
            else @Suppress("DEPRECATION") { d.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE; g.writeDescriptor(d) }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            prefs.edit().putString("addr", g.device.address).apply()
            frames.clear()
            if (cool) return worker.execute { coolHello() }
            worker.execute {
                val r = send(Loy.getDevInfoAll(), Loy.TYPE_GET)
                val i = if (r != null) Loy.parseDevInfo(r.payload) else Loy.DevInfo()
                info = i
                if (r != null) prefs.edit().putString("seen-${g.device.address}", "${i.width}×${i.height} · ${i.text.split(",").getOrElse(1) { "" }}").apply()
                send(Loy.timeSync())
                setState(State.READY)
            }
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            writeOk = status == BluetoothGatt.GATT_SUCCESS
            writeDone.release()
        }

        @Deprecated("API < 33")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION") onData(c.value ?: return)
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) = onData(value)
    }

    private fun onData(v: ByteArray) {
        if (cool) { coolAssembler.feed(v).forEach { replies.offer(it) }; return }
        for (f in assembler.feed(v)) {
            if (f.isAck) frames.offer(f)
            else {
                // Something changed on the device by itself (e.g. the playlist): the drawing may be gone.
                interrupted = true
                Log.i(TAG, "device message type=${f.type} ${f.payload.joinToString(" ") { "%02x".format(it) }}")
            }
        }
    }

    // ---- sending (worker thread only) ----

    private fun write(part: ByteArray): Boolean {
        val g = gatt ?: return false
        val c = writeChar ?: return false
        writeDone.drainPermits()
        val started = if (Build.VERSION.SDK_INT >= 33) {
            g.writeCharacteristic(c, part, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE) == BluetoothStatusCodes.SUCCESS
        } else @Suppress("DEPRECATION") {
            c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE; c.value = part; g.writeCharacteristic(c)
        }
        if (!started) return false
        return writeDone.tryAcquire(2, TimeUnit.SECONDS) && writeOk
    }

    private fun writeFrame(fr: ByteArray): Boolean {
        val size = minOf(Loy.WRITE_CHUNK, maxOf(20, mtu - 3))
        var i = 0
        while (i < fr.size) {
            val part = fr.copyOfRange(i, minOf(fr.size, i + size))
            if (!write(part)) { Thread.sleep(30); if (!write(part)) return false }
            if (cool) Thread.sleep(COOL_PACE_MS)
            i += size
        }
        return true
    }

    private fun sendFrame(fr: ByteArray, timeoutMs: Long): Loy.Frame? {
        val frSno = (fr[6].toInt() and 0xFF) or ((fr[7].toInt() and 0xFF) shl 8)
        if (!writeFrame(fr)) return null
        val end = System.currentTimeMillis() + timeoutMs
        while (true) {
            val left = end - System.currentTimeMillis()
            if (left <= 0) return null
            val f = frames.poll(left, TimeUnit.MILLISECONDS) ?: return null
            if (f.sno == frSno) return f
            liveAck(f)
        }
    }

    private fun send(payload: ByteArray, type: Int = Loy.TYPE_SET, timeoutMs: Long = 2000): Loy.Frame? =
        sendFrame(Loy.frame(payload, sno++ and 0xFFFF, type), timeoutMs)

    /** Fire-and-forget from the UI thread; reports an error if the strip does not acknowledge. */
    fun command(payload: ByteArray) {
        if (state != State.READY) return
        worker.execute { if (send(payload)?.ok != true) error("The strip did not respond") }
    }

    fun setLight(v: Int) { if (cool) coolCommand(CoolLed.light(v)) else command(Loy.light(v)); info = info?.copy(light = v) }
    fun setPower(on: Boolean) { if (cool) coolCommand(CoolLed.power(on)) else command(Loy.power(on)); info = info?.copy(power = if (on) 1 else 0) }

    /** Free-draw mode and a black screen. A CoolLEDU keeps its picture until the first stroke. */
    fun startDrawing() {
        if (state != State.READY || cool) return
        val w = info?.width ?: 96; val h = info?.height ?: 20
        lastDrawAt = System.currentTimeMillis(); interrupted = false
        worker.execute { send(Loy.drawMode); send(Loy.fillRect(0, 0, 0, w - 1, h - 1)) }
    }

    @Volatile private var lastDrawAt = 0L
    @Volatile private var interrupted = false

    /**
     * Called when a new stroke starts. A remote-control button can switch the strip to one of its animations, which
     * then paints over our picture. So after a pause (or an unsolicited device message) we switch back to free-draw
     * mode and send the whole picture again, every cell with its final colour (black included), without clearing first,
     * so an intact picture does not flicker. [pixels] are 0xRRGGBB, row by row.
     */
    fun resyncDrawing(pixels: IntArray, w: Int, h: Int) {
        if (state != State.READY) return
        if (cool) { canvas = pixels.copyOf(); return }
        val now = System.currentTimeMillis()
        val due = interrupted || now - lastDrawAt > RESYNC_IDLE_MS
        lastDrawAt = now
        if (!due) return
        interrupted = false
        worker.execute {
            send(Loy.drawMode)
            Loy.picture(pixels, w, h).forEach { send(it) }
        }
    }

    // Drawn points are collected per colour and sent in batches of ≤ 128, so the finger never waits for BLE.
    private val pending = LinkedHashMap<Int, LinkedHashSet<Pair<Int, Int>>>()
    private var flushScheduled = false

    fun drawPixel(x: Int, y: Int, color: Int) {
        if (state != State.READY) return
        if (cool) {
            // From the strip's R-first order back to 0xRRGGBB.
            canvas.let { val i = y * (info?.width ?: 0) + x; if (i in it.indices) it[i] = (color and 0xFF shl 16) or (color and 0xFF00) or (color shr 16 and 0xFF) }
            return coolDrawSoon()
        }
        lastDrawAt = System.currentTimeMillis()
        synchronized(pending) {
            pending.values.forEach { it.remove(x to y) }
            pending.getOrPut(color) { LinkedHashSet() }.add(x to y)
            if (flushScheduled) return
            flushScheduled = true
        }
        worker.execute { flushDrawing() }
    }

    private fun flushDrawing() {
        while (true) {
            val batch: Pair<Int, List<Pair<Int, Int>>> = synchronized(pending) {
                val e = pending.entries.firstOrNull()
                if (e == null) { flushScheduled = false; return }
                val pts = e.value.take(128)
                pts.forEach { e.value.remove(it) }
                if (e.value.isEmpty()) pending.remove(e.key)
                e.key to pts
            }
            send(Loy.drawPoints(batch.first, batch.second))
        }
    }

    /** Shows a whole new picture (e.g. a colouring-book outline) now. [pixels] are 0xRRGGBB, row by row. */
    fun sendPicture(pixels: IntArray, w: Int, h: Int) {
        if (state != State.READY) return
        if (cool) { canvas = pixels.copyOf(); return coolDrawSoon() }
        synchronized(pending) { pending.clear() }
        lastDrawAt = System.currentTimeMillis(); interrupted = false
        worker.execute { send(Loy.drawMode); Loy.picture(pixels, w, h).forEach { send(it) } }
    }

    fun clearScreen() {
        if (state != State.READY) return
        if (cool) { canvas.fill(0); return coolDrawSoon() }
        val w = info?.width ?: 96; val h = info?.height ?: 20
        synchronized(pending) { pending.clear() }
        worker.execute { send(Loy.fillRect(0, 0, 0, w - 1, h - 1)) }
    }

    /** Uploads a GIF ([seconds] long) to program slot [slot] and makes the strip loop it (pgm_play model 1). */
    fun uploadGif(gif: ByteArray, slot: Int = 1, seconds: Int = Loy.gifInfo(gif).third, done: (Boolean) -> Unit) {
        if (state != State.READY) return done(false)
        if (cool) return coolUpload(gif, done)
        val w = info?.width ?: 96; val h = info?.height ?: 20
        worker.execute {
            val list = Loy.programFrames(Loy.gifProgram(gif, w, h, idPro = slot, timeSync = seconds), sno)
            sno += list.size
            var ok = true
            for ((i, fr) in list.withIndex()) {
                val r = sendFrame(fr, 4000) ?: sendFrame(fr, 4000)
                if (r?.ok != true) { ok = false; break }
                main.post { listener.onProgress(i + 1, list.size) }
            }
            if (ok) ok = playSlot(slot)
            main.post { done(ok) }
        }
    }

    /** Like the vendor app's "play one": same program list, model 1, index = position of the slot in it. */
    private fun playSlot(slot: Int): Boolean {
        val cur = send(Loy.getPgmPlay(), Loy.TYPE_GET)?.let { Loy.parsePgmPlay(it.payload) }
        val ids = cur?.third?.takeIf { slot in it } ?: (1..60).toList()
        return send(Loy.pgmPlay(1, ids, ids.indexOf(slot)))?.ok == true
    }

    // ---- live picture (music) ----

    @Volatile private var liveRun = 0
    @Volatile private var livePicture: IntArray? = null
    /** Live packets confirmed by the strip since [startLive]. */
    @Volatile var liveConfirmed = 0; private set

    // Worker thread only:
    private class Sent(val packet: LiveDiff.Packet, val at: Long)
    private val inFlight = LinkedHashMap<Int, Sent>()
    private var window = LIVE_WINDOW
    private var diff: LiveDiff? = null
    private var liveEntered = 0L

    /**
     * Free-draw mode for a picture that changes all the time ([showLive]). A confirmation takes 60–90 ms, so up to
     * [LIVE_WINDOW] packets are on their way at once, like in the vendor app; each is made from the newest picture.
     */
    fun startLive() {
        if (state != State.READY) return
        val w = info?.width ?: 96; val h = info?.height ?: 20
        val run = ++liveRun
        livePicture = null; liveConfirmed = 0; interrupted = false
        gatt?.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
        if (cool) { levels = null; return worker.execute { coolLiveStep(run) } }
        worker.execute {
            inFlight.clear(); window = LIVE_WINDOW; diff = LiveDiff(w, h)
            send(Loy.drawMode); liveEntered = System.currentTimeMillis()
            liveStep(run)
        }
    }

    /** The picture to show now, strip colours ([Loy.rgb]) row by row. Never blocks. */
    fun showLive(pixels: IntArray) { livePicture = pixels }

    fun stopLive() {
        liveRun++
        livePicture = null; levels = null
        gatt?.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_BALANCED)
    }

    /** One packet or a short wait, then back to the end of the queue, so brightness and other commands get through. */
    private fun liveStep(run: Int) {
        val d = diff ?: return
        if (run != liveRun || state != State.READY) return
        while (true) liveAck(frames.poll() ?: break)
        val now = System.currentTimeMillis()
        inFlight.entries.removeAll { (_, s) ->
            (now - s.at > LIVE_TIMEOUT_MS).also { if (it) { d.lost(s.packet); window = maxOf(1, window - 1) } }
        }
        if (interrupted && now - liveEntered > RESYNC_IDLE_MS) {
            interrupted = false; liveEntered = now
            send(Loy.drawMode); d.reset()
        }
        val p = if (inFlight.size < window) livePicture?.takeIf { it.size == d.size }?.let { d.next(it) } else null
        if (p == null) frames.poll(10, TimeUnit.MILLISECONDS)?.let { liveAck(it) }
        else {
            val n = sno++ and 0xFFFF
            inFlight[n] = Sent(p, now)
            if (!writeFrame(Loy.frame(p.payload, n))) { inFlight.remove(n); d.lost(p) }
        }
        worker.execute { liveStep(run) }
    }

    private fun liveAck(f: Loy.Frame) {
        val s = inFlight.remove(f.sno) ?: return
        if (f.ok) liveConfirmed++ else { diff?.lost(s.packet); window = 1 }
    }

    /** Back to the last GIF, text or picture. */
    fun play(slot: Int = 1) {
        if (state != State.READY) return
        if (cool) coolAgain() else worker.execute { playSlot(slot) }
    }

    // ---- CoolLEDU ----

    private var coolAssembler = CoolLed.Assembler()
    private val replies = LinkedBlockingQueue<ByteArray>()

    /** Sends a command and waits for the answer to it, which starts with the same byte. Worker thread only. */
    private fun ask(payload: ByteArray, timeoutMs: Long = 2000): ByteArray? {
        replies.clear()
        if (!writeFrame(CoolLed.frame(payload))) return null
        val end = System.currentTimeMillis() + timeoutMs
        while (true) {
            val r = replies.poll(maxOf(0, end - System.currentTimeMillis()), TimeUnit.MILLISECONDS) ?: return null
            if (r.isNotEmpty() && r[0] == payload[0]) return r
        }
    }

    private fun coolCommand(payload: ByteArray) {
        if (state == State.READY) worker.execute { if (ask(payload) == null) error("The strip did not respond") }
    }

    private fun coolHello() {
        val s = strip ?: return
        val i = (ask(CoolLed.getInfo()) ?: ask(CoolLed.getInfo()))?.let { CoolLed.parseInfo(it) }
        info = Loy.DevInfo("${s.name},${s.model} ${s.size},version ${s.version}", s.width, s.height, i?.power ?: -1, i?.light ?: -1)
        canvas = IntArray(s.width * s.height)
        setState(State.READY)
    }

    /** Uploads programs one by one; the strip then plays them in turn. Worker thread only. */
    private fun coolSend(list: List<CoolLed.Upload>, progress: Boolean): Boolean {
        val total = list.sumOf { it.parts.size }
        var done = 0
        for (u in list) {
            val r = ask(u.start, 5000) ?: ask(u.start, 5000) ?: return false
            if (r.size != 2) return false
            when (r[1].toInt()) {
                1 -> done += u.parts.size                     // the strip still has exactly this program
                0 -> for (p in u.parts) {
                    fun ok(a: ByteArray?) = a != null && a.size == 5 && a[4].toInt() == 0
                    if (!ok(ask(p, 5000)) && !ok(ask(p, 5000))) return false
                    val n = ++done
                    if (progress) main.post { listener.onProgress(n, total) }
                }
                else -> return false
            }
        }
        return true
    }

    private fun lastGif() = File(app.filesDir, "last-coolledu.gif")

    private fun coolUpload(gif: ByteArray, done: (Boolean) -> Unit) = worker.execute {
        val ok = runCatching {
            val g = GifReader(gif); val i = info!!
            val frames = g.frames.map { GifReader.center(it, g.width, g.height, i.width, i.height) }
            coolSend(CoolLed.show(frames, i.width, i.height, g.delays.sum() / g.delays.size), true)
        }.onFailure { Log.w(TAG, "upload", it) }.getOrDefault(false)
        if (ok) runCatching { lastGif().writeBytes(gif) }
        main.post { done(ok) }
    }

    /** Drawings replace the stored programs, so the last GIF has to be sent again. */
    private fun coolAgain() {
        if (restoring) return
        main.removeCallbacks(coolDraw); firstChange = 0
        val gif = runCatching { lastGif().readBytes() }.getOrNull() ?: return error("Send a GIF or a text first")
        restoring = true
        error("Sending the last GIF again…")
        coolUpload(gif) { ok -> restoring = false; error(if (ok) "The last GIF is back" else "Sending failed – please try again") }
    }

    // UI thread only:
    private var restoring = false
    private var canvas = IntArray(0)
    private var firstChange = 0L

    /** The picture goes out when the finger rests, or every [DRAW_MAX_MS] during a long stroke (each takes about 0.5 s). */
    private fun coolDrawSoon() {
        val now = System.currentTimeMillis()
        if (firstChange == 0L) firstChange = now
        main.removeCallbacks(coolDraw)
        main.postDelayed(coolDraw, minOf(DRAW_PAUSE_MS, maxOf(0, firstChange + DRAW_MAX_MS - now)))
    }

    @Volatile private var drawQueued = false
    private val coolDraw = object : Runnable {
        override fun run() {
            if (state != State.READY || !cool) return
            if (drawQueued) { main.postDelayed(this, 100); return }
            firstChange = 0
            val i = info ?: return
            val px = canvas.copyOf()
            drawQueued = true
            worker.execute {
                val ok = runCatching { coolSend(CoolLed.show(listOf(px), i.width, i.height, 1000), false) }.getOrDefault(false)
                drawQueued = false
                if (!ok && state == State.READY) error("The strip did not take the drawing")
            }
        }
    }

    private class Levels(val style: Int, val values: IntArray)
    @Volatile private var levels: Levels? = null

    /** Music for a CoolLEDU: [CoolLed.BANDS] levels, 0..height, drawn by the strip in one of its styles. Never blocks. */
    fun showLevels(style: Int, values: IntArray) { levels = Levels(style, values) }

    /** Like [liveStep]; the strip does not answer, so the pace is fixed. */
    private fun coolLiveStep(run: Int) {
        if (run != liveRun || state != State.READY) return
        val l = levels
        if (l != null && writeFrame(CoolLed.frame(CoolLed.music(l.style, l.values)))) { levels = null; liveConfirmed++ }
        Thread.sleep(LEVELS_PAUSE_MS)
        worker.execute { coolLiveStep(run) }
    }

    companion object {
        const val TAG = "LedLink"
        /** Between writes to a CoolLEDU, as in the vendor app. */
        const val COOL_PACE_MS = 15L
        const val DRAW_PAUSE_MS = 400L
        const val DRAW_MAX_MS = 2000L
        const val LEVELS_PAUSE_MS = 35L
        /** A new stroke after this long without drawing re-sends the whole picture (see [resyncDrawing]). */
        const val RESYNC_IDLE_MS = 2500L
        /** The vendor app's sliding window (swnd_max). */
        const val LIVE_WINDOW = 3
        const val LIVE_TIMEOUT_MS = 800L
    }
}
