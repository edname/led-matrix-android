package io.github.edname.ledmatrix.proto

/**
 * Remembers what the strip shows and produces the next rt_draw packet that brings it closer to the wanted picture:
 * all changed cells of one colour, the colour that has waited longest first. Because every packet is made from the
 * newest picture, a slow connection lowers the update rate but never adds a delay.
 */
class LiveDiff(private val w: Int, private val h: Int) {
    class Packet(val payload: ByteArray, val color: Int, val cells: IntArray)

    val size = w * h
    private val shown = IntArray(w * h) { UNKNOWN }
    private val lastSent = HashMap<Int, Long>()
    private var counter = 0L

    /** @param wanted strip colours ([Loy.rgb]), row by row; null when nothing has changed */
    fun next(wanted: IntArray): Packet? {
        val changed = HashMap<Int, MutableList<Int>>()
        for (i in shown.indices) if (shown[i] != wanted[i]) changed.getOrPut(wanted[i]) { mutableListOf() } += i
        val (color, cells) = changed.entries.minByOrNull { lastSent[it.key] ?: -1L } ?: return null
        lastSent[color] = counter++
        for (i in cells) shown[i] = color
        return Packet(Loy.drawPoints(color, cells.map { it % w to it / w }), color, cells.toIntArray())
    }

    /** The strip did not confirm this packet: its cells will be sent again. */
    fun lost(p: Packet) { for (i in p.cells) shown[i] = UNKNOWN }

    /** Something else has painted over the strip: send everything again. */
    fun reset() = shown.fill(UNKNOWN)

    private companion object { const val UNKNOWN = -1 }
}
