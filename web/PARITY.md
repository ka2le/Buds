# Buds Android-to-web matching — 4 December 2026

## Scope and comparison point

Focused correction of the existing static GitHub Pages player. Website comparison commit: `f932e0fa290eb882a1ce0aa2938524535318075b`. The clean publication checkout is `E:/Codex/Buds-web-publish`; development remains in `E:/Codex/Podcast app/web`. The Android working tree contains unrelated ongoing changes and is read-only for this task.

The current Android UI and working callers in `Ui.kt`, `Theme.kt`, `Player.kt`, `Settings.kt`, `PlaybackGroups.kt` and `BudsStatus.kt` define the flow. Current native captures are complete and indexed below. The first independent alignment pass used callers and rendered web; its follow-up uses the settled current Android originals before the separate cleanup pass.

## Implemented corrections

- One Settings fullscreen action, with actual browser state reflected after entry, exit and browser exit. It retains drafts, selection, scroll and playback state. No new fullscreen toolbar or floating button.
- Native top bar/inline RSS entry with one Add/Close control, repeated-entry focus and meaningful local host-error recovery. Beans, faders, pod shapes and palette use the existing Android geometry.
- Cover library without web dashboard navigation, Continue listening framing or group arrangement controls. Cover order is independent of playback group order. Downloaded episodes stay beneath the covers.
- Native episode hierarchy: artwork, title/preview, age/duration and download/play plus contextual options. Stream now is contextual; played changes have local Undo. Selection, range actions and the eye filter sit in the native locations; settings retain selection and browsing context.
- General and per-podcast Settings share the native side layer, immediate speed/order controls and Use default recovery. Playback groups use their own ordered rows within Settings, including grouping, separation and priority changes.
- Full player contains collapse, speed and episode settings in its own top bar; episode art/notes, listening-time sleep choices, skips and seeking remain together. Mini player remains at the bottom while browsing.
- Existing browser-only queue/history and backup access are retained under Settings → Browser library. Existing IndexedDB name/schema, data, imports/exports and streaming/continuation logic are preserved.

## Checks

The owner uses only fresh isolated Playwright Chromium contexts, never the user's browser. Preview serves `/Buds/` on task-owned port 58146. Synthetic feeds are verification-only and are not deployed or automatically subscribed.

`verification/web-parity/check.cjs` exercises repeated additions, selection surviving Settings, played Undo, real audio playback of the synthetic tone, speed, sleep choices, actual fullscreen entry/exit/browser exit, group persistence, portable backup export/import and drafts across fullscreen/resize/reload. The checks passed before independent alignment/cleanup; final owner check is recorded after those passes.

Syntax checks and the four existing model contract tests pass. A fresh Android debug APK built successfully with JDK 21 into `verification/web-parity/native-build` without changing native sources or replacing another task's build outputs.

## Current Android comparison

Actual task-owned emulator **BudsWebParity / emulator-5586**, Android16/API36 x86_64,1080×2400 at420dpi,font scale1.0,dark theme. APK `1.0.0` code2; SHA-256 `91ac5dc4ac2feeed92990f30eed1438aab97afef34e967fed6d59c45c14037cc`. The shared FileStream lease covered boot through shutdown and is released. An initial System UI startup stall was dismissed with Wait and preserved as a diagnostic; settled app captures followed.

Synthetic Field Notes and Between the Pages were added through the actual native RSS field. Observed selection retention through Settings, Stream now/pause/mini/full player,1.05× speed,5minute timer/Off, group creation independent of cover order, Mark played→Undo, primary native Download and persisted paused selection/downloads after force-stop/relaunch.

The rendered comparison exposed smaller web player controls/cover and overly narrow episode text that source-only review missed. The alignment follow-up corrects those native measurements and uses the actual locally packaged Roboto font. Native general Settings leaves the mini player visible; tapping it expands the player underneath the retained Settings layer. Player Settings spans the screen. These relationships are retained, despite being easy to erase in a generic cleanup.

Preferred original links: [library](<E:/Codex/App UI Reference/buds/2026-12-04-parity-v1/android/library-final-paused.png>), [full player](<E:/Codex/App UI Reference/buds/2026-12-04-parity-v1/android/full-player.png>), [podcast settings](<E:/Codex/App UI Reference/buds/2026-12-04-parity-v1/android/podcast-settings-settled.png>), [groups](<E:/Codex/App UI Reference/buds/2026-12-04-parity-v1/android/playback-groups-grouped.png>). Original PNGs are full resolution; transition/diagnostic images are identified separately in the inventory.

