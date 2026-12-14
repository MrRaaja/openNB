package dev.opennb.notebook

import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInput
import kotlin.math.abs
import kotlin.math.max

/** The stroke's input points, in page units. */
fun Stroke.points(): List<P> {
    val batch = inputs
    val out = ArrayList<P>(batch.size)
    val tmp = StrokeInput()
    for (i in 0 until batch.size) {
        batch.populate(i, tmp)
        out += P(tmp.x, tmp.y, tmp.elapsedTimeMillis)
    }
    return out
}

/** Left, top, right, bottom of the stroke's ink, in page units. */
fun Stroke.bounds(): FloatArray {
    val pts = points()
    val pad = brush.size / 2f
    return floatArrayOf(
        pts.minOf { it.x } - pad, pts.minOf { it.y } - pad,
        pts.maxOf { it.x } + pad, pts.maxOf { it.y } + pad,
    )
}

fun unionBounds(strokes: List<Stroke>): FloatArray? {
    if (strokes.isEmpty()) return null
    val r = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
    for (s in strokes) {
        val b = s.bounds()
        r[0] = minOf(r[0], b[0]); r[1] = minOf(r[1], b[1]); r[2] = maxOf(r[2], b[2]); r[3] = maxOf(r[3], b[3])
    }
    return r
}

/** The same stroke moved to [pts] (one point per input, same order); pressure, tilt and timing kept. */
fun Stroke.withPositions(pts: List<P>): Stroke {
    require(pts.size == inputs.size)
    val batch = MutableStrokeInputBatch()
    val tmp = StrokeInput()
    var lastX = Float.NaN; var lastY = Float.NaN; var lastT = -1L
    for (i in 0 until inputs.size) {
        inputs.populate(i, tmp)
        val p = pts[i]
        // Two inputs may not share x, y and time; skip a point that collapsed onto the previous one.
        if (p.x == lastX && p.y == lastY && tmp.elapsedTimeMillis == lastT) continue
        batch.add(
            tmp.toolType, p.x, p.y, tmp.elapsedTimeMillis, tmp.strokeUnitLengthCm,
            tmp.pressure, tmp.tiltRadians, tmp.orientationRadians,
        )
        lastX = p.x; lastY = p.y; lastT = tmp.elapsedTimeMillis
    }
    return Stroke(brush, batch)
}

/** A new stroke along [poly] with this stroke's brush, tool and an even pressure. */
fun Stroke.reshaped(poly: List<P>): Stroke {
    val src = inputs
    val tmp = StrokeInput()
    val pressures = ArrayList<Float>()
    for (i in 0 until src.size) { src.populate(i, tmp); if (tmp.hasPressure) pressures += tmp.pressure }
    val pressure = if (src.hasPressure() && pressures.isNotEmpty()) {
        pressures.sorted()[pressures.size / 2].coerceIn(0.05f, 1f)
    } else {
        StrokeInput.NO_PRESSURE
    }
    src.populate(0, tmp)
    val t0 = tmp.elapsedTimeMillis
    val batch = MutableStrokeInputBatch()
    densify(poly).forEachIndexed { i, p ->
        // About the speed of a hand (3 units per 20 ms): the brush rounds corners drawn much faster.
        batch.add(src.getToolType(), p.x, p.y, t0 + i * 20L, src.getStrokeUnitLengthCm(), pressure)
    }
    return Stroke(brush, batch)
}

/** The stroke under an affine map (page units); a scale also scales the pen width. */
fun Stroke.mapped(m: android.graphics.Matrix, widthScale: Float = 1f): Stroke {
    val pts = points()
    val xy = FloatArray(pts.size * 2)
    pts.forEachIndexed { i, p -> xy[2 * i] = p.x; xy[2 * i + 1] = p.y }
    m.mapPoints(xy)
    val moved = pts.mapIndexed { i, p -> P(xy[2 * i], xy[2 * i + 1], p.t) }
    val out = withPositions(moved)
    if (abs(widthScale - 1f) < 0.01f) return out
    return out.copy(brush.copy(size = (brush.size * widthScale).coerceIn(0.5f, 60f)))
}

fun Stroke.recolored(argb: Int): Stroke = copy(brush.copyWithColorIntArgb(argb))

/** What tidying did to a just-finished stroke. */
data class Tidied(val stroke: Stroke, val shape: ShapeFit.Kind?)

/**
 * Tidies a stroke the moment it is finished:
 * - drawn and then held still at the end: becomes the clean shape it looks like;
 * - [autoShapes]: big, clear shapes snap even without the hold;
 * - [smoothing] 1 or 2 (pen only): straightens nearly straight lines and evens out the wobble.
 * Returns null to keep the stroke as written.
 */
fun tidyFinished(stroke: Stroke, smoothing: Int, autoShapes: Boolean, isPen: Boolean): Tidied? {
    val pts = stroke.points()
    if (pts.size < 4) return null
    holdStart(pts)?.let { k ->
        val body = pts.subList(0, k + 1)
        val fit = recognize(body) ?: return null
        return Tidied(stroke.reshaped(fit.points), fit.kind)
    }
    if (autoShapes && isPen) {
        recognize(pts, strict = true)?.let { return Tidied(stroke.reshaped(it.points), it.kind) }
    }
    if (!isPen || smoothing <= 0) return null
    val chord = kotlin.math.hypot(pts.last().x - pts.first().x, pts.last().y - pts.first().y)
    if (chord > 40f && straightness(pts) < 0.03f) {
        return Tidied(stroke.reshaped(listOf(pts.first(), pts.last())), ShapeFit.Kind.LINE)
    }
    val smoothed = smooth(pts, radius = smoothing, passes = smoothing)
    return Tidied(stroke.withPositions(smoothed), null)
}

/**
 * "ייפוי" for a lasso selection: clear shapes become clean shapes, handwriting is smoothed, and a
 * slanted line of writing is levelled (rotated about its centre).
 */
fun beautify(strokes: List<Stroke>, penFamilyId: Int): List<Stroke> {
    val tidied = strokes.map { s ->
        if (InkKind.of(s.brush.family).id != penFamilyId) return@map s
        val pts = s.points()
        if (pts.size < 4) return@map s
        recognize(pts, strict = true)?.let { return@map s.reshaped(it.points) }
        s.withPositions(smooth(pts, radius = 2, passes = 2))
    }
    val box = unionBounds(tidied) ?: return tidied
    val w = box[2] - box[0]
    val h = box[3] - box[1]
    if (tidied.size < 3 || w < 2.5f * h) return tidied
    val bottoms = tidied.map { s -> s.points().maxByOrNull { it.y }!! }
    val angle = baselineAngle(bottoms)
    if (abs(angle) < 1.0 || abs(angle) > 15.0) return tidied
    val m = android.graphics.Matrix().apply {
        setRotate((-angle).toFloat(), (box[0] + box[2]) / 2f, (box[1] + box[3]) / 2f)
    }
    return tidied.map { it.mapped(m) }
}

/** Size of the largest side of the selection box, at least 1. */
fun boxSize(b: FloatArray) = max(1f, max(b[2] - b[0], b[3] - b[1]))
