package dev.opennb.notebook

import androidx.ink.brush.Brush
import androidx.ink.brush.InputToolType
import androidx.ink.storage.encode
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.DataOutputStream
import java.io.File

@RunWith(AndroidJUnit4::class)
class PageStoreTest {
    private fun newStore(): PageStore {
        val dir = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "pagestore-test-${System.nanoTime()}")
        return PageStore(dir)
    }

    private fun stroke(kind: InkKind, color: Int, size: Float, points: List<Pair<Float, Float>>): Stroke {
        val inputs = MutableStrokeInputBatch()
        points.forEachIndexed { i, (x, y) -> inputs.add(InputToolType.STYLUS, x, y, i * 10L, pressure = 0.5f) }
        return Stroke(Brush.createWithColorIntArgb(kind.family(), color, size, 0.1f), inputs)
    }

    @Test fun roundTripKeepsEveryStroke() {
        val store = newStore()
        val strokes = listOf(
            stroke(InkKind.PEN, 0xFF111111.toInt(), 3.5f, listOf(10f to 10f, 50f to 60f, 90f to 80f)),
            stroke(InkKind.HIGHLIGHTER, 0x80FFEB3B.toInt(), 22f, listOf(100f to 500f, 600f to 500f)),
        )
        store.save(0, strokes)
        val back = store.load(0)
        assertEquals(2, back.size)
        for ((a, b) in strokes.zip(back)) {
            assertEquals(InkKind.of(a.brush.family), InkKind.of(b.brush.family))
            assertEquals(a.brush.colorLong, b.brush.colorLong)
            assertEquals(a.brush.size, b.brush.size)
            assertEquals(a.inputs.size, b.inputs.size)
            assertEquals(a.inputs.get(a.inputs.size - 1).x, b.inputs.get(b.inputs.size - 1).x)
        }
        assertEquals(1, store.pageCount())
        assertTrue(store.dir.listFiles()!!.none { it.name.endsWith(".tmp") })
    }

    @Test fun version1FilesStillLoadAsPen() {
        val store = newStore()
        val modern = stroke(InkKind.PEN, 0xFF1565C0.toInt(), 3.5f, listOf(1f to 1f, 2f to 2f))
        store.save(0, listOf(modern))
        // Rewrite the same stroke in the old v1 layout (no brush-kind field).
        val bytes = java.io.ByteArrayOutputStream().also { modern.inputs.encode(it) }
        DataOutputStream(store.inkFile(1).outputStream()).use { out ->
            out.writeInt(0x49544844); out.writeInt(1); out.writeInt(1)
            out.writeLong(modern.brush.colorLong); out.writeFloat(3.5f); out.writeFloat(0.1f)
            out.writeInt(bytes.size()); out.write(bytes.toByteArray())
        }
        val old = store.load(1)
        assertEquals(1, old.size)
        assertEquals(InkKind.PEN, InkKind.of(old[0].brush.family))
        assertEquals(modern.brush.colorLong, old[0].brush.colorLong)
    }

    @Test fun pageCountFollowsHighestPageNumber() {
        val store = newStore()
        store.save(2, emptyList())
        assertEquals(3, store.pageCount())
    }

    @Test fun paperSettingPersists() {
        val store = newStore()
        assertEquals(Paper.GRID, store.paper)
        store.paper = Paper.LINES
        assertEquals(Paper.LINES, PageStore(store.dir).paper)
    }
}
