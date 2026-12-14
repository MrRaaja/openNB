package dev.opennb.notebook

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FloatExponentialDecaySpec
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateDecay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.LineWeight
import androidx.compose.material.icons.filled.HighlightAlt
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.focus.focusRequester
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke as DrawStroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.ink.authoring.compose.InProgressStrokes
import androidx.ink.brush.Brush
import androidx.ink.geometry.ImmutableParallelogram
import androidx.ink.geometry.ImmutableSegment
import androidx.ink.geometry.ImmutableVec
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.ink.strokes.Stroke
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import kotlin.math.floor
import kotlin.math.hypot

private enum class Tool { PEN, HIGHLIGHTER, ERASER, LASSO, TEXT }

/** The text box being written or edited: [index] -1 for a new one. */
private data class TextEdit(val page: Int, val index: Int, val box: TextBox)

/** Strokes picked with the lasso on one page, and the box around them (page units). */
private class Selection(val page: Int, val strokes: List<Stroke>, val box: FloatArray)

/** A move (scale = false) or resize of the selection by the pen, from [start] to [current]. */
private data class Drag(val scale: Boolean, val start: Offset, val current: Offset)

/** The page-units transform a drag applies to the selection. */
private fun dragMatrix(sel: Selection, d: Drag): Pair<android.graphics.Matrix, Float> {
    val m = android.graphics.Matrix()
    if (!d.scale) {
        m.setTranslate(d.current.x - d.start.x, d.current.y - d.start.y)
        return m to 1f
    }
    val ax = sel.box[0]; val ay = sel.box[1]
    val k = (hypot(d.current.x - ax, d.current.y - ay) / hypot(d.start.x - ax, d.start.y - ay).coerceAtLeast(1f))
        .coerceIn(0.2f, 5f)
    m.setScale(k, k, ax, ay)
    return m to k
}

private const val HANDLE_PX = 22f
private val PEN_SIZES = listOf(2f, 3.5f, 5.5f, 8.5f)
private val MARKER_SIZES = listOf(14f, 22f, 30f, 38f)

private data class InkStyle(val color: Color, val size: Float) {
    fun encode() = "${color.toArgb()}:$size"

    companion object {
        fun decode(s: String): InkStyle? {
            val parts = s.split(':')
            if (parts.size != 2) return null
            val argb = parts[0].toIntOrNull() ?: return null
            val size = parts[1].toFloatOrNull()?.takeIf { it in 0.5f..60f } ?: return null
            return InkStyle(Color(argb), size)
        }
    }
}

private val PEN_SWATCHES = listOf(
    0xFF111111, 0xFF1565C0, 0xFFC62828, 0xFF2E7D32, 0xFF6A1B9A, 0xFFEF6C00, 0xFF00838F, 0xFF757575,
).map { Color(it) }
private val HIGHLIGHT_SWATCHES = listOf(0x80FFEB3B, 0x8076FF03, 0x8040C4FF, 0x80FF80AB).map { Color(it) }

/** One undoable change on one page. */
private data class Edit(val page: Int, val added: List<Stroke>, val removed: List<Stroke>)

/** All file work runs here, one job at a time and in order, never on the UI thread. */
internal val fileThread = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

private const val GAP = 40f // page units between pages
private const val STRIDE = PAGE_H + GAP
private const val ADD_ZONE = 260f // page units below the last page: the "+ new page" area
private const val MIN_ZOOM = 0.4f
private const val MAX_ZOOM = 6f
private const val ERASER_RADIUS_PX = 18f
private const val PULL_TO_ADD_PX = 180f
private const val TAP_SLOP_PX = 24f
private const val PALM_GUARD_MS = 600L
private const val PEN_BUTTON_MASK =
    MotionEvent.BUTTON_STYLUS_PRIMARY or MotionEvent.BUTTON_STYLUS_SECONDARY or MotionEvent.BUTTON_SECONDARY

/** Up to this zoom, pages are drawn from cached images made at this zoom; above it, from vectors. */
private const val CACHE_MAX_ZOOM = 1.25f

/**
 * The finished ink of pages near the screen as images. New pages are drawn on a background
 * thread; a small edit to a page already shown is redrawn at once, so fresh ink never blinks.
 * Used from the main thread only; [onReady] is called there when a background image is done.
 */
private class InkCache(private val onReady: () -> Unit) {
    private class Entry(val key: Long, val count: Int, val scale: Float, val bitmap: Bitmap)
    private val entries = HashMap<Int, Entry>()
    private val pending = HashMap<Int, Long>()
    @Volatile private var wanted: Set<Int> = emptySet()
    private val worker = Executors.newSingleThreadExecutor()
    private val workerRenderer by lazy { CanvasStrokeRenderer.create() } // made and used on the worker
    private val main = Handler(Looper.getMainLooper())

    /** Changes whenever strokes are added, removed or replaced. */
    private fun keyOf(strokes: List<Stroke>): Long {
        var k = strokes.size.toLong()
        for (s in strokes) k = k * 31 + System.identityHashCode(s)
        return k
    }

    private fun build(strokes: List<Stroke>, scale: Float, renderer: CanvasStrokeRenderer): Bitmap {
        val bmp = Bitmap.createBitmap(
            (PAGE_W * scale).toInt().coerceAtLeast(1),
            (PAGE_H * scale).toInt().coerceAtLeast(1),
            Bitmap.Config.ARGB_8888,
        )
        val c = android.graphics.Canvas(bmp)
        val m = android.graphics.Matrix().apply { setScale(scale, scale) }
        c.concat(m)
        for (s in strokes) renderer.draw(c, s, m)
        return bmp
    }

    /** The page's image; the previous one (or null) while a new one is drawn in the background. */
    fun get(page: Int, strokes: List<Stroke>, scale: Float, renderer: CanvasStrokeRenderer): Bitmap? {
        val key = keyOf(strokes)
        val e = entries[page]
        if (e != null && e.scale == scale) {
            if (e.key == key) return e.bitmap
            if (e.count > 0 && kotlin.math.abs(strokes.size - e.count) <= 3) {
                return build(strokes, scale, renderer).also { entries[page] = Entry(key, strokes.size, scale, it) }
            }
        }
        request(page, strokes, key, scale)
        return e?.takeIf { it.scale == scale }?.bitmap
    }

    fun prefetch(page: Int, strokes: List<Stroke>, scale: Float) {
        val key = keyOf(strokes)
        val e = entries[page]
        if (e == null || e.key != key || e.scale != scale) request(page, strokes, key, scale)
    }

    private fun request(page: Int, strokes: List<Stroke>, key: Long, scale: Float) {
        if (pending[page] == key) return
        pending[page] = key
        wanted = wanted + page
        val copy = strokes.toList()
        worker.execute {
            if (page !in wanted) { main.post { if (pending[page] == key) pending.remove(page) }; return@execute }
            val bmp = build(copy, scale, workerRenderer)
            main.post {
                if (pending[page] == key) pending.remove(page)
                if (page in wanted) {
                    entries[page] = Entry(key, copy.size, scale, bmp)
                    onReady()
                }
            }
        }
    }

    // Evicted bitmaps are left to the GC: the render thread may still be drawing them.
    fun keepOnly(pages: Set<Int>) {
        wanted = pages
        entries.keys.retainAll(pages)
    }

    fun clear() {
        entries.clear()
        pending.clear()
    }
}

/** Imported PDF pages shown under the ink, decoded in the background; only pages on screen are kept. */
private class BackgroundCache(private val onReady: () -> Unit) {
    /** Pages that have a background image. */
    var pages: Set<Int> = emptySet()
        private set
    private val bitmaps = HashMap<Int, Bitmap>()
    private val pending = HashSet<Int>()
    private var generation = 0
    @Volatile private var wanted: Set<Int> = emptySet()
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    fun get(page: Int, file: java.io.File): Bitmap? {
        bitmaps[page]?.let { return it }
        if (pending.add(page)) {
            wanted = wanted + page
            val gen = generation
            worker.execute {
                val bmp = if (page in wanted) BitmapFactory.decodeFile(file.path) else null
                main.post {
                    if (gen != generation) return@post
                    pending.remove(page)
                    if (bmp != null && page in wanted) { bitmaps[page] = bmp; onReady() }
                }
            }
        }
        return null
    }

    fun keepOnly(visible: Set<Int>) {
        wanted = visible
        bitmaps.keys.retainAll(visible)
    }

