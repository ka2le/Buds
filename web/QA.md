# Buds browser validation — 4 December 2026

## Direct feed and audio feasibility

Tested in a task-owned Chrome browser tab through the actual browser network stack, before building the full UI (`qa/live.html`). No proxy or backend was involved.

- `https://feeds.megaphone.fm/vergecast`: HTTP 200, 1,129 RSS episodes; audio metadata loaded and direct playback reached the `playing` event.
- `https://feeds.simplecast.com/54nAGcIl`: HTTP 200, 3,057 RSS episodes; audio metadata loaded and direct playback reached the `playing` event.
- Both were paused after the check. They remain QA references only; production starts with no subscriptions.

## Application workflow

Local preview served under `/web/`, exercising a non-root asset path.

- Empty library renders a real RSS entry/import path.
- Entered Vergecast URL through the subscription form; library cover and actual episodes appeared.
- Per-show newest order changed the rendered list; actual episode played in the full app.
- Full player speed changed to 1.5×; +30 seeking and pause worked. Audio DOM reported paused, 36.458 seconds, 1.5× and real duration 2,373.851 seconds.
- Reload restored the selected episode paused at 0:36 with its per-show settings.
- Independent cleanup checked 360×740, ordered queue actions, notes continuity and focus isolation between full player/settings and underlying browsing controls.
- The independent check found the initial 12 MB feed cap excluded the large Simplecast archive. It was raised to 32 MB; follow-up recorded below.

## Focused contracts

`npm run check` checks every runtime JavaScript module. `npm test` passes 4 model checks: refresh/progress retention including vanished archive entries; explicit queue and scoped group continuation; independent live settings inheritance; backup validation and URL safety.

`qa/contracts.html` passes 4 checks in Chrome: namespace-aware RSS artwork/duration/plain notes and relative audio; Atom ID and inherited `xml:base`; HTML rejection; invalid/non-audio enclosure rejection. Test pages are excluded from the Pages artifact.

## Publication and final checks

- After increasing the feed bound, Simplecast/The Daily subscribed through the real app. Both real shows were grouped using the cover actions; the shared playback boundary and both subscriptions survived reload.
- Browser Export created a 9,635,659-byte JSON file in the configured Downloads folder. Its content is only the QA library. The exported file passes the same import validator, with two feeds, 4,186 episodes, a two-episode queue, a two-show group, retained position and per-show speed. No backup file is included in source or deployment.
- Automated file import was blocked by the browser extension's file access permission. No extension/security settings were changed; the file chooser round trip remains unverified. Validation of the actual exported data passed locally.
- Fullscreen requests from the automated/background tab were rejected with “not granted”; the app retained its state and showed its browser fallback. Actual foreground fullscreen entry/exit remains unverified in this environment.
- Published at https://ka2le.github.io/Buds/ from commit `4820d344c0ca2c3f4c3b2261d4594f7e3278b737`. GitHub Actions run `47298324656` completed its website checks, packaging and Pages deploy successfully.
- The deployed repository-path URL opened with an empty library and correct relative assets. Added a real Vergecast feed at the Pages origin, browsed its actual episodes and streamed an episode. Reload restored its paused position.
- Verified actual 360×740 and 740×360 viewport geometry on the deployed full player, with rendered captures inspected. Resizing retained the episode position (~33 seconds) and 1.25× speed. Earlier native screenshots occasionally lagged the DOM; final browser screenshots confirmed the target layouts.
- A real local-preview episode successfully saved offline. After reload, its audio source was a persisted `blob:http://127.0.0.1:58143/...`, played from ~59 seconds and was paused after verification. Fully disconnected shell reload and storage eviction remain untested.
- A temporary single-feed subscription was created in this browser's deployed-origin library solely for QA. Its removal confirmation was invoked, but final cleanup could not be re-observed after shared-browser native file-dialog interference. No samples exist in the shipped source; a fresh browser starts empty.
- Final runtime syntax checks and model checks passed. Only `web/` and the new web workflow were published; no dirty Android files, personal data or backup exports were included.

## Browser follow-up · 1 January 2027

In an isolated headless Chrome session, a synthetic RSS feed and silent WAV files exercised subscription, sorting, multipart title expansion, selection, streaming and paused seeking. Checks covered the mini player’s podcast shortcut, timer extension and cancellation of the menu with Escape, timer expiry at the episode boundary, reload before explicit finishing, and recovery from failed streams, downloads and feed refreshes. The full player selected another saved episode of the same podcast while paused and returned to the feed after the final deletion. Portrait, landscape and Swedish controls at 320 CSS pixels were checked. All 13 model tests and seven feed contracts passed.

Speaker selection, disconnect and return to the default output used simulated browser media devices. Physical routing, Bluetooth, mobile background behavior and other browsers remain unverified. Only the test environment contained synthetic subscriptions and audio.

## Limits of earlier checks

Browser and host restrictions are real: feed CORS, HTTPS mixed content, audio codecs, storage quota/eviction and mobile background suspension. Android output routing, headset standby, One Breath, background jobs and automatic download/cleanup are intentionally omitted. No Android emulator or APK build was run for website work. No claim is made for all podcast hosts, Safari/iOS, physical-device headset control or long-term background behavior.

## Current Android-matching follow-up —4 December2026

The historical fullscreen/file-picker limits above were resolved in the new isolated-browser pass: actual fullscreen entry/exit/browser-state updates and backup export/import round trip passed. Native current APK UI was inspected on a task-owned emulator with original synthetic feeds; the emulator is stopped and shared lease released. A NEW independent alignment pass plus native-image follow-up and a DIFFERENT independent cleanup pass implemented app-faithful corrections.

Final owner checks passed repeated add/focus, selection/settings retention, played Undo, streaming, player/speed/timer, groups, backup round trip, viewport/drafts/reload;4model and5browser feed contracts. Additional actual Chromium touch events verified hold/reorder and swipe/immediate Undo. Disconnected shell reload, bundled native Roboto and saved blob audio passed. Unsupported/denied fullscreen fixtures and failed feed recovery passed. Native finger hardware/dragging, headset/One Breath/output routing and background work remain outside the exercised scope.

See [PARITY.md](PARITY.md) for precise implementation/evidence and the durable local native/web reference inventory at `E:/Codex/App UI Reference/buds/README.md`. These checks used only fresh owned Playwright Chromium contexts, never the personal browser/profile/downloads.

Published correction: `867fe0bca03d0c0fb36bfc9f5619b1c42e1958ab`; Pages run[47318483711](https://github.com/ka2le/Buds/actions/runs/47318483711) succeeded. Live https://ka2le.github.io/Buds/ verified local font, one Settings fullscreen entry/exit, real Vergecast RSS/audio,30second seek,pause and paused reload. Isolated QA context was closed. Native emulator stopped/lease released. See PARITY.md and the local reference inventory for originals.
