package dev.opennb.notebook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.nio.file.Files

class QuestionSessionsTest {
    private fun tempRoot(): File = Files.createTempDirectory("nb").toFile()

    @Test fun sessionRoundTripsThroughJson() {
        val s = QuestionSession("q-1", "מטלה 02 · שאלה 3", "s-matalot", 4, Region(100f, 900f, 900f, 1100f), "abc", 3, 10L, 20L)
        assertEquals(s, QuestionSession.fromJson(s.toJson()))
        val none = s.copy(claudeSessionId = null)
        assertNull(QuestionSession.fromJson(none.toJson())!!.claudeSessionId)
    }

    @Test fun createSaveListAndLoad() {
        val root = tempRoot()
        val qs = QuestionSessions(root)
        val a = qs.create("s-matalot", 4, Region(0f, 0f, 500f, 500f), now = 1000L)
        val b = qs.create(".", 0, Region(0f, 0f, 200f, 200f), now = 2000L)
        qs.save(a.copy(title = "שאלה 3", checks = 2, updated = 3000L))
        assertEquals(listOf(a.id, b.id), qs.list().map { it.id }) // newest update first
        assertEquals("שאלה 3", qs.load(a.id)!!.title)
        assertEquals(2, qs.load(a.id)!!.checks)
        assertNull(qs.load("nope"))
    }

    @Test fun titleComesFromTheFirstHeading() {
        val root = tempRoot()
        val qs = QuestionSessions(root)
        val s = qs.create(".", 0, Region(0f, 0f, 200f, 200f))
        File(qs.dir(s.id), "question.md").writeText("# מטלה 02 · שאלה 3\n\nתהי A מטריצה הפיכה…")
        assertEquals("מטלה 02 · שאלה 3", qs.titleFromQuestion(s.id))
        File(qs.dir(s.id), "question.md").writeText("no heading")
        assertNull(qs.titleFromQuestion(s.id))
    }

    @Test fun relativeDirFromRootOrSection() {
        val root = tempRoot()
        val qs = QuestionSessions(root)
        assertEquals(".sessions/q-1", qs.relativeDir("q-1", root))
        assertEquals("../.sessions/q-1", qs.relativeDir("q-1", File(root, "s-matalot").apply { mkdirs() }))
    }

    @Test fun brokenFileIsSkipped() {
        val root = tempRoot()
        val qs = QuestionSessions(root)
        File(qs.dir("q-bad").apply { mkdirs() }, "session.json").writeText("{not json")
        assertEquals(0, qs.list().size)
    }
}