    fun reset(withBackground: Set<Int>) {
        generation++
        bitmaps.clear(); pending.clear()
        pages = withBackground
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotebookScreen(
    store: PageStore,
    versionLabel: String = "",
    sharedRoot: java.io.File? = null,
    onLibrary: () -> Unit = {},
    sectionBar: @Composable () -> Unit = {},
    moveTargets: List<Pair<String, PageStore>> = emptyList(),
) {
    val scope = rememberCoroutineScope()
    BackHandler(onBack = onLibrary)
    val haptics = LocalHapticFeedback.current
    val renderer = remember { CanvasStrokeRenderer.create() }

    // Document
    val pages = remember { mutableStateListOf<SnapshotStateList<Stroke>>() }
    val claude = remember { mutableStateMapOf<Int, ClaudeLayer>() }
    // True once a page's file has been read. A page is never saved before that.
    val pageLoaded = remember { mutableStateListOf<Boolean>() }
    var loadJob by remember { mutableStateOf<Job?>(null) }
    var paper by remember { mutableStateOf(Paper.GRID) }
    val undo = remember { mutableStateListOf<Edit>() }
    // Pages whose file could not be read: shown empty, never saved, so the file is not lost.
    val unreadable = remember { HashSet<Int>() }
    val redo = remember { mutableStateListOf<Edit>() }

    // Tools, remembered between launches
    val context = LocalContext.current
    val prefs = context.getSharedPreferences("opennb", Context.MODE_PRIVATE)
    var tool by remember {
        mutableStateOf(runCatching { Tool.valueOf(prefs.getString("tool", null)!!) }.getOrDefault(Tool.PEN))
    }
    val pens = remember {
        val saved = prefs.getString("pens", null)?.split(';')?.mapNotNull { InkStyle.decode(it) }
        mutableStateListOf<InkStyle>().apply {
            addAll(
                saved?.takeIf { it.size == 3 }
                    ?: listOf(InkStyle(PEN_SWATCHES[0], 3.5f), InkStyle(PEN_SWATCHES[1], 3.5f), InkStyle(PEN_SWATCHES[2], 3.5f)),
            )
        }
    }
    var penSlot by remember { mutableIntStateOf(prefs.getInt("penSlot", 0).coerceIn(0, 2)) }
    var marker by remember {
        mutableStateOf(InkStyle.decode(prefs.getString("marker", "") ?: "") ?: InkStyle(HIGHLIGHT_SWATCHES[0], 22f))
    }
    LaunchedEffect(tool, penSlot, pens.toList(), marker) {
        prefs.edit()
            .putString("tool", tool.name)
            .putInt("penSlot", penSlot)
            .putString("pens", pens.joinToString(";") { it.encode() })
            .putString("marker", marker.encode())
            .apply()
    }
    var styleMenu by remember { mutableStateOf(false) }
    // Tidying: 0 = off, 1 = gentle, 2 = strong; auto shapes snap clear shapes without the hold.
    var smoothing by remember { mutableIntStateOf(prefs.getInt("smoothing", 1).coerceIn(0, 2)) }
    var autoShapes by remember { mutableStateOf(prefs.getBoolean("autoShapes", false)) }
    // Claude's newest marks shimmer in silver, then settle to their colours.
    val reveal = remember { Animatable(1f) }
    var revealPage by remember { mutableIntStateOf(-1) }
    LaunchedEffect(smoothing, autoShapes) {
        prefs.edit().putInt("smoothing", smoothing).putBoolean("autoShapes", autoShapes).apply()
    }
    // Lasso
    var selection by remember { mutableStateOf<Selection?>(null) }
    var drag by remember { mutableStateOf<Drag?>(null) }
    val lasso = remember { mutableStateListOf<Offset>() }
    var lassoPage by remember { mutableIntStateOf(0) }
    // Typed text per page, and the box open in the text dialog
    val texts = remember { mutableStateMapOf<Int, List<TextBox>>() }
    var textEdit by remember { mutableStateOf<TextEdit?>(null) }
    var paperMenu by remember { mutableStateOf(false) }
    var showClaude by remember { mutableStateOf(true) }
    var showPages by remember { mutableStateOf(false) }
    var pageMenu by remember { mutableIntStateOf(-1) }
    var confirmDelete by remember { mutableIntStateOf(-1) }
    var status by remember { mutableStateOf("") }
    // The last page whose Claude notes were cleared, and where its file went (to undo).
    var clearedClaude by remember { mutableStateOf<Pair<Int, java.io.File>?>(null) }
    // Claude check
    var checking by remember { mutableStateOf<Int?>(null) } // page being checked
    var checkSeconds by remember { mutableIntStateOf(0) }
    var checkJob by remember { mutableStateOf<Job?>(null) }
    var panel by remember { mutableStateOf<ClaudePanelState?>(null) }
    var panelOpen by remember { mutableStateOf(false) }
    var doctorText by remember { mutableStateOf<String?>(null) }

    // The question being worked on (📌): checks resume its Claude Code session.
    val qs = remember(store.root) { QuestionSessions(store.root) }
    val sessionKey = "qsession:${store.root.name}"
    var activeSession by remember { mutableStateOf(prefs.getString(sessionKey, null)?.let { qs.load(it) }) }
    var showSessions by remember { mutableStateOf(false) }
    /** The conversation picked in the sessions panel (null: the 📌 question, else the latest). */
    var viewing by remember { mutableStateOf<String?>(null) }
    fun setActiveSession(s: QuestionSession?) {
        activeSession = s
        prefs.edit().apply { if (s == null) remove(sessionKey) else putString(sessionKey, s.id) }.apply()
    }
    val sectionDirName = if (store.dir.canonicalPath == store.root.canonicalPath) "." else store.dir.name
    var afterRunPermission by remember { mutableStateOf<(() -> Unit)?>(null) }
    // View: screen = doc * (fit * zoom) + offset. Doc units: page i spans y = i*STRIDE .. +PAGE_H.
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var flingJob by remember { mutableStateOf<Job?>(null) }
    var cacheTick by remember { mutableIntStateOf(0) }
    val inkCache = remember { InkCache { cacheTick++ } }
    val bgCache = remember { BackgroundCache { cacheTick++ } }
    val cacheDst = remember { android.graphics.RectF() }
    val cachePaint = remember { Paint(Paint.FILTER_BITMAP_FLAG) }
    val penPage = remember { IntArray(1) }
    val pointerToPage = remember { Matrix() }

    fun fit() = if (viewSize.width > 0) viewSize.width * 0.92f / PAGE_W else 1f
    fun scaleNow() = fit() * zoom
    fun pageTop(i: Int) = i * STRIDE
    fun docHeight() = pages.size * STRIDE - GAP + ADD_ZONE
    fun pageAt(docY: Float) = floor((docY + GAP / 2f) / STRIDE).toInt().coerceIn(0, maxOf(0, pages.lastIndex))
    fun clamp(o: Offset, s: Float = scaleNow()): Offset {
        val pad = 24f
        val w = PAGE_W * s
        val h = docHeight() * s
        val vw = viewSize.width.toFloat()
        val vh = viewSize.height.toFloat()
        val x = if (w + 2 * pad <= vw) (vw - w) / 2f else o.x.coerceIn(vw - w - pad, pad)
        val y = if (h + 2 * pad <= vh) pad else o.y.coerceIn(vh - h - pad, pad)
        return Offset(x, y)
    }
    fun currentPage(): Int = pageAt((viewSize.height / 2f - offset.y) / scaleNow())
    // Changes only when the page changes, so scrolling does not recompose the whole screen.
    val shownPage by remember { derivedStateOf { currentPage() } }

    fun save(page: Int) {
        if (!pageLoaded.getOrElse(page) { false } || page in unreadable) return
        val snapshot = pages[page].toList()
        scope.launch {
            val error = withContext(fileThread) { runCatching { store.save(page, snapshot) }.exceptionOrNull() }
            if (error != null) status = "שמירת עמוד ${page + 1} נכשלה: ${error.message}"
        }
    }

    fun jumpTo(page: Int) {
        flingJob?.cancel()
        offset = clamp(Offset(offset.x, 24f - pageTop(page) * scaleNow()))
    }

    fun addPage() {
        if (pages.lastOrNull()?.isEmpty() == true && pageLoaded.lastOrNull() == true) {
            // The last page is still blank: use it rather than piling up empty pages.
            jumpTo(pages.lastIndex)
            return
        }
        pages.add(mutableStateListOf())
        pageLoaded.add(true)
        save(pages.lastIndex)
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    fun apply(edit: Edit, forward: Boolean) {
        val list = pages.getOrNull(edit.page) ?: return
        if (forward) {
            list.removeAll(edit.removed); list.addAll(edit.added)
        } else {
            list.removeAll(edit.added); list.addAll(edit.removed)
        }
        save(edit.page)
    }

    fun doUndo() {
        if (undo.isEmpty()) return
        selection = null; drag = null
        val e = undo.removeAt(undo.lastIndex)
        apply(e, forward = false)
        redo.add(e)
    }

    fun doRedo() {
        if (redo.isEmpty()) return
        selection = null; drag = null
        val e = redo.removeAt(redo.lastIndex)
        apply(e, forward = true)
        undo.add(e)
    }

    fun record(edit: Edit) {
        undo.add(edit)
        redo.clear()
        save(edit.page)
    }

    fun selectTool(t: Tool) {
        if (tool != t) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (t != Tool.LASSO) { selection = null; lasso.clear() }
        tool = t
    }

    /** Points the ink layer's input at the page under [screen], in that page's own units. */
    fun aimPenAt(screen: Offset) {
        val s = scaleNow()
        val page = pageAt((screen.y - offset.y) / s)
        penPage[0] = page
        val top = offset.y + pageTop(page) * s
        pointerToPage.reset()
        pointerToPage.values[Matrix.ScaleX] = 1f / s
        pointerToPage.values[Matrix.ScaleY] = 1f / s
        pointerToPage.values[Matrix.TranslateX] = -offset.x / s
        pointerToPage.values[Matrix.TranslateY] = -top / s
    }

    /**
     * Shows [n] pages at once and reads their files in the background, the page on screen and its
     * neighbours first. Ink drawn on a page before its file is read is kept and saved after it.
     */
    fun startLoading(n: Int, layers: List<Pair<Int, ClaudeLayer>>) {
        loadJob?.cancel()
        inkCache.clear()
        bgCache.reset((0 until n).filter { store.backgroundFile(it).exists() }.toSet())
        pages.clear(); pageLoaded.clear(); unreadable.clear()
        repeat(n) { pages.add(mutableStateListOf()); pageLoaded.add(false) }
        claude.clear(); claude.putAll(layers)
        texts.clear()
        scope.launch {
            val loaded = withContext(fileThread) {
                (0 until n).associateWith { TextBoxes.load(store.textFile(it)) }.filterValues { it.isNotEmpty() }
            }
            texts.putAll(loaded)
        }
        loadJob = scope.launch {
            while (true) {
                val here = shownPage
                val next = pageLoaded.indices.filter { !pageLoaded[it] }.minByOrNull { kotlin.math.abs(it - here) } ?: break
                val result = withContext(fileThread) { runCatching { store.load(next) } }
                result.onSuccess { strokes ->
                    val drawnMeanwhile = pages[next].isNotEmpty()
                    pages[next].addAll(0, strokes)
                    pageLoaded[next] = true
                    if (drawnMeanwhile) save(next)
                }.onFailure {
                    unreadable += next
                    withContext(fileThread) { runCatching { store.quarantine(next) } }
                    pageLoaded[next] = true
                    status = "לא הצלחתי לקרוא את עמוד ${next + 1}. הקובץ נשמר בצד ולא יידרס."
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        val (n, layers, p) = withContext(fileThread) {
            val n = maxOf(1, store.pageCount())
            Triple(
                n,
                (0 until n).mapNotNull { i -> ClaudeLayer.load(store.annotationFile(i))?.let { i to it } },
                store.paper,
            )
        }
        paper = p
        startLoading(n, layers)
        offset = clamp(Offset(0f, 24f))
    }
    /**
     * Changes the order of page files on disk, then reloads the notebook. Queued saves run first
     * (one file thread). Undo history refers to page numbers, so it is cleared.
     */
    fun restructure(message: String, jumpAfter: Int, op: (count: Int) -> Unit) {
        if (unreadable.isNotEmpty()) {
            status = "יש עמוד שלא נקרא; לא משנה סדר דפים כדי לא לאבד אותו."
            return
        }
        if (pageLoaded.any { !it }) {
            status = "עדיין טוען עמודים, נסה שוב בעוד רגע."
            return
        }
        val count = pages.size
        scope.launch {
            val result = withContext(fileThread) {
                runCatching {
                    op(count)
                    val n = maxOf(1, store.pageCount())
                    n to (0 until n).mapNotNull { i -> ClaudeLayer.load(store.annotationFile(i))?.let { i to it } }
                }
            }
            result.onSuccess { (n, layers) ->
                startLoading(n, layers)
                undo.clear(); redo.clear()
                jumpTo(jumpAfter.coerceIn(0, pages.lastIndex))
                status = message
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            }.onFailure { status = "הפעולה נכשלה: ${it.message}" }
        }
    }

    val pickPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val before = pages.size
            status = "מייבא PDF…"
            restructure("נוספו עמודים מה-PDF בסוף המחברת", before) { importPdf(context, uri, store) }
        }
    }

    val askRunPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val next = afterRunPermission
        afterRunPermission = null
        if (granted) next?.invoke() else status = "בלי ההרשאה להפעיל פקודות ב-Termux, קלוד לא יכול לבדוק."
    }

    /** True when everything needed to run Claude Code is in place; otherwise explains or asks. */
    fun readyForClaude(then: () -> Unit): Boolean {
        if (sharedRoot == null) {
            if (!canAskAllFilesAccess()) {
                status = "הבדיקה עם קלוד דורשת Android 11 ומעלה (\"גישה לכל הקבצים\")."
                return false
            }
            status = "כדי שקלוד יבדוק, צריך לאפשר לאפליקציה \"גישה לכל הקבצים\"."
            openAllFilesSettings(context)
            return false
        }
        if (!Termux.installed(context)) {
            status = "Termux לא מותקן. מתקינים אותו מ-F-Droid או מ-GitHub (לא מחנות Play)."
            return false
        }
        if (!Termux.mayRun(context)) {
            afterRunPermission = then
            askRunPermission.launch(RUN_COMMAND_PERMISSION)
            return false
        }
        return true
    }

    /** Moves Claude's marks for [region] from page-NNNN.part.json into the page's layer. File thread. */
    fun mergePartFile(page: Int, region: Region): ClaudeLayer? {
        val partFile = partJsonFile(store, page)
        val part = ClaudeLayer.load(partFile) ?: return null
        val merged = mergePart(ClaudeLayer.load(store.annotationFile(page)), part, region)
        val tmp = java.io.File(store.dir, store.annotationFile(page).name + ".tmp")
        tmp.writeText(merged.toJson())
        if (!tmp.renameTo(store.annotationFile(page))) throw java.io.IOException("Could not write the notes")
        partFile.delete()
        return merged
    }

    fun startCheck(page: Int, region: Region? = null) {
        if (checking != null) return
        if (!pageLoaded.getOrElse(page) { false }) { status = "העמוד עדיין נטען."; return }
        if (!readyForClaude { startCheck(page, region) }) return
        val root = sharedRoot ?: return
        val snapshot = pages[page].toList()
        val paperNow = paper
        val session = activeSession?.let { qs.load(it.id) ?: it }
        val fresh = session != null && session.checks >= QuestionSession.MAX_CHECKS_PER_CLAUDE_SESSION
        val runSession = if (fresh) session?.copy(claudeSessionId = null) else session
        val sessionDir = session?.let { qs.relativeDir(it.id, store.dir) } ?: ""
        save(page)
        checking = page
        checkSeconds = 0
        panelOpen = false // keep the progress pill and its cancel button in view
        checkJob = scope.launch {
            val started = SystemClock.elapsedRealtime()
            try {
                withContext(fileThread) {
                    if (region == null) {
                        exportPng(store, page, snapshot, paperNow, CanvasStrokeRenderer.create())
                    } else {
                        partJsonFile(store, page).delete()
                        exportPart(store, page, snapshot, paperNow, CanvasStrokeRenderer.create(), region)
                    }
                    ensureClaudeFiles(root)
                }
                val result = withTimeoutOrNull(CHECK_TIMEOUT_MS) {
                    runCheck(context, store, page, region, runSession, sessionDir).await()
                }
                val seconds = (SystemClock.elapsedRealtime() - started) / 1000.0
                val outcome = if (result == null) {
                    Termux.cancelAll(context)
                    CheckOutcome.Failed("הבדיקה לקחה יותר מ-${CHECK_TIMEOUT_MS / 60000} דקות ובוטלה.")
                } else {
                    interpret(result, seconds)
                }
                withContext(fileThread) { logCheck(root, store, page, if (region == null) "check" else "part", outcome) }
                panel = when (outcome) {
                    is CheckOutcome.Done -> {
                        if (session != null) {
                            val updated = session.copy(
                                claudeSessionId = outcome.sessionId ?: runSession?.claudeSessionId,
                                checks = if (fresh) 1 else session.checks + 1,
                                updated = System.currentTimeMillis(),
                            )
                            withContext(fileThread) { runCatching { qs.save(updated) } }
                            if (activeSession?.id == updated.id) activeSession = updated
                        }
                        val layer = withContext(fileThread) {
                            if (region == null) {
                                ClaudeLayer.load(store.annotationFile(page))
                            } else {
                                runCatching { mergePartFile(page, region) }.getOrNull()
                            }
                        }
                        if (layer != null) {
                            claude[page] = layer; showClaude = true
                            revealPage = page
                            scope.launch { reveal.snapTo(0f); reveal.animateTo(1f, tween(1800)) }
                        }
                        val reply = parseReply(outcome.text)
                        val summary = layer?.summary?.ifBlank { null } ?: reply.text
                        // Every check is kept as a conversation: the 📌 question's, or one of its own.
                        val convo = withContext(fileThread) {
                            runCatching {
                                val now = System.currentTimeMillis()
                                val c = session ?: qs.createAdhoc(
                                    sectionDirName, page, region,
                                    (if (region == null) "בדיקת עמוד ${page + 1}" else "בדיקת חלק מעמוד ${page + 1}") +
                                        " · " + java.text.SimpleDateFormat("d.M HH:mm", java.util.Locale.US).format(java.util.Date(now)),
                                    now,
                                ).copy(claudeSessionId = outcome.sessionId, checks = 1).also { qs.save(it) }
                                val image = if (region == null) null else "check-$now.png".also {
                                    partPngFile(store, page).copyTo(java.io.File(qs.dir(c.id), it), overwrite = true)
                                }
                                qs.addHistory(c.id, HistoryEntry(now, if (region == null) "check" else "part", page, summary, image = image))
                                c.id
                            }.getOrNull()
                        }
                        ClaudePanelState(
                            page = page,
                            conversation = convo,
                            ask = reply.ask,
                            summary = summary,
                            sessionId = outcome.sessionId,
                            info = "%.0f שניות".format(outcome.seconds) +
                                (outcome.costUsd?.let { " · $%.3f".format(java.util.Locale.US, it) } ?: ""),
                            error = if (layer == null) "קלוד לא כתב סימונים לעמוד הזה." else null,
                            region = region,
                        )
                    }
                    is CheckOutcome.Failed -> ClaudePanelState(page = page, error = outcome.message)
                }
                panelOpen = true
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            } finally {
                checking = null
            }
        }
    }

    /** 📌 Starts a session for the question in [box] on [page]: Claude transcribes it first. */
    fun startQuestion(page: Int, box: FloatArray) {
        if (checking != null) return
        if (!pageLoaded.getOrElse(page) { false }) { status = "העמוד עדיין נטען."; return }
        if (!readyForClaude { startQuestion(page, box) }) return
        val root = sharedRoot ?: return
        val region = Region.around(box)
        val snapshot = pages[page].toList()
        val paperNow = paper
        checking = page
        checkSeconds = 0
        status = "קלוד קורא את השאלה…"
        checkJob = scope.launch {
            val started = SystemClock.elapsedRealtime()
            try {
                val created = withContext(fileThread) {
                    val s = qs.create(sectionDirName, page, region)
                    exportPart(store, page, snapshot, paperNow, CanvasStrokeRenderer.create(), region, java.io.File(qs.dir(s.id), "question.png"))
                    ensureClaudeFiles(root)
                    s
                }
                val result = withTimeoutOrNull(CHECK_TIMEOUT_MS) {
                    runQuestionStart(context, store, qs.relativeDir(created.id, store.dir)).await()
                }
                val outcome = if (result == null) {
                    Termux.cancelAll(context)
                    CheckOutcome.Failed("קריאת השאלה לקחה יותר מדי זמן ובוטלה.")
                } else {
                    interpret(result, (SystemClock.elapsedRealtime() - started) / 1000.0)
                }
                withContext(fileThread) { logCheck(root, store, page, "question", outcome) }
                when (outcome) {
                    is CheckOutcome.Done -> {
                        val s = created.copy(
                            title = withContext(fileThread) { qs.titleFromQuestion(created.id) } ?: "שאלה בעמוד ${page + 1}",
                            claudeSessionId = outcome.sessionId,
                            updated = System.currentTimeMillis(),
                        )
                        withContext(fileThread) { qs.save(s) }
                        setActiveSession(s)
                        status = "📌 ${s.title}: הבדיקות מעכשיו ממשיכות את השאלה הזו."
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                    is CheckOutcome.Failed -> {
                        withContext(fileThread) { qs.dir(created.id).deleteRecursively() }
                        status = "לא הצלחתי להתחיל סשן: ${outcome.message}"
                    }
                }
            } finally {
                checking = null
            }
        }
    }

    fun cancelCheck() {
        checkJob?.cancel()
        Termux.cancelAll(context)
        status = "הבדיקה בוטלה."
    }

    fun askFollowUp(question: String) {
        val p = panel ?: return
        val sid = p.sessionId ?: return
        val root = sharedRoot ?: return
        panel = p.copy(asking = question)
        scope.launch {
            val started = SystemClock.elapsedRealtime()
            val convoDir = p.conversation?.let { qs.relativeDir(it, store.dir) } ?: ""
            val result = withTimeoutOrNull(CHECK_TIMEOUT_MS) { runFollowUp(context, store, p.page, sid, question, convoDir).await() }
            val outcome = if (result == null) {
                Termux.cancelAll(context)
                CheckOutcome.Failed("התשובה לקחה יותר מדי זמן ובוטלה.")
            } else {
                interpret(result, (SystemClock.elapsedRealtime() - started) / 1000.0)
            }
            withContext(fileThread) { logCheck(root, store, p.page, "ask", outcome) }
            val now = panel ?: p
            panel = when (outcome) {
                is CheckOutcome.Done -> {
                    // Claude may have updated the marks while answering.
                    withContext(fileThread) {
                        p.region?.let { r -> runCatching { mergePartFile(p.page, r) } }
                        ClaudeLayer.load(store.annotationFile(p.page))
                    }?.let { claude[p.page] = it }
                    val reply = parseReply(outcome.text)
                    p.conversation?.let { id ->
                        val u = withContext(fileThread) {
                            runCatching {
                                qs.addHistory(id, HistoryEntry(System.currentTimeMillis(), "ask", p.page, reply.text, question = question))
                                qs.load(id)?.let { s ->
                                    s.copy(claudeSessionId = outcome.sessionId ?: s.claudeSessionId, updated = System.currentTimeMillis()).also { qs.save(it) }
                                }
                            }.getOrNull()
                        }
                        if (u != null && activeSession?.id == u.id) activeSession = u
                    }
                    now.copy(exchanges = now.exchanges + (question to reply.text), sessionId = outcome.sessionId ?: sid, asking = null, ask = reply.ask)
                }
                is CheckOutcome.Failed -> now.copy(exchanges = now.exchanges + (question to "⚠ " + outcome.message), asking = null)
            }
        }
    }

    fun runConnectionCheck() {
        if (!Termux.installed(context)) { doctorText = "Termux לא מותקן."; return }
        if (!Termux.mayRun(context)) {
            afterRunPermission = { runConnectionCheck() }
            askRunPermission.launch(RUN_COMMAND_PERMISSION)
            return
        }
        doctorText = "בודק…"
        scope.launch {
            val r = withTimeoutOrNull(30_000) { runDoctor(context, sharedRoot ?: store.dir).await() }
            doctorText = when {
                r == null -> "Termux לא ענה תוך 30 שניות. אם Termux מבקש אישור או לא נפתח, פתח אותו פעם אחת וחזור."
                r.error != null -> interpret(r, 0.0).let { (it as? CheckOutcome.Failed)?.message ?: r.error }
                else -> r.stdout.trim() + (if (sharedRoot == null) "\n\nהמחברות עדיין פרטיות (אין גישה לכל הקבצים)." else "")
            }
        }
    }

    LaunchedEffect(checking) {
        while (checking != null) { delay(1000); checkSeconds++ }
    }

    /** Replaces the selected strokes with [new] as one undoable edit, and selects [new]. */
    fun replaceSelection(new: List<Stroke>) {
        val sel = selection ?: return
        val list = pages.getOrNull(sel.page) ?: return
        list.removeAll(sel.strokes); list.addAll(new)
        record(Edit(sel.page, new, sel.strokes))
        selection = unionBounds(new)?.let { Selection(sel.page, new, it) }
    }

    fun selectionAction(action: String, argb: Int = 0) {
        val sel = selection ?: return
        val result = runCatching {
            when (action) {
                "delete" -> {
                    pages[sel.page].removeAll(sel.strokes)
                    record(Edit(sel.page, emptyList(), sel.strokes))
                    selection = null
                }
                "copy" -> {
                    val m = android.graphics.Matrix().apply { setTranslate(30f, 30f) }
                    val copies = sel.strokes.map { it.mapped(m) }
                    pages[sel.page].addAll(copies)
                    record(Edit(sel.page, copies, emptyList()))
                    selection = unionBounds(copies)?.let { Selection(sel.page, copies, it) }
                }
                "beautify" -> replaceSelection(beautify(sel.strokes, InkKind.PEN.id))
                "color" -> replaceSelection(
                    sel.strokes.map { s ->
                        val alpha = s.brush.colorIntArgb ushr 24
                        s.recolored((alpha shl 24) or (argb and 0xFFFFFF))
                    },
                )
            }
        }
        result.exceptionOrNull()?.let { status = "הפעולה נכשלה: ${it.message}" }
    }

    LaunchedEffect(viewSize) { offset = clamp(offset) }
    // Reopen where he left off: zoom and the doc position at the top of the screen, per section.
    val viewKey = "view:${store.root.name}/$sectionDirName"
    var viewRestored by remember { mutableStateOf(false) }
    LaunchedEffect(viewSize, pages.size) {
        if (viewRestored || viewSize.width == 0 || pages.isEmpty()) return@LaunchedEffect
        viewRestored = true
        val saved = prefs.getString(viewKey, null)?.split(',')?.mapNotNull { it.toFloatOrNull() }
        if (saved != null && saved.size == 3) {
            zoom = saved[0].coerceIn(MIN_ZOOM, MAX_ZOOM)
            val s = scaleNow()
            offset = clamp(Offset(-saved[1] * s, -saved[2] * s))
        }
    }
    LaunchedEffect(viewKey) {
        snapshotFlow { Triple(zoom, offset, viewRestored) }
            .collectLatest { (z, o, ready) ->
                if (!ready || viewSize.width == 0) return@collectLatest
                delay(400)
                val s = scaleNow()
                prefs.edit().putString(viewKey, "$z,${-o.x / s},${-o.y / s}").apply()
            }
    }
    LaunchedEffect(status) {
        if (status.isNotEmpty()) { delay(4000); status = "" }
    }

    val brush: Brush? = remember(tool, penSlot, pens.toList(), marker) {
        when (tool) {
            Tool.PEN -> pens[penSlot].let {
                Brush.createWithColorIntArgb(InkKind.PEN.family(), it.color.toArgb(), it.size, 0.1f)
            }
            Tool.HIGHLIGHTER -> Brush.createWithColorIntArgb(
                InkKind.HIGHLIGHTER.family(), marker.color.toArgb(), marker.size, 0.1f,
            )
            Tool.ERASER, Tool.LASSO, Tool.TEXT -> null
        }
    }
    val currentBrush = rememberUpdatedState(brush)
    // The ink layer keeps the first lambdas it gets, so these must read state live.
    val nextBrush = remember { { currentBrush.value } }
    val onStrokesFinished = remember {
        { finished: List<Stroke> ->
            val page = penPage[0]
            pages.getOrNull(page)?.let { list ->
                val isPen = tool == Tool.PEN
                var snapped = false
                val out = finished.map { s ->
                    val tidy = runCatching { tidyFinished(s, smoothing, autoShapes, isPen) }.getOrNull()
                    if (tidy?.shape != null) snapped = true
                    tidy?.stroke ?: s
                }
                if (snapped) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                list.addAll(out)
                record(Edit(page, out, emptyList()))
            }
            Unit
        }
    }

    Column(Modifier.fillMaxSize().background(Theme.p.desk)) {
        Toolbar(
            tool = tool,
            pens = pens,
            penSlot = penSlot,
            marker = marker,
            canUndo = undo.isNotEmpty(),
            canRedo = redo.isNotEmpty(),
            onUndo = ::doUndo,
            onRedo = ::doRedo,
            onPen = { slot ->
                if (tool == Tool.PEN && penSlot == slot) styleMenu = true
                penSlot = slot
                selectTool(Tool.PEN)
            },
            onTool = { t ->
                if (t == Tool.HIGHLIGHTER && tool == Tool.HIGHLIGHTER) styleMenu = true
                if (t == Tool.PEN && tool == Tool.PEN) styleMenu = true
                selectTool(t)
            },
            styleMenu = styleMenu,
            onDismissStyle = { styleMenu = false },
            onStyle = { style ->
                if (tool == Tool.HIGHLIGHTER) marker = style else pens[penSlot] = style
            },
            hasClaude = claude.isNotEmpty(),
            showClaude = showClaude,
            onToggleClaude = {
                showClaude = !showClaude
                scope.launch {
                    val layers = withContext(fileThread) {
                        pages.indices.mapNotNull { i -> ClaudeLayer.load(store.annotationFile(i))?.let { i to it } }
                    }
                    claude.clear(); claude.putAll(layers)
                }
            },
            paper = paper,
            versionLabel = versionLabel,
            onLibrary = onLibrary,
            onImportPdf = { pickPdf.launch(arrayOf("application/pdf")) },
            onExportPdf = {
                if (pageLoaded.any { !it }) {
                    status = "עדיין טוען עמודים, נסה שוב בעוד רגע."
                } else {
                    val n = pages.size
                    val paperNow = paper
                    val withClaude = showClaude
                    status = "מייצא PDF…"
                    scope.launch {
                        val result = withContext(fileThread) {
                            runCatching { exportPdf(context, store, n, paperNow, CanvasStrokeRenderer.create(), withClaude) }
                        }
                        status = result.fold(
                            { "נשמר PDF בתיקיית ההורדות: Download/openNB (${n} עמודים)" },
                            { "ייצוא PDF נכשל: ${it.message}" },
                        )
                    }
                }
            },
            paperMenu = paperMenu,
            onPaperMenu = { paperMenu = it },
            onPaper = { p ->
                paper = p
                scope.launch(fileThread) { store.paper = p }
            },
            onCheck = { startCheck(currentPage()) },
            onThickness = {
                if (tool != Tool.PEN && tool != Tool.HIGHLIGHTER) selectTool(Tool.PEN)
                styleMenu = true
            },
            smoothing = smoothing,
            onSmoothing = { smoothing = it },
            autoShapes = autoShapes,
            onAutoShapes = { autoShapes = it },
            onTheme = {
                val next = PALETTES[(PALETTES.indexOf(Theme.p) + 1) % PALETTES.size]
                Theme.p = next
                prefs.edit().putString("theme", next.id).apply()
            },
            checking = checking != null,
            onConnectionCheck = { runConnectionCheck() },
            onSessions = { showSessions = true },
            pageHasClaude = claude.containsKey(shownPage),
            canRestoreClaude = clearedClaude != null,
            onClearClaude = {
                val i = currentPage()
                scope.launch {
                    val moved = withContext(fileThread) {
                        runCatching {
                            val f = store.annotationFile(i)
                            val trash = java.io.File(store.dir, ".trash/${System.currentTimeMillis()}-claude").apply { mkdirs() }
                            val dest = java.io.File(trash, f.name)
                            if (!f.renameTo(dest)) throw java.io.IOException("Could not move $f")
                            dest
                        }
                    }
                    moved.onSuccess {
                        claude.remove(i)
                        clearedClaude = i to it
                        status = "ההערות של קלוד נוקו מעמוד ${i + 1}. אפשר להחזיר מתפריט ⋮."
                    }.onFailure { status = "הניקוי נכשל: ${it.message}" }
                }
            },
            onRestoreClaude = {
                val (i, file) = clearedClaude ?: return@Toolbar
                scope.launch {
                    val layer = withContext(fileThread) {
                        runCatching {
                            val f = store.annotationFile(i)
                            if (f.exists()) throw java.io.IOException("לעמוד ${i + 1} כבר יש הערות חדשות")
                            if (!file.renameTo(f)) throw java.io.IOException("Could not restore")
                            ClaudeLayer.load(f)
                        }
                    }
                    layer.onSuccess { l ->
                        if (l != null) claude[i] = l
                        clearedClaude = null
                        showClaude = true
                        status = "ההערות של קלוד הוחזרו לעמוד ${i + 1}."
                    }.onFailure { status = "ההחזרה נכשלה: ${it.message}" }
                }
            },
        )
        sectionBar()

        Box(Modifier.weight(1f).fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxSize()
                .clipToBounds()
                .onSizeChanged { viewSize = it }
                // Runs before the ink layer (Initial pass). Fingers never write: one finger scrolls
                // (with fling), two fingers pinch-zoom, a quick two-finger tap is undo. The eraser
                // tool, the pen's eraser end or the S Pen side button erase. Consumed pointers are
                // ignored by the ink layer.
                .pointerInput(Unit) {
                    val velocity = VelocityTracker()
                    awaitPointerEventScope {
                        var penSeenAt = 0L
                        var lastErase: Offset? = null
                        var erasePage = -1
                        val erased = mutableMapOf<Int, MutableList<Stroke>>()
                        var pinchCenter: Offset? = null
                        var pinchSpan = 0f
                        var panLast: Offset? = null
                        val fingerStart = mutableMapOf<PointerId, Offset>()
                        var maxFingers = 0
                        var gestureStart = 0L
                        var moved = false
                        var pulled = 0f
                        var addedThisGesture = false
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val now = SystemClock.uptimeMillis()
                            val penButton = ((event.motionEvent?.buttonState ?: 0) and PEN_BUTTON_MASK) != 0
                            var erasingNow = false

                            for (change in event.changes) {
                                val isPen = change.type == PointerType.Stylus || change.type == PointerType.Eraser
                                if (!isPen) {
                                    change.consume()
                                    continue
                                }
                                penSeenAt = now
                                if (pages.isEmpty()) { change.consume(); continue }
                                val erasing = tool == Tool.ERASER || change.type == PointerType.Eraser || penButton
                                if (!erasing && tool == Tool.LASSO) {
                                    change.consume()
                                    val s = scaleNow()
                                    val docY = (change.position.y - offset.y) / s
                                    fun localOn(page: Int) = Offset((change.position.x - offset.x) / s, docY - pageTop(page))
                                    val sel = selection
                                    if (change.changedToDownIgnoreConsumed()) {
                                        flingJob?.cancel()
                                        val local = sel?.let { localOn(it.page) }
                                        val b = sel?.box
                                        val handle = HANDLE_PX * 1.8f / s
                                        if (sel != null && local != null && b != null &&
                                            hypot(local.x - b[2], local.y - b[3]) < handle
                                        ) {
                                            pages[sel.page].removeAll(sel.strokes)
                                            drag = Drag(scale = true, start = local, current = local)
                                        } else if (sel != null && local != null && b != null &&
                                            local.x in b[0]..b[2] && local.y in b[1]..b[3]
                                        ) {
                                            pages[sel.page].removeAll(sel.strokes)
                                            drag = Drag(scale = false, start = local, current = local)
                                        } else {
                                            selection = null
                                            lassoPage = pageAt(docY)
                                            lasso.clear(); lasso.add(localOn(lassoPage))
                                        }
                                    } else if (change.pressed) {
                                        val d = drag
                                        if (d != null && sel != null) drag = d.copy(current = localOn(sel.page))
                                        else if (lasso.isNotEmpty()) lasso.add(localOn(lassoPage))
                                    } else if (change.changedToUpIgnoreConsumed()) {
                                        val d = drag
                                        if (d != null && sel != null) {
                                            drag = null
                                            val (m, k0) = dragMatrix(sel, d)
                                            val k = kotlin.math.sqrt(k0) // lines get thicker, but less than the shape grows
                                            val movedFar = hypot(d.current.x - d.start.x, d.current.y - d.start.y) > 1f
                                            if (!movedFar) {
                                                pages[sel.page].addAll(sel.strokes)
                                            } else {
                                                val new = runCatching { sel.strokes.map { it.mapped(m, k) } }.getOrElse { sel.strokes }
                                                pages[sel.page].addAll(new)
                                                if (new !== sel.strokes) {
                                                    record(Edit(sel.page, new, sel.strokes))
                                                    selection = unionBounds(new)?.let { Selection(sel.page, new, it) }
                                                }
                                            }
                                        } else if (lasso.size > 2) {
                                            val poly = lasso.map { P(it.x, it.y) }
                                            val picked = pages.getOrNull(lassoPage)?.filter { lassoed(it.points(), poly) }.orEmpty()
                                            // No ink inside (e.g. only the imported PDF page): keep the lasso's box, so the
                                            // region can still be checked or pinned as a question.
                                            selection = (unionBounds(picked) ?: floatArrayOf(poly.minOf { it.x }, poly.minOf { it.y }, poly.maxOf { it.x }, poly.maxOf { it.y }))
                                                .let { Selection(lassoPage, picked, it) }
                                            lasso.clear()
                                        } else {
                                            lasso.clear()
                                        }
                                    }
                                    continue
                                }
                                if (!erasing && tool == Tool.TEXT) {
                                    change.consume()
                                    if (change.changedToUpIgnoreConsumed()) {
                                        val s = scaleNow()
                                        val docY = (change.position.y - offset.y) / s
                                        val page = pageAt(docY)
                                        val lx = (change.position.x - offset.x) / s
                                        val ly = docY - pageTop(page)
                                        if (page in pages.indices && ly in 0f..PAGE_H && lx in 0f..PAGE_W) {
                                            val list = texts[page].orEmpty()
                                            val hit = list.indexOfFirst { it.contains(lx, ly) }
                                            textEdit = if (hit >= 0) {
                                                TextEdit(page, hit, list[hit])
                                            } else {
                                                TextEdit(page, -1, TextBox(lx, ly, 0f, "", TEXT_SIZES[1], pens[penSlot].color.toArgb()))
                                            }
                                        }
                                    }
                                    continue
                                }
                                if (!erasing) {
                                    if (change.changedToDownIgnoreConsumed()) {
                                        flingJob?.cancel()
                                        aimPenAt(change.position)
                                    }
                                    continue
                                }
                                change.consume()
                                if (!change.pressed) continue
                                erasingNow = true
                                val s = scaleNow()
                                val docY = (change.position.y - offset.y) / s
                                val page = pageAt(docY)
                                val local = Offset((change.position.x - offset.x) / s, docY - pageTop(page))
                                val from = if (page == erasePage) lastErase ?: local else local
                                val hit = strokesAlong(pages[page], from, local, ERASER_RADIUS_PX / s)
                                if (hit.isNotEmpty()) {
                                    pages[page].removeAll(hit)
                                    erased.getOrPut(page) { mutableListOf() }.addAll(hit)
                                }
                                lastErase = local
                                erasePage = page
                            }
                            if (!erasingNow) {
                                lastErase = null
                                erasePage = -1
                                for ((page, list) in erased) record(Edit(page, emptyList(), list.toList()))
                                erased.clear()
                            }

                            // ---- fingers ----
                            for (c in event.changes) {
                                if (c.type == PointerType.Touch && c.changedToDownIgnoreConsumed()) {
                                    if (fingerStart.isEmpty()) {
                                        gestureStart = now; moved = false; pulled = 0f; addedThisGesture = false
                                        velocity.resetTracking()
                                        flingJob?.cancel()
                                    }
                                    fingerStart[c.id] = c.position
                                }
                            }
                            val fingers = event.changes.filter { it.type == PointerType.Touch && it.pressed }
                            maxFingers = maxOf(maxFingers, fingers.size)
                            for (f in fingers) {
                                val start = fingerStart[f.id] ?: continue
                                if ((f.position - start).getDistance() > TAP_SLOP_PX) moved = true
                            }
                            val palm = now - penSeenAt < PALM_GUARD_MS

                            if (fingers.isEmpty()) {
                                if (maxFingers > 0 && !palm) {
                                    val quick = now - gestureStart < 300
                                    if (maxFingers == 2 && !moved && quick) {
                                        doUndo()
                                    } else if (maxFingers == 1 && !moved && now - gestureStart < 400) {
                                        val tap = event.changes.firstOrNull { it.type == PointerType.Touch }
                                        if (tap != null) {
                                            val docY = (tap.position.y - offset.y) / scaleNow()
                                            if (docY > pages.size * STRIDE - GAP) addPage()
                                        }
                                    } else if (maxFingers == 1 && moved) {
                                        val v = velocity.calculateVelocity()
                                        flingJob = scope.launch {
                                            var last = 0f
                                            animateDecay(0f, v.y, FloatExponentialDecaySpec()) { value, _ ->
                                                offset = clamp(offset + Offset(0f, value - last))
                                                last = value
                                            }
                                        }
                                    }
                                }
                                maxFingers = 0
                                fingerStart.clear()
                                pinchCenter = null; panLast = null
                            } else if (palm) {
                                pinchCenter = null; panLast = null
                            } else if (fingers.size >= 2) {
                                val a = fingers[0].position
                                val b = fingers[1].position
                                val center = (a + b) / 2f
                                val span = hypot(a.x - b.x, a.y - b.y)
                                val prev = pinchCenter
                                if (prev != null && pinchSpan > 0f) {
                                    val newZoom = (zoom * span / pinchSpan).coerceIn(MIN_ZOOM, MAX_ZOOM)
                                    val k = newZoom / zoom
                                    val sNew = fit() * newZoom
                                    zoom = newZoom
                                    offset = clamp(center - (prev - offset) * k, sNew)
                                }
                                pinchCenter = center; pinchSpan = span; panLast = null
                            } else {
                                val f = fingers[0]
                                velocity.addPosition(f.uptimeMillis, f.position)
                                panLast?.let { last ->
                                    val want = offset + (f.position - last)
                                    val got = clamp(want)
                                    // Dragging up past the end of the notebook adds a page.
                                    if (got.y > want.y) pulled += got.y - want.y
                                    if (pulled > PULL_TO_ADD_PX && !addedThisGesture) {
                                        addPage(); addedThisGesture = true
                                    }
                                    offset = got
                                }
                                panLast = f.position; pinchCenter = null
                            }
                        }
                    }
                },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                cacheTick // redraw when a background page image is ready
                starfield()
                val s = scaleNow()
                val canvas = drawContext.canvas.nativeCanvas
                val visible = HashSet<Int>()
                // Page images at screen size up to 1x zoom (fewer pixels for the GPU), sharper up to 1.25x.
                val cacheScale = fit() * (if (zoom <= 1.001f) 1f else CACHE_MAX_ZOOM)
                for (i in pages.indices) {
                    val top = offset.y + pageTop(i) * s
                    if (top > size.height || top + PAGE_H * s < 0f) continue
                    val origin = Offset(offset.x, top)
                    val hasBg = i in bgCache.pages
                    drawSheet(origin, s, if (hasBg) Paper.BLANK else paper)
                    if (hasBg) {
                        bgCache.get(i, store.backgroundFile(i))?.let { bg ->
                            cacheDst.set(origin.x, origin.y, origin.x + PAGE_W * s, origin.y + PAGE_H * s)
                            canvas.drawBitmap(bg, null, cacheDst, cachePaint)
                        }
                    }
                    val m = android.graphics.Matrix().apply {
                        setScale(s, s)
                        postTranslate(origin.x, origin.y)
                    }
                    visible += i
                    canvas.save()
                    canvas.clipRect(origin.x, origin.y, origin.x + PAGE_W * s, origin.y + PAGE_H * s)
                    if (zoom <= CACHE_MAX_ZOOM) {
                        // Finished ink comes from a per-page image, redrawn only when the page changes.
                        val bmp = inkCache.get(i, pages[i], cacheScale, renderer)
                        cacheDst.set(origin.x, origin.y, origin.x + PAGE_W * s, origin.y + PAGE_H * s)
                        if (bmp != null) canvas.drawBitmap(bmp, null, cacheDst, cachePaint)
                        canvas.concat(m)
                    } else {
                        // Zoomed in: draw vectors so the ink stays sharp.
                        // The renderer does not apply the transform itself; it only uses it for quality.
                        canvas.concat(m)
                        for (stroke in pages[i]) renderer.draw(canvas, stroke, m)
                    }
                    texts[i]?.drawOn(canvas)
                    if (showClaude) claude[i]?.drawOn(canvas, if (i == revealPage) reveal.value else 1f)
                    canvas.restore()
                }
                // Get the pages just above and below ready before they scroll in.
                val near = HashSet(visible)
                if (visible.isNotEmpty() && zoom <= CACHE_MAX_ZOOM) {
                    for (j in listOf(visible.min() - 1, visible.max() + 1)) {
                        if (j in pages.indices && pageLoaded.getOrElse(j) { false }) {
                            inkCache.prefetch(j, pages[j], cacheScale)
                            near += j
                        }
                    }
                }
                inkCache.keepOnly(near)
                bgCache.keepOnly(visible)
                if (pages.isNotEmpty()) drawAddZone(Offset(offset.x, offset.y + (pages.size * STRIDE - GAP) * s), s)
                // Lasso path being drawn
                if (lasso.size > 1) {
                    val top = offset.y + pageTop(lassoPage) * s
                    val path = Path()
                    lasso.forEachIndexed { i, p ->
                        val x = offset.x + p.x * s; val y = top + p.y * s
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(path, ACCENT, style = DrawStroke(width = 2.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))))
                }
                // Selection: strokes being dragged, the box and its resize handle
                selection?.let { sel ->
                    val top = offset.y + pageTop(sel.page) * s
                    val toScreen = android.graphics.Matrix().apply { setScale(s, s); postTranslate(offset.x, top) }
                    val d = drag
                    val box = sel.box.copyOf()
                    if (d != null) {
                        val (m, _) = dragMatrix(sel, d)
                        val rect = android.graphics.RectF(box[0], box[1], box[2], box[3])
                        m.mapRect(rect)
                        box[0] = rect.left; box[1] = rect.top; box[2] = rect.right; box[3] = rect.bottom
                        val full = android.graphics.Matrix(m).apply { postConcat(toScreen) }
                        canvas.save()
                        canvas.concat(full)
                        for (stroke in sel.strokes) renderer.draw(canvas, stroke, full)
                        canvas.restore()
                    }
                    val l = offset.x + box[0] * s; val t = top + box[1] * s
                    val r = offset.x + box[2] * s; val b = top + box[3] * s
                    drawRect(
                        ACCENT, topLeft = Offset(l, t), size = androidx.compose.ui.geometry.Size(r - l, b - t),
                        style = DrawStroke(width = 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f))),
                    )
                    drawCircle(Theme.p.paper, HANDLE_PX, Offset(r, b))
                    drawCircle(ACCENT, HANDLE_PX, Offset(r, b), style = DrawStroke(width = 3f))
                }            }
            InProgressStrokes(
                defaultBrush = brush,
                nextBrush = nextBrush,
                pointerEventToWorldTransform = pointerToPage,
                onStrokesFinished = onStrokesFinished,
            )
        }

