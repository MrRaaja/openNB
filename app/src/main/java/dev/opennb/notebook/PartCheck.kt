package dev.opennb.notebook

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.ink.strokes.Stroke
import java.io.File
import java.io.FileOutputStream

/**
 * "Check this part": Claude sees an enlarged crop of the page around a lasso selection. The crop is
 * labelled in page units, so Claude writes its marks in page units as for a whole page, and they are
 * merged into the page's layer without wiping notes from other parts of the page.
 */
data class Region(val x0: Float, val y0: Float, val x1: Float, val y1: Float) {
    val w get() = x1 - x0
    val h get() = y1 - y0

    fun contains(x: Float, y: Float) = x in x0..x1 && y in y0..y1

    /** Pixels of the crop image per page unit, so its longer side is about [longSide] pixels. */
    fun pxPerUnit(longSide: Float = 1600f, max: Float = 4f) = minOf(max, longSide / maxOf(w, h))

    /** A point on the page (page units) to a pixel in the crop image. */
    fun toCrop(x: Float, y: Float, k: Float) = floatArrayOf((x - x0) * k, (y - y0) * k)

    /** A pixel in the crop image to a point on the page (page units). */
    fun toPage(px: Float, py: Float, k: Float) = floatArrayOf(x0 + px / k, y0 + py / k)

    fun arg() = "%.0f,%.0f,%.0f,%.0f".format(java.util.Locale.US, x0, y0, x1, y1)

    companion object {
        /**
         * The region to check around a selection box [l, t, r, b] in page units: padded by [pad] of
         * its larger side (at least 20 units), at least [minSide] wide and high, kept on the page.
         */
        fun around(box: FloatArray, pad: Float = 0.05f, minSide: Float = 160f): Region {
            val p = maxOf(20f, pad * maxOf(box[2] - box[0], box[3] - box[1]))
            var x0 = box[0] - p; var x1 = box[2] + p
            var y0 = box[1] - p; var y1 = box[3] + p
            if (x1 - x0 < minSide) { val c = (x0 + x1) / 2; x0 = c - minSide / 2; x1 = c + minSide / 2 }
            if (y1 - y0 < minSide) { val c = (y0 + y1) / 2; y0 = c - minSide / 2; y1 = c + minSide / 2 }
            fun fit(a: Float, b: Float, max: Float): Pair<Float, Float> {
                var lo = a; var hi = b
                if (lo < 0f) { hi -= lo; lo = 0f }
                if (hi > max) { lo -= hi - max; hi = max }
                return maxOf(0f, lo) to minOf(max, hi)
            }
            val (fx0, fx1) = fit(x0, x1, PAGE_W)
            val (fy0, fy1) = fit(y0, y1, PAGE_H)
            return Region(fx0, fy0, fx1, fy1)
        }

        fun parse(s: String): Region? = s.split(',').mapNotNull { it.trim().toFloatOrNull() }
            .takeIf { it.size == 4 }?.let { Region(it[0], it[1], it[2], it[3]) }
    }
}

/**
 * The page's layer after a check of [region]: earlier marks anchored inside the region are replaced
 * by the new ones, marks elsewhere stay. New marks are kept on the page.
 */
fun mergePart(old: ClaudeLayer?, part: ClaudeLayer, region: Region): ClaudeLayer {
    val kept = old?.marks.orEmpty().filterNot { region.contains(it.x, it.y) }
    val added = part.marks.map { it.copy(x = it.x.coerceIn(0f, PAGE_W), y = it.y.coerceIn(0f, PAGE_H)) }
    return ClaudeLayer(part.summary, kept + added)
}

fun partPngFile(store: PageStore, index: Int) = File(store.dir, pageName(index) + ".part.png")

fun partJsonFile(store: PageStore, index: Int) = File(store.dir, pageName(index) + ".part.json")

/** Renders [region] of the page, enlarged, with a grid every 50 page units labelled in page units. */
internal fun exportPart(
    store: PageStore,
    index: Int,
    strokes: List<Stroke>,
    paper: Paper,
    renderer: CanvasStrokeRenderer,
    region: Region,
    out: File = partPngFile(store, index),
) {
    val k = region.pxPerUnit()
    val bitmap = Bitmap.createBitmap((region.w * k).toInt().coerceAtLeast(1), (region.h * k).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawColor(android.graphics.Color.WHITE)
    val m = Matrix().apply { setTranslate(-region.x0, -region.y0); postScale(k, k) }
    canvas.save()
    canvas.concat(m)
    val bg = store.backgroundFile(index).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }
    if (bg != null) {
        canvas.drawBitmap(bg, null, RectF(0f, 0f, PAGE_W, PAGE_H), Paint(Paint.FILTER_BITMAP_FLAG))
        bg.recycle()
    } else if (paper != Paper.BLANK) {
        val line = Paint().apply { color = 0xFFE3EAF2.toInt(); strokeWidth = 1f / k * 1.5f }
        val mm = PAGE_W / 210f
        if (paper == Paper.GRID) {
            var x = 5f * mm
            while (x < PAGE_W) { canvas.drawLine(x, 0f, x, PAGE_H, line); x += 5f * mm }
        }
        var y = if (paper == Paper.GRID) 5f * mm else 25f * mm
        val step = if (paper == Paper.GRID) 5f * mm else 8f * mm
        while (y < PAGE_H) { canvas.drawLine(0f, y, PAGE_W, y, line); y += step }
    }
    for (s in strokes) renderer.draw(canvas, s, m)
    TextBoxes.load(store.textFile(index)).drawOn(canvas)
    // Grid in page units, labelled along the crop's top and left edges.
    val grid = Paint().apply { color = 0x40_7A8AA0; strokeWidth = 1.5f / k }
    val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xB0_4A5A70.toInt(); textSize = 20f / k }
    var gx = (Math.ceil(region.x0 / 50.0) * 50).toFloat()
    while (gx <= region.x1) {
        canvas.drawLine(gx, region.y0, gx, region.y1, grid)
        canvas.drawText(gx.toInt().toString(), gx + 3f / k, region.y0 + 20f / k, label)
        gx += 50f
    }
    var gy = (Math.ceil(region.y0 / 50.0) * 50).toFloat()
    while (gy <= region.y1) {
        canvas.drawLine(region.x0, gy, region.x1, gy, grid)
        canvas.drawText(gy.toInt().toString(), region.x0 + 3f / k, gy - 3f / k, label)
        gy += 50f
    }
    canvas.restore()
    FileOutputStream(out).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    bitmap.recycle()
}
