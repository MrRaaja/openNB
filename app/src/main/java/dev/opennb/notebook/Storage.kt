package dev.opennb.notebook

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Where notebooks live once the app has "All files access": readable by Claude Code in Termux. */
val SHARED_ROOT: File
    get() = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), "openNB")

/**
 * "All files access" exists from Android 11. On Android 10 the app never asks for it: notebooks stay in the app's
 * private folder, which Termux cannot read, so the Claude check is not available there.
 */
fun canAskAllFilesAccess(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

fun hasAllFilesAccess(): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()

/** Opens the system screen for "All files access". Does nothing before Android 11, where it does not exist. */
fun openAllFilesSettings(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
    val forThisApp = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}"))
    runCatching { context.startActivity(forThisApp) }
        .recoverCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
}

/**
 * Copies every notebook from the app's private folder [old] to [shared], checks that each file
 * arrived with the same size, and only then renames [old] to notebooks-moved-<date> (kept, not
 * deleted). A notebook whose name already exists in [shared] is copied as "<name>-from-app".
 * Throws if anything does not match; [old] is then left untouched.
 */
fun migrateNotebooks(old: File, shared: File) {
    val items = old.listFiles().orEmpty()
    if (items.isEmpty()) return
    shared.mkdirs()
    val copies = items.map { src ->
        var dest = File(shared, src.name)
        if (dest.exists()) dest = File(shared, src.name + "-from-app")
        src.copyRecursively(dest, overwrite = false)
        src to dest
    }
    for ((src, dest) in copies) {
        for (f in src.walkTopDown().filter { it.isFile }) {
            val copy = File(dest, f.relativeTo(src).path)
            if (!copy.isFile || copy.length() != f.length()) throw IOException("Copy check failed for ${f.name}")
        }
    }
    val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
    if (!old.renameTo(File(old.parentFile, "notebooks-moved-$stamp"))) throw IOException("Could not set aside $old")
}

@Composable
fun StorageScreen(revoked: Boolean, onAllow: () -> Unit, onSkip: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(Theme.p.desk).padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Column(Modifier.widthIn(max = 560.dp)) {
            Text("✨ כדי שקלוד יוכל לבדוק את הדפים", fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(16.dp))
            Text(
                "Claude Code רץ אצלך בטאבלט בתוך Termux, ומחובר לחשבון Claude שלך. כדי שיוכל לקרוא עמוד ולכתוב עליו " +
                    "סימונים, המחברות צריכות לשבת בתיקייה משותפת: Documents/openNB.",
                fontSize = 17.sp,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                "לשם כך האפליקציה צריכה את ההרשאה \"גישה לכל הקבצים\". היא משתמשת בה רק כדי לקרוא ולכתוב " +
                    "בתיקייה Documents/openNB. המחברות הקיימות יועתקו לשם, ויישאר גם עותק בתיקייה הקודמת.",
                fontSize = 17.sp,
            )
            if (revoked) {
                Spacer(Modifier.height(12.dp))
                Text(
                    "ההרשאה בוטלה, ולכן אין גישה למחברות בתיקייה המשותפת. אפשר להחזיר אותה בכפתור למטה.",
                    fontSize = 16.sp,
                    color = Theme.p.danger,
                )
            }
            Spacer(Modifier.height(28.dp))
            Button(onClick = onAllow) {
                Text("פתח הגדרות ואפשר גישה", fontSize = 17.sp)
            }
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onSkip) {
                Text(if (revoked) "המשך עם מחברות פרטיות בלבד" else "לא עכשיו (בלי בדיקה של קלוד)")
            }
        }
    }
}
