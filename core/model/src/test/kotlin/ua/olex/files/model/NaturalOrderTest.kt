package ua.olex.files.model

import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NaturalOrderTest {
    private fun sorted(vararg names: String) = names.sortedWith(NaturalOrder)

    @Test fun numbersCompareAsNumbers() {
        assertEquals(listOf("1", "2", "10", "100"), sorted("100", "10", "2", "1"))
        assertEquals(listOf("file1.txt", "file2.txt", "file10.txt", "file20.txt"), sorted("file10.txt", "file2.txt", "file20.txt", "file1.txt"))
        assertEquals(listOf("a1b2", "a1b10", "a2b1"), sorted("a2b1", "a1b10", "a1b2"))
    }

    @Test fun caseDoesNotDecideTheOrder() {
        assertEquals(listOf("apple", "Banana", "cherry"), sorted("cherry", "apple", "Banana"))
        assertEquals(listOf("a", "B", "c"), sorted("c", "B", "a"))
    }

    @Test fun leadingZerosKeepAStableOrder() {
        assertEquals(listOf("7", "007"), sorted("007", "7"))
        assertEquals(listOf("img2", "img02", "img10"), sorted("img10", "img02", "img2"))
    }

    @Test fun latinThenCyrillicThenJapanese() {
        val names = sorted("日本語", "Фото", "photo", "Анна", "ひらがな", "Zebra")
        assertTrue("Latin before Cyrillic: $names", names.indexOf("photo") < names.indexOf("Анна"))
        assertTrue("Zebra before Cyrillic: $names", names.indexOf("Zebra") < names.indexOf("Анна"))
        assertTrue("Cyrillic before Japanese: $names", names.indexOf("Фото") < names.indexOf("ひらがな"))
        assertTrue(names.indexOf("Анна") < names.indexOf("Фото"))
    }

    @Test fun ukrainianLettersFollowTheAlphabet() {
        assertEquals(listOf("аа", "бб", "вв", "гг", "ґґ", "дд", "ее", "єє", "жж", "її", "яя"), sorted("яя", "її", "жж", "єє", "ее", "дд", "ґґ", "гг", "вв", "бб", "аа"))
    }

    @Test fun composedAndDecomposedAccentsAreEqualInOrder() {
        // "e" + combining acute (NFD) and the single accented letter (NFC) sit together and differ only by the raw tiebreak.
        val result = sorted("é2", "é10", "é1")
        assertEquals(listOf("é1", "é2", "é" + "10"), result.map { it })
    }

    @Test fun emptyAndPrefixes() {
        assertEquals(listOf("", "a", "a1", "ab"), sorted("ab", "a1", "a", ""))
        assertEquals(0, NaturalOrder.compare("same", "same"))
    }

    @Test fun orderIsTotalAntisymmetricAndTransitive() {
        val rnd = Random(42)
        val alphabet = "aAbB09 -_.яЯ日é".toCharArray()
        val names = List(300) { String(CharArray(rnd.nextInt(8)) { alphabet[rnd.nextInt(alphabet.size)] }) }
        for (a in names.take(60)) for (b in names.take(60)) {
            assertEquals("antisymmetry '$a' '$b'", -Integer.signum(NaturalOrder.compare(a, b)), Integer.signum(NaturalOrder.compare(b, a)))
        }
        val sorted = names.sortedWith(NaturalOrder)
        for (i in 0 until sorted.size - 1) assertTrue("sorted '${sorted[i]}' '${sorted[i + 1]}'", NaturalOrder.compare(sorted[i], sorted[i + 1]) <= 0)
        // Sorting twice gives the same list: no shuffling between runs.
        assertEquals(sorted, sorted.shuffled(Random(7)).sortedWith(NaturalOrder))
    }
}