            // Page counter, top left like the user asked (not mirrored in RTL).
            if (pages.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = Theme.p.chrome.copy(alpha = 0.92f),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Theme.p.line),
                    modifier = Modifier
                        .align(AbsoluteAlignment.TopLeft)
                        .padding(12.dp)
                        .clip(RoundedCornerShape(50))
                        .clickable { showPages = true },
                ) {
                    Text(
                        // LTR isolate, or Hebrew text direction shows "2 / 1".
                        "\u2066${shownPage + 1} / ${pages.size}\u2069",
                        color = Theme.p.ink,
                        fontSize = 15.sp,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
            }
            activeSession?.let { s ->
                Surface(
                    shape = RoundedCornerShape(50),
                    color = Theme.p.chrome.copy(alpha = 0.92f),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Theme.p.glow.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(12.dp)
                        .clip(RoundedCornerShape(50))
                        .clickable { showSessions = true },
                ) {
                    Text("📌 " + s.title, color = Theme.p.ink, fontSize = 15.sp, maxLines = 1, modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
                }
            }
            if (status.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Theme.p.chrome.copy(alpha = 0.95f),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Theme.p.line),
                    modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
                ) {
                    Text(status, color = Theme.p.ink, modifier = Modifier.padding(12.dp))
                }
            }
            selection?.let { sel ->
                Surface(
                    shape = RoundedCornerShape(50),
                    color = Theme.p.surface,
                    contentColor = Theme.p.onSurface,
                    border = androidx.compose.foundation.BorderStroke(1.dp, Theme.p.line),
                    shadowElevation = 6.dp,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 64.dp),
                ) {
                    Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (sel.strokes.size == 1) "קו אחד" else "${sel.strokes.size} קווים",
                            fontSize = 13.sp, color = Theme.p.inkDim, modifier = Modifier.padding(horizontal = 8.dp),
                        )
                        TextButton(onClick = {
                    selection?.let { sel -> val r = Region.around(sel.box); selection = null; startCheck(sel.page, r) }
                }) { Text("🌙 בדוק את זה") }
                TextButton(onClick = {
                    selection?.let { sel -> selection = null; startQuestion(sel.page, sel.box) }
                }) { Text("📌 זו השאלה") }
                TextButton(onClick = { selectionAction("beautify") }) { Text("✨ ייפוי") }
                        TextButton(onClick = { selectionAction("copy") }) { Text("שכפל") }
                        TextButton(onClick = { selectionAction("delete") }) { Text("מחק", color = Theme.p.danger) }
                        for (c in PEN_SWATCHES.take(4)) {
                            Box(
                                Modifier
                                    .padding(horizontal = 3.dp)
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(c)
                                    .clickable { selectionAction("color", c.toArgb()) },
                            )
                        }
                        TextButton(onClick = { selection = null }) { Text("סיום") }
                    }
                }
            }
            checking?.let { page ->                Surface(
                    shape = RoundedCornerShape(50),
                    color = Theme.p.chrome,
                    border = androidx.compose.foundation.BorderStroke(1.dp, Theme.p.glow.copy(alpha = 0.5f)),
                    shadowElevation = 6.dp,
                    modifier = Modifier.align(Alignment.TopCenter).padding(12.dp),
                ) {
                    Row(Modifier.padding(start = 14.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        MoonPulse(Modifier.size(24.dp))
                        Spacer(Modifier.width(12.dp))
                        Text(
                            "קלוד בודק את עמוד ${page + 1}…  " + "\u2066%d:%02d\u2069".format(checkSeconds / 60, checkSeconds % 60),
                            color = Theme.p.ink,
                        )
                        TextButton(onClick = { cancelCheck() }) { Text("ביטול", color = Theme.p.glow) }
                    }
                }
            }
            val p = panel
            if (p != null && panelOpen) {
                FloatingWindow("claude", prefs, "🌙 קלוד · עמוד ${p.page + 1}", startLeft = true) { winMod ->
                ClaudePanel(
                    state = p,
                    onAsk = { askFollowUp(it) },
                    onJump = { jumpTo(p.page) },
                    onClose = { panelOpen = false },
                    modifier = winMod,
                    onCheckAgain = { startCheck(p.page, p.region) },
                    onSession = if (p.conversation != null || activeSession != null) ({ panelOpen = false; viewing = p.conversation; showSessions = true }) else null,
                )
                }
            } else if (p != null) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = Theme.p.glow,
                    shadowElevation = 4.dp,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).clip(RoundedCornerShape(50)).clickable { panelOpen = true },
                ) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Crescent(Theme.p.onGlow, Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("תשובת קלוד", color = Theme.p.onGlow)
                    }
                }
            }
            if (showSessions) {
                // This section's conversations, newest first; the one shown is the picked one, else the 📌 question, else the latest.
                val all by produceState(emptyList<QuestionSession>(), showSessions, activeSession?.updated) {
                    value = withContext(fileThread) { qs.list().filter { it.sectionDir == sectionDirName } }
                }
                val current = viewing?.let { id -> all.firstOrNull { it.id == id } } ?: activeSession ?: all.firstOrNull()
                val view by produceState<SessionView?>(null, current?.id, current?.updated, panel?.exchanges?.size) {
                    value = current?.let { s -> withContext(fileThread) { runCatching { qs.view(qs.load(s.id) ?: s) }.getOrNull() } }
                }
                FloatingWindow("session", prefs, "💬 " + (current?.title ?: "שיחות"), startLeft = false) { winMod ->
                SessionPanel(
                    view = view,
                    others = all,
                    isActive = current != null && current.id == activeSession?.id,
                    onSwitch = { s ->
                        viewing = s.id
                        if (!s.adhoc) { setActiveSession(s); status = "📌 ${s.title}" }
                    },
                    onEnd = { setActiveSession(null); showSessions = false; status = "הסשן של השאלה הסתיים. הוא שמור ברשימה." },
                    onJump = { jumpTo(it) },
                    onContinue = {
                        // Reopen the conversation: the last check, then the questions asked after it.
                        view?.let { v ->
                            val h = v.history
                            val lastCheck = h.indexOfLast { it.kind != "ask" }
                            panel = ClaudePanelState(
                                page = v.session.page,
                                summary = h.getOrNull(lastCheck)?.text ?: "ממשיכים את השאלה \"${v.session.title}\". מה תרצה לשאול?",
                                sessionId = v.session.claudeSessionId,
                                conversation = v.session.id,
                                exchanges = h.drop(lastCheck + 1).filter { it.kind == "ask" }.map { (it.question ?: "") to it.text },
                            )
                            showSessions = false
                            viewing = null
                            panelOpen = true
                        }
                    },
                    onClose = { showSessions = false; viewing = null },
                    modifier = winMod,
                )
                }
            }
        }
    }

    textEdit?.let { te ->
        TextBoxDialog(
            initial = te.box,
            existing = te.index >= 0,
            onDismiss = { textEdit = null },
            onDelete = {
                val list = texts[te.page].orEmpty().toMutableList().apply { removeAt(te.index) }
                texts[te.page] = list
                scope.launch(fileThread) { TextBoxes.save(store.textFile(te.page), list) }
                textEdit = null
            },
            onSave = { text, size ->
                val list = texts[te.page].orEmpty().toMutableList()
                if (te.index >= 0) list.removeAt(te.index)
                if (text.isNotBlank()) {
                    val b = te.box
                    list += if (te.index >= 0) {
                        b.copy(text = text, size = size)
                    } else if (hasHebrew(text)) {
                        // Hebrew starts where the pen tapped and runs left.
                        val w = (b.x - 20f).coerceIn(150f, 420f)
                        b.copy(x = (b.x - w).coerceAtLeast(20f), y = b.y - size * 0.6f, w = w, text = text, size = size)
                    } else {
                        val x = b.x.coerceAtMost(PAGE_W - 170f)
                        b.copy(x = x, y = b.y - size * 0.6f, w = minOf(420f, PAGE_W - 20f - x), text = text, size = size)
                    }
                }
                texts[te.page] = list
                scope.launch(fileThread) { TextBoxes.save(store.textFile(te.page), list) }
                textEdit = null
            },
        )
    }

    doctorText?.let { text ->        AlertDialog(
            onDismissRequest = { doctorText = null },
            title = { Text("חיבור ל-Claude Code") },
            text = { Text("\u2066" + text + "\u2069", fontSize = 14.sp) },
            confirmButton = { TextButton(onClick = { doctorText = null }) { Text("סגור") } },
        )
    }

    if (showPages) {
        ModalBottomSheet(onDismissRequest = { showPages = false }) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(130.dp),
                modifier = Modifier.fillMaxWidth().height(520.dp).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                itemsIndexed(pages) { i, strokes ->
                    val hasBg = i in bgCache.pages
                    val bgThumb by produceState<Bitmap?>(null, i, hasBg) {
                        value = if (!hasBg) null else withContext(fileThread) {
                            BitmapFactory.decodeFile(store.backgroundFile(i).path, BitmapFactory.Options().apply { inSampleSize = 4 })
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Canvas(
                            Modifier
                                .fillMaxWidth()
                                .aspectRatio(PAGE_W / PAGE_H)
                                .border(
                                    if (i == shownPage) 3.dp else 1.dp,
                                    if (i == shownPage) Theme.p.glow else Theme.p.line,
                                )
                                .clickable { jumpTo(i); showPages = false },
                        ) {
                            val s = size.width / PAGE_W
                            drawRect(Theme.p.paper)
                            val m = android.graphics.Matrix().apply { setScale(s, s) }
                            val canvas = drawContext.canvas.nativeCanvas
                            bgThumb?.let { canvas.drawBitmap(it, null, android.graphics.RectF(0f, 0f, size.width, size.height), cachePaint) }
                            canvas.save()
                            canvas.concat(m)
                            for (stroke in strokes) renderer.draw(canvas, stroke, m)
                            canvas.restore()
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${i + 1}", fontSize = 13.sp)
                            Box {
                                IconButton(onClick = { pageMenu = i }, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Filled.MoreVert, contentDescription = "פעולות לעמוד ${i + 1}")
                                }
                                DropdownMenu(expanded = pageMenu == i, onDismissRequest = { pageMenu = -1 }) {
                                    DropdownMenuItem(
                                        text = { Text("הזז אחורה") },
                                        enabled = i > 0,
                                        onClick = {
                                            pageMenu = -1
                                            restructure("עמוד ${i + 1} הוזז", i - 1) { store.swapPages(i, i - 1) }
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("הזז קדימה") },
                                        enabled = i < pages.lastIndex,
                                        onClick = {
                                            pageMenu = -1
                                            restructure("עמוד ${i + 1} הוזז", i + 1) { store.swapPages(i, i + 1) }
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("שכפל") },
                                        onClick = {
                                            pageMenu = -1
                                            restructure("עמוד ${i + 1} שוכפל", i + 1) { n -> store.duplicatePage(i, n) }
                                        },
                                    )
                                    for ((name, target) in moveTargets) {
                                        DropdownMenuItem(
                                            text = { Text("העבר לנושא: $name") },
                                            onClick = {
                                                pageMenu = -1
                                                restructure("עמוד ${i + 1} הועבר לנושא $name", i) { n -> store.movePageTo(i, n, target) }
                                            },
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text("מחק", color = Theme.p.danger) },
                                        onClick = { pageMenu = -1; confirmDelete = i },
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (confirmDelete >= 0) {
        val i = confirmDelete
        AlertDialog(
            onDismissRequest = { confirmDelete = -1 },
            title = { Text("למחוק את עמוד ${i + 1}?") },
            text = { Text("העמוד יועבר לתיקיית ‎.trash‎ של המחברת, כך שאפשר לשחזר אותו מהקבצים.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = -1
                    restructure("עמוד ${i + 1} נמחק", i - 1) { n -> store.deletePage(i, n) }
                }) { Text("מחק", color = Theme.p.danger) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = -1 }) { Text("ביטול") } },
        )
    }
}

@Composable
private fun Toolbar(
    tool: Tool,
    pens: List<InkStyle>,
    penSlot: Int,
    marker: InkStyle,
    canUndo: Boolean,
    canRedo: Boolean,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onPen: (Int) -> Unit,
    onTool: (Tool) -> Unit,
    styleMenu: Boolean,
    onDismissStyle: () -> Unit,
    onStyle: (InkStyle) -> Unit,
    hasClaude: Boolean,
    showClaude: Boolean,
    onToggleClaude: () -> Unit,
    paper: Paper,
    versionLabel: String,
    onLibrary: () -> Unit,
    onImportPdf: () -> Unit,
    onExportPdf: () -> Unit,
    checking: Boolean,
    onConnectionCheck: () -> Unit,
    onSessions: () -> Unit = {},
    pageHasClaude: Boolean = false,
    canRestoreClaude: Boolean = false,
    onClearClaude: () -> Unit = {},
    onRestoreClaude: () -> Unit = {},
    paperMenu: Boolean,
    onPaperMenu: (Boolean) -> Unit,
    onPaper: (Paper) -> Unit,
    onCheck: () -> Unit,
    onThickness: () -> Unit,
    smoothing: Int,
    onSmoothing: (Int) -> Unit,
    autoShapes: Boolean,
    onAutoShapes: (Boolean) -> Unit,
    onTheme: () -> Unit,
) {
    Surface(color = Theme.p.chrome, contentColor = Theme.p.ink, shadowElevation = 3.dp) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onLibrary) {
                Icon(Icons.Filled.GridView, contentDescription = "המחברות שלי")
            }
            IconButton(onClick = onUndo, enabled = canUndo) {
                Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "בטל")
            }
            IconButton(onClick = onRedo, enabled = canRedo) {
                Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "בצע שוב")
            }
            Spacer(Modifier.weight(1f))

            ToolButton(Icons.Filled.Create, "עט", tool == Tool.PEN, pens[penSlot].color) { onTool(Tool.PEN) }
            ToolButton(HighlighterIcon, "מרקר", tool == Tool.HIGHLIGHTER, marker.color) { onTool(Tool.HIGHLIGHTER) }
            ToolButton(EraserIcon, "מחק", tool == Tool.ERASER, null) { onTool(Tool.ERASER) }
            ToolButton(Icons.Filled.HighlightAlt, "בחירה (לאסו)", tool == Tool.LASSO, null) { onTool(Tool.LASSO) }
            ToolButton(Icons.Filled.TextFields, "טקסט", tool == Tool.TEXT, null) { onTool(Tool.TEXT) }
            VerticalDivider(Modifier.height(28.dp).padding(horizontal = 5.dp), color = Theme.p.line)

            // Favourite pens: tap to pick, tap the picked one again for colour and thickness.
            Box {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    pens.forEachIndexed { i, style ->
                        val selected = tool == Tool.PEN && i == penSlot
                        Box(
                            Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(if (selected) Theme.p.glow.copy(alpha = 0.14f) else Color.Transparent)
                                .border(if (selected) 2.dp else 1.dp, if (selected) Theme.p.glow else Theme.p.line, CircleShape)
                                .clickable { onPen(i) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier
                                    .size((8f + style.size * 2.2f).coerceAtMost(26f).dp)
                                    .clip(CircleShape)
                                    .background(style.color)
                                    .border(1.dp, Theme.p.inkDim.copy(alpha = 0.6f), CircleShape),
                            )
                        }
                    }
                }
                DropdownMenu(expanded = styleMenu, onDismissRequest = onDismissStyle) {
                    val current = if (tool == Tool.HIGHLIGHTER) marker else pens[penSlot]
                    val swatches = if (tool == Tool.HIGHLIGHTER) HIGHLIGHT_SWATCHES else PEN_SWATCHES
                    val range = if (tool == Tool.HIGHLIGHTER) 10f..40f else 1.5f..12f
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).width(260.dp)) {
                        Text(if (tool == Tool.HIGHLIGHTER) "מרקר" else "עט", fontSize = 14.sp)
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            swatches.take(4).forEach { c -> Swatch(c, c == current.color) { onStyle(current.copy(color = c)) } }
                        }
                        if (swatches.size > 4) {
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                swatches.drop(4).forEach { c -> Swatch(c, c == current.color) { onStyle(current.copy(color = c)) } }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Text("עובי", fontSize = 14.sp)
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            val presets = if (tool == Tool.HIGHLIGHTER) MARKER_SIZES else PEN_SIZES
                            presets.forEach { sz ->
                                val on = kotlin.math.abs(current.size - sz) < 0.3f
                                Box(
                                    Modifier
                                        .size(44.dp)
                                        .clip(CircleShape)
                                        .border(if (on) 2.5.dp else 1.dp, if (on) Theme.p.glow else Theme.p.line, CircleShape)
                                        .clickable { onStyle(current.copy(size = sz)) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    val dot = if (tool == Tool.HIGHLIGHTER) sz * 0.75f else 4f + sz * 2.4f
                                    Box(Modifier.size(dot.coerceAtMost(32f).dp).clip(CircleShape).background(current.color.copy(alpha = 1f)))
                                }
                            }
                        }
                        Slider(
                            value = current.size,
                            onValueChange = { onStyle(current.copy(size = it)) },
                            valueRange = range,
                        )
                        // A sample of the line at this thickness, about as it looks on the page.
                        Canvas(Modifier.fillMaxWidth().height(40.dp)) {
                            val path = Path().apply {
                                moveTo(8f, size.height * 0.65f)
                                cubicTo(size.width * 0.3f, -size.height * 0.1f, size.width * 0.6f, size.height * 1.1f, size.width - 8f, size.height * 0.35f)
                            }
                            drawPath(
                                path, current.color,
                                style = DrawStroke(width = current.size * density * 0.6f, cap = androidx.compose.ui.graphics.StrokeCap.Round),
                            )
                        }
                    }
                }
            }

            IconButton(onClick = onThickness) {
                Icon(Icons.Filled.LineWeight, contentDescription = "עובי")
            }

            Spacer(Modifier.weight(1f))

            if (hasClaude) {
                IconButton(onClick = onToggleClaude) {
                    Icon(
                        if (showClaude) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                        contentDescription = if (showClaude) "הסתר הערות של קלוד" else "הצג הערות של קלוד",
                    )
                }
            }
            Box {
                IconButton(onClick = { onPaperMenu(true) }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "עוד")
                }
                DropdownMenu(expanded = paperMenu, onDismissRequest = { onPaperMenu(false) }) {
                    for ((p, label) in listOf(Paper.GRID to "משבצות", Paper.LINES to "שורות", Paper.BLANK to "חלק")) {
                        DropdownMenuItem(
                            text = { Text((if (p == paper) "✓ " else "") + "נייר: $label") },
                            onClick = { onPaper(p); onPaperMenu(false) },
                        )
                    }
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("החלקת כתב: " + listOf("כבוי", "עדינה", "חזקה")[smoothing]) },
                        onClick = { onSmoothing((smoothing + 1) % 3) },
                    )
                    DropdownMenuItem(
                        text = { Text((if (autoShapes) "✓ " else "") + "צורות אוטומטיות (בלי לעצור בסוף)") },
                        onClick = { onAutoShapes(!autoShapes) },
                    )
                    DropdownMenuItem(
                        text = { Text("טיפ: ציירו צורה והשאירו את העט רגע במקום", fontSize = 12.sp) },
                        onClick = {},
                        enabled = false,
                    )
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("ערכת עיצוב: " + Theme.p.name) },
                        onClick = onTheme,
                    )
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("הוספת עמודים מקובץ PDF") },
                        onClick = { onPaperMenu(false); onImportPdf() },
                    )
                    if (hasClaude) {
                        DropdownMenuItem(
                            text = { Text(if (showClaude) "הסתר את ההערות של קלוד (👁)" else "הצג את ההערות של קלוד (👁)") },
                            onClick = { onPaperMenu(false); onToggleClaude() },
                        )
                    }
                    if (pageHasClaude) {
                        DropdownMenuItem(
                            text = { Text("נקה את ההערות של קלוד מהעמוד") },
                            onClick = { onPaperMenu(false); onClearClaude() },
                        )
                    }
                    if (canRestoreClaude) {
                        DropdownMenuItem(
                            text = { Text("החזר את ההערות שנוקו") },
                            onClick = { onPaperMenu(false); onRestoreClaude() },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("💬 שיחות ושאלות (כולל הבדיקה האחרונה)") },
                        onClick = { onPaperMenu(false); onSessions() },
                    )
                    DropdownMenuItem(
                        text = { Text("בדיקת חיבור ל-Claude Code") },
                        onClick = { onPaperMenu(false); onConnectionCheck() },
                    )
                    DropdownMenuItem(
                        text = { Text("ייצוא המחברת ל-PDF") },
                        onClick = { onPaperMenu(false); onExportPdf() },
                    )
                    if (versionLabel.isNotEmpty()) {
                        DropdownMenuItem(text = { Text(versionLabel, fontSize = 12.sp) }, onClick = {}, enabled = false)
                    }
                }
            }
            CheckButton(checking, onCheck)
        }
    }
}

