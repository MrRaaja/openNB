package dev.opennb.notebook

import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/** Where a floating window sits and how big it is, in dp, as saved in prefs ("x,y,w,h,minimized"). */
data class WindowPlace(val x: Float, val y: Float, val w: Float, val h: Float, val minimized: Boolean = false) {
    fun encode() = "$x,$y,$w,$h,$minimized"

    /** Keeps the window (or its bubble) on screen and at least a usable size. */
    fun fit(maxW: Float, maxH: Float): WindowPlace {
        val ww = w.coerceIn(MIN_W, maxOf(MIN_W, maxW))
        val hh = h.coerceIn(MIN_H, maxOf(MIN_H, maxH))
        val shownW = if (minimized) BUBBLE_W else ww
        val shownH = if (minimized) BUBBLE_H else hh
        return copy(
            x = x.coerceIn(0f, maxOf(0f, maxW - shownW)),
            y = y.coerceIn(0f, maxOf(0f, maxH - shownH)),
            w = ww, h = hh,
        )
    }

    companion object {
        const val MIN_W = 280f
        const val MIN_H = 260f
        const val BUBBLE_W = 190f
        const val BUBBLE_H = 48f

        fun decode(s: String?): WindowPlace? = s?.split(',')?.takeIf { it.size == 5 }?.let { p ->
            val n = p.take(4).map { it.toFloatOrNull() ?: return null }
            WindowPlace(n[0], n[1], n[2], n[3], p[4].toBoolean())
        }
    }
}

/**
 * A window over the page that can be dragged by its top bar, resized from its corner and folded into
 * a small bubble, remembering where it was under [key]. Only the window itself takes touches.
 */
@Composable
fun FloatingWindow(
    key: String,
    prefs: SharedPreferences,
    bubbleLabel: String,
    /** Opens first on the left edge of the screen, else on the right. */
    startLeft: Boolean,
    content: @Composable (Modifier) -> Unit,
) {
    // Positions are measured from the top left of the screen, also in right-to-left layouts.
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.AbsoluteAlignment.TopLeft) {
        val maxW = maxWidth.value
        val maxH = maxHeight.value
        var place by remember(key) {
            mutableStateOf(
                (WindowPlace.decode(prefs.getString("win:$key", null))
                    ?: WindowPlace(if (startLeft) 0f else maxW - 400f, 0f, 390f, maxH)).fit(maxW, maxH),
            )
        }
        fun save(p: WindowPlace) { place = p.fit(maxW, maxH); prefs.edit().putString("win:$key", place.encode()).apply() }
        val density = LocalDensity.current
        val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
        val toDp = 1f / density.density
        val shown = place.fit(maxW, maxH)
        val at = Modifier.absoluteOffset { IntOffset((shown.x * density.density).roundToInt(), (shown.y * density.density).roundToInt()) }
        val dragMove = Modifier.pointerInput(key) {
            detectDragGestures(onDragEnd = { save(place) }) { change, d ->
                change.consume()
                place = place.copy(x = place.x + d.x * toDp, y = place.y + d.y * toDp).fit(maxW, maxH)
            }
        }
        if (shown.minimized) {
            Surface(
                shape = RoundedCornerShape(50),
                color = Theme.p.glow,
                shadowElevation = 6.dp,
                modifier = at.size(WindowPlace.BUBBLE_W.dp, WindowPlace.BUBBLE_H.dp).clip(RoundedCornerShape(50))
                    .then(dragMove).clickable { save(place.copy(minimized = false)) },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(bubbleLabel, color = Theme.p.onGlow, fontSize = 14.sp, maxLines = 1, modifier = Modifier.padding(horizontal = 12.dp))
                }
            }
            return@BoxWithConstraints
        }
        Column(at.size(shown.w.dp, shown.h.dp)) {
            // Top bar: drag to move, buttons to fold or fill the height.
            Row(
                Modifier.fillMaxWidth().height(30.dp).padding(horizontal = 12.dp)
                    .clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp))
                    .background(Theme.p.surface.copy(alpha = 0.95f)).then(dragMove),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("⠿ גרור להזזה", fontSize = 12.sp, color = Theme.p.inkDim, modifier = Modifier.padding(horizontal = 8.dp))
                Spacer(Modifier.weight(1f))
                Text(
                    "⤢", fontSize = 18.sp, color = Theme.p.ink,
                    modifier = Modifier.clickable { save(place.copy(y = 0f, h = maxH)) }.padding(horizontal = 10.dp),
                )
                Text(
                    "—", fontSize = 18.sp, color = Theme.p.ink,
                    modifier = Modifier.clickable { save(place.copy(minimized = true)) }.padding(horizontal = 10.dp),
                )
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                content(Modifier.fillMaxSize())
                // Corner grip: drag to resize.
                Box(
                    Modifier.align(Alignment.BottomEnd).size(36.dp)
                        .pointerInput(key) {
                            detectDragGestures(onDragEnd = { save(place) }) { change, d ->
                                change.consume()
                                // In right-to-left layouts the end corner is on the left: dragging left widens.
                                val dw = if (rtl) -d.x else d.x
                                val nw = (place.w + dw * toDp).coerceAtLeast(WindowPlace.MIN_W)
                                val nx = if (rtl) place.x - (nw - place.w) else place.x
                                place = place.copy(x = nx, w = nw, h = place.h + d.y * toDp).fit(maxW, maxH)
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) { Text("◢", fontSize = 16.sp, color = Theme.p.inkDim) }
            }
        }
    }
}
