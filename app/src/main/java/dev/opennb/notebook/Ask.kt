package dev.opennb.notebook

import org.json.JSONObject

/** A multiple-choice question Claude asks at the end of an answer, shown as buttons. */
data class Ask(val question: String, val options: List<String>)

/** Claude's reply split into the text to show and the question to answer, if it asked one. */
data class Reply(val text: String, val ask: Ask?)

/**
 * Claude ends a reply with one line `ASK: {"question": "...", "options": ["...", "..."]}` when it
 * wants him to pick an answer. That line is taken out of the text; a broken one is left as text.
 */
fun parseReply(raw: String): Reply {
    val lines = raw.trimEnd().lines()
    val i = lines.indexOfLast { it.trim().removePrefix("`").startsWith("ASK:") }
    if (i < 0) return Reply(raw.trim(), null)
    val json = lines[i].trim().removePrefix("`").removeSuffix("`").removePrefix("ASK:").trim()
    val ask = runCatching {
        val o = JSONObject(json)
        val arr = o.getJSONArray("options")
        val options = (0 until arr.length()).map { arr.getString(it).trim() }.filter { it.isNotEmpty() }.take(5)
        Ask(o.getString("question").trim(), options)
    }.getOrNull()?.takeIf { it.question.isNotEmpty() && it.options.size >= 2 } ?: return Reply(raw.trim(), null)
    val rest = (lines.take(i) + lines.drop(i + 1)).joinToString("\n").trim()
    return Reply(rest, ask)
}

/** What a tapped option sends back, so Claude knows which question it answers. */
fun Ask.answer(option: String) = "תשובה לשאלה \"$question\": $option"

/** Buttons always offered under Claude's answer, besides typing. */
val QUICK_REPLIES = listOf("רמז נוסף", "לא הבנתי", "תן דוגמה")
