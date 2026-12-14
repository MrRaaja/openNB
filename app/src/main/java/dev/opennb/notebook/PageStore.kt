package dev.opennb.notebook

import androidx.ink.brush.Brush
import androidx.ink.brush.BrushFamily
import androidx.ink.brush.StockBrushes
import androidx.ink.storage.decode
import androidx.ink.storage.encode
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInputBatch
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Properties

/** A4 page in "page units": 1000 wide, height keeps the A4 ratio (297/210). */
const val PAGE_W = 1000f
const val PAGE_H = PAGE_W * 297f / 210f

enum class Paper { GRID, LINES, BLANK }

/** Brush families a stroke can use, by the id stored in the page file. */
enum class InkKind(val id: Int) {
    PEN(0), HIGHLIGHTER(1);

    fun family(): BrushFamily = when (this) {
        PEN -> StockBrushes.pressurePen()
        HIGHLIGHTER -> StockBrushes.highlighter()
    }

    companion object {
        fun of(family: BrushFamily): InkKind =
            if (family == StockBrushes.highlighter()) HIGHLIGHTER else PEN

        fun byId(id: Int) = entries.firstOrNull { it.id == id } ?: PEN
    }
}

/**
 * Stores each page of a notebook as its own file:
 *   page-0001.ink          the user's handwriting
 *   page-0001.claude.json  Claude's annotation layer (written by Claude Code)
 *   page-0001.png          exported image that Claude looks at
 *   page-0001.bg.png       page image imported from a PDF (optional)
 *   notebook.properties    notebook settings (title, paper type)
 */
class PageStore(val dir: File, val root: File = dir) {
    /** The section this store shows, when the notebook has sections (given to Claude as context). */
    var sectionName: String? = null

    init {
        dir.mkdirs()
    }

    fun pageCount(): Int =
        dir.listFiles { f -> f.name.matches(Regex("page-\\d{4}\\.ink")) }
            ?.maxOfOrNull { it.name.substring(5, 9).toInt() } ?: 0

    fun inkFile(index: Int) = File(dir, "page-%04d.ink".format(index + 1))

    fun annotationFile(index: Int) = File(dir, "page-%04d.claude.json".format(index + 1))

    fun pngFile(index: Int) = File(dir, "page-%04d.png".format(index + 1))

    /** Typed text boxes on the page. */
    fun textFile(index: Int) = File(dir, "page-%04d.text.json".format(index + 1))

    /** A page image imported from a PDF, drawn under the ink. */
    fun backgroundFile(index: Int) = File(dir, "page-%04d.bg.png".format(index + 1))

    private val settingsFile get() = File(root, "notebook.properties")

    private fun readSettings() = Properties().apply { runCatching { settingsFile.inputStream().use { load(it) } } }

    private fun setSetting(key: String, value: String) {
        val p = readSettings()
        p.setProperty(key, value)
        settingsFile.outputStream().use { p.store(it, "openNB notebook") }
    }

    var paper: Paper
        get() = runCatching { Paper.valueOf(readSettings().getProperty("paper", "GRID")) }.getOrDefault(Paper.GRID)
        set(value) = setSetting("paper", value.name)

    var title: String
        get() = readSettings().getProperty("title") ?: if (root.name == "default") "המחברת שלי" else root.name
        set(value) = setSetting("title", value)

    var lastOpened: Long
        get() = readSettings().getProperty("lastOpened")?.toLongOrNull() ?: dir.lastModified()
        set(value) = setSetting("lastOpened", value.toString())