@Composable
private fun ToolButton(icon: ImageVector, label: String, selected: Boolean, tint: Color?, onClick: () -> Unit) {
    Box(
        Modifier
            .padding(horizontal = 1.dp)
            .size(42.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .drawBehind { if (selected) drawCircle(moonHalo, radius = size.minDimension * 0.62f) },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = if (selected) Theme.p.glow else Theme.p.inkDim,
            modifier = Modifier.size(26.dp),
        )
    }
}

@Composable
private fun Swatch(color: Color, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(color.copy(alpha = 1f))
            .border(if (selected) 3.dp else 1.dp, if (selected) Theme.p.glow else Theme.p.line, CircleShape)
            .clickable(onClick = onClick),
    )
}

private val paperPaint = Paint()

// A soft shadow as thin strips along the edges only: no blur and no extra full-page fill,
// which matters on the tablet's fill-rate-limited GPU.
private val shadowPaints = listOf(0x10, 0x18, 0x22).map { a -> Paint().apply { color = a shl 24 } }

/** A sheet of paper with a soft shadow and its pattern, placed at [origin], drawn at [scale]. */
private fun DrawScope.drawSheet(origin: Offset, scale: Float, paper: Paper) {
    val w = PAGE_W * scale
    val h = PAGE_H * scale
    val nc = drawContext.canvas.nativeCanvas
    shadowPaints.forEachIndexed { k, p ->
        val d = (3 - k) * 3f // outer strips are wider and fainter
        nc.drawRect(origin.x - d, origin.y + 4f, origin.x, origin.y + h + d, p) // left
        nc.drawRect(origin.x + w, origin.y + 4f, origin.x + w + d, origin.y + h + d, p) // right
        nc.drawRect(origin.x, origin.y + h, origin.x + w, origin.y + h + d + 2f, p) // bottom
    }
    paperPaint.color = Theme.p.paper.toArgb()
    nc.drawRect(origin.x, origin.y, origin.x + w, origin.y + h, paperPaint)
    val x0 = maxOf(origin.x, 0f); val x1 = minOf(origin.x + w, size.width)
    val y0 = maxOf(origin.y, 0f); val y1 = minOf(origin.y + h, size.height)
    if (x1 <= x0 || y1 <= y0) return
    val mm = PAGE_W / 210f * scale
    when (paper) {
        Paper.GRID -> {
            val step = 5f * mm
            val grid = Theme.p.grid
            var x = origin.x + step * kotlin.math.ceil((x0 - origin.x) / step)
            while (x < x1) { drawLine(grid, Offset(x, y0), Offset(x, y1), 1f); x += step }
            var y = origin.y + step * kotlin.math.ceil((y0 - origin.y) / step)
            while (y < y1) { drawLine(grid, Offset(x0, y), Offset(x1, y), 1f); y += step }
        }
        Paper.LINES -> {
            val step = 8f * mm
            val first = origin.y + 25f * mm
            val line = Theme.p.ruled
            var y = first + step * maxOf(0f, kotlin.math.ceil((y0 - first) / step))
            while (y < y1 && y < origin.y + h - 10f * mm) { drawLine(line, Offset(x0, y), Offset(x1, y), 1.2f); y += step }
        }
        Paper.BLANK -> Unit
    }
}

