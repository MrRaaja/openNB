package dev.opennb.notebook

import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

/**
 * A question the user is working on ("📌 זו השאלה שאני פותר"). Checks made while it is active resume
 * the same Claude Code session, so Claude remembers the question, what it already checked and which
 * hints it gave. Kept in <notebook>/.sessions/<id>/: session.json, question.png (the crop),
 * question.md (Claude's transcription, first line "# <title>") and notes.md (Claude's running summary).
 */
data class QuestionSession(
    val id: String,
    val title: String,
    val sectionDir: String,
    val page: Int,
    val region: Region,
    val claudeSessionId: String? = null,
    val checks: Int = 0,
    val created: Long = 0L,
    val updated: Long = 0L,
    /** A plain check made with no 📌 question: kept so its conversation can be reopened and continued. */
    val adhoc: Boolean = false,
) {
    fun toJson(): String = JSONObject()
        .put("id", id).put("title", title).put("sectionDir", sectionDir).put("page", page)
        .put("region", region.arg()).put("claudeSessionId", claudeSessionId ?: JSONObject.NULL)
        .put("checks", checks).put("created", created).put("updated", updated).put("adhoc", adhoc)
        .toString(2)

    companion object {
        /** After this many checks the next one starts a fresh Claude session from notes.md, to keep it short. */
        const val MAX_CHECKS_PER_CLAUDE_SESSION = 8

        fun fromJson(text: String): QuestionSession? = runCatching {
            val j = JSONObject(text)
            QuestionSession(
                id = j.getString("id"),
                title = j.optString("title", ""),
                sectionDir = j.optString("sectionDir", "."),
                page = j.optInt("page", 0),
                region = Region.parse(j.optString("region", "")) ?: Region(0f, 0f, PAGE_W, PAGE_H),
                claudeSessionId = if (j.isNull("claudeSessionId")) null else j.optString("claudeSessionId").ifBlank { null },
                checks = j.optInt("checks", 0),
                created = j.optLong("created", 0L),
                updated = j.optLong("updated", 0L),
                adhoc = j.optBoolean("adhoc", false),
            )
        }.getOrNull()
    }
}

class QuestionSessions(val root: File) {
    val base get() = File(root, ".sessions")

    fun dir(id: String) = File(base, id)

    fun list(): List<QuestionSession> =
        base.listFiles { f -> f.isDirectory }.orEmpty()
            .mapNotNull { d -> File(d, "session.json").takeIf { it.exists() }?.let { QuestionSession.fromJson(it.readText()) } }
            .sortedByDescending { it.updated }

    fun load(id: String): QuestionSession? =
        File(dir(id), "session.json").takeIf { it.exists() }?.let { QuestionSession.fromJson(it.readText()) }

    fun save(s: QuestionSession) {
        val d = dir(s.id).apply { mkdirs() }
        val tmp = File(d, "session.json.tmp")
        tmp.writeText(s.toJson())
        // Files.move replaces an existing session.json on every platform (File.renameTo does not on Windows).
        val target = File(d, "session.json").toPath()
        try {
            try {
                Files.move(tmp.toPath(), target, REPLACE_EXISTING, ATOMIC_MOVE)
            } catch (e: AtomicMoveNotSupportedException) {
                Files.move(tmp.toPath(), target, REPLACE_EXISTING)
            }
        } catch (e: IOException) {
            throw IOException("Could not save the session", e)
        }
    }

    fun create(sectionDir: String, page: Int, region: Region, now: Long = System.currentTimeMillis()): QuestionSession {
        val s = QuestionSession("q-$now", "שאלה חדשה", sectionDir, page, region, created = now, updated = now)
        save(s)
        return s
    }

    /** A conversation for a check made without a 📌 question (not made active). */
    fun createAdhoc(sectionDir: String, page: Int, region: Region?, title: String, now: Long = System.currentTimeMillis()): QuestionSession {
        val s = QuestionSession("c-$now", title, sectionDir, page, region ?: Region(0f, 0f, PAGE_W, PAGE_H), created = now, updated = now, adhoc = true)
        save(s)
        return s
    }

    /** The question as Claude wrote it, or "" if it has not yet. */
    fun questionText(id: String) = File(dir(id), "question.md").takeIf { it.exists() }?.readText().orEmpty()

    /** Reads the title from question.md ("# מטלה 02 · שאלה 3"). */
    fun titleFromQuestion(id: String): String? =
        questionText(id).lineSequence().firstOrNull { it.startsWith("#") }?.trimStart('#', ' ')?.trim()?.ifBlank { null }

    /** The session's folder as seen from [storeDir] (where Claude runs), e.g. ../.sessions/q-1. */
    fun relativeDir(id: String, storeDir: File): String =
        if (storeDir.canonicalPath == root.canonicalPath) ".sessions/$id" else "../.sessions/$id"

    /** Claude's running notes on the question (parts done, where he got stuck, hints given). */
    fun notes(id: String) = File(dir(id), "notes.md").takeIf { it.exists() }?.readText()?.trim().orEmpty()

    fun questionImage(id: String) = File(dir(id), "question.png")

    /** Adds one step of the conversation to history.jsonl. */
    fun addHistory(id: String, entry: HistoryEntry) {
        File(dir(id), "history.jsonl").appendText(entry.toJson() + "\n")
    }

    /** The conversation so far, oldest first; unreadable lines are skipped. */
    fun history(id: String): List<HistoryEntry> =
        File(dir(id), "history.jsonl").takeIf { it.exists() }?.readLines().orEmpty().mapNotNull { HistoryEntry.fromJson(it) }
}

/**
 * One step of a question's conversation: a check ("check" or "part", with [image] the checked part)
 * or a follow-up ("ask", with [question] what he asked). [text] is Claude's answer.
 */
data class HistoryEntry(
    val time: Long,
    val kind: String,
    val page: Int,
    val text: String,
    val question: String? = null,
    val image: String? = null,
) {
    fun toJson(): String = JSONObject()
        .put("time", time).put("kind", kind).put("page", page).put("text", text)
        .apply { question?.let { put("question", it) }; image?.let { put("image", it) } }
        .toString()

    companion object {
        fun fromJson(line: String): HistoryEntry? = runCatching {
            val o = JSONObject(line)
            HistoryEntry(
                time = o.getLong("time"),
                kind = o.getString("kind"),
                page = o.optInt("page", 0),
                text = o.optString("text"),
                question = o.optString("question").ifBlank { null },
                image = o.optString("image").ifBlank { null },
            )
        }.getOrNull()
    }
}
