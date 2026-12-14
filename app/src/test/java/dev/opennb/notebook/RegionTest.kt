package dev.opennb.notebook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RegionTest {
    private fun mark(x: Float, y: Float, text: String = "") = ClaudeLayer.Mark("check", x, y, 0f, 0f, 0, text)

    @Test fun padsTheSelection() {
        val r = Region.around(floatArrayOf(200f, 300f, 600f, 500f))
        assertEquals(180f, r.x0, 0.01f) // 5% of 400 = 20
        assertEquals(280f, r.y0, 0.01f)
        assertEquals(620f, r.x1, 0.01f)
        assertEquals(520f, r.y1, 0.01f)
    }

    @Test fun smallSelectionGrowsToMinimumAroundItsCentre() {
        val r = Region.around(floatArrayOf(500f, 700f, 510f, 705f))
        assertEquals(160f, r.w, 0.01f)
        assertEquals(160f, r.h, 0.01f)
        assertEquals(505f, (r.x0 + r.x1) / 2, 0.01f)
    }

    @Test fun staysOnThePage() {
        val r = Region.around(floatArrayOf(0f, 1390f, 50f, PAGE_H))
        assertTrue(r.x0 >= 0f && r.y1 <= PAGE_H)
        assertEquals(160f, r.w, 0.01f)
        assertEquals(PAGE_H, r.y1, 0.01f)
    }

    @Test fun cropAndPageCoordinatesRoundTrip() {
        val r = Region(180f, 280f, 620f, 520f)
        val k = r.pxPerUnit()
        assertEquals(1600f / 440f, k, 0.001f)
        val px = r.toCrop(400f, 300f, k)
        assertEquals((400f - 180f) * k, px[0], 0.01f)
        assertEquals((300f - 280f) * k, px[1], 0.01f)
        val back = r.toPage(px[0], px[1], k)
        assertEquals(400f, back[0], 0.01f)
        assertEquals(300f, back[1], 0.01f)
        // corners of the image are the corners of the region
        val corner = r.toPage(r.w * k, r.h * k, k)
        assertEquals(620f, corner[0], 0.01f)
        assertEquals(520f, corner[1], 0.01f)
    }

    @Test fun zoomIsCapped() {
        assertEquals(4f, Region(0f, 0f, 100f, 100f).pxPerUnit(), 0.001f)
    }

    @Test fun argRoundTrips() {
        val r = Region(180f, 280f, 620f, 520f)
        assertEquals(r, Region.parse(r.arg()))
    }

    @Test fun mergeReplacesOnlyMarksInsideTheRegion() {
        val old = ClaudeLayer("old", listOf(mark(100f, 100f, "top"), mark(400f, 400f, "inside")))
        val part = ClaudeLayer("new", listOf(mark(300f, 350f, "new")))
        val merged = mergePart(old, part, Region(180f, 280f, 620f, 520f))
        assertEquals("new", merged.summary)
        assertEquals(listOf("top", "new"), merged.marks.map { it.text })
    }

    @Test fun mergeKeepsNewMarksOnThePage() {
        val merged = mergePart(null, ClaudeLayer("", listOf(mark(-5f, 2000f))), Region(0f, 0f, 100f, 100f))
        assertEquals(0f, merged.marks[0].x, 0f)
        assertEquals(PAGE_H, merged.marks[0].y, 0f)
    }
}