private val addTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    color = 0xCCFFFFFF.toInt()
    textAlign = Paint.Align.CENTER
    textSize = 40f
}

/** The "+ new page" area under the last page. */
private fun DrawScope.drawAddZone(topLeft: Offset, scale: Float) {
    val w = PAGE_W * scale
    val top = topLeft.y + GAP * scale
    val h = (ADD_ZONE - GAP * 1.5f) * scale
    if (top > size.height || top + h < 0f) return
    drawRoundRect(
        Color(0x66FFFFFF),
        Offset(topLeft.x, top),
        Size(w, h),
        CornerRadius(16f, 16f),
        style = DrawStroke(width = 3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 12f))),
    )
    addTextPaint.textSize = (40f * scale).coerceIn(22f, 44f)
    drawContext.canvas.nativeCanvas.drawText("+  עמוד חדש", topLeft.x + w / 2f, top + h / 2f + addTextPaint.textSize / 3f, addTextPaint)
}

/** Strokes touched by the eraser moving from [a] to [b] (page units), within [radius]. */
private fun strokesAlong(strokes: List<Stroke>, a: Offset, b: Offset, radius: Float): List<Stroke> {
    val area = ImmutableParallelogram.fromSegmentAndPadding(
        ImmutableSegment(ImmutableVec(a.x, a.y), ImmutableVec(b.x, b.y)),
        radius,
    )
    return strokes.filter { it.shape.computeCoverageIsGreaterThan(area, 0f) }
}


