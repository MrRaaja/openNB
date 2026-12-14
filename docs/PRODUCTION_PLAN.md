# openNB: production plan

Each item is one focused commit. An item is ticked only after it was installed on the
an Android tablet and checked there (screenshot or injected input), unless noted.

## P0: data safety and quality

- [x] Durable page writes: write to a temp file, fsync, then rename; keep the old file if anything fails
- [x] A page that fails to load is never saved over (it stays read-only and the user is told)
- [x] Automatic notebook backup when the app version changes (kept in the app folder, last 5)
- [x] Unit tests: ClaudeLayer parsing (JVM); PageStore round trip (instrumented, run on the tablet)
- [x] CI runs unit tests and lint on every push, not only the build
- [x] Version number shown in the app (overflow menu)

## P1: core notebook UX

- [x] Continuous vertical scroll of A4 pages, fling, pinch zoom 0.4x to 6x
- [x] Pull past the last page or tap "+ עמוד חדש" to add a page
- [x] "page / total" counter at the top left; tap it for page thumbnails and jump
- [x] Icon toolbar: undo/redo, pen, highlighter, eraser, three favourite pens with colour and thickness
- [x] Two-finger tap = undo; S Pen side button = eraser; palm guard for fingers
- [x] Paper type per notebook: grid, lines, blank
- [x] Remember pen presets and the last tool between launches
- [x] Delete / duplicate / reorder pages (thumbnail sheet; deleted pages go to .trash)
- [x] Performance: per-page image cache drawn off the UI thread; lazy page loading
      (keeping only nearby pages' strokes in memory is not done: 100 dense pages use ~250 MB, fine on this tablet)
- [x] Check with 100+ pages (test notebook 'מחברת 2', 100 copies of a dense page): opens at once
      (was ~10 s); very fast fling ~23 ms/frame, ~5% janky frames, limited by the tablet's GPU

## P2: library

- [x] Home screen with several notebooks: cover grid, create, rename, delete (to .trash)
- [x] Notebooks in a shared folder (Documents/openNB) that Termux can read and write
      ('All files access', Hebrew explainer screen, private fallback; migration copied 111/111 files
      MD5-identical on the tablet, old folder kept as notebooks-moved-<date>)
- [x] Export a notebook to PDF (Download/openNB, A4, ~150 dpi pages)
- [x] Import a PDF (for example assignment questions) as pages to write on (PdfRenderer; checked by
      exporting a notebook and importing that PDF back)

## P3: Claude Code integration

- [x] Guide: docs/TERMUX.md (no Android build on npm, so the official installer runs in proot Ubuntu;
      a `claude` command in Termux starts it with Documents/openNB mounted at /opennb)
- [x] "✨ תבדוק לי" runs `claude -p` through Termux's RUN_COMMAND intent on the exported page PNG
- [x] CLAUDE.md in Documents/openNB: Hebrew, course terminology, output = page-NNNN.claude.json schema
- [x] Progress pill with timer and cancel (checked: cancel stops the Claude process); Hebrew errors
- [x] Side panel with Claude's summary and follow-up questions (`--resume`)
- [x] PNG export with a faint numbered grid every 100 units
- [x] Log seconds and cost per check in Documents/openNB/.opennb/checks.log
- [x] End-to-end test: a page with a planted row-reduction mistake (11 − 2·4 written as 4).
      Claude circled the wrong entry, ticked the correct steps, underlined the final answer and
      explained in Hebrew; 24–35 s and $0.08–0.32 per check, 19 s per follow-up
- [x] Mixed Hebrew + math in notes: a paragraph with Hebrew is laid out right to left (fixed in P4)

## P4: editing

- [x] Thickness: a visible button in the toolbar, four quick sizes, a sample line and the slider
- [x] Lasso: select, move, resize (corner handle), delete, copy, recolour; every change is one undo
- [x] Shape snapping: draw and hold still ~0.5 s → clean line, arrow, circle, ellipse, rectangle,
      triangle or polygon; optional "auto shapes" without the hold (big, clear shapes only)
- [x] Handwriting smoothing (⋮ menu: off / gentle / strong; gentle by default) and straightening of
      nearly straight lines
- [x] "✨ ייפוי" on a lasso selection: clean shapes, smoothing, and levelling a slanted line
- [x] Typed text box (Hebrew runs left from the tap); in PDF export and in the PNG Claude checks
- [ ] Text boxes are not in undo and the lasso does not move them yet
- [ ] Later: "convert to typed math" of a selection with Claude

## P5: release polish

- [x] Own look, "Moonlight": night-blue chrome with faint stars, ivory paper, moon-glow on the active tool, crescent check button that breathes while Claude works, silver reveal of Claude's marks, engraved notebook covers, app icon and splash. All colours in Theme.kt; two other palettes (violet, brass) in ⋮ → ערכת עיצוב
- [ ] Settings screen, onboarding
- [ ] Hebrew and English strings
- [ ] Local crash log the user can send
- [ ] R8-minified release build
- [ ] Release signing with a key kept outside the repo (CI secret); today every build uses its machine's debug key
- [ ] README with screenshots

## Open questions

- Pen presets: three is enough, or more?
