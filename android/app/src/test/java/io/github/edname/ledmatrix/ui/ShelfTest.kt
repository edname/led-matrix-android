package io.github.edname.ledmatrix.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ShelfTest {
    private val all = listOf("a", "b", "c", "d")
    private fun again(s: List<String>) = Shelf.parse(Shelf.save(s), all, listOf("a"))

    @Test fun firstStartShowsTheDefault() = assertEquals(listOf("a", "b"), Shelf.parse(null, all, listOf("a", "b")))
    @Test fun choiceIsRemembered() = assertEquals(listOf("c", "a"), again(Shelf.add(listOf("a"), "c")))
    @Test fun everythingCanBeRemoved() = assertEquals(emptyList<String>(), again(emptyList()))
    @Test fun addingTwiceKeepsOne() = assertEquals(listOf("b", "a"), Shelf.add(listOf("a", "b"), "b"))
    @Test fun unknownIdsAreDropped() = assertEquals(listOf("d"), Shelf.parse("x,d,d", all, all))
}
