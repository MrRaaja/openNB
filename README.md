# openNB

**open NoteBook**: a handwriting notebook for Android tablets with a built-in **"check this for me"** button.
Write with your stylus on A4 pages, press the button, and [Claude Code](https://code.claude.com) reviews the page and
draws its feedback on a separate layer on top of your ink.

<p>
  <img src="docs/screenshots/page-handwriting.png" width="360" alt="A demo page written with a stylus">
  <img src="docs/screenshots/page-claude-marks.png" width="360" alt="The same page with Claude's circle, note, underline and ticks">
</p>

*Demo page. For the right-hand screenshot the check was run on a computer with an English instruction file, and
Claude's marks were loaded into the app; on a tablet it runs in Termux.*

New here? [docs/TUTORIAL.md](docs/TUTORIAL.md) covers installing, your first notebook, the pen tools, PDFs and
the Claude check; [docs/TERMUX.md](docs/TERMUX.md) sets up Claude Code on the tablet.

> Status: early, in daily use on an Android tablet. The interface and the prompts sent to Claude are in
> Hebrew today; English strings are on the [roadmap](docs/PRODUCTION_PLAN.md). Pull requests are welcome.

## What it does

- A4 pages in one continuous vertical scroll; pull past the end or tap "+ עמוד חדש" for a new page
- Pinch zoom (0.4x to 6x), fling; one finger scrolls, the stylus writes (palm rejection)
- Pen, highlighter, eraser; the S Pen side button erases; three favourite pens with colour and thickness
- Undo / redo, two-finger tap = undo; autosave of every stroke (written safely, never over a page that failed to load)
- Page counter with thumbnails: jump, move, duplicate, delete pages
- Grid, lined or blank paper
- Library of notebooks; import a PDF to write on; export a notebook to PDF
- Claude annotation layer (`page-NNNN.claude.json`) drawn on top of your ink, can be hidden
- "Check me" runs Claude Code in Termux, signed in with your own Claude account ([setup](docs/TERMUX.md));
  needs Android 11 or newer (the app itself runs on Android 10)
- Planned: notebooks folder shared with Termux for every user, settings and onboarding, English UI

## How the Claude layer works

Each page lives in its own files:

| File | Written by | What |
|---|---|---|
| `page-0001.ink` | the app | your strokes |
| `page-0001.png` | the app | image of the page that Claude looks at |
| `page-0001.claude.json` | Claude Code | marks and notes Claude adds |
| `page-0001.bg.png` | the app | imported PDF page under the ink (optional) |

Coordinates are page units: `x` 0..1000 left to right, `y` 0..1414 top to bottom (A4 ratio).
See `Annotations.kt` for the format.

Nothing leaves the tablet except what Claude Code itself sends, under your own account.

## Security notes

- **What Claude can touch.** A check runs Claude Code in Termux, in the notebook's folder, with only the Read, Write
  and Edit tools allowed (Bash, WebFetch and WebSearch are blocked) and edits accepted without asking. Claude reads
  the page image of your handwriting, any imported PDF page under it, and the instructions in `Documents/openNB`
  (`CLAUDE.md`, plus `TUTOR.md` and `COURSE.md` if you use the study repo below), and writes its annotation files.
  Page images and your follow-up questions go to Claude under your own account.
- **Import only PDFs you trust.** Text inside an imported PDF is read by Claude like everything else on the page, so a
  crafted PDF could try to steer what Claude writes in the notebook folder.
- **Where notebooks live.** Notebooks are plain files in shared storage (`Documents/openNB`), which is why the app asks
  for all-files access (`MANAGE_EXTERNAL_STORAGE`): Termux has to read them. Other apps with storage access, and any
  backup or sync tool that copies `Documents`, can read them too. `android:allowBackup="true"` additionally lets
  Android back up the app's own private data (settings). Keep that in mind before writing anything sensitive.

## Optional study repo

If a git repository exists at `~/opennb-study` inside Termux's Ubuntu (`proot-distro`), each check syncs it. If the
folder does not exist, or there is no network, both steps quietly do nothing.

- **Before the check:** `git pull --ff-only` (15-second limit), then `TUTOR.md` and `COURSE.md` are copied from the
  repo into `Documents/openNB` so Claude can follow them.
- **After the check, in the background:** the lines Claude left in `.opennb/study-log.md` and `.opennb/inbox.md` are
  appended to `progress/<date>.md` and `inbox/<date>.md` in the repo, then committed ("tablet: <date time>") and
  pushed (30-second limit). Only those two folders are added. No page images, ink or PDFs are pushed.

Use a private repository if those notes are personal. The sync is in `ClaudeCheck.kt` (`SCRIPT`).

## Build

Every push runs the unit tests and lint and builds a release APK in GitHub Actions
(Actions tab → latest run → `opennb-apk`). The run also uploads `opennb-device-tests` for the on-device tests:

    adb install -r app-debug.apk && adb install -r app-debug-androidTest.apk
    adb shell am instrument -w dev.opennb.notebook.test/androidx.test.runner.AndroidJUnitRunner

Locally: `./gradlew testReleaseUnitTest assembleRelease` with the Android SDK installed.

**Signing.** No signing key is stored in this repository. Each build is signed with the debug key of the machine that
builds it, so an APK from CI will not install over one built on your laptop (or over an earlier CI build).
Uninstall first, and export your notebooks to PDF before you switch.

Built with Kotlin, Jetpack Compose and [androidx.ink](https://developer.android.com/jetpack/androidx/releases/ink).

## License

[MIT](LICENSE). Keep the copyright notice and the license text in copies and forks.
