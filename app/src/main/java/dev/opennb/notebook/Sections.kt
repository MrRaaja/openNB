package dev.opennb.notebook

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * A section ("נושא") of a notebook. Its pages live in [dir] under the notebook folder; the
 * section "." is the notebook folder itself, so notebooks made before sections keep their
 * pages where they are and simply show one section.
 */
data class Section(val dir: String, val name: String, val color: Int)

val SECTION_COLORS = listOf(0xFF6F8BD6, 0xFFD67F9B, 0xFF7FBF9A, 0xFFD6B36F, 0xFFA58BD6, 0xFF6FC3D6).map { Color(it) }

fun sectionColor(s: Section) = SECTION_COLORS[Math.floorMod(s.color, SECTION_COLORS.size)]

/** The sections of one notebook, kept in notebook.json in order. */
class Sections(val root: File) {
    private val file get() = File(root, "notebook.json")

    fun load(): List<Section> {
        val list = runCatching {
            val arr = JSONObject(file.readText()).getJSONArray("sections")
            List(arr.length()) { i ->
                arr.getJSONObject(i).let { Section(it.getString("dir"), it.getString("name"), it.optInt("color", i)) }
            }.filter { it.dir == "." || File(root, it.dir).isDirectory }
        }.getOrNull().orEmpty()
        return list.ifEmpty { listOf(Section(".", "עמודים", 0)) }
    }

    fun save(list: List<Section>) {
        val arr = JSONArray()
        for (s in list) arr.put(JSONObject().put("dir", s.dir).put("name", s.name).put("color", s.color))
        val tmp = File(root, "notebook.json.tmp")
        tmp.writeText(JSONObject().put("sections", arr).toString(2))
        if (!tmp.renameTo(file)) throw IOException("Could not write $file")
    }

    fun store(s: Section) =
        PageStore(if (s.dir == ".") root else File(root, s.dir), root).also { it.sectionName = s.name }

    fun create(name: String, color: Int): Section {
        val s = Section("s-${System.currentTimeMillis()}", name, color)
        if (!File(root, s.dir).mkdirs()) throw IOException("Could not create the section folder")
        return s
    }

    /** Moves the section's pages to the notebook's .trash folder; nothing is deleted. */
    fun trash(s: Section) {
        val trash = File(root, ".trash/${System.currentTimeMillis()}-section").apply { mkdirs() }
        if (s.dir == ".") {
            root.listFiles { f -> f.isFile && f.name.matches(Regex("page-\\d{4}\\..*")) }.orEmpty().forEach {
                if (!it.renameTo(File(trash, it.name))) throw IOException("Could not trash $it")
            }
        } else if (!File(root, s.dir).renameTo(File(trash, s.dir))) {
            throw IOException("Could not trash the section")
        }
    }

    fun totalPages(): Int = load().sumOf { store(it).pageCount() }
}

