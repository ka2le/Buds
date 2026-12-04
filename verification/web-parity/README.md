# Buds website parity verification

This directory belongs only to the 4 December 2026 Android-to-web matching task. Android source files are read-only. No synthetic content is bundled in the website.

- `preview.py`: static `/Buds/` preview plus original synthetic feeds/audio/art on **127.0.0.1:58146**. `/before/` serves the clean publication checkout, so retain that checkout at the comparison commit while collecting before captures.
- `check.cjs`: fresh isolated Playwright context; ordinary changed flows, real fullscreen transitions, backup file round trip, state through resize/reload. Requires `npm install --prefix verification/web-parity playwright` and its Chromium runtime.
- `edge-check.cjs`: actual primary offline download/play plus explicit simulated unsupported/denied fullscreen and failed-feed recovery at 360px. These failure simulations are not successful fullscreen evidence.
- `before.cjs`: before-correction screenshots. Do not rerun against altered publication source or overwrite historical captures.
- `native-build.gradle`: routes APK build output into this directory. Use existing JDK 21, the normal Gradle wrapper, `-I verification/web-parity/native-build.gradle :app:assembleDebug`. No native code changes.
- `capture-lease.ps1`: acquires the common **FileStream/FileShare.None** lease before booting the task-owned AVD/serial **BudsWebParity / emulator-5586**. It owns the lease through emulator shutdown. `CAPTURE_BUSY` means wait and do independent work, never delete the lock or operate another serial. The named stop event `Local\BudsWebParityCaptureStop` releases the owning process through its `finally` block. Profile/log/build output are local only.
- `android.py`: all ADB operations are fixed to **emulator-5586**. `screen`, `tap LABEL`, `type VALUE`, `shot NAME`; `adb shell ...` passes arguments to that serial. `shot` refuses to overwrite an original image.

Durable original PNGs, inventory and provenance: **[E:/Codex/App UI Reference/buds/README.md](<E:/Codex/App UI Reference/buds/README.md>)**. Website handoff: `web/PARITY.md`.

The before implementation is preserved by Git commit `f932e0fa290eb882a1ce0aa2938524535318075b` in the clean publication checkout `E:/Codex/Buds-web-publish`, branch `codex/buds-web-parity`. Only owned web/docs/verification text files are candidates for publication; never add native build outputs, AVDs, browser profiles, diagnostic dumps, personal data or APKs.
