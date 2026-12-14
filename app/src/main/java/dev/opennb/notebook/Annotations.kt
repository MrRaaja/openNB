package dev.opennb.notebook

import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import org.json.JSONObject
import java.io.File

/**
 * Claude's layer on top of a page. Claude Code writes it as page-NNNN.claude.json:
 *
 * {
 *   "summary": "short overall feedback",
 *   "marks": [
 *     {"type": "circle",    "x": 120, "y": 340, "w": 200, "h": 60, "color": "red"},
 *     {"type": "underline", "x": 120, "y": 400, "w": 300},
 *     {"type": "check",     "x": 900, "y": 220},
 *     {"type": "note",      "x": 620, "y": 330, "w": 340, "text": "R2 - 3R1 gives 0 here, not 1"}
 *   ]
 * }
 *
 * Coordinates are page units: x 0..1000 left to right, y 0..1414 top to bottom.
 */
data class ClaudeLayer(val summary: String, val marks: List<Mark>) {
    data class Mark(
        val type: String,
        val x: Float,
        val y: Float,
        val w: Float,
        val h: Float,
        val color: Int,
        val text: String,
    )

    companion object {
        fun load(file: File): ClaudeLayer? {
            if (!file.exists()) return null
            return runCatching {
                val json = JSONObject(file.readText())
                val arr = json.optJSONArray("marks")
                val marks = (0 until (arr?.length() ?: 0)).map { i ->
                    val m = arr!!.getJSONObject(i)
                    Mark(
                        type = m.optString("type", "note"),
                        x = m.optDouble("x", 0.0).toFloat(),
                        y = m.optDouble("y", 0.0).toFloat(),
                        w = m.optDouble("w", 0.0).toFloat(),
                        h = m.optDouble("h", 0.0).toFloat(),
                        color = parseColor(m.optString("color", "red")),
                        text = m.optString("text", ""),
                    )
                }
                ClaudeLayer(json.optString("summary", ""), marks)
            }.getOrNull()
        }

        private const val RED = 0xFFD32F2F.toInt()

        /** Named colours, or #RRGGBB / #AARRGGBB. Anything else is red. Plain Kotlin, so it is testable. */
        internal fun parseColor(name: String): Int = when (val n = name.trim().lowercase()) {
            "red" -> RED
            "green" -> 0xFF2E7D32.toInt()
            "blue" -> 0xFF1565C0.toInt()
            "orange" -> 0xFFEF6C00.toInt()
            "purple" -> 0xFF6A1B9A.toInt()
            "black" -> 0xFF111111.toInt()
            else -> {
                val hex = n.removePrefix("#")
                when {
                    !hex.all { it in "0123456789abcdef" } -> RED
                    hex.length == 6 -> (0xFF000000 or hex.toLong(16)).toInt()
                    hex.length == 8 -> hex.toLong(16).toInt()
                    else -> RED
                }
            }
        }
    }
}

/** The silver-blue that Claude's marks shine in before they settle (reads on light paper). */
private const val SHIMMER = 0xFF7F9BDA.toInt()

/**
 * Draws Claude's marks on an android Canvas whose units are already page units.
 * [reveal] below 1 shows them appearing one after another in silver light, then settling to their colours.
 */
fun ClaudeLayer.drawOn(canvas: android.graphics.Canvas, reveal: Float = 1f) {
    val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        strokeCap = Paint.Cap.ROUND
    }
    val halo = Paint(stroke).apply { strokeWidth = 12f }
    val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 20f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    marks.forEachIndexed { k, m ->
        // Each mark starts a little after the one before and takes half the reveal to settle.
        val start = if (marks.size > 1) 0.5f * k / (marks.size - 1) else 0f
        val u = if (reveal >= 1f) 1f else ((reveal - start) / 0.5f).coerceIn(0f, 1f)
        if (u <= 0f) return@forEachIndexed
        val alpha = (255 * minOf(1f, u * 2.5f)).toInt()
        val tone = (lerpArgb(SHIMMER, m.color, u * u) and 0x00FFFFFF) or (alpha shl 24)
        stroke.color = tone
        text.color = tone
        halo.color = (SHIMMER and 0x00FFFFFF) or ((90 * (1f - u)).toInt() shl 24)
        val glowing = u < 1f
        when (m.type) {
            "circle" -> {
                val r = RectF(m.x, m.y, m.x + m.w, m.y + m.h)
                if (glowing) canvas.drawOval(r, halo)
                canvas.drawOval(r, stroke)
            }
            "underline" -> {
                if (glowing) canvas.drawLine(m.x, m.y, m.x + m.w, m.y, halo)
                canvas.drawLine(m.x, m.y, m.x + m.w, m.y, stroke)
            }
            "check" -> {
                for (p in listOf(halo, stroke)) {
                    if (p === halo && !glowing) continue
                    canvas.drawLine(m.x, m.y, m.x + 12f, m.y + 14f, p)
                    canvas.drawLine(m.x + 12f, m.y + 14f, m.x + 36f, m.y - 18f, p)
                }
            }
            else -> {
                val width = (if (m.w > 0f) m.w else 300f).toInt()
                val layout = layoutText(m.text, text, width)
                val bg = Paint().apply { color = (0xFFF8E1 or ((0xF0 * minOf(1f, u * 2f)).toInt() shl 24)) }
                canvas.drawRoundRect(
                    RectF(m.x - 6f, m.y - 6f, m.x + width + 6f, m.y + layout.height + 6f),
                    8f, 8f, bg,
                )
                canvas.save()
                canvas.translate(m.x, m.y)
                layout.draw(canvas)
                canvas.restore()
            }
        }
    }
}

/** The layer in the file format Claude writes (colours as #AARRGGBB). */
fun ClaudeLayer.toJson(): String {
    val arr = org.json.JSONArray()
    for (m in marks) {
        arr.put(
            JSONObject().put("type", m.type).put("x", m.x.toDouble()).put("y", m.y.toDouble())
                .put("w", m.w.toDouble()).put("h", m.h.toDouble())
                .put("color", "#%08X".format(m.color)).put("text", m.text),
        )
    }
    return JSONObject().put("summary", summary).put("marks", arr).toString(2)
}