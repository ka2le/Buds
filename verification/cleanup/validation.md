# Independent cleanup implementation

30 November 2026; native Android emulator-5554 only. Baseline f366ceb retained in Git. No physical phone access, app-data reset or duplicate backup.

## Changes

- RSS Add keeps its URL field focused and keyboard ready through successful submissions. Busy fetches make the field read-only rather than disabling it. The new cover row is revealed; Done/back remains available. Keyboard insets now keep the persistent player directly above the keyboard.
- Explicit Play intent waits for an unconnected MediaController rather than returning silently. This intent is in-memory only, so a future process launch cannot start surprise playback.
- Status/navigation icons use the dark chrome's light system-bar style.
- Real artwork uses an atomic app-private disk cache bounded to 32 MiB, alongside the existing bounded memory cache. Corrupt/unreadable cache entries fall back to a fetch or initials.
- Feed details no longer repeat the podcast title already in the header. Its title and description expand locally. Expanded player removes its repeated podcast heading, keeps the requested podcast label below the episode, and blocks interaction/accessibility traversal into the covered browsing surface.
- Settings remove routine explanatory prose. Long switch labels retain their width; overridden switch fields have their own local reset beneath the value. Short speed/order labels keep adjacent reset actions. Tapping the already selected order does nothing, avoiding an unnecessary global custom-order decision.
- Shared episode artwork is 48dp, allocating more room to titles at compact widths; requested right-side age/duration/actions and mixed-feed attribution remain. Relative age units now handle singular weeks/months/years.
- Fixed build.ps1 -SkipTests single-task splatting by typing the task array. Full test-plus-assembly invocation was already successful.

## Repeated addition and recovery check

Added two temporary fixture URLs, night.xml?cleanup=one and night.xml?cleanup=two. After the first success, typed the second URL without tapping the field; the second add succeeded and both subscriptions appeared. Both temporary subscriptions were then removed through their own settings. Original four subscriptions/order/downloads/overrides retained. HTML bad.xml remained in the URL field with a local readable error. Final keyboard capture confirms the player above the keyboard and accessible Done/Add.

## Compact and larger-text check

Temporarily used density 480 on 1080px width (360dp) and font_scale 1.3. Rendered home, shared feed rows, description expansion, podcast settings and full player. Titles wrap; time/actions and reset/sort controls remain legible and reachable. Playback position, all skip controls and speed fit in the expanded player. Captures: home-compact-large-text.png, feed-compact-large-text.png, settings-compact-large-text.png, player-compact-large-text.png. Later accessibility-only correction does not change their visible layout.

## Offline and final rendered checks

Four real cover files were present in files/artwork. Removed adb reverse, force-stopped and cold-launched the app; all four covers and player artwork survived offline (offline-relaunch.png). One explicit Play worked from local audio: MediaSession reported PLAYING, speed 1.5, and advanced position. Paused and restored adb reverse tcp:8765 tcp:8765. This verifies ordinary cold playback; the precise pre-connection race is fixed in source but was not deterministically forced during this check.

Final settled captures after UI traversal: home.png, feed.png, full-player.png and keyboard-final.png. Full player Play/Pause remained operational after the pointer-boundary change; full-player-semantics.txt contains only player content, with no covered feed controls. No full TalkBack session was performed.

## Build and tests

- build.ps1: PASS in 24s, existing 10 JVM tests, zero failures/errors. build.txt and tests.xml retain evidence.
- After final spacing/inset/accessibility changes: build.ps1 -SkipTests PASS in 24s; final-assembly.txt. The JVM contracts are unaffected by those later presentation-only edits and were not rerun.
- Updated dist/Podcasts.apk, installed successfully on emulator-5554; Git excludes generated APK/cache/signing material. git diff --check passed (existing build.ps1 line-ending normalization warning only).

## Handoff

Emulator current route: Field Notes feed, expanded player collapsed. A path through the pines selected, paused around 1:40, Field Notes speed 1.5. Four original fixture subscriptions in original retained order; global Newest, Field Notes custom Newest/auto-download on/delete-finished off preserved. Server advance state untouched.

Display restored: physical size 1080x2400, no wm size override; physical density 420 with density override reset; font_scale 1.0. Reverse tcp:8765 restored. Fixture server and parent-owned helper scripts untouched.

Parent retains played/downloaded filter, actual completion delete/retain, scheduled JobService auto-download, destructive subscription confirmation/removal and final review. Live providers, physical phone and long-term Android scheduling remain unverified.
