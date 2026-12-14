package dev.opennb.notebook

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** All notebooks: one folder each under [root]. Removed notebooks go to [root]/.trash. */
class Library(val root: File) {
    init {
        root.mkdirs()
    }

    fun notebooks(): List<PageStore> =
        root.listFiles { f -> f.isDirectory && !f.name.startsWith(".") && f.name !in NOT_NOTEBOOKS }
            .orEmpty()
            .map { PageStore(it) }
            .sortedByDescending { it.lastOpened }

    fun open(name: String): PageStore? = File(root, name).takeIf { it.isDirectory }?.let { PageStore(it) }

    fun create(title: String): PageStore {
        val dir = File(root, "nb-${System.currentTimeMillis()}")
        return PageStore(dir).also {
            it.title = title
            it.lastOpened = System.currentTimeMillis()
        }
    }

    fun trash(store: PageStore) {
        val trash = File(root, ".trash").apply { mkdirs() }
        if (!store.dir.renameTo(File(trash, "${store.dir.name}-${System.currentTimeMillis()}"))) {
            throw IOException("Could not move ${store.dir} to the trash")
        }
    }
}

/** A small picture of a page: background (if any), paper and ink. */
internal fun renderPagePreview(store: PageStore, index: Int, widthPx: Int, renderer: CanvasStrokeRenderer): Bitmap {
    val scale = widthPx / PAGE_W
    val bmp = Bitmap.createBitmap(widthPx, (PAGE_H * scale).toInt(), Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    c.drawColor(Theme.p.paper.toArgb())
    val m = android.graphics.Matrix().apply { setScale(scale, scale) }
    c.concat(m)
    store.backgroundFile(index).takeIf { it.exists() }?.let { f ->
        BitmapFactory.decodeFile(f.path)?.let { bg -> c.drawBitmap(bg, null, android.graphics.RectF(0f, 0f, PAGE_W, PAGE_H), null) }
    }
    runCatching { store.load(index) }.getOrNull()?.forEach { renderer.draw(c, it, m) }
    return bmp
}

@Composable
fun LibraryScreen(library: Library, onOpen: (PageStore) -> Unit, onExit: () -> Unit) {
    val scope = rememberCoroutineScope()
    val renderer = remember { CanvasStrokeRenderer.create() }
    var version by remember { mutableIntStateOf(0) } // bump to reload the list
    val notebooks by produceState(emptyList<PageStore>(), version) {
        value = withContext(fileThread) { library.notebooks() }
    }
    var naming by remember { mutableStateOf<PageStore?>(null) } // notebook being renamed
    var creating by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<PageStore?>(null) }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf("") }
    val context = LocalContext.current
    val pickPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            busy = "מייבא PDF…"
            scope.launch {
                val result = withContext(fileThread) {
                    runCatching {
                        val nb = library.create(displayName(context, uri) ?: "PDF")
                        importPdf(context, uri, nb) { done, total -> busy = "מייבא PDF… $done / $total" }
                        nb
                    }
                }
                busy = ""
                result.onSuccess(onOpen).onFailure { error = "ייבוא PDF נכשל: ${it.message}"; version++ }
            }
        }
    }
    BackHandler(onBack = onExit)

    Column(Modifier.fillMaxSize().background(Theme.p.desk).drawBehind { starfield() }) {
        Surface(color = Theme.p.chrome, contentColor = Theme.p.ink, shadowElevation = 3.dp) {
            Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Crescent(Theme.p.glow, Modifier.size(22.dp))
                Spacer(Modifier.size(12.dp))
                Text("המחברות שלי", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Serif)
                Spacer(Modifier.weight(1f))
                Text(if (notebooks.size == 1) "מחברת אחת" else "${notebooks.size} מחברות", fontSize = 14.sp, color = Theme.p.inkDim)
            }
        }
        if (error.isNotEmpty()) Text(error, color = Theme.p.danger, modifier = Modifier.padding(16.dp))
        if (busy.isNotEmpty()) Text(busy, color = Theme.p.glow, modifier = Modifier.padding(16.dp))
        LazyVerticalGrid(
            columns = GridCells.Adaptive(170.dp),
            contentPadding = PaddingValues(20.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(PAGE_W / PAGE_H)
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.5.dp, Theme.p.glow.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                            .clickable { creating = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, tint = Theme.p.glow, modifier = Modifier.size(48.dp))
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("מחברת חדשה", fontSize = 15.sp, color = Theme.p.ink)
                }
            }
            item {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(PAGE_W / PAGE_H)
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, Theme.p.line, RoundedCornerShape(10.dp))
                            .clickable(enabled = busy.isEmpty()) { pickPdf.launch(arrayOf("application/pdf")) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("PDF", fontSize = 30.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif, color = Theme.p.inkDim)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("ייבוא PDF", fontSize = 15.sp, color = Theme.p.ink)
                }
            }
            items(notebooks, key = { it.dir.name }) { nb ->
                val info by produceState("", nb.dir.name, version) {
                    value = withContext(fileThread) { maxOf(1, Sections(nb.dir).totalPages()).let { if (it == 1) "עמוד אחד" else "$it עמודים" } }
                }
                val title by produceState("", nb.dir.name, version) { value = withContext(fileThread) { nb.title } }
                var menu by remember { mutableStateOf(false) }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(PAGE_W / PAGE_H)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Theme.p.chrome)
                            .clickable { onOpen(nb) },
                    ) {
                        CoverEngraving(Modifier.fillMaxSize())
                        Text(
                            title,
                            color = Theme.p.ink,
                            fontSize = 19.sp,
                            fontFamily = FontFamily.Serif,
                            textAlign = TextAlign.Center,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.align(Alignment.Center).padding(horizontal = 26.dp),
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(top = 6.dp)) {
                            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, color = Theme.p.onSurface)
                            Text(info, fontSize = 12.sp, color = Theme.p.inkDim)
                        }
                        Box {
                            IconButton(onClick = { menu = true }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = "פעולות למחברת $title", tint = Theme.p.inkDim)
                            }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(text = { Text("שנה שם") }, onClick = { menu = false; naming = nb })
                                DropdownMenuItem(
                                    text = { Text("מחק", color = Theme.p.danger) },
                                    onClick = { menu = false; deleting = nb },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (creating || naming != null) {
        val target = naming
        var text by remember { mutableStateOf(target?.title ?: "מחברת ${notebooks.size + 1}") }
        AlertDialog(
            onDismissRequest = { creating = false; naming = null },
            title = { Text(if (target == null) "מחברת חדשה" else "שינוי שם") },
            text = { OutlinedTextField(text, { text = it }, singleLine = true, label = { Text("שם") }) },
            confirmButton = {
                TextButton(enabled = text.isNotBlank(), onClick = {
                    val name = text.trim()
                    creating = false; naming = null
                    scope.launch {
                        val created = withContext(fileThread) {
                            if (target == null) library.create(name) else { target.title = name; null }
                        }
                        if (created != null) onOpen(created) else version++
                    }
                }) { Text(if (target == null) "צור" else "שמור") }
            },
            dismissButton = { TextButton(onClick = { creating = false; naming = null }) { Text("ביטול") } },
        )
    }

    deleting?.let { nb ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("למחוק את \"${nb.title}\"?") },
            text = { Text("המחברת תועבר לתיקיית ‎.trash‎, כך שאפשר לשחזר אותה מהקבצים.") },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    scope.launch {
                        val failure = withContext(fileThread) { runCatching { library.trash(nb) }.exceptionOrNull() }
                        error = failure?.let { "המחיקה נכשלה: ${it.message}" } ?: ""
                        version++
                    }
                }) { Text("מחק", color = Theme.p.danger) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("ביטול") } },
        )
    }
}