    fun load(index: Int): List<Stroke> {
        val file = inkFile(index)
        if (!file.exists()) return emptyList()
        DataInputStream(file.inputStream().buffered()).use { input ->
            require(input.readInt() == MAGIC) { "Not an openNB page: $file" }
            val version = input.readInt()
            val count = input.readInt()
            return List(count) {
                val kind = if (version >= 2) InkKind.byId(input.readInt()) else InkKind.PEN
                val color = input.readLong()
                val size = input.readFloat()
                val epsilon = input.readFloat()
                val bytes = ByteArray(input.readInt()).also { input.readFully(it) }
                val inputs = ByteArrayInputStream(bytes).use { StrokeInputBatch.decode(it) }
                val brush = Brush.createWithColorLong(
                    family = kind.family(),
                    colorLong = color,
                    size = size,
                    epsilon = epsilon,
                )
                Stroke(brush, inputs)
            }
        }
    }

    /**
     * Writes the page to a temp file, flushes it to disk, then renames it over the page file.
     * If anything fails the old page file is left as it was and an IOException is thrown.
     */
    fun save(index: Int, strokes: List<Stroke>) {
        val tmp = File(dir, inkFile(index).name + ".tmp")
        val fos = FileOutputStream(tmp)
        DataOutputStream(fos.buffered()).use { out ->
            out.writeInt(MAGIC)
            out.writeInt(2)
            out.writeInt(strokes.size)
            for (stroke in strokes) {
                out.writeInt(InkKind.of(stroke.brush.family).id)
                out.writeLong(stroke.brush.colorLong)
                out.writeFloat(stroke.brush.size)
                out.writeFloat(stroke.brush.epsilon)
                val bytes = ByteArrayOutputStream().use {
                    stroke.inputs.encode(it)
                    it.toByteArray()
                }
                out.writeInt(bytes.size)
                out.write(bytes)
            }
            out.flush()
            fos.fd.sync()
        }
        if (!tmp.renameTo(inkFile(index))) throw IOException("Could not replace ${inkFile(index)}")
    }

    internal fun filesOf(index: Int) = listOf(inkFile(index), annotationFile(index), pngFile(index), backgroundFile(index), textFile(index))

    private fun renamePage(from: Int, to: Int) {
        for ((a, b) in filesOf(from).zip(filesOf(to))) {
            if (a.exists() && !a.renameTo(b)) throw IOException("Could not rename $a")
        }
    }

    /** Moves the page's files to .trash (never deleted outright) and closes the gap. */
    fun deletePage(index: Int, count: Int) {
        val trash = File(dir, ".trash/${System.currentTimeMillis()}-page-${index + 1}").apply { mkdirs() }
        for (f in filesOf(index)) if (f.exists() && !f.renameTo(File(trash, f.name))) throw IOException("Could not trash $f")
        for (j in index + 1 until count) renamePage(j, j - 1)
    }

    /** Moves a page to the end of another section of the notebook and closes the gap here. */
    fun movePageTo(index: Int, count: Int, target: PageStore) {
        val at = target.pageCount()
        for ((a, b) in filesOf(index).zip(target.filesOf(at))) {
            if (b.exists()) throw IOException("$b already exists")
            if (a.exists() && !a.renameTo(b)) throw IOException("Could not move $a")
        }
        if (!target.inkFile(at).exists()) target.save(at, emptyList())
        for (j in index + 1 until count) renamePage(j, j - 1)
    }

    /** Inserts a copy of the page right after it. */
    fun duplicatePage(index: Int, count: Int) {
        for (j in count - 1 downTo index + 1) renamePage(j, j + 1)
        for ((a, b) in filesOf(index).zip(filesOf(index + 1))) if (a.exists()) a.copyTo(b, overwrite = true)
    }

    /** Swaps the files of two pages. */
    fun swapPages(a: Int, b: Int) {
        val temp = 9998
        renamePage(a, temp)
        renamePage(b, a)
        renamePage(temp, b)
    }

    /** Keeps an unreadable page file aside so it is never overwritten. */
    fun quarantine(index: Int): File? {
        val file = inkFile(index)
        if (!file.exists()) return null
        val copy = File(dir, file.name + ".unreadable-" + System.currentTimeMillis())
        file.copyTo(copy)
        return copy
    }

    private companion object {
        const val MAGIC = 0x49544844 // "ITHD"
    }
}
