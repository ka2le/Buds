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
- Deployment verification is recorded after the initial publication.

## Limits

Browser and host restrictions are real: feed CORS, HTTPS mixed content, audio codecs, storage quota/eviction and mobile background suspension. Android output routing, headset standby, One Breath, background jobs and automatic download/cleanup are intentionally omitted. No Android emulator or APK build was run for website work. No claim is made for all podcast hosts, Safari/iOS, physical-device headset control or long-term background behavior.
