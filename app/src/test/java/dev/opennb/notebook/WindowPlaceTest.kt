package dev.opennb.notebook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WindowPlaceTest {
    @Test fun roundTrip() {
        val p = WindowPlace(10f, 20f, 300f, 400f, minimized = true)
        assertEquals(p, WindowPlace.decode(p.encode()))
        assertNull(WindowPlace.decode("1,2,3"))
        assertNull(WindowPlace.decode(null))
    }

    @Test fun staysOnScreenAndUsable() {
        val p = WindowPlace(900f, -50f, 100f, 5000f).fit(640f, 1000f)
        assertEquals(WindowPlace.MIN_W, p.w)
        assertEquals(1000f, p.h)
        assertEquals(640f - WindowPlace.MIN_W, p.x)
        assertEquals(0f, p.y)
    }

    @Test fun bubbleCanGoNearTheEdge() {
        val p = WindowPlace(600f, 990f, 390f, 800f, minimized = true).fit(640f, 1000f)
        assertEquals(640f - WindowPlace.BUBBLE_W, p.x)
        assertEquals(1000f - WindowPlace.BUBBLE_H, p.y)
    }
}
