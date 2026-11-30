package ua.olex.files.model

import org.junit.Assert.assertEquals
import org.junit.Test

class ConflictsTest {
    @Test fun aFreeNameIsKept() = assertEquals("a.txt", Conflicts.uniqueName("a.txt", setOf("b.txt")))

    @Test fun keepBothNumbersBeforeTheExtension() {
        assertEquals("a (2).txt", Conflicts.uniqueName("a.txt", setOf("a.txt")))
        assertEquals("a (3).txt", Conflicts.uniqueName("a.txt", setOf("a.txt", "a (2).txt")))
        assertEquals("noext (2)", Conflicts.uniqueName("noext", setOf("noext")))
    }

    @Test fun anExistingNumberContinuesFromThere() {
        assertEquals("a (4).txt", Conflicts.uniqueName("a (3).txt", setOf("a (3).txt")))
        assertEquals("a (2).txt", Conflicts.uniqueName("a (2).txt", setOf()))
    }

    @Test fun compoundExtensionsStayTogether() {
        assertEquals("backup (2).tar.gz", Conflicts.uniqueName("backup.tar.gz", setOf("backup.tar.gz")))
        assertEquals("v1.2 (2).zip", Conflicts.uniqueName("v1.2.zip", setOf("v1.2.zip")))
    }

    @Test fun dotfilesAndOddNames() {
        assertEquals(".bashrc (2)", Conflicts.uniqueName(".bashrc", setOf(".bashrc")))
        assertEquals("фото (2).jpg", Conflicts.uniqueName("фото.jpg", setOf("фото.jpg")))
        assertEquals("trailing. (2)", Conflicts.uniqueName("trailing.", setOf("trailing.")))
    }

    @Test fun nameCaseMattersBecauseShareCaseMatters() {
        assertEquals("A.txt", Conflicts.uniqueName("A.txt", setOf("a.txt")))
    }

    @Test fun splitTable() {
        assertEquals("a" to ".txt", Conflicts.split("a.txt"))
        assertEquals("a" to ".TAR.GZ", Conflicts.split("a.TAR.GZ"))
        // A leading dot makes ".tar" the stem of a hidden file; only names with a real stem count as compound.
        assertEquals(".tar" to ".gz", Conflicts.split(".tar.gz"))
    }
}
