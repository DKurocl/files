package ua.olex.files.model

import org.junit.Assert.assertEquals
import org.junit.Test

class SortingTest {
    private fun f(name: String, size: Long = 0, modified: Long = 0) = FileEntry("/d/$name", false, size, modified)
    private fun d(name: String) = FileEntry("/d/$name", true)
    private val entries = listOf(f("b10.txt", 5, 30), f("b2.txt", 50, 10), d("zeta"), f("a.png", 5, 20), d("Alpha"), f("c.txt", 1, 20))
    private fun names(o: SortOrder) = Sorting.sort(entries, o).map { it.name }

    @Test fun nameOrderPutsFoldersFirstThenNaturalNames() {
        assertEquals(listOf("Alpha", "zeta", "a.png", "b2.txt", "b10.txt", "c.txt"), names(SortOrder()))
    }

    @Test fun descendingKeepsFoldersOnTop() {
        assertEquals(listOf("zeta", "Alpha", "c.txt", "b10.txt", "b2.txt", "a.png"), names(SortOrder(descending = true)))
    }

    @Test fun foldersCanMixIn() {
        assertEquals(listOf("a.png", "Alpha", "b2.txt", "b10.txt", "c.txt", "zeta"), names(SortOrder(foldersFirst = false)))
    }

    @Test fun sizeAndDateBreakTiesByName() {
        assertEquals(listOf("Alpha", "zeta", "c.txt", "a.png", "b10.txt", "b2.txt"), names(SortOrder(SortKey.Size)))
        assertEquals(listOf("Alpha", "zeta", "b2.txt", "a.png", "c.txt", "b10.txt"), names(SortOrder(SortKey.Modified)))
    }

    @Test fun typeGroupsByExtensionThenName() {
        assertEquals(listOf("Alpha", "zeta", "a.png", "b2.txt", "b10.txt", "c.txt"), names(SortOrder(SortKey.Type)))
    }
}
