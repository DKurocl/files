package ua.olex.files.model

import java.text.Normalizer

/**
 * File name order for people, one rule everywhere (no collator, so the JVM and Android agree):
 *  - digit runs compare as numbers ("2" before "10"); of two equal numbers the one with fewer leading zeros is first;
 *  - case and accents do not decide the order (they only break ties);
 *  - zones in this order: digits, punctuation and symbols, Latin, Cyrillic (in the Ukrainian alphabet,
 *    so і, ї, є, ґ stand where Ukrainians expect them), everything else by code point (Greek, kana, Han...);
 *  - the order is total: names equal by all of the above are told apart by their raw characters, so a
 *    list never shuffles between runs.
 */
object NaturalOrder : Comparator<String> {
    private const val UKRAINIAN = "абвгґдеєжзиіїйклмнопрстуфхцчшщьюя"

    private fun isDigit(c: Int) = c in '0'.code..'9'.code

    private fun isMark(cp: Int) = when (Character.getType(cp).toByte()) {
        Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK -> true
        else -> false
    }

    /** (zone, value) packed in one Long; zone 0 is for digits and is never produced here, see [compare]. */
    private fun weight(cp: Int): Long {
        val lower = Character.toLowerCase(cp)
        val zone: Int
        val value: Int
        when {
            !Character.isLetter(lower) -> { zone = 1; value = lower }
            lower in 'a'.code..'z'.code -> { zone = 2; value = lower }
            lower < 0x0250 -> { zone = 2; value = 0x1000 + lower } // other Latin letters after a-z
            lower in 0x0400..0x052F -> { zone = 3; val i = UKRAINIAN.indexOf(lower.toChar()); value = if (i >= 0) i else UKRAINIAN.length + lower }
            else -> { zone = 4; value = lower }
        }
        return zone.toLong() shl 32 or value.toLong()
    }

    override fun compare(a: String, b: String): Int {
        val x = Normalizer.normalize(a, Normalizer.Form.NFD)
        val y = Normalizer.normalize(b, Normalizer.Form.NFD)
        var i = 0; var j = 0
        var leadingZeros = 0
        while (true) {
            while (i < x.length && isMark(x.codePointAt(i))) i += Character.charCount(x.codePointAt(i))
            while (j < y.length && isMark(y.codePointAt(j))) j += Character.charCount(y.codePointAt(j))
            if (i >= x.length || j >= y.length) {
                if (i < x.length) return 1
                if (j < y.length) return -1
                break
            }
            val ca = x.codePointAt(i); val cb = y.codePointAt(j)
            val da = isDigit(ca); val db = isDigit(cb)
            if (da && db) {
                val si = i; val sj = j
                while (i < x.length && isDigit(x[i].code)) i++
                while (j < y.length && isDigit(y[j].code)) j++
                val na = x.substring(si, i); val nb = y.substring(sj, j)
                val ta = na.trimStart('0'); val tb = nb.trimStart('0')
                if (ta.length != tb.length) return ta.length.compareTo(tb.length)
                val c = ta.compareTo(tb)
                if (c != 0) return c
                if (leadingZeros == 0) leadingZeros = na.length.compareTo(nb.length)
            } else if (da != db) {
                return if (da) -1 else 1 // a digit sorts before any other character
            } else {
                val c = weight(ca).compareTo(weight(cb))
                if (c != 0) return c
                i += Character.charCount(ca); j += Character.charCount(cb)
            }
        }
        if (leadingZeros != 0) return leadingZeros
        return Normalizer.normalize(a, Normalizer.Form.NFC).compareTo(Normalizer.normalize(b, Normalizer.Form.NFC))
    }
}
