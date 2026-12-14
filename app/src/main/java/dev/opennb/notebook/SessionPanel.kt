package dev.opennb.notebook

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** What the session sheet shows, read from the session's folder. */
data class SessionView(
    val session: QuestionSession,
    val question: String,
    val notes: String,
    val history: List<HistoryEntry>,
    val dir: File,
)

fun QuestionSessions.view(s: QuestionSession) = SessionView(
    session = s,
    question = questionText(s.id).lines().drop(1).joinToString("\n").trim(),
    notes = notes(s.id),
    history = history(s.id),
    dir = dir(s.id),
)

/** The open question: its text and picture, Claude's notes, and the whole conversation. */
@Composable
fun SessionPanel(
    view: SessionView?,
    others: List<QuestionSession>,
    onSwitch: (QuestionSession) -> Unit,
    onEnd: () -> Unit,
    onJump: (Int) -> Unit,
    onContinue: () -> Unit,
    /** Whether the shown conversation is the 📌 question checks go to now (only that one can be ended). */
    isActive: Boolean = true,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.padding(horizontal = 4.dp, vertical = 2.dp),
        shape = RoundedCornerShape(16.dp),
        color = Theme.p.surface,
        contentColor = Theme.p.onSurface,
        border = androidx.compose.foundation.BorderStroke(1.dp, Theme.p.line),
        shadowElevation = 8.dp,
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    (if (view?.session?.adhoc == true) "🗒 " else "📌 ") + (view?.session?.title ?: "שיחות ושאלות"),
                    fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "סגור") }
            }
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (view == null) {
                    Text("אין עדיין שיחות. כל בדיקה של קלוד נשמרת כאן, ו-📌 זו השאלה (בלאסו) פותח שאלה חדשה.", fontSize = 14.sp, color = Theme.p.inkDim)
                } else {
                    PngImage(File(view.dir, "question.png"), Modifier.fillMaxWidth().heightIn(max = 220.dp))
                    if (view.question.isNotEmpty()) Text(markdownLite(view.question), fontSize = 14.sp, lineHeight = 20.sp)
                    // Stacked, so a narrow window does not squeeze the buttons.
                    Column {
                        if (view.session.claudeSessionId != null) {
                            androidx.compose.material3.Button(onClick = onContinue) { Text("💬 המשך לשוחח עם קלוד") }
                        }
                        TextButton(onClick = { onJump(view.session.page) }) { Text("לעמוד ${view.session.page + 1}") }
                    }
                    if (view.notes.isNotEmpty()) {
                        Section("מה קלוד יודע עד עכשיו")
                        Text(
                            markdownLite(view.notes), fontSize = 14.sp, lineHeight = 20.sp,
                            modifier = Modifier.fillMaxWidth().background(Theme.p.glow.copy(alpha = 0.06f), RoundedCornerShape(10.dp)).padding(10.dp),
                        )
                    }
                    Section("השיחה (${view.history.size})")
                    if (view.history.isEmpty()) Text("עוד לא נבדק כלום בסשן הזה.", fontSize = 14.sp, color = Theme.p.inkDim)
                    val clock = SimpleDateFormat("HH:mm", Locale.US)
                    for (h in view.history) {
                        val label = when (h.kind) {
                            "part" -> "בדיקת חלק מעמוד ${h.page + 1}"
                            "check" -> "בדיקת עמוד ${h.page + 1}"
                            else -> "שאלת המשך"
                        }
                        Text("$label · " + clock.format(Date(h.time)), fontSize = 12.sp, color = Theme.p.inkDim)
                        h.image?.let { PngImage(File(view.dir, it), Modifier.fillMaxWidth().heightIn(max = 140.dp)) }
                        h.question?.let {
                            Text(
                                it, fontSize = 14.sp, color = Theme.p.glow,
                                modifier = Modifier.fillMaxWidth().background(Theme.p.glow.copy(alpha = 0.08f), RoundedCornerShape(10.dp)).padding(10.dp),
                            )
                        }
                        Text(markdownLite(h.text), fontSize = 14.sp, lineHeight = 20.sp)
                        HorizontalDivider()
                    }
                }
                val rest = others.filter { it.id != view?.session?.id }
                if (rest.isNotEmpty()) {
                    Section("כל השיחות")
                    for (s in rest) {
                        Text(
                            (if (s.adhoc) "🗒 " else "📌 ") + s.title + " · ${s.checks} בדיקות",
                            fontSize = 15.sp,
                            modifier = Modifier.fillMaxWidth().clickable { onSwitch(s) }.padding(vertical = 8.dp),
                        )
                    }
                }
            }
            if (view != null && isActive && !view.session.adhoc) {
                Row {
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onEnd) { Text("סיים סשן") }
                }
            }
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Theme.p.inkDim, modifier = Modifier.padding(top = 6.dp))
}

@Composable
private fun PngImage(file: File, modifier: Modifier) {
    val bitmap by produceState<Bitmap?>(null, file.path) {
        value = withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(file.path) }.getOrNull() }
    }
    bitmap?.let {
        Image(
            it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Fit,
            modifier = modifier.clip(RoundedCornerShape(8.dp)).background(androidx.compose.ui.graphics.Color.White),
        )
    }
}
