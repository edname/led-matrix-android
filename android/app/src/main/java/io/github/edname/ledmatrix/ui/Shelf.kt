package io.github.edname.ledmatrix.ui

/** Which animations of the Store are on the GIFs tab, in which order. Kept as one string of ids. */
object Shelf {
    /** @param saved null on the first start; ids that no longer exist are dropped */
    fun parse(saved: String?, all: List<String>, default: List<String>): List<String> =
        saved?.split(',')?.filter { it in all }?.distinct() ?: default

    /** A new one goes to the top, where it is seen at once. */
    fun add(shown: List<String>, id: String) = listOf(id) + (shown - id)
    fun save(shown: List<String>) = shown.joinToString(",")
}
