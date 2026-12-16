package ai.opencode.infinite

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FileNamesTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `path separators and control characters are replaced`() {
        val safe = FileNames.sanitize("../../etc/passwd\u0000.txt")
        assertFalse(safe.contains('/'))
        assertFalse(safe.contains('\\'))
        assertFalse(safe.contains('\u0000'))
        assertTrue(safe.endsWith(".txt"))
    }

    @Test
    fun `empty and dot-only names fall back`() {
        assertEquals("download", FileNames.sanitize(""))
        assertEquals("download", FileNames.sanitize("   "))
        assertEquals("download", FileNames.sanitize(".."))
        assertEquals("download", FileNames.sanitize("."))
    }

    @Test
    fun `normal names survive`() {
        assertEquals("report-2026.pdf", FileNames.sanitize("report-2026.pdf"))
        assertEquals("session.md", FileNames.sanitize("session.md"))
    }

    @Test
    fun `unique never overwrites an existing file`() {
        val dir = temp.newFolder("downloads")
        val existing = File(dir, "export.zip").apply { writeText("a") }

        val next = FileNames.unique(dir, "export.zip")

        assertNotEquals(existing.name, next.name)
        assertEquals("export (1).zip", next.name)
        assertFalse(next.exists())
    }

    @Test
    fun `unique keeps counting`() {
        val dir = temp.newFolder("downloads")
        File(dir, "a.txt").writeText("a")
        File(dir, "a (1).txt").writeText("b")
        assertEquals("a (2).txt", FileNames.unique(dir, "a.txt").name)
    }

    @Test
    fun `unique appends correctly without an extension`() {
        val dir = temp.newFolder("downloads")
        File(dir, "notes").writeText("a")
        assertEquals("notes (1)", FileNames.unique(dir, "notes").name)
    }
}
