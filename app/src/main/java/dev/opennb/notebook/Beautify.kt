package dev.opennb.notebook

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Plain geometry for tidying handwriting: shape recognition, smoothing, the "hold at the end"
 * test and lasso hit testing. No Android types, so it runs in JVM unit tests.
 * Units are page units (x 0..1000, y 0..1414); times are milliseconds.
 */

/** One sampled point of a stroke. */
data class P(val x: Float, val y: Float, val t: Long = 0L)

/** A recognised shape, as the clean polyline that replaces the stroke. */
data class ShapeFit(val kind: Kind, val points: List<P>) {
    enum class Kind { LINE, ARROW, TRIANGLE, RECTANGLE, QUAD, POLYGON, CIRCLE, ELLIPSE }
}

private fun dist(a: P, b: P) = hypot(a.x - b.x, a.y - b.y)

fun pathLength(pts: List<P>): Float {
    var l = 0f
    for (i in 1 until pts.size) l += dist(pts[i - 1], pts[i])
    return l
}

/** Distance from [p] to the segment [a]-[b]. */
fun segmentDistance(p: P, a: P, b: P): Float {
    val dx = b.x - a.x
    val dy = b.y - a.y
    val len2 = dx * dx + dy * dy
    if (len2 == 0f) return dist(p, a)
    val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / len2).coerceIn(0f, 1f)
    return hypot(p.x - (a.x + t * dx), p.y - (a.y + t * dy))
}

/** How far the stroke wanders from the line between its ends, relative to that line's length. */
fun straightness(pts: List<P>): Float {
    if (pts.size < 2) return 0f
    val a = pts.first()
    val b = pts.last()
    val chord = dist(a, b)
    if (chord == 0f) return Float.MAX_VALUE
    return pts.maxOf { segmentDistance(it, a, b) } / chord
}

/**
 * True when the pen stayed still for at least [ms] at the end of the stroke (within [radius]):
 * the "draw, then hold" gesture that turns a stroke into a clean shape.
 */
fun heldAtEnd(pts: List<P>, radius: Float = 7f, ms: Long = 450L): Boolean = holdStart(pts, radius, ms) != null

/** Index where the final hold begins, or null when there was no hold. */
fun holdStart(pts: List<P>, radius: Float = 7f, ms: Long = 450L): Int? {
    if (pts.size < 3) return null
    val end = pts.last()
    var k = pts.lastIndex
    while (k > 0 && dist(pts[k - 1], end) <= radius) k--
    return if (end.t - pts[k].t >= ms && k > 0) k else null
}

/** Ramer–Douglas–Peucker: the corners of a polyline, dropping points within [eps] of a straight run. */
fun rdp(pts: List<P>, eps: Float): List<P> {
    if (pts.size < 3) return pts
    val keep = BooleanArray(pts.size)
    keep[0] = true; keep[pts.lastIndex] = true
    val stack = ArrayDeque<Pair<Int, Int>>()
    stack.addLast(0 to pts.lastIndex)
    while (stack.isNotEmpty()) {
        val (s, e) = stack.removeLast()
        var best = -1
        var bestD = eps
        for (i in s + 1 until e) {
            val d = segmentDistance(pts[i], pts[s], pts[e])
            if (d > bestD) { bestD = d; best = i }
        }
        if (best >= 0) {
            keep[best] = true
            stack.addLast(s to best); stack.addLast(best to e)
        }
    }
    return pts.filterIndexed { i, _ -> keep[i] }
}

/** Interior angle at [b] in degrees (180 = straight on). */
private fun angleAt(a: P, b: P, c: P): Double {
    val a1 = atan2((a.y - b.y).toDouble(), (a.x - b.x).toDouble())
    val a2 = atan2((c.y - b.y).toDouble(), (c.x - b.x).toDouble())
    var d = Math.toDegrees(abs(a1 - a2))
    if (d > 180) d = 360 - d
    return d
}

/**
 * Recognises a line, an arrow, a triangle, a rectangle or other polygon, a circle or an ellipse.
 * Returns null for anything else (letters, digits, squiggles), which is then left as written.
 * [strict] is used when shapes are snapped without the hold gesture: only clear cases pass.
 */