## Durable references

Local reference index: [E:/Codex/App UI Reference/buds/README.md](<E:/Codex/App UI Reference/buds/README.md>). Dated original native/web PNGs and a source/APK hash manifest live beneath that directory. The inventory distinguishes Android truth from web comparisons and includes reproduction/provenance and portfolio reuse notes.

## Platform limits

Static Pages calls feed/media hosts directly. Host CORS, mixed-content, codec, storage and browser suspension limits remain. Native output routing, headset/One Breath integrations, automatic downloads/finished-file cleanup and Android background jobs stay outside browser scope. The native beans output action has no simulated browser device picker; use the device's output controls. Browser queue/history are retained extensions of the already implemented scope. No automatic phone synchronization or new authentication/backend is claimed.

## Independent passes and publication

- **Alignment**: new bounded `align_buds` agent inspected native working callers and the rendered web, then completed a follow-up against the settled current Android captures. Implemented selection/Back/bulk contracts, native row/player geometry, local Roboto, control glyphs, independent group placement and the observed Settings/mini-player behavior. Report: `verification/web-parity/alignment.md`. Measured web412×860: hero356, Play121.59, inner skip70.52, seek48 and bottom246.59 pixels. Real playback, local font load, fullscreen and short-landscape continuity passed its focused fresh-context check.
- **Cleanup**: different new bounded `cleanup_buds` agent inspected current native originals/callers and the rendered website. Implemented viewport-contained contextual menus, native selection/listening divider, Downloaded chevron, description tap-collapse, unclipped tooltips and removed hidden Done. It also fixed the confirmed long-feed return bug:105 revealed rows and exact scroll9114 now survive Settings/library/another-feed navigation. Report: `verification/web-parity/cleanup.md`.
- **Owner final check**: native/web screenshots inspected, full changed-flow pass completed. Actual fullscreen entry, action exit and browser-state exit; repeated Add/focus; selection/Settings; speed/timer; groups; played Undo; portable backup export/import; resize/drafts/reload all passed. Four model and five browser feed contracts passed.
- **Owner follow-up fixes**: actual Chromium touch events exposed stale gesture-click suppression; the next pointer interaction now clears it, preserving immediate Undo. Immediate offline reload exposed delayed selected-episode/route saving; those transitions now enqueue persistence immediately. Feed text normalization/rendering preserves native paragraph breaks instead of joining adjacent words. Relevant focused checks passed after these fixes.
- **Offline/recovery**: disconnected shell reload, local Roboto and stored blob playback passed. Unsupported/denied fullscreen and failed feed recovery passed explicit failure fixtures at360px. No browser security settings changed.
- **Scope**: no native source/model/store changes or new backend. Native finger dragging and physical-device behavior remain unverified. Only owned website/workflow/reference handoff and scoped verification text are publication candidates; unrelated dirty Android changes are untouched.

## Published and verified

Published at **https://ka2le.github.io/Buds/** from commit `867fe0bca03d0c0fb36bfc9f5619b1c42e1958ab`. Existing GitHub Actions Pages run [47318483711](https://github.com/ka2le/Buds/actions/runs/47318483711) completed build,checks,website-only packaging and deployment successfully.

Fresh owned Playwright Chromium context at the deployed `/Buds/` origin confirmed local Roboto load, no header fullscreen duplicate, actual Settings fullscreen entry/exit, real Vergecast RSS subscription and60rendered episodes, real streaming plus+30seek (position30.00787,duration6507.754956seconds), pause and paused restoration after reload. Temporary QA data existed only in that isolated context, which was closed. No personal browser/profile/downloads were used.

Native emulator was stopped and exclusive capture lease released before the follow-up agents. Reference index: `E:/Codex/App UI Reference/buds/README.md`; preferred final web comparison directory: `2026-12-04-parity-v1/web/final-owner-v2/`. Deployed empty/fullscreen captures contain no third-party podcast artwork.

Source corrections are in `E:/Codex/Podcast app/web`; clean scoped publication history is in `E:/Codex/Buds-web-publish`, branch `codex/buds-web-parity`. Native root checkout's unrelated dirty files and original Git position are preserved.

