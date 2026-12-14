package dev.opennb.notebook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ClaudeLayerTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun missingFileIsNoLayer() {
        assertNull(ClaudeLayer.load(tmp.root.resolve("nope.json")))
    }

    @Test fun brokenJsonIsNoLayer() {
        val f = tmp.newFile("page-0001.claude.json").apply { writeText("{ not json") }
        assertNull(ClaudeLayer.load(f))
    }

    @Test fun parsesSummaryAndMarks() {
        val f = tmp.newFile("page-0001.claude.json").apply {
            writeText(
                """
                {"summary": "שורה 2 שגויה",
                 "marks": [
                   {"type": "circle", "x": 120, "y": 340, "w": 200, "h": 60, "color": "green"},
                   {"type": "note", "x": 620, "y": 330, "w": 340, "text": "R2 - 3R1"},
                   {"x": 5}
                 ]}
                """.trimIndent(),
            )
        }
        val layer = ClaudeLayer.load(f)!!
        assertEquals("שורה 2 שגויה", layer.summary)
        assertEquals(3, layer.marks.size)
        with(layer.marks[0]) {
            assertEquals("circle", type)
            assertEquals(120f, x); assertEquals(340f, y); assertEquals(200f, w); assertEquals(60f, h)
            assertEquals(0xFF2E7D32.toInt(), color)
        }
        assertEquals("R2 - 3R1", layer.marks[1].text)
        // Defaults for a mark with almost nothing in it: a red note.
        with(layer.marks[2]) {
            assertEquals("note", type)
            assertEquals(5f, x); assertEquals(0f, y)
            assertEquals(0xFFD32F2F.toInt(), color)
        }
    }

    @Test fun colours() {
        assertEquals(0xFFD32F2F.toInt(), ClaudeLayer.parseColor("red"))
        assertEquals(0xFF1565C0.toInt(), ClaudeLayer.parseColor(" Blue "))
        assertEquals(0xFF00FF00.toInt(), ClaudeLayer.parseColor("#00ff00"))
        assertEquals(0x8000FF00.toInt(), ClaudeLayer.parseColor("#8000FF00"))
        assertEquals(0xFFD32F2F.toInt(), ClaudeLayer.parseColor("#zzz"))
        assertEquals(0xFFD32F2F.toInt(), ClaudeLayer.parseColor("chartreuse"))
    }

    @Test fun noMarksArrayMeansNoMarks() {
        val f = tmp.newFile("page-0002.claude.json").apply { writeText("""{"summary": "הכול נכון"}""") }
        val layer = ClaudeLayer.load(f)!!
        assertEquals(0, layer.marks.size)
    }
}
