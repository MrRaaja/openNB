package dev.opennb.notebook

import android.content.Context
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.content.pm.PackageInfoCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private var startedWithAllFiles = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("opennb", Context.MODE_PRIVATE)
        Theme.p = Theme.byId(prefs.getString("theme", null))
        val privateRoot = getExternalFilesDir(null) ?: filesDir
        val privateNotebooks = File(privateRoot, "notebooks")
        val info = packageManager.getPackageInfo(packageName, 0)
        val version = PackageInfoCompat.getLongVersionCode(info)
        val versionLabel = "openNB ${info.versionName} ($version)"

        startedWithAllFiles = hasAllFilesAccess()
        val wantsShared = prefs.getString("storage", null) == "shared"
        val skipped = prefs.getString("storage", null) == "private"

        if (!startedWithAllFiles && !skipped && canAskAllFilesAccess()) {
            // Ask once (or again, if the permission was taken back after moving to Documents). Android 10 skips this.
            setContent {
                MaterialTheme(colorScheme = Theme.scheme()) {
                    StorageScreen(
                        revoked = wantsShared,
                        onAllow = { openAllFilesSettings(this) },
                        onSkip = {
                            prefs.edit().putString("storage", "private").apply()
                            recreate()
                        },
                    )
                }
            }
            return
        }

        var root = privateNotebooks
        var shared = false
        if (startedWithAllFiles) {
            try {
                migrateNotebooks(privateNotebooks, SHARED_ROOT)
                SHARED_ROOT.mkdirs()
                ensureClaudeFiles(SHARED_ROOT)
                prefs.edit().putString("storage", "shared").apply()
                root = SHARED_ROOT
                shared = true
            } catch (e: Exception) {
                Toast.makeText(this, "העברת המחברות ל-Documents/openNB נכשלה: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
        backupOnUpdate(this, root, File(privateRoot, "backups"), version)

        val library = Library(root)
        // First run: start a notebook so the app opens straight onto a page.
        if (library.notebooks().isEmpty()) library.create("המחברת שלי")

        setContent {
            MaterialTheme(colorScheme = Theme.scheme()) {
                // The open notebook's folder name, or null for the library. Opens the last one used.
                var open by rememberSaveable {
                    mutableStateOf(
                        prefs.getString("lastNotebook", null)?.takeIf { library.open(it) != null }
                            ?: library.notebooks().firstOrNull()?.dir?.name,
                    )
                }
                val store = remember(open) { open?.let { library.open(it) } }
                if (store == null) {
                    LibraryScreen(
                        library,
                        onOpen = { nb ->
                            nb.lastOpened = System.currentTimeMillis()
                            prefs.edit().putString("lastNotebook", nb.dir.name).apply()
                            open = nb.dir.name
                        },
                        onExit = { finish() },
                    )
                } else {
                    key(open) {
                        SectionedNotebook(store.dir) { section, others, bar ->
                            NotebookScreen(
                                section,
                                versionLabel = versionLabel,
                                sharedRoot = if (shared) root else null,
                                onLibrary = { open = null },
                                sectionBar = bar,
                                moveTargets = others,
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Coming back from the settings screen with "All files access" just granted (or removed).
        if (hasAllFilesAccess() != startedWithAllFiles) {
            if (hasAllFilesAccess()) getSharedPreferences("opennb", Context.MODE_PRIVATE).edit().remove("storage").apply()
            recreate()
        }
    }
}

/**
 * Copies all notebooks to backups/<date>-from-v<old> the first time a new app version starts,
 * and keeps the newest [keep] backups.
 */
internal fun backupOnUpdate(context: Context, notebooks: File, backups: File, version: Long, keep: Int = 5) {
    val prefs = context.getSharedPreferences("opennb", Context.MODE_PRIVATE)
    val last = prefs.getLong("lastVersion", -1L)
    if (last == version) return
    runCatching {
        if (notebooks.exists() && (notebooks.walk().any { it.isFile })) {
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            notebooks.copyRecursively(File(backups, "$stamp-from-v$last"), overwrite = false)
            backups.listFiles()?.sortedByDescending { it.name }?.drop(keep)?.forEach { it.deleteRecursively() }
        }
    }
    prefs.edit().putLong("lastVersion", version).apply()
}