@Composable
private fun TextBoxDialog(
    initial: TextBox,
    existing: Boolean,
    onSave: (String, Float) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf(initial.text) }
    var size by remember { mutableFloatStateOf(initial.size) }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing) "עריכת טקסט" else "טקסט חדש") },
        text = {
            Column {
                androidx.compose.material3.OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth().height(150.dp).focusRequester(focus),
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TEXT_SIZES.forEachIndexed { i, sz ->
                        TextButton(onClick = { size = sz }) {
                            Text(
                                listOf("קטן", "בינוני", "גדול")[i],
                                fontWeight = if (size == sz) FontWeight.Bold else FontWeight.Normal,
                                color = if (size == sz) MaterialTheme.colorScheme.primary else Theme.p.inkDim,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(text, size) }) { Text("שמור") } },
        dismissButton = {
            Row {
                if (existing) TextButton(onClick = onDelete) { Text("מחק", color = Theme.p.danger) }
                TextButton(onClick = onDismiss) { Text("ביטול") }
            }
        },
    )
}

/** A soft round light behind the active tool: one radial fill, no blur. */
private val moonHalo: androidx.compose.ui.graphics.Brush
    get() = androidx.compose.ui.graphics.Brush.radialGradient(
        listOf(Theme.p.glow.copy(alpha = 0.34f), Theme.p.glow.copy(alpha = 0.12f), Color.Transparent),
    )


