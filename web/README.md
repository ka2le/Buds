# Buds in a browser

Static GitHub Pages application. No build dependencies, account, catalogue, analytics, backend, feed proxy or seeded subscriptions. Runtime files are plain HTML, CSS and JavaScript. Android source and its workflows are independent.

The recurring job: add your own RSS/Atom feeds, browse real audio episodes, listen at your speed, and keep your place and next episodes on this browser. Starts empty. Subscription/feed data, positions, history, queue, group order, drafts and settings persist in the app-specific `buds-web-v1` IndexedDB database.

## Run

Serve the repository over HTTP, then open `/web/` (for example `python -m http.server 58143 --bind 127.0.0.1`). `cd web; npm run check; npm test` runs syntax and focused model checks. No install or bundler is needed. All runtime assets use relative URLs so a GitHub Pages repository subpath works.

The `.github/workflows/web-pages.yml` workflow tests and publishes only the website runtime files plus the local Roboto font/license. Configure this repository's Pages source as **GitHub Actions**. Existing Android workflows are preserved.

## Browser scope

- Add RSS/Atom URLs, refresh and merge by stable enclosure/GUID/Atom identity without discarding earlier episodes or progress. RSS iTunes artwork/duration and relative URLs are supported. Feed responses are bounded to 32 MB and 25 seconds. Episodes render in batches of 60.
- Direct audio playback, ±15/30/60 skips, seeking, 0.5–3× podcast speed overrides, persistent mini/full player and paused restoration after reload. Explicit ordered queue takes priority, then unplayed downloads in the current podcast and its ordered playback group. Settings can disable continuation.
- Library covers reorder by hold/drag, with contextual keyboard/touch move actions. **Settings → Playback groups** retains the Android row/group flow and independent group order. Subscriptions, episode rows, selection/ranges, per-podcast settings and mini/full player follow the native app. The primary unsaved-episode action downloads; **Stream now** lives in its options. Played changes offer Undo. Browser-only queue/history remain under **Settings → Browser library**.
- Listening history and played filtering, in-place episode notes, local settings, per-show order/speed inheritance, sleep timer that counts listening time, optional Media Session controls where supported.
- Saving audio offline succeeds only when the audio host permits readable CORS requests and storage is available (250 MB/file limit). Streaming often works even when saving is blocked. Failed downloads never count as saved. Audio blobs live in IndexedDB. A project-scoped service worker caches only the application shell; it never intercepts other project paths or remote hosts. Browser data eviction can remove saved content. The app must have loaded online once before offline reload.
- **Settings → Browser library → Export backup / Import backup** transfers subscriptions, cached episode metadata, queue/groups, positions/history, drafts and settings as JSON. It excludes audio blobs; save those again in the destination browser. Import validates before replacing and confirms replacement. OPML import adds subscriptions and retains blocked feeds with visible recovery. A blocked feed can also be updated by importing its downloaded RSS/Atom XML beside the entered feed URL.
- One **Fullscreen / Exit fullscreen** action lives in the existing Settings surface, reachable from the library, a podcast or the full player’s episode settings. The label follows actual browser fullscreen events, including browser exit. Window/orientation reflows preserve drafts, selection, scroll and playback state. Help in Settings covers touch, keyboard Esc and unsupported browsers.

## Playback and downloads

General settings include **App language** (English or Svenska), **Autoplay next**, and four defaults inherited independently by each podcast. Open a podcast’s settings from its episode list or full player. Each custom value offers **Use default** to restore live inheritance. Changing **Newest first** in general settings lets you keep custom orders or reset only order for all podcasts.

**Download new episodes** applies on subsequent refreshes while the page is running. It starts off and never fetches the archive on subscription. **Delete after playback** starts on in fresh libraries. Older browser libraries and backups without this setting keep their files by default. Marking one episode played allows Undo before cleanup. Bulk changes that remove audio show the number of downloads first.

Scrubbing by at least a minute lets you return to your original position. The mini player shows elapsed and remaining time. Its cover opens the podcast, and its title opens the full player. Choose the moon beside playback speed for a listening limit or **End of episode**. The mini player shows a running timer in place of remaining time.

When the timer stops at the end, the download and queue stay intact. **Play** starts over. **Finish episode** marks it played and applies cleanup. When another episode is ready, **Finish and continue** also starts it. That choice survives a reload. The timer itself lasts only for this session.

In the full player, **Finish and delete download** marks the episode played and selects the next unplayed download in this show. Playback continues only when already playing with **Autoplay next** on. **Delete download** in an episode row keeps listening history and progress.

Where the browser supports choosing a speaker, open **Audio output** in general settings or the player menu. Buds uses the browser picker or outputs the browser has already authorized. If the browser reports the selected output disappearing, playback pauses. Choose a different output or reconnect it before pressing Play. The output selection lasts for this tab session.

A failed replay keeps the previous played check and listening date. Retry is available in the row even under **Hide played**. Automatic refresh waits 30 minutes from the last attempt, including a failure. Manual retry is always available.

## Practical limits

GitHub Pages is HTTPS. HTTP-only hosts and hosts without browser CORS cannot be fetched directly. No CORS proxy, `no-cors` workaround, custom server or security changes are used. A failed refresh retains saved episodes; retry or import feed XML locally. Private feed URLs can contain access tokens: they stay in browser storage and exported backups, and are sent directly to the host you choose. Do not share those backups publicly.

This browser version does not implement Android background jobs, Android system audio routing or hardware-level output locking, event-driven headphone standby or One Breath inter-app gating. It cannot guarantee background playback when a mobile browser suspends the page. Local data does not automatically sync with Android or another device. Feed and enclosure availability remains controlled by publishers.

QA-only live integrations are in `qa/live.html`; they are not shipped in the Pages artifact or added to anyone's library automatically. See `QA.md` for checks and limits.

## Native UI references

Current full-resolution Android truth, web before/after captures, reproduction steps and provenance are indexed locally at **[E:/Codex/App UI Reference/buds/README.md](<E:/Codex/App UI Reference/buds/README.md>)**. Read that inventory before portfolio reuse. The native APK is built in a separate verification output; Android sources and user data are unchanged. See [PARITY.md](PARITY.md) for the focused comparison and remaining platform limits.

Typography uses a locally packaged variable Roboto font matching the captured Android system font; it works offline and makes no Google Fonts request. Attribution, license and conversion hashes are in [Roboto-PROVENANCE.md](Roboto-PROVENANCE.md).
