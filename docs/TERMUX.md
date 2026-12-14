# Claude Code in Termux (for the "✨ תבדוק לי" button)

The check button runs [Claude Code](https://code.claude.com) on the tablet, in Termux, with your
own Claude account. Nothing is sent anywhere except by Claude Code itself.

Anthropic does not publish an Android build of Claude Code on npm (the `npm install` route ends
with "claude native binary not installed"). So Claude Code runs inside a small Ubuntu in Termux
(`proot-distro`), installed with Anthropic's official installer, and a one-line `claude` command
in Termux starts it.

## One-time setup

Install Termux from F-Droid or GitHub (not Google Play). Then, in Termux:

```bash
termux-setup-storage                       # allow access to shared storage
mkdir -p ~/.termux && echo "allow-external-apps = true" >> ~/.termux/termux.properties && termux-reload-settings
pkg upgrade -y
pkg install -y proot-distro
proot-distro install ubuntu
proot-distro login ubuntu -- bash -c "apt-get update -y && apt-get install -y curl ca-certificates && curl -fsSL https://claude.ai/install.sh | bash"
```

Then create the `claude` command in Termux:

```bash
cat > $PREFIX/bin/claude <<'EOF'
#!/data/data/com.termux/files/usr/bin/bash
# Runs the official Claude Code installed inside proot Ubuntu, in the current folder.
# The notebooks folder is mounted at /opennb: Claude Code refuses paths that go through
# Android's /storage symlinks under proot.
SHARED=/storage/emulated/0/Documents/openNB
dir="$PWD"
case "$dir" in
  /sdcard/Documents/openNB*) dir="/opennb${dir#/sdcard/Documents/openNB}" ;;
  $SHARED*) dir="/opennb${dir#$SHARED}" ;;
esac
exec proot-distro login ubuntu --bind "$SHARED:/opennb" --work-dir "$dir" -- /root/.local/bin/claude "$@"
EOF
chmod +x $PREFIX/bin/claude
claude --version
```

Sign in (once): type `claude`, then `/login`, and follow the link. Then `/exit`.

## In the app

1. Allow "All files access" when the app asks (Android 11 or newer; Android 10 has no such permission, so the check
   does not work there). Notebooks move to `Documents/openNB` (they are
   copied and checked first; the old folder stays as `notebooks-moved-<date>`).
2. Allow "Run commands in Termux" at the first check.
3. ⋮ → "בדיקת חיבור ל-Claude Code" shows what the app sees.

## What happens on a check

- The page is saved and exported to `page-NNNN.png` with a faint numbered grid every 100 page units.
- Termux runs, in the notebook folder:
  `claude -p "…" --output-format json --permission-mode acceptEdits --allowedTools "Read,Write,Edit" --disallowedTools "Bash,WebFetch,WebSearch"`
- `Documents/openNB/CLAUDE.md` tells Claude how to check (Hebrew, course terminology, step by
  step) and to write only `page-NNNN.claude.json`. Edit it to change how Claude checks.
- The app draws the marks, shows the summary, and lets you ask follow-ups (`claude -p --resume`).
- Every run is logged in `Documents/openNB/.opennb/checks.log` (time, seconds, cost).

First measured run on an Android tablet: 24–35 s per check, 19 s per follow-up.