/** The check button: a moon-white pill with a crescent. While Claude works it breathes. */
@Composable
private fun CheckButton(checking: Boolean, onCheck: () -> Unit) {
    val glow by rememberInfiniteTransition(label = "moon").animateFloat(
        0.55f, 1f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "glow",
    )
    val a = if (checking) glow else 1f
    Row(
        Modifier
            .padding(start = 2.dp)
            .height(40.dp)
            .clip(RoundedCornerShape(50))
            .background(Theme.p.glow.copy(alpha = a))
            .clickable(enabled = !checking, onClick = onCheck)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Crescent(Theme.p.onGlow, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            if (checking) "בודק…" else "תבדוק לי",
            color = Theme.p.onGlow, fontSize = 15.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
            maxLines = 1, softWrap = false,
        )
    }
}

/** A crescent whose light swells and fades: shown while a check runs. */
@Composable
private fun MoonPulse(modifier: Modifier) {
    val t by rememberInfiniteTransition(label = "pulse").animateFloat(
        0f, 1f, infiniteRepeatable(tween(1400), RepeatMode.Reverse), label = "t",
    )
    Canvas(modifier) {
        drawCircle(Theme.p.glow.copy(alpha = 0.10f + 0.22f * t), radius = size.minDimension / 2f)
        val pad = size.minDimension * 0.2f
        inset(pad) { crescent(Theme.p.glow.copy(alpha = 0.7f + 0.3f * t)) }
    }
}
