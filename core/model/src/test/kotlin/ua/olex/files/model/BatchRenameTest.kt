package ua.olex.files.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BatchRenameTest {
    @Test fun counterWithPaddingAndTheExtensionKept() {
        val plan = BatchRename.plan(listOf("IMG_0001.jpg", "IMG_0002.jpg", "IMG_0003.JPG"), RenamePattern("Holiday {n}", start = 1, pad = 3))
        assertTrue(plan.ok)
        assertEquals(listOf("IMG_0001.jpg" to "Holiday 001.jpg", "IMG_0002.jpg" to "Holiday 002.jpg", "IMG_0003.JPG" to "Holiday 003.JPG"), plan.renames)
    }

    @Test fun startAndStep() {
        val plan = BatchRename.plan(listOf("a.txt", "b.txt", "c.txt"), RenamePattern("{n}", start = 10, step = 5))
        assertEquals(listOf("10.txt", "15.txt", "20.txt"), plan.renames.map { it.second })
    }

    @Test fun nameAndExtTokens() {
        val plan = BatchRename.plan(listOf("report.final.pdf"), RenamePattern("{name}-v{n}{ext}"))
        assertEquals("report.final-v1.pdf", plan.renames.single().second)
    }

    @Test fun patternsWithoutNameBecomeIdenticalAndAreReported() {
        val plan = BatchRename.plan(listOf("a.txt", "b.txt"), RenamePattern("same"))
        assertFalse(plan.ok)
        assertTrue(plan.problems.any { "Several files" in it })
    }

    @Test fun aNameClashWithAnUntouchedFileIsReportedButAShuffleIsFine() {
        val clash = BatchRename.plan(listOf("a.txt"), RenamePattern("b"), existingOutside = setOf("b.txt"))
        assertFalse(clash.ok)
        assertTrue(clash.problems.any { "already exists" in it })
        // Renaming a.txt to b.txt while b.txt is renamed too is a shuffle, which the executor handles.
        val shuffle = BatchRename.plan(listOf("a.txt", "b.txt"), RenamePattern("{n}", start = 2, step = -1), existingOutside = setOf("a.txt", "b.txt"))
        assertTrue(shuffle.problems.toString(), shuffle.ok)
        assertEquals(listOf("a.txt" to "2.txt", "b.txt" to "1.txt"), shuffle.renames)
    }

    @Test fun badPatterns() {
        assertFalse(BatchRename.plan(listOf("a.txt"), RenamePattern("")).ok)
        assertFalse(BatchRename.plan(listOf("a.txt"), RenamePattern("x/{n}")).ok)
        assertFalse(BatchRename.plan(listOf("a.txt"), RenamePattern("{n}", step = 0)).ok)
        assertFalse("a name that is only dots", BatchRename.plan(listOf("a"), RenamePattern("..")).ok)
    }

    @Test fun unchangedNamesAreLeftOutOfThePlan() {
        val plan = BatchRename.plan(listOf("a.txt", "b.txt"), RenamePattern("{name}{ext}"))
        assertTrue(plan.ok)
        assertTrue(plan.renames.isEmpty())
    }
}
