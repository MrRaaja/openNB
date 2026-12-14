package dev.opennb.notebook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

class BeautifyTest {
    private val rnd = Random(7)
    private fun jitter(v: Float, amount: Float = 2f) = v + (rnd.nextFloat() - 0.5f) * 2 * amount

    /** A hand-drawn polyline: points every few units along [corners], with wobble. */
    private fun hand(vararg corners: Pair<Float, Float>, wobble: Float = 2f): List<P> {
        val out = ArrayList<P>()
        var t = 0L
        for (i in 1 until corners.size) {
            val (x0, y0) = corners[i - 1]; val (x1, y1) = corners[i]
            val n = 30
            for (k in 0 until n) {
                val f = k / n.toFloat()
                out += P(jitter(x0 + (x1 - x0) * f, wobble), jitter(y0 + (y1 - y0) * f, wobble), t)
                t += 8
            }
        }
        out += P(corners.last().first, corners.last().second, t)
        return out
    }

    private fun handCircle(cx: Float, cy: Float, rx: Float, ry: Float, startDeg: Double = 0.0): List<P> =
        (0..80).map { i ->
            val th = Math.toRadians(startDeg + i * 360.0 / 76) // a little overlap, like a real hand
            P(jitter(cx + rx * cos(th).toFloat()), jitter(cy + ry * sin(th).toFloat()), i * 8L)
        }

    @Test fun line() {
        assertEquals(ShapeFit.Kind.LINE, recognize(hand(100f to 100f, 400f to 130f))?.kind)
    }

    @Test fun circleAndEllipse() {
        assertEquals(ShapeFit.Kind.CIRCLE, recognize(handCircle(300f, 300f, 100f, 96f))?.kind)
        assertEquals(ShapeFit.Kind.ELLIPSE, recognize(handCircle(300f, 300f, 180f, 80f, 40.0))?.kind)
    }

    @Test fun rectangleIsAxisAligned() {
        val fit = recognize(hand(100f to 100f, 400f to 104f, 398f to 300f, 102f to 296f, 101f to 102f))
        assertEquals(ShapeFit.Kind.RECTANGLE, fit?.kind)
        val xs = fit!!.points.map { it.x }.toSet()
        assertEquals(2, xs.size)
    }

    @Test fun rectangleStartedMidEdge() {
        val fit = recognize(hand(250f to 100f, 400f to 100f, 400f to 300f, 100f to 300f, 100f to 100f, 245f to 101f))
        assertEquals(ShapeFit.Kind.RECTANGLE, fit?.kind)
    }

    @Test fun triangle() {
        assertEquals(ShapeFit.Kind.TRIANGLE, recognize(hand(200f to 100f, 350f to 350f, 50f to 350f, 198f to 104f))?.kind)
    }

    @Test fun arrow() {
        assertEquals(ShapeFit.Kind.ARROW, recognize(hand(100f to 300f, 400f to 300f, 360f to 270f))?.kind)
    }

    @Test fun handwritingIsLeftAlone() {
        // An "S"-like squiggle and a "2" are not shapes.
        assertNull(recognize(hand(200f to 100f, 120f to 110f, 110f to 170f, 200f to 200f, 210f to 270f, 110f to 290f)))
        assertNull(recognize(hand(100f to 120f, 150f to 90f, 190f to 130f, 100f to 230f, 200f to 230f)))
    }

    @Test fun strictModeIgnoresSmallStrokes() {
        assertNull(recognize(handCircle(100f, 100f, 15f, 15f), strict = true))
        assertEquals(ShapeFit.Kind.CIRCLE, recognize(handCircle(300f, 300f, 100f, 100f), strict = true)?.kind)
    }

    @Test fun holdAtEnd() {
        val moving = hand(100f to 100f, 300f to 100f)
        assertFalse(heldAtEnd(moving))
        val last = moving.last()
        val held = moving + (1..10).map { P(last.x + 1f, last.y, last.t + it * 60L) }
        assertTrue(heldAtEnd(held))
        assertTrue(holdStart(held)!! <= moving.lastIndex) // the hold starts where the pen stopped
    }

    @Test fun smoothKeepsEndsAndCount() {
        val pts = hand(0f to 0f, 100f to 0f, wobble = 4f)
        val s = smooth(pts, 2, 2)
        assertEquals(pts.size, s.size)
        assertEquals(pts.first(), s.first())
        assertEquals(pts.last(), s.last())
        assertTrue(straightness(s) < straightness(pts))
    }

    @Test fun lasso() {
        val square = listOf(P(0f, 0f), P(100f, 0f), P(100f, 100f), P(0f, 100f))
        assertTrue(lassoed(listOf(P(10f, 10f), P(50f, 50f), P(150f, 50f)), square))
        assertFalse(lassoed(listOf(P(10f, 10f), P(150f, 50f), P(160f, 60f)), square))
    }

    @Test fun baseline() {
        val level = (0..5).map { P(it * 50f, 200f) }
        assertEquals(0.0, baselineAngle(level), 0.01)
        val slanted = (0..5).map { P(it * 50f, 200f + it * 50f * 0.1f) }
        assertEquals(5.7, baselineAngle(slanted), 0.1)
    }
}