/**
 * Shows the notebook one section at a time, with the section tabs handed to [content] as a bar
 * to place under the toolbar. [content] gets the open section's store and the other sections
 * (to move pages to).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SectionedNotebook(
    root: File,
    content: @Composable (store: PageStore, others: List<Pair<String, PageStore>>, bar: @Composable () -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val prefs = context.getSharedPreferences("opennb", Context.MODE_PRIVATE)
    val model = remember(root) { Sections(root) }
    val sections = remember(root) { mutableStateListOf<Section>().apply { addAll(model.load()) } }
    var current by remember(root) {
        mutableStateOf(
            prefs.getString("section:${root.name}", null)?.takeIf { d -> sections.any { it.dir == d } }
                ?: sections.first().dir,
        )
    }
    val sec = sections.firstOrNull { it.dir == current } ?: sections.first()
    LaunchedEffect(sec.dir) { prefs.edit().putString("section:${root.name}", sec.dir).apply() }

    var menuFor by remember { mutableStateOf<String?>(null) }
    // null: no dialog; "": new section; otherwise the dir of the section being renamed.
    var naming by remember { mutableStateOf<String?>(null) }
    var confirmTrash by remember { mutableStateOf<Section?>(null) }

    fun change(update: () -> Unit) {
        val before = sections.toList()
        update()
        runCatching { model.save(sections.toList()) }.onFailure {
            sections.clear(); sections.addAll(before)
            Toast.makeText(context, "לא הצלחתי לשמור את הנושאים: ${it.message}", Toast.LENGTH_LONG).show()
        }
    }

    val bar: @Composable () -> Unit = {
        val selected = sectionColor(sec)
        Column(Modifier.fillMaxWidth().background(Theme.p.chrome)) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 10.dp, end = 10.dp, top = 6.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                sections.forEachIndexed { i, s ->
                    val c = sectionColor(s)
                    val on = s.dir == sec.dir
                    Box {
                        Row(
                            Modifier
                                .padding(end = 4.dp)
                                .clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp))
                                .background(if (on) c else c.copy(alpha = 0.18f))
                                .combinedClickable(onClick = { current = s.dir }, onLongClick = { menuFor = s.dir })
                                .padding(horizontal = 18.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (!on) Box(Modifier.padding(end = 8.dp).size(8.dp).clip(CircleShape).background(c))
                            Text(
                                s.name,
                                color = if (on) Theme.p.onGlow else Theme.p.ink,
                                fontSize = 15.sp,
                                fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        }
                        DropdownMenu(expanded = menuFor == s.dir, onDismissRequest = { menuFor = null }) {
                            DropdownMenuItem(text = { Text("שינוי שם") }, onClick = { menuFor = null; naming = s.dir })
                            DropdownMenuItem(
                                text = { Text("צבע הבא") },
                                onClick = { change { sections[i] = s.copy(color = s.color + 1) } },
                            )
                            DropdownMenuItem(
                                text = { Text("הזז ימינה") },
                                enabled = i > 0,
                                onClick = { menuFor = null; change { sections.add(i - 1, sections.removeAt(i)) } },
                            )
                            DropdownMenuItem(
                                text = { Text("הזז שמאלה") },
                                enabled = i < sections.lastIndex,
                                onClick = { menuFor = null; change { sections.add(i + 1, sections.removeAt(i)) } },
                            )
                            DropdownMenuItem(
                                text = { Text("העבר לסל", color = Theme.p.danger) },
                                enabled = sections.size > 1,
                                onClick = { menuFor = null; confirmTrash = s },
                            )
                        }
                    }
                }
                Box(
                    Modifier
                        .clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp))
                        .combinedClickable(onClick = { naming = "" })
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                ) { Text("+ נושא", color = Theme.p.inkDim, fontSize = 15.sp) }
            }
            Box(Modifier.fillMaxWidth().height(3.dp).background(selected))
        }
    }

    naming?.let { target ->
        val old = sections.firstOrNull { it.dir == target }
        var text by remember(target) { mutableStateOf(old?.name ?: "") }
        AlertDialog(
            onDismissRequest = { naming = null },
            title = { Text(if (old == null) "נושא חדש" else "שינוי שם") },
            text = { OutlinedTextField(text, { text = it }, singleLine = true, placeholder = { Text("למשל: מטלות") }) },
            confirmButton = {
                TextButton(
                    enabled = text.isNotBlank(),
                    onClick = {
                        val name = text.trim()
                        naming = null
                        if (old == null) {
                            runCatching { model.create(name, (sections.maxOfOrNull { it.color } ?: -1) + 1) }
                                .onSuccess { s -> change { sections.add(s) }; current = s.dir }
                                .onFailure { Toast.makeText(context, "לא הצלחתי ליצור נושא: ${it.message}", Toast.LENGTH_LONG).show() }
                        } else {
                            change { sections[sections.indexOf(old)] = old.copy(name = name) }
                        }
                    },
                ) { Text("שמור") }
            },
            dismissButton = { TextButton(onClick = { naming = null }) { Text("ביטול") } },
        )
    }

    confirmTrash?.let { s ->
        AlertDialog(
            onDismissRequest = { confirmTrash = null },
            title = { Text("להעביר את \"${s.name}\" לסל?") },
            text = { Text("הדפים של הנושא עוברים לתיקיית .trash של המחברת ולא נמחקים.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmTrash = null
                    runCatching { model.trash(s) }
                        .onSuccess {
                            change { sections.remove(s) }
                            if (current == s.dir) current = sections.first().dir
                        }
                        .onFailure { Toast.makeText(context, "ההעברה לסל נכשלה: ${it.message}", Toast.LENGTH_LONG).show() }
                }) { Text("העבר לסל", color = Theme.p.danger) }
            },
            dismissButton = { TextButton(onClick = { confirmTrash = null }) { Text("ביטול") } },
        )
    }

    val store = remember(sec.dir) { model.store(sec) }
    store.sectionName = sec.name
    val others = sections.filter { it.dir != sec.dir }.map { it.name to model.store(it) }
    key(sec.dir) { content(store, others, bar) }
}
