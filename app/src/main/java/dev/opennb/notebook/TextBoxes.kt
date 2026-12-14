package dev.opennb.notebook

import android.graphics.Canvas
import android.graphics.Paint
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Typed text on a page (page units). Stored in page-NNNN.text.json next to the ink. */
data class TextBox(val x: Float, val y: Float, val w: Float, val text: String, val size: Float, val color: Int)

val TEXT_SIZES = listOf(16f, 22f, 30f)

fun hasHebrew(s: String) = s.any { it in '֐'..'׿' }

/**
 * Lays [text] out at [width]. A paragraph with any Hebrew in it reads right to left, so numbers
 * and formulas inside a Hebrew sentence stay in the order they were written.
 */
fun layoutText(text: String, paint: TextPaint, width: Int): StaticLayout =
    StaticLayout.Builder.obtain(text, 0, text.length, paint, width.coerceAtLeast(10))
        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
        .setTextDirection(TextDirectionHeuristics.ANYRTL_LTR)
        .build()

object TextBoxes {
    fun load(file: File): List<TextBox> {
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                TextBox(
                    o.getDouble("x").toFloat(), o.getDouble("y").toFloat(), o.optDouble("w", 400.0).toFloat(),
                    o.optString("text"), o.optDouble("size", 22.0).toFloat(), o.optInt("color", 0xFF111111.toInt()),
                )
            }.filter { it.text.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    fun save(file: File, boxes: List<TextBox>) {
        if (boxes.isEmpty()) { file.delete(); return }
        val arr = JSONArray()
        for (b in boxes) {
            arr.put(
                JSONObject().put("x", b.x.toDouble()).put("y", b.y.toDouble()).put("w", b.w.toDouble())
                    .put("text", b.text).put("size", b.size.toDouble()).put("color", b.color),
            )
        }
        val tmp = File(file.path + ".tmp")
        tmp.writeText(arr.toString(2))
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }
}

private val layouts = HashMap<TextBox, StaticLayout>()

fun TextBox.layout(): StaticLayout = synchronized(layouts) {
    layouts.getOrPut(this) {
        if (layouts.size > 300) layouts.clear()
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; color = this@layout.color }
        layoutText(text, paint, w.toInt())
    }
}

fun TextBox.height(): Float = layout().height.toFloat()

fun TextBox.contains(px: Float, py: Float) = px in x - 8f..x + w + 8f && py in y - 8f..y + height() + 8f

/** Draws the boxes on a canvas whose units are page units. */
fun List<TextBox>.drawOn(canvas: Canvas) {
    for (b in this) {
        canvas.save()
        canvas.translate(b.x, b.y)
        b.layout().draw(canvas)
        canvas.restore()
    }
}
