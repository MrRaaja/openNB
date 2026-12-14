package dev.opennb.notebook

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** What a command run in Termux gave back. */
data class TermuxResult(val stdout: String, val stderr: String, val exitCode: Int, val error: String?)

/**
 * Runs commands in Termux through its RUN_COMMAND service (needs Termux's
 * "allow-external-apps = true" and the com.termux.permission.RUN_COMMAND permission) and hands
 * back the output through a PendingIntent.
 */
object Termux {
    const val PACKAGE = "com.termux"
    const val RUN_PERMISSION = "com.termux.permission.RUN_COMMAND"
    private const val BASH = "/data/data/com.termux/files/usr/bin/bash"
    private const val ACTION_RESULT = "dev.opennb.notebook.TERMUX_RESULT"
    private const val EXTRA_ID = "opennb_id"

    private val ids = AtomicInteger(1)
    private val waiting = ConcurrentHashMap<Int, CompletableDeferred<TermuxResult>>()
    @Volatile private var registered = false

    fun installed(context: Context): Boolean =
        runCatching { context.packageManager.getPackageInfo(PACKAGE, 0) }.isSuccess

    fun mayRun(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, RUN_PERMISSION) == PackageManager.PERMISSION_GRANTED

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val id = intent.getIntExtra(EXTRA_ID, -1)
            val bundle: Bundle? = intent.getBundleExtra("result")
            val result = if (bundle == null) {
                TermuxResult("", "", -1, "Termux did not return a result")
            } else {
                val err = bundle.getInt("err", -1)
                TermuxResult(
                    stdout = bundle.getString("stdout").orEmpty(),
                    stderr = bundle.getString("stderr").orEmpty(),
                    exitCode = bundle.getInt("exitCode", -1),
                    // err is Activity.RESULT_OK (-1) when Termux could run the command.
                    error = if (err == -1) null else (bundle.getString("errmsg") ?: "Termux error $err"),
                )
            }
            waiting.remove(id)?.complete(result)
        }
    }

    private fun ensureReceiver(context: Context) {
        if (registered) return
        synchronized(this) {
            if (registered) return
            ContextCompat.registerReceiver(
                context.applicationContext, receiver, IntentFilter(ACTION_RESULT), ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            registered = true
        }
    }

    /** Starts `bash -c <script> opennb <args...>` in the background; the result arrives later. */
    fun run(context: Context, script: String, args: List<String>, workdir: String?): CompletableDeferred<TermuxResult> {
        ensureReceiver(context)
        val id = ids.getAndIncrement()
        val deferred = CompletableDeferred<TermuxResult>()
        waiting[id] = deferred
        val resultIntent = Intent(ACTION_RESULT).setPackage(context.packageName).putExtra(EXTRA_ID, id)
        val pending = PendingIntent.getBroadcast(
            context, id, resultIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        val intent = Intent("com.termux.RUN_COMMAND")
            .setClassName(PACKAGE, "com.termux.app.RunCommandService")
            .putExtra("com.termux.RUN_COMMAND_PATH", BASH)
            .putExtra("com.termux.RUN_COMMAND_ARGUMENTS", (listOf("-c", script, "opennb") + args).toTypedArray())
            .putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
            .putExtra("com.termux.RUN_COMMAND_PENDING_INTENT", pending)
        if (workdir != null) intent.putExtra("com.termux.RUN_COMMAND_WORKDIR", workdir)
        try {
            context.startService(intent)
        } catch (e: Exception) {
            waiting.remove(id)
            deferred.complete(TermuxResult("", "", -1, e.message ?: e.toString()))
        }
        return deferred
    }

    fun cancelAll(context: Context) {
        run(context, "pkill -f 'claude -p' || true", emptyList(), null)
    }
}

/**
 * The script Termux runs. Passed inline, so it works before Termux can read shared storage.
 * Written with ¤ for the shell's dollar sign, so Kotlin leaves it alone.
 *
 * Around a check it syncs the study repo (~/opennb-study inside the Ubuntu proot), if there is one:
 * before, a quiet `git pull` that brings TUTOR.md and COURSE.md to the shared folder; after, in the
 * background, the lines Claude left in .opennb/study-log.md and .opennb/inbox.md go into
 * progress/<date>.md and inbox/<date>.md, are committed and pushed. Offline or without the repo,
 * both steps do nothing and the lines wait for the next time.
 */
internal val SCRIPT = """
set -u
mode="¤1"
SHARED=/storage/emulated/0/Documents/openNB
study() {
  command -v proot-distro >/dev/null 2>&1 || return 0
  timeout "¤1" proot-distro login ubuntu --bind "¤SHARED:/opennb" -- bash -c "¤2" >/dev/null 2>&1 || true
}
if [ "¤mode" = doctor ]; then
  echo "claude: ¤(command -v claude || echo missing)"
  command -v claude >/dev/null 2>&1 && echo "version: ¤(claude --version 2>&1 | head -n1)"
  echo "node: ¤(node --version 2>/dev/null || echo missing)"
  if [ -n "¤{2:-}" ]; then
    if ls "¤2" >/dev/null 2>&1; then echo "folder: ok"; else echo "folder: no-access"; fi
  fi
  exit 0
fi
nb="¤2"; page="¤3"
cd "¤nb" 2>/dev/null || { echo "OPENNB_ERROR no-access"; exit 2; }
command -v claude >/dev/null 2>&1 || { echo "OPENNB_ERROR claude-missing"; exit 3; }
study 25 'cd ~/opennb-study 2>/dev/null || exit 0
  timeout 15 git pull -q --ff-only
  for f in TUTOR.md COURSE.md; do [ -f "¤f" ] && cp -f "¤f" "/opennb/¤f"; done
  true'
if [ "¤mode" = check ] || [ "¤mode" = part ]; then
  what="בדוק את העמוד ¤page.png"; out="¤page.claude.json"
  if [ "¤mode" = part ]; then
    what="בדוק רק חלק מהעמוד: התמונה ¤page.part.png היא קטע מוגדל מ-¤page, האזור ¤5 (x0,y0,x1,y1 ביחידות עמוד). המספרים על הרשת בתמונה הם יחידות עמוד של הדף כולו. כתוב סימונים רק בתוך האזור, בקואורדינטות של יחידות עמוד, ואל תיגע ב-¤page.claude.json"
    out="¤page.part.json"
  fi
  extra=""; resume=()
  if [ -n "¤{7:-}" ]; then
    extra=" זו בדיקה בתוך סשן השאלה \"¤7\": נוסח השאלה ב-¤8/question.md, וסיכום הסשן עד עכשיו ב-¤8/notes.md (קרא את שניהם). המשך מאיפה שהפסקתם: זכור מה כבר בדקת ואילו רמזים נתת, והסלם רמזים בהדרגה (רמז קטן, אחר כך רמז גדול יותר; פתרון מלא רק אם ביקש במפורש ורק אם זו לא מטלה). בסוף עדכן את ¤8/notes.md (עד 12 שורות): שורה ראשונה בצורה סעיפים: א ✓, ב ✗ ומה חסר, ג — לפי מה שראית, ואחריה איפה נתקע ואילו רמזים כבר קיבל. בשורות ל-study-log כתוב את כותרת השאלה בכותרת."
    [ -n "¤{6:-}" ] && resume=(--resume "¤6")
  fi
  claude -p "¤{resume[@]}" "¤what. לפי ההוראות ב-/opennb/CLAUDE.md (קרא קודם את /opennb/TUTOR.md). שם המחברת: ¤{4:-}.¤extra כתוב את ¤out." \
    --output-format json --permission-mode acceptEdits \
    --allowedTools "Read,Write,Edit" --disallowedTools "Bash,WebFetch,WebSearch"
  status=¤?
elif [ "¤mode" = qstart ]; then
  claude -p "התמונה ¤5/question.png היא שאלה שהמשתמש מתחיל לפתור (מחברת: ¤{4:-}). קרא את /opennb/TUTOR.md. כתוב את ¤5/question.md: בשורה הראשונה # וכותרת קצרה (למשל: מטלה 02 · שאלה 3), ואחריה נוסח השאלה המלא עם הסעיפים (א, ב, ג), ב-Unicode בלי LaTeX. צור גם ¤5/notes.md עם השורה: עוד לא נבדק כלום. אל תפתור ואל תיתן רמזים עכשיו. בהמשך הסשן הזה תבדוק את הפתרונות שלו לשאלה הזו." \
    --output-format json --permission-mode acceptEdits \
    --allowedTools "Read,Write,Edit" --disallowedTools "Bash,WebFetch,WebSearch"
  status=¤?
else
  out_json=¤(claude -p --resume "¤4" "¤5" \
    --output-format json --permission-mode acceptEdits \
    --allowedTools "Read,Write,Edit" --disallowedTools "Bash,WebFetch,WebSearch" 2>"¤{TMPDIR:-/tmp}/opennb-ask.err")
  status=¤?
  if [ ¤status -ne 0 ] && [ -n "¤{6:-}" ] && [ -d "¤6" ]; then
    # Claude no longer has that conversation: start a new one from the saved transcript.
    out_json=¤(claude -p "ממשיכים שיחה קודמת עם המשתמש על דף במחברת (¤page). השיחה השמורה: ¤6/history.jsonl (כל שורה: בדיקה או שאלה ותשובה), ואם יש: נוסח השאלה ב-¤6/question.md וסיכום ב-¤6/notes.md. קרא אותם ואת /opennb/TUTOR.md, והמשך באותו סגנון. ההודעה החדשה שלו: ¤5" \
      --output-format json --permission-mode acceptEdits \
      --allowedTools "Read,Write,Edit" --disallowedTools "Bash,WebFetch,WebSearch")
    status=¤?
  else
    [ ¤status -ne 0 ] && cat "¤{TMPDIR:-/tmp}/opennb-ask.err" >&2
  fi
  printf '%s\n' "¤out_json"
fi
( study 60 'cd ~/opennb-study 2>/dev/null || exit 0
  d=¤(date +%F); mkdir -p progress inbox
  L=/opennb/.opennb/study-log.md; I=/opennb/.opennb/inbox.md
  if [ -s ¤L ]; then cat ¤L >> progress/¤d.md; : > ¤L; fi
  if [ -s ¤I ]; then cat ¤I >> inbox/¤d.md; : > ¤I; fi
  git add progress inbox
  git commit -qm "tablet: ¤(date "+%F %H:%M")" && timeout 30 git push -q
  true' ) </dev/null >/dev/null 2>&1 &
exit ¤status
""".trimIndent().replace('¤', '$')

/** Bumped when the default instructions change; an unedited older copy is then replaced. */
private const val CLAUDE_MD_VERSION = "opennb-claude-md v3"

/** Instructions Claude Code reads from the shared folder (the user may edit them). */
private val CLAUDE_MD = """
<!-- opennb-claude-md v3: נכתב על ידי האפליקציה. אם תערוך את הקובץ, האפליקציה לא תדרוס אותו. -->
# openNB: בדיקת דף מחברת

@/opennb/TUTOR.md
@/opennb/COURSE.md

לפני כל בדיקה קרא את /opennb/TUTOR.md (מי הוא, איך ללמד אותו, הטעויות החוזרות שלו) ואת /opennb/COURSE.md (איפה הספרים).
אם יש סתירה בין הקובץ הזה לבין TUTOR.md בעניין איך ללמד, TUTOR.md קובע. בעניין פורמט הקבצים, הקובץ הזה קובע.

הדף הוא תמונה בשם page-NNNN.png בתיקייה הנוכחית, בכתב היד של המשתמש.

## איך לבדוק
- קרא את הדף בעיון ובדוק כל שלב בנפרד. לפני שאתה מסמן טעות, חשב בעצמך פעמיים, ובדוק שקראת נכון את כתב היד.
- **מטלה להגשה** (שם המחברת או הדף מזכירים מטלה, ממ"ן, "מטלה 01" וכו'): סמן איפה הטעות, כתוב מה סוג הטעות ותן רמז קטן. אל תכתוב את הפתרון המתוקן, לא בהערות ולא בסיכום, אלא אם הוא מבקש בשאלת המשך.
- **דף תרגול** (כל דף אחר): סמן את הטעות הראשונה, הסבר למה, ואפשר לתת את התיקון המלא.
- אם הדף לא ברור לך כמטלה או תרגול, התייחס אליו כמטלה (רמז בלבד) וכתוב שהוא יכול לבקש את הפתרון.
- שלבים נכונים מסמנים בווי ירוק, בלי שבחים מיותרים.
- אם משהו לא קריא, כתוב מה קראת במקום לנחש.

## מה לכתוב
1. הקובץ page-NNNN.claude.json (אותו מספר כמו התמונה), בתיקייה הזו:

       {
         "summary": "סיכום קצר בעברית: מה נכון, איפה הטעות הראשונה, ורמז",
         "marks": [
           {"type": "circle",    "x": 120, "y": 340, "w": 200, "h": 60, "color": "red"},
           {"type": "underline", "x": 120, "y": 400, "w": 300, "color": "red"},
           {"type": "check",     "x": 900, "y": 220, "color": "green"},
           {"type": "note",      "x": 620, "y": 330, "w": 340, "text": "בדוק שוב את R2:\nR2 − 2R1", "color": "red"}
         ]
       }

2. הוסף 2 עד 4 שורות לסוף הקובץ /opennb/.opennb/study-log.md (צור אותו אם אין), בפורמט:

       ### <תאריך ושעה> · <שם המחברת> · עמוד N
       - נבדק: <נושא הדף במילים>
       - טעויות: <סוג הטעות, או "אין">
       - לשים לב: <טעות חוזרת מהרשימה ב-TUTOR.md, אם הופיעה>

3. רק אם יש משהו שהמורה בפרויקט הלימוד צריך לדעת (קושי שחוזר, נושא שלא הבין), הוסף שורה אחת ל-/opennb/.opennb/inbox.md.

אל תשנה שום קובץ אחר. בפרט לא את TUTOR.md, COURSE.md וקבצי המחברת (.ink).

## כתיבת מתמטיקה בהערות
- בלי LaTeX. Unicode בלבד (·, ⁻¹, ≠, ⇒, ℝ).
- בהערה (note), ביטוי מתמטי בשורה נפרדת מהעברית: הפרד בעזרת \n בתוך text.

## קואורדינטות
- יחידות דף: x מ-0 עד 1000 משמאל לימין, y מ-0 עד 1414 מלמעלה למטה.
- בתמונה יש רשת אפורה עדינה עם מספרים כל 100 יחידות (בשוליים העליונים והשמאליים). השתמש בה כדי למקם סימונים במדויק.
- circle: מלבן חוסם (x, y = הפינה השמאלית העליונה; w, h = רוחב וגובה). underline: קו מ-(x, y) באורך w. check: וי ב-(x, y). note: תיבת טקסט, x, y = הפינה השמאלית העליונה, w = רוחב.
- שים הערות (note) בשטח ריק ליד הטעות, לא על הכתב.
- צבעים: red לטעות, green לנכון, blue להערה כללית.

## תשובה
בסוף, ענה בטקסט קצר בעברית (אותו תוכן כמו summary). בשאלות המשך, ענה ישירות על השאלה, ואם צריך עדכן את הקובץ.

## שאלות עם בחירה (במקום שיצטרך להקליד)
המשתמש כותב בעט על טאבלט, והקלדה מעייפת אותו. כשאתה רוצה לכוון אותו (לבדוק שהבין, לשאול מה הצעד הבא, לבחור בין דרכים), שאל שאלה **אחת** עם 2 עד 4 תשובות קצרות לבחירה, בסגנון סוקרטי ובפעימות קצרות, כמו ב-TUTOR.md. האפליקציה מציגה את התשובות ככפתורים, והוא עדיין יכול להקליד תשובה משלו.
- כתוב את השאלה בשורה **האחרונה** של התשובה הטקסטואלית שלך (לא ב-claude.json), כ-JSON בשורה אחת:

      ASK: {"question": "מה יוצא באגף ימין של R2 אחרי R2 − 2R1?", "options": ["3", "4", "7", "לא בטוח"]}

- מתמטיקה ב-Unicode, בלי LaTeX. כל תשובה קצרה (עד כ-40 תווים).
- ערבב את הסדר: התשובה הנכונה לא תמיד ראשונה. מסיחים צריכים להיות טעויות סבירות שלו, לא שטויות.
- כשהוא עונה, תקבל "תשובה לשאלה ...: <מה שבחר>". אם צדק, אשר בקצרה והמשך לצעד הבא (אפשר עם שאלה חדשה). אם טעה: במטלה תן רמז ושאל שוב, בלי לגלות את התשובה. בדף תרגול מותר להסביר.
- הוא יכול גם ללחוץ "רמז נוסף", "לא הבנתי" או "תן דוגמה". "תן דוגמה" במטלה: דוגמה דומה, לא השאלה עצמה.
- לא חייבים לשאול בכל תשובה. שאל כשזה עוזר לו להתקדם, ולכל היותר שאלה אחת בכל פעם.
""".trimIndent()

/**
 * Writes CLAUDE.md into the shared folder if it is missing, or replaces an older copy the app wrote
 * and nobody edited (that copy is kept as CLAUDE.md.old). Never touches TUTOR.md or COURSE.md.
 */
fun ensureClaudeFiles(root: File) {
    val md = File(root, "CLAUDE.md")
    if (!md.exists()) { md.writeText(CLAUDE_MD); return }
    val text = md.readText()
    if (text.contains(CLAUDE_MD_VERSION)) return
    val appWrote = text.trimEnd() == CLAUDE_MD_V1.trimEnd() || text.contains("<!-- opennb-claude-md")
    if (appWrote) {
        File(root, "CLAUDE.md.old").writeText(text)
        md.writeText(CLAUDE_MD)
    }
}

/** The first version of CLAUDE.md, to recognise an unedited copy. */
private val CLAUDE_MD_V1 = """
# openNB: בדיקת דף מחברת

אתה בודק דף עבודה בכתב יד של סטודנט באוניברסיטה.
הדף הוא תמונה בשם page-NNNN.png בתיקייה הנוכחית.

## איך לבדוק
- קרא את הדף בעיון ובדוק כל שלב בנפרד: פעולות שורה, דירוג, חישובי דטרמיננטה, מכפלות מטריצות, פתרון מערכות, תלות ליניארית, בסיסים ומימדים.
- כשיש טעות, ציין בדיוק באיזה שלב ומה הערך הנכון. אל תפתור במקום הסטודנט יותר ממה שצריך כדי להראות את הטעות.
- השתמש במינוח של הקורס בעברית: מטריצה מדורגת, מדורגת קנונית, פעולות שורה אלמנטריות, מרחב הפתרונות, מרחב השורות, דרגה, תלות ליניארית, צירוף ליניארי.
- שלבים נכונים מסמנים בווי ירוק, בקצרה.
- אם משהו לא קריא, אמור זאת במקום לנחש.

## מה לכתוב
כתוב **רק** את הקובץ page-NNNN.claude.json (אותו מספר כמו התמונה), בתיקייה הזו. אל תשנה שום קובץ אחר.

    {
      "summary": "סיכום קצר בעברית: מה נכון, איפה הטעות הראשונה, ומה לתקן",
      "marks": [
        {"type": "circle",    "x": 120, "y": 340, "w": 200, "h": 60, "color": "red"},
        {"type": "underline", "x": 120, "y": 400, "w": 300, "color": "red"},
        {"type": "check",     "x": 900, "y": 220, "color": "green"},
        {"type": "note",      "x": 620, "y": 330, "w": 340, "text": "R2 - 3R1 נותן כאן 0, לא 1", "color": "red"}
      ]
    }

## קואורדינטות
- יחידות דף: x מ-0 עד 1000 משמאל לימין, y מ-0 עד 1414 מלמעלה למטה.
- בתמונה יש רשת אפורה עדינה עם מספרים כל 100 יחידות (בשוליים העליונים והשמאליים). השתמש בה כדי למקם סימונים במדויק.
- circle: מלבן חוסם (x, y = הפינה השמאלית העליונה; w, h = רוחב וגובה). underline: קו מ-(x, y) באורך w. check: וי ב-(x, y). note: תיבת טקסט, x, y = הפינה השמאלית העליונה, w = רוחב.
- שים הערות (note) בשטח ריק ליד הטעות, לא על הכתב.
- צבעים: red לטעות, green לנכון, blue להערה כללית.

## תשובה
בסוף, ענה בטקסט קצר בעברית (אותו תוכן כמו summary). בשאלות המשך, ענה ישירות על השאלה, ואם צריך עדכן את הקובץ.

## שאלות עם בחירה (במקום שיצטרך להקליד)
המשתמש כותב בעט על טאבלט, והקלדה מעייפת אותו. כשאתה רוצה לכוון אותו (לבדוק שהבין, לשאול מה הצעד הבא, לבחור בין דרכים), שאל שאלה **אחת** עם 2 עד 4 תשובות קצרות לבחירה, בסגנון סוקרטי ובפעימות קצרות, כמו ב-TUTOR.md. האפליקציה מציגה את התשובות ככפתורים, והוא עדיין יכול להקליד תשובה משלו.
- כתוב את השאלה בשורה **האחרונה** של התשובה הטקסטואלית שלך (לא ב-claude.json), כ-JSON בשורה אחת:

      ASK: {"question": "מה יוצא באגף ימין של R2 אחרי R2 − 2R1?", "options": ["3", "4", "7", "לא בטוח"]}

- מתמטיקה ב-Unicode, בלי LaTeX. כל תשובה קצרה (עד כ-40 תווים).
- ערבב את הסדר: התשובה הנכונה לא תמיד ראשונה. מסיחים צריכים להיות טעויות סבירות שלו, לא שטויות.
- כשהוא עונה, תקבל "תשובה לשאלה ...: <מה שבחר>". אם צדק, אשר בקצרה והמשך לצעד הבא (אפשר עם שאלה חדשה). אם טעה: במטלה תן רמז ושאל שוב, בלי לגלות את התשובה. בדף תרגול מותר להסביר.
- הוא יכול גם ללחוץ "רמז נוסף", "לא הבנתי" או "תן דוגמה". "תן דוגמה" במטלה: דוגמה דומה, לא השאלה עצמה.
- לא חייבים לשאול בכל תשובה. שאל כשזה עוזר לו להתקדם, ולכל היותר שאלה אחת בכל פעם.
""".trimIndent()

/** The outcome of one run of Claude Code, as the app shows it. */
sealed class CheckOutcome {
    data class Done(val text: String, val sessionId: String?, val costUsd: Double?, val seconds: Double) : CheckOutcome()
    data class Failed(val message: String) : CheckOutcome()
}

/** Turns what Termux returned into a result or a clear Hebrew error. */
fun interpret(result: TermuxResult, seconds: Double): CheckOutcome {
    result.error?.let { err ->
        return CheckOutcome.Failed(
            if (err.contains("allow-external-apps", ignoreCase = true)) {
                "Termux לא מאפשר לאפליקציות אחרות להריץ פקודות. ב-Termux הקלד:\n" +
                    "echo \"allow-external-apps = true\" >> ~/.termux/termux.properties && termux-reload-settings"
            } else {
                "Termux לא הריץ את הבדיקה: $err"
            },
        )
    }
    val out = result.stdout.trim()
    when {
        out.contains("OPENNB_ERROR claude-missing") -> return CheckOutcome.Failed(
            "Claude Code לא מותקן ב-Termux. ההוראות להתקנה נמצאות ב-docs/TERMUX.md של הפרויקט (אובונטו קטנה ב-Termux, ואז המתקין הרשמי).",
        )
        out.contains("OPENNB_ERROR no-access") -> return CheckOutcome.Failed(
            "ל-Termux אין גישה לתיקייה Documents/openNB. ב-Termux הקלד termux-setup-storage ואשר.",
        )
    }
    val json = runCatching { JSONObject(out.substring(out.indexOf('{'))) }.getOrNull()
    val text = json?.optString("result").orEmpty()
    val all = (out + "\n" + result.stderr).lowercase()
    val notLoggedIn = listOf("/login", "not logged in", "invalid api key", "please run", "authentication").any { it in all }
    if (json == null || json.optBoolean("is_error", false) || result.exitCode != 0) {
        return CheckOutcome.Failed(
            if (notLoggedIn) {
                "Claude Code לא מחובר. פתח Termux, הקלד claude ואז /login, והתחבר עם החשבון שלך."
            } else {
                "הבדיקה נכשלה (קוד ${result.exitCode}): " + (text.ifBlank { result.stderr.ifBlank { out } }).take(400)
            },
        )
    }
    return CheckOutcome.Done(
        text = text,
        sessionId = json.optString("session_id").ifBlank { null },
        costUsd = if (json.has("total_cost_usd")) json.optDouble("total_cost_usd") else null,
        seconds = seconds,
    )
}

/** Asks Termux which Claude Code it has and whether it can see [folder]. */
fun runDoctor(context: Context, folder: File) = Termux.run(context, SCRIPT, listOf("doctor", folder.path), null)

private fun PageStore.checkTitle() = title + (sectionName?.let { " · נושא: $it" } ?: "")

/**
 * Checks the whole page, or only [region] of it. With [session], the check continues that question's
 * Claude Code session (resumed when it has one) and keeps its notes.md up to date.
 */
fun runCheck(context: Context, store: PageStore, index: Int, region: Region? = null, session: QuestionSession? = null, sessionDir: String = "") =
    Termux.run(
        context, SCRIPT,
        listOf(
            if (region == null) "check" else "part", store.dir.path, pageName(index), store.checkTitle(),
            region?.arg() ?: "-", session?.claudeSessionId ?: "", session?.title ?: "", sessionDir,
        ),
        store.dir.path,
    )

/** Asks Claude to transcribe the question in <sessionDir>/question.png, starting its session. */
fun runQuestionStart(context: Context, store: PageStore, sessionDir: String) =
    Termux.run(context, SCRIPT, listOf("qstart", store.dir.path, "-", store.checkTitle(), sessionDir), store.dir.path)

/** A follow-up in Claude session [sessionId]; if it is gone, a new one starts from the transcript in [conversationDir]. */
fun runFollowUp(context: Context, store: PageStore, index: Int, sessionId: String, question: String, conversationDir: String = "") =
    Termux.run(context, SCRIPT, listOf("ask", store.dir.path, pageName(index), sessionId, question, conversationDir), store.dir.path)

fun pageName(index: Int) = "page-%04d".format(index + 1)

/** One line per check in <root>/.opennb/checks.log: time, notebook, page, seconds, cost. */
fun logCheck(root: File, store: PageStore, index: Int, kind: String, outcome: CheckOutcome) {
    runCatching {
        val dir = File(root, ".opennb").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val line = when (outcome) {
            is CheckOutcome.Done ->
                "$stamp\t${store.dir.name}\t${pageName(index)}\t$kind\t%.1fs\t%s".format(
                    Locale.US, outcome.seconds, outcome.costUsd?.let { "$%.4f".format(Locale.US, it) } ?: "-",
                )
            is CheckOutcome.Failed -> "$stamp\t${store.dir.name}\t${pageName(index)}\t$kind\tfailed\t${outcome.message.lines().first()}"
        }
        File(dir, "checks.log").appendText(line + "\n")
    }
}

/** The permission the app asks for at the first check. */
const val RUN_COMMAND_PERMISSION = Termux.RUN_PERMISSION