fun recognize(pts: List<P>, strict: Boolean = false): ShapeFit? {
    if (pts.size < 4) return null
    val minX = pts.minOf { it.x }; val maxX = pts.maxOf { it.x }
    val minY = pts.minOf { it.y }; val maxY = pts.maxOf { it.y }
    val w = maxX - minX
    val h = maxY - minY
    val diag = hypot(w, h)
    if (diag < (if (strict) 60f else 15f)) return null
    val len = pathLength(pts)
    val first = pts.first()
    val last = pts.last()
    val chord = dist(first, last)
    val closed = chord < 0.25f * diag && len > 1.8f * diag

    if (!closed) {
        val s = straightness(pts)
        if (s < (if (strict) 0.035f else 0.07f)) return ShapeFit(ShapeFit.Kind.LINE, listOf(first, last))
        if (strict) return null
        return arrow(pts)
    }

    // Closed: an ellipse if the points sit on one, otherwise a polygon from its corners.
    val cx = (minX + maxX) / 2f
    val cy = (minY + maxY) / 2f
    val a = max(w / 2f, 1f)
    val b = max(h / 2f, 1f)
    val ellipseError = pts.map { p ->
        val nx = (p.x - cx) / a
        val ny = (p.y - cy) / b
        abs(sqrt(nx * nx + ny * ny) - 1f)
    }.average().toFloat()

    val corners = corners(pts, 0.07f * diag)
    if (ellipseError < (if (strict) 0.07f else 0.09f) && (corners.size !in 3..4 || ellipseError < 0.05f)) {
        return ellipse(cx, cy, a, b, first.t)
    }
    val fit = when (corners.size) {
        3 -> ShapeFit(ShapeFit.Kind.TRIANGLE, corners + corners.first())
        4 -> quad(corners)
        5, 6 -> if (strict) null else ShapeFit(ShapeFit.Kind.POLYGON, corners + corners.first())
        else -> if (!strict && ellipseError < 0.15f) ellipse(cx, cy, a, b, first.t) else null
    }
    return fit
}

/** The corners of a closed stroke, without the extra vertex where the pen started mid-edge. */
private fun corners(pts: List<P>, eps: Float): List<P> {
    val v = rdp(pts, eps).toMutableList()
    if (v.size > 1 && dist(v.first(), v.last()) < eps * 2.5f) v.removeAt(v.lastIndex)
    // Drop vertices that are not real corners (nearly straight through), wrapping around.
    var changed = true
    while (changed && v.size > 3) {
        changed = false
        for (i in v.indices) {
            val ang = angleAt(v[(i - 1 + v.size) % v.size], v[i], v[(i + 1) % v.size])
            if (ang > 150.0) { v.removeAt(i); changed = true; break }
        }
    }
    return v
}

private fun quad(c: List<P>): ShapeFit {
    // A rectangle when every side runs within 12° of horizontal or vertical.
    val axisAligned = (0 until 4).all { i ->
        val p = c[i]; val q = c[(i + 1) % 4]
        val deg = Math.toDegrees(atan2(abs(q.y - p.y).toDouble(), abs(q.x - p.x).toDouble()))
        deg < 12.0 || deg > 78.0
    }
    if (!axisAligned) return ShapeFit(ShapeFit.Kind.QUAD, c + c.first())
    val l = c.minOf { it.x }; val r = c.maxOf { it.x }
    val t = c.minOf { it.y }; val b = c.maxOf { it.y }
    val pts = listOf(P(l, t), P(r, t), P(r, b), P(l, b), P(l, t))
    return ShapeFit(ShapeFit.Kind.RECTANGLE, pts)
}

private fun ellipse(cx: Float, cy: Float, a0: Float, b0: Float, t0: Long): ShapeFit {
    var a = a0
    var b = b0
    val round = a / b in 0.85f..1.18f
    if (round) { val r = (a + b) / 2f; a = r; b = r }
    val n = 72
    val pts = (0..n).map { i ->
        val th = 2.0 * Math.PI * i / n - Math.PI / 2
        P(cx + a * cos(th).toFloat(), cy + b * sin(th).toFloat(), t0)
    }
    return ShapeFit(if (round) ShapeFit.Kind.CIRCLE else ShapeFit.Kind.ELLIPSE, pts)
}

