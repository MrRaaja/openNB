# Getting started

> [!NOTE]
> The interface is in Hebrew today (English is on the [roadmap](PRODUCTION_PLAN.md)). Below, each button's Hebrew
> label is followed by its meaning in English. Most of the notebook controls are icons.

## 1. Install

openNB needs Android 10 or newer and works best on a tablet with a stylus. The Claude check needs Android 11 or
newer (see step 3).

1. Get the APK. Every push builds one in GitHub Actions: open the **Actions** tab, then the latest successful run,
   and download the `opennb-apk` artifact (GitHub asks you to sign in for this). Unzip it. You can also build it
   yourself; see [Build](../README.md#build).
2. Copy the APK to the tablet and open it. Android asks you to allow installs from that app (your browser or file
   manager) once.
3. Start openNB. On Android 11 or newer it asks for **All files access**: allow it if you want the Claude check.
   Notebooks then live as plain files in `Documents/openNB`, where Termux can read them. If you skip it, notebooks
   stay in the app's private folder and the check button asks again. Android 10 has no such permission and is never
   asked: notebooks stay private, writing, PDFs and export work the same, and the Claude check is not available.

Each build is signed with the key of the machine that built it, so a newer APK from a different machine does not
install over the old one. Export your notebooks to PDF, uninstall, then install the new one.

## 2. Your first notebook

On the first start the app creates a notebook called **המחברת שלי** (My notebook) and opens its first page, so you
can start writing straight away. After that it reopens the notebook you used last. The four-squares button at the
top left leads to the library, **המחברות שלי** (My notebooks), where **מחברת חדשה** (New notebook) adds another one.

- Write with the stylus. One finger scrolls, two fingers pinch-zoom (0.4x to 6x), and your palm is ignored.
- Pages are A4, in one continuous vertical scroll. Pull past the last page, or tap **+ עמוד חדש** (+ New page),
  for another one.
- The page counter in the corner (`1 / 1`) opens thumbnails: jump to a page, move it, duplicate it or delete it.
- Every stroke is saved as you write. There is no save button.
- The tabs above the page are topics, each with its own pages. The first one is called **עמודים** (Pages), and
  **+ נושא** (+ Topic) adds another.

![A demo page written with the pen](screenshots/page-handwriting.png)

## 3. Pen tools

![The toolbar](screenshots/toolbar.png)

From left to right:

| Icon | What it does |
|---|---|
| Four squares | Back to the library |
| Curved arrows | Undo and redo (a two-finger tap also undoes) |
| Pen | Write |
| Marker | Highlighter |
| Eraser | Erase strokes. The S Pen side button also erases. |
| Dotted box | Lasso: select strokes, then drag to move or resize them, or duplicate (**שכפל**) or delete (**מחק**) them |
| Tт | Text box |
| Three circles | Your three favourite pens. Tap one to switch. |
| Lines | Colour and thickness of the current pen or highlighter |
| Eye | Show or hide Claude's marks (it appears once a page has them) |
| ⋮ | More: paper type (**משבצות** grid, **שורות** lined, **חלק** blank), PDF import and export, Claude tools |

![Blue pen and highlighter](screenshots/page-highlighter.png)

## 4. PDFs

- **Write on a PDF.** In the library, **ייבוא PDF** (Import PDF) makes a new notebook, named after the file, with one
  page per PDF page, and you write on top. Inside a notebook, ⋮ → **הוספת עמודים מקובץ PDF** (Add pages from a PDF file) adds the
  pages to the current notebook. Import only PDFs you trust: Claude reads them during a check (see
  [Security notes](../README.md#security-notes)).
- **Export.** ⋮ → **ייצוא המחברת ל-PDF** (Export the notebook to PDF) writes the whole notebook, ink included, to
  `Download/openNB` on the tablet.

![A demo worksheet PDF with handwriting on it](screenshots/page-pdf-with-ink.png)

## 5. The Claude check

The **תבדוק לי** (Check this for me) button at the top right runs Claude Code on the tablet, in Termux, under your
own Claude account. Set it up once by following [TERMUX.md](TERMUX.md), then try ⋮ →
**בדיקת חיבור ל-Claude Code** (Claude Code connection check).

On a check, the app saves the page as an image, Claude Code reads it with the instructions in
`Documents/openNB/CLAUDE.md`, and the app draws Claude's circles, underlines, ticks and notes on their own layer over
your ink. The eye icon hides them. ⋮ also clears Claude's notes from a page, or brings them back. The built-in
instructions are in Hebrew. Edit `CLAUDE.md` to change how Claude checks, or the language it answers in.

![Claude's marks on a demo page](screenshots/page-claude-marks.png)

*For this screenshot, the check was run on a computer, not on the tablet: Claude Code read the demo page image with
an English instruction file, and the marks it wrote were loaded into the app. On a tablet the same check runs in
Termux.*

To check only part of a page, select it with the lasso and tap **בדוק את זה** (Check this).
