package dev.opennb.notebook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AskTest {
    @Test fun askLineIsTakenOutOfTheText() {
        val r = parseReply("הטעות באגף ימין.\nASK: {\"question\": \"כמה זה 11 − 8?\", \"options\": [\"4\", \"3\", \"19\"]}")
        assertEquals("הטעות באגף ימין.", r.text)
        assertEquals("כמה זה 11 − 8?", r.ask?.question)
        assertEquals(listOf("4", "3", "19"), r.ask?.options)
    }

    @Test fun noAskKeepsText() {
        val r = parseReply("  הכל נכון.  ")
        assertEquals("הכל נכון.", r.text)
        assertNull(r.ask)
    }

    @Test fun brokenAskStaysAsText() {
        val raw = "טקסט\nASK: {not json"
        assertEquals(raw, parseReply(raw).text)
        assertNull(parseReply("ASK: {\"question\": \"q\", \"options\": [\"only one\"]}").ask)
    }

    @Test fun backticksAroundTheLineAreAccepted() {
        val r = parseReply("x\n`ASK: {\"question\": \"q\", \"options\": [\"a\", \"b\"]}`")
        assertEquals(listOf("a", "b"), r.ask?.options)
        assertEquals("x", r.text)
    }

    @Test fun answerNamesTheQuestion() {
        assertEquals("תשובה לשאלה \"q\": b", Ask("q", listOf("a", "b")).answer("b"))
    }

    @Test fun historyRoundTrip() {
        val root = Files.createTempDirectory("hist").toFile()
        val qs = QuestionSessions(root)
        val s = qs.create(".", 0, Region(0f, 0f, 100f, 100f), now = 5)
        qs.save(s)
        qs.addHistory(s.id, HistoryEntry(10, "part", 0, "סיכום", image = "check-10.png"))
        qs.addHistory(s.id, HistoryEntry(20, "ask", 0, "תשובה", question = "רמז נוסף"))
        File(qs.dir(s.id), "history.jsonl").appendText("broken\n")
        val h = qs.history(s.id)
        assertEquals(2, h.size)
        assertEquals("check-10.png", h[0].image)
        assertEquals("רמז נוסף", h[1].question)
        assertNull(h[0].question)
        root.deleteRecursively()
    }

    @Test fun adhocConversationIsSavedAndListed() {
        val root = Files.createTempDirectory("adhoc").toFile()
        val qs = QuestionSessions(root)
        val c = qs.createAdhoc(".", 2, null, "בדיקת עמוד 3", now = 7).copy(claudeSessionId = "abc", checks = 1)
        qs.save(c)
        val back = qs.load(c.id)!!
        assertEquals(true, back.adhoc)
        assertEquals("abc", back.claudeSessionId)
        assertEquals(listOf(c.id), qs.list().map { it.id })
        root.deleteRecursively()
    }
}