/** A shaft drawn in one go with a small head hooked on at its far end. */
private fun arrow(pts: List<P>): ShapeFit? {
    val start = pts.first()
    var tipIndex = 0
    var far = 0f
    for (i in pts.indices) { val d = dist(start, pts[i]); if (d > far) { far = d; tipIndex = i } }
    if (tipIndex < 2 || tipIndex >= pts.lastIndex - 1) return null
    val shaft = pts.subList(0, tipIndex + 1)
    val tail = pts.subList(tipIndex, pts.size)
    val l = dist(start, pts[tipIndex])
    if (l < 40f || straightness(shaft) > 0.08f) return null
    val tailLen = pathLength(tail)
    if (tailLen < 0.1f * l || tailLen > 1.3f * l) return null
    val tip = pts[tipIndex]
    val reach = tail.maxOf { dist(it, tip) }
    if (reach > 0.45f * l) return null
    val head = reach.coerceIn(0.12f * l, 0.35f * l)
    val ux = (start.x - tip.x) / l
    val uy = (start.y - tip.y) / l
    fun rot(deg: Double): P {
        val r = Math.toRadians(deg)
        val x = (ux * cos(r) - uy * sin(r)).toFloat()
        val y = (ux * sin(r) + uy * cos(r)).toFloat()
        return P(tip.x + x * head, tip.y + y * head)
    }
    return ShapeFit(ShapeFit.Kind.ARROW, listOf(start, tip, rot(28.0), tip, rot(-28.0)))
}

/** Points every [step] units along a polyline, so the pen brush draws it evenly. */
fun densify(poly: List<P>, step: Float = 3f): List<P> {
    if (poly.size < 2) return poly
    val out = ArrayList<P>()
    out += poly.first()
    for (i in 1 until poly.size) {
        val a = poly[i - 1]; val b = poly[i]
        val d = dist(a, b)
        val n = max(1, (d / step).toInt())
        for (k in 1..n) out += P(a.x + (b.x - a.x) * k / n, a.y + (b.y - a.y) * k / n)
    }
    return out
}

/** Moving-average smoothing of positions that keeps the ends where they were. */
fun smooth(pts: List<P>, radius: Int, passes: Int = 1): List<P> {
    if (pts.size < 5 || radius <= 0) return pts
    var cur = pts
    repeat(passes) {
        cur = cur.mapIndexed { i, p ->
            if (i == 0 || i == cur.lastIndex) p
            else {
                val r = min(radius, min(i, cur.lastIndex - i))
                var sx = 0f; var sy = 0f
                for (k in i - r..i + r) { sx += cur[k].x; sy += cur[k].y }
                val n = 2 * r + 1
                P(sx / n, sy / n, p.t)
            }
        }
    }
    return cur
}

/** Even-odd test: is [p] inside the closed [polygon]? */
fun insidePolygon(p: P, polygon: List<P>): Boolean {
    var inside = false
    var j = polygon.lastIndex
    for (i in polygon.indices) {
        val a = polygon[i]; val b = polygon[j]
        if ((a.y > p.y) != (b.y > p.y) && p.x < (b.x - a.x) * (p.y - a.y) / (b.y - a.y) + a.x) inside = !inside
        j = i
    }
    return inside
}

/** A stroke counts as lassoed when at least half of its points are inside the lasso. */
fun lassoed(points: List<P>, lasso: List<P>): Boolean {
    if (points.isEmpty() || lasso.size < 3) return false
    val inside = points.count { insidePolygon(it, lasso) }
    return inside * 2 >= points.size
}

/**
 * The slope (degrees) of a line of handwriting, from a least-squares line through the bottoms
 * of its strokes. Used to level a slanted line; 0 when there are too few strokes.
 */
fun baselineAngle(bottoms: List<P>): Double {
    if (bottoms.size < 3) return 0.0
    val mx = bottoms.map { it.x.toDouble() }.average()
    val my = bottoms.map { it.y.toDouble() }.average()
    var sxy = 0.0; var sxx = 0.0
    for (p in bottoms) { sxy += (p.x - mx) * (p.y - my); sxx += (p.x - mx) * (p.x - mx) }
    if (sxx == 0.0) return 0.0
    return Math.toDegrees(kotlin.math.atan(sxy / sxx))
}
