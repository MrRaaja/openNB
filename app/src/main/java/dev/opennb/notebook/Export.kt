package dev.opennb.notebook

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.ink.strokes.Stroke
import java.io.FileOutputStream
import java.io.IOException

/**
 * Draws one whole page at [width] pixels: white paper, the imported PDF page if there is one
 * (otherwise the paper pattern), the ink, and Claude's marks if [claude] is given.
 */
internal fun renderPage(
    store: PageStore,
    index: Int,
    strokes: List<Stroke>,
    paper: Paper,
    renderer: CanvasStrokeRenderer,
    width: Int,
    claude: ClaudeLayer? = null,
    coordinates: Boolean = false,
): Bitmap {
    val scale = width / PAGE_W
    val height = (PAGE_H * scale).toInt()
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawColor(android.graphics.Color.WHITE)
    val background = store.backgroundFile(index).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }
    if (background != null) {
        canvas.drawBitmap(background, null, RectF(0f, 0f, width.toFloat(), height.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
        background.recycle()
    } else {
        val line = Paint().apply { color = 0xFFE3EAF2.toInt(); strokeWidth = maxOf(1f, width / 1240f) }
        val mm = width / 210f
        when (paper) {
            Paper.GRID -> {
                var x = 5f * mm
                while (x < width) { canvas.drawLine(x, 0f, x, height.toFloat(), line); x += 5f * mm }
                var y = 5f * mm
                while (y < height) { canvas.drawLine(0f, y, width.toFloat(), y, line); y += 5f * mm }
            }
            Paper.LINES -> {
                var y = 25f * mm
                while (y < height - 10f * mm) { canvas.drawLine(0f, y, width.toFloat(), y, line); y += 8f * mm }
            }
            Paper.BLANK -> Unit
        }
    }
    val m = Matrix().apply { setScale(scale, scale) }
    canvas.save()
    canvas.concat(m)
    for (s in strokes) renderer.draw(canvas, s, m)
    TextBoxes.load(store.textFile(index)).drawOn(canvas)
    claude?.drawOn(canvas)
    if (coordinates) drawCoordinates(canvas)
    canvas.restore()
    return bitmap
}

/**
 * A faint grid every 100 page units, numbered along the top and left edges, so Claude can tell
 * where on the page each line of writing is and place its marks there. Canvas in page units.
 */
private fun drawCoordinates(canvas: Canvas) {
    val line = Paint().apply { color = 0x30_7A8AA0; strokeWidth = 1.2f }
    val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x90_5A6A80.toInt(); textSize = 13f }
    var x = 100f
    while (x < PAGE_W) {
        canvas.drawLine(x, 0f, x, PAGE_H, line)
        canvas.drawText(x.toInt().toString(), x + 3f, 14f, label)
        x += 100f
    }
    var y = 100f
    while (y < PAGE_H) {
        canvas.drawLine(0f, y, PAGE_W, y, line)
        canvas.drawText(y.toInt().toString(), 3f, y - 3f, label)
        y += 100f
    }
}

/** Renders one page (paper + ink) to page-NNNN.png at a size Claude reads well. */
internal fun exportPng(store: PageStore, index: Int, strokes: List<Stroke>, paper: Paper, renderer: CanvasStrokeRenderer) {
    val bitmap = renderPage(store, index, strokes, paper, renderer, width = 1240, coordinates = true)
    FileOutputStream(store.pngFile(index)).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    bitmap.recycle()
}

/**
 * Writes the whole notebook as an A4 PDF to Downloads/openNB and returns its address.
 * Pages are read from disk, so call it on the file thread after pending saves.
 */
internal fun exportPdf(
    context: Context,
    store: PageStore,
    pageCount: Int,
    paper: Paper,
    renderer: CanvasStrokeRenderer,
    withClaude: Boolean,
    onProgress: (Int) -> Unit = {},
): Uri {
    val doc = PdfDocument()
    try {
        val a4w = 595
        val a4h = 842
        for (i in 0 until pageCount) {
            val strokes = store.load(i)
            val claude = if (withClaude) ClaudeLayer.load(store.annotationFile(i)) else null
            val bmp = renderPage(store, i, strokes, paper, renderer, width = 1240, claude = claude) // ~150 dpi
            val page = doc.startPage(PdfDocument.PageInfo.Builder(a4w, a4h, i + 1).create())
            page.canvas.drawBitmap(bmp, null, RectF(0f, 0f, a4w.toFloat(), a4h.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
            doc.finishPage(page)
            bmp.recycle()
            onProgress(i + 1)
        }
        val safe = store.title.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "notebook" }
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, "$safe.pdf")
            put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
            put(MediaStore.Downloads.RELATIVE_PATH, "Download/openNB")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Could not create the file in Downloads")
        try {
            resolver.openOutputStream(uri)?.use { doc.writeTo(it) } ?: throw IOException("Could not write $uri")
            resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        return uri
    } finally {
        doc.close()
    }
}

/** The file name the picker shows for [uri], without ".pdf", or null. */
internal fun displayName(context: Context, uri: Uri): String? =
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()?.removeSuffix(".pdf")?.removeSuffix(".PDF")

/**
 * Appends every page of the PDF at [uri] to [store] as a new page with the PDF page as its
 * background (fitted inside A4, centred), ready to write on. Returns how many pages were added.
 * Runs on the file thread.
 */
internal fun importPdf(context: Context, uri: Uri, store: PageStore, onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): Int {
    val first = store.pageCount()
    val fd = context.contentResolver.openFileDescriptor(uri, "r") ?: throw IOException("Could not open the PDF")
    fd.use {
        PdfRenderer(it).use { pdf ->
            val width = 1240 // ~150 dpi on A4, the same as the PNG Claude reads
            val height = (PAGE_H * width / PAGE_W).toInt()
            for (p in 0 until pdf.pageCount) {
                val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                bmp.eraseColor(android.graphics.Color.WHITE)
                pdf.openPage(p).use { page ->
                    val s = minOf(width / page.width.toFloat(), height / page.height.toFloat())
                    val m = Matrix().apply {
                        setScale(s, s)
                        postTranslate((width - page.width * s) / 2f, (height - page.height * s) / 2f)
                    }
                    page.render(bmp, null, m, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                }
                val index = first + p
                FileOutputStream(store.backgroundFile(index)).use { out -> bmp.compress(Bitmap.CompressFormat.PNG, 100, out) }
                bmp.recycle()
                store.save(index, emptyList())
                onProgress(p + 1, pdf.pageCount)
            }
            return pdf.pageCount
        }
    }
}