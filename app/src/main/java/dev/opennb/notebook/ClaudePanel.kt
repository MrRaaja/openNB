package dev.opennb.notebook

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** How long one Claude Code run may take before it is stopped. */
const val CHECK_TIMEOUT_MS = 6 * 60_000L

/** What the side panel shows for the last check. */
data class ClaudePanelState(
    val page: Int,
    val summary: String = "",
    val sessionId: String? = null,
    val info: String = "",
    val error: String? = null,
    val exchanges: List<Pair<String, String>> = emptyList(),
    val asking: String? = null,
    /** Set when only part of the page was checked. */
    val region: Region? = null,
    /** The multiple-choice question Claude asked last, if any. */
    val ask: Ask? = null,
    /** The saved conversation (.sessions/<id>) this panel continues. */
    val conversation: String? = null,
)

/** Claude's summary of a page, follow-up questions and answers, and a box to ask more. */
@Composable
fun ClaudePanel(
    state: ClaudePanelState,
    onAsk: (String) -> Unit,
    onJump: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    onCheckAgain: () -> Unit = {},
    onSession: (() -> Unit)? = null,
) {
    var question by remember { mutableStateOf("") }
    val scroll = rememberScrollState()
    LaunchedEffect(state.exchanges.size, state.asking) { scroll.animateScrollTo(scroll.maxValue) }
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
                Crescent(Theme.p.glow, Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Text("קלוד · עמוד ${state.page + 1}", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                onSession?.let { TextButton(onClick = it) { Text("💬 השיחה") } }
                TextButton(onClick = onJump) { Text("לעמוד") }
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "סגור") }
            }
            if (state.info.isNotEmpty()) Text(state.info, fontSize = 12.sp, color = Theme.p.inkDim)
            Spacer(Modifier.height(8.dp))
            Column(Modifier.weight(1f).verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        state.error?.let { Text(it, color = Theme.p.danger, fontSize = 15.sp) }
                        if (state.summary.isNotBlank()) Text(markdownLite(state.summary), fontSize = 16.sp, lineHeight = 23.sp)
                        for ((q, a) in state.exchanges) {
                            Text(
                                q,
                                fontSize = 15.sp,
                                color = Theme.p.glow,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Theme.p.glow.copy(alpha = 0.08f), RoundedCornerShape(10.dp))
                                    .padding(10.dp),
                            )
                            Text(markdownLite(a), fontSize = 16.sp, lineHeight = 23.sp)
                        }
                        val shownAsk = state.ask
                        if (shownAsk != null && state.asking == null && state.sessionId != null) {
                            Text(
                                markdownLite(shownAsk.question), fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.fillMaxWidth()
                                    .background(Theme.p.glow.copy(alpha = 0.10f), RoundedCornerShape(10.dp))
                                    .padding(10.dp),
                            )
                        }
                        state.asking?.let { q ->
                            Text(q, fontSize = 15.sp, color = Theme.p.glow)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                Text("קלוד חושב…", fontSize = 14.sp, color = Theme.p.inkDim)
                            }
                        }
                    }
                }
            }
            val ask = state.ask
            if (state.asking == null && state.sessionId != null) {
                if (ask != null) {
                    Spacer(Modifier.height(6.dp))
                    for (o in ask.options) {
                        OutlinedButton(
                            onClick = { onAsk(ask.answer(o)) },
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        ) { Text(markdownLite(o), fontSize = 15.sp, modifier = Modifier.fillMaxWidth()) }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (r in QUICK_REPLIES) {
                        AssistChip(onClick = { onAsk(r) }, label = { Text(r, fontSize = 13.sp) })
                    }
                    AssistChip(onClick = onCheckAgain, label = { Text("בדוק שוב", fontSize = 13.sp) })
                }
            }
            if (state.sessionId != null) {
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = question,
                        onValueChange = { question = it },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("שאלת המשך…") },
                        maxLines = 4,
                        enabled = state.asking == null,
                    )
                    IconButton(
                        onClick = { onAsk(question.trim()); question = "" },
                        enabled = question.isNotBlank() && state.asking == null,
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "שלח")
                    }
                }
            }
        }
    }
}

/** Claude's answers use a little Markdown: show **bold** as bold and drop the backticks. */
fun markdownLite(text: String): AnnotatedString = buildAnnotatedString {
    // A line with Hebrew in it reads right to left even when it starts with a formula.
    val clean = text.replace("`", "").lines().joinToString("\n") { if (hasHebrew(it)) "\u200F" + it else it }
    val parts = clean.split("**")
    parts.forEachIndexed { i, part ->
        // Odd pieces sit between a pair of ** (an unpaired last ** is kept as plain text).
        if (i % 2 == 1 && i < parts.size - 1) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(part) }
        else append(part)
    }
}