/**
 * A notebook cover in the night theme: a thin engraved double frame with corner stars,
 * a crescent above the title and a spine line. Drawn lines only, so it costs nothing to render.
 */
@Composable
private fun CoverEngraving(modifier: Modifier) {
    Canvas(modifier) {
        val ink = Theme.p.glow
        val w = size.width; val h = size.height
        val o = w * 0.07f
        val i = w * 0.10f
        drawRoundRect(ink.copy(alpha = 0.55f), Offset(o, o), androidx.compose.ui.geometry.Size(w - 2 * o, h - 2 * o), CornerRadius(6f), style = Stroke(1.6f))
        drawRoundRect(ink.copy(alpha = 0.28f), Offset(i, i), androidx.compose.ui.geometry.Size(w - 2 * i, h - 2 * i), CornerRadius(4f), style = Stroke(1f))
        // Spine
        drawLine(ink.copy(alpha = 0.22f), Offset(w - o * 0.5f, 0f), Offset(w - o * 0.5f, h), 2f)
        // Small four-point stars at the inner corners
        for ((x, y) in listOf(i, i, w - i, i, i, h - i, w - i, h - i).chunked(2).map { it[0] to it[1] }) {
            val r = w * 0.025f
            drawLine(ink.copy(alpha = 0.7f), Offset(x - r, y), Offset(x + r, y), 1.2f)
            drawLine(ink.copy(alpha = 0.7f), Offset(x, y - r), Offset(x, y + r), 1.2f)
        }
        // Crescent above the title, and a rule under it
        val cs = w * 0.16f
        inset(w / 2f - cs / 2f, h * 0.2f, w / 2f - cs / 2f, h - h * 0.2f - cs) {
            crescent(ink.copy(alpha = 0.85f))
        }
        drawLine(ink.copy(alpha = 0.4f), Offset(w * 0.35f, h * 0.74f), Offset(w * 0.65f, h * 0.74f), 1f)
    }
}

/** Folders in the shared root that hold course material, not notebooks. */
private val NOT_NOTEBOOKS = setOf("course", "study")
