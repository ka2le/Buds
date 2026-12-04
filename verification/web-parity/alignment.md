# Independent Buds alignment pass — 4 December 2026

Scope: `web/app.js`, `web/style.css`, `web/index.html`. Android files, feed/store/model modules and deployment were not edited. This is the independent alignment implementation pass; it did not launch another reviewer or pipeline.

## Applied native contracts

- `Ui.kt → FeedScreen`: partial selection now offers **Select all**, then **Deselect all** only when every visible episode is selected. The header uses the native mixed selection indicator, conditionally offers download/deletion actions and fades the podcast title in after the hero scrolls away. The eye and eye-off reuse the native bean pupil and slash geometry.
- `Ui.kt → EpisodeRow`: fixed the expanded row's displaced title and indented description. Title/actions now share the first row; expanded description/date start at the outer row edge as in Android.
- `PodcastsApp`, `PlaybackGroupsScreen` and native dropdown callers: Escape dismisses the active menu first, cancels grouping before leaving playback groups, then returns to containing Settings before closing that layer. The Settings icon still dismisses the whole layer. Contextual menu actions dismiss before their mutations, avoiding an open menu being accidentally carried to a replacement row.
- `SettingsScreen`: podcast Settings includes the native small podcast cover beside its title. `SpeedControl` uses ±0.05 adjustments, disabled endpoints, the ruler/needle presentation and local Use default controls. The existing continuation switch now uses the established switch shape; unsupported native controls remain omitted.
- `Theme.kt → SkipButton`, `Player.kt → FullPlayer`: replaced Unicode transport arrows with the native circular arrows and centered seconds, including the quieter 60-second controls. Speed changes keep their popover open for repeated adjustment. Seeking retains its actual audio contract and uses the native needle presentation.
- `Player.kt → MiniPlayer`: podcast artwork takes precedence, podcast/time roles remain separate, and playback progress appears on the mini-player's top rule. Top-bar beans use the cropped native drawing bounds rather than shrinking the full launcher viewbox.
- `PlaybackGroupsScreen` and `Models.kt → movePlayback`: JOIN inserts immediately after the chosen podcast; separating places the singleton before its original group. Only valid priority actions appear at boundaries. Added actual inter-group gap drop targets and preserved separate cover/group orders. Fixed mouse HTML dragging, whose normal `pointercancel` was clearing the source before `drop`.

One existing Settings Fullscreen action is preserved; no second fullscreen control or new menu was added. Existing browser-only queue/history and portable data access remain secondary. No model/schema migration or business-logic module rewrite was introduced.

## Bounded rendered checks

Used only a fresh isolated Playwright Chromium context, viewport 412×860 with a transition to 360×740, against the task-owned `/Buds/` preview on port 58146 and original synthetic Field Notes/Between the Pages feeds. Never attached to a personal browser or any emulator.

Observed and checked:

- Expanded episode title aligns beside its artwork; description/date return to the row edge.
- One selected episode → Select all selects five → Deselect all exits selection.
- Per-podcast cover is present in Settings; grouping Escape → groups, then Settings, then browsing follows the native hierarchy.
- Real synthetic audio plays; speed changes to 1.05× and the popover remains open; Escape dismisses the popover while retaining the full player; +30 seeks the audio. Compact transition retains access without horizontal overflow.
- Grouping, contextual boundary eligibility, separation placement, gap-drop priority and menu dismissal pass. No page errors were recorded.
- `node --check web/app.js` passed. No broad test suite or native build was repeated.

Web-only evidence:

- [Expanded episode](alignment-details.png)
- [Player transport](alignment-player.png)
- [Playback groups](alignment-groups.png)

## Follow-up against current settled Android captures

The owner subsequently captured and exercised the current APK on the dedicated API 36 emulator. I inspected the real settled Android images at `E:/Codex/App UI Reference/buds/2026-12-04-parity-v1/android/`: `empty-library.png`, `full-player.png`, `episode-list-mini-player.png`, `podcast-settings-settled.png`, `playback-groups-grouped.png`, `episode-options-settled.png`, `player-menu-settled.png`, `general-settings-settled.png` and `settings-mini-tap-settled.png`. They are current Android truth, independently captured by the owner. Earlier `episode-options.png`/`podcast-settings.png` showed the preceding frame and were excluded; `boot-diagnostic.png` is a startup diagnostic, never app truth or portfolio material.

Applied the concrete differences visible in those images:

- Native episode measure: 56px artwork, 12px text start inset, 6px end inset and 84px action column. At 412px the title/preview receives 236px, closely matching the 411.4dp native viewport. Kept native artwork/control sizes at 360px instead of shrinking them preemptively.
- Native Material body spacing and actual Roboto weight 500 replace the desktop Arial fallback. CSS references the local full-variable `Roboto-Android.woff2`; the owner supplied/compressed the Android system font and owns its Apache license/provenance, workflow and service-worker packaging changes. No remote font request was added.
- Full-player portrait sizes now follow `Player.kt`: Play 32% of available width clamped to 84–124px; inner skips capped at 58% of Play; 48px outer skips. At 412×860 the rendered hit boxes measure **121.6px Play**, **70.5px inner skip**, **356px hero** and **48px seek**. Play/Pause glyphs and their inset pod frames reuse the actual native geometry. Removed browser inline baseline space around the seek input so the bottom region measures 246.6px, retaining the native content/control proportions. Short landscape intentionally retains smaller controls and the established reflow.
- Correct native sound-wave/current-state metadata, muted age versus blue duration, hour/minute formatting and cover-bound progress. Empty beans retain orange native sound arcs; their rendered colour/placement was inspected.
- Matched the owner's observed Settings relationship: while browsing with a selected episode, Settings ends above the visible mini-player. Pointer taps on that mini-player can expand the mounted full player beneath Settings, after which Settings spans full height. Keyboard Tab/focus remains confined to Settings, the underlying player stays inert and the mini-player's accessibility subtree is hidden while the modal is open. Closing Settings exposes the expanded full player.
- Contextual menu intrinsic widths/padding and playback-group inset rules now follow the actual native rows instead of using a uniformly wide web menu.

Additional bounded checks ran in fresh owned Playwright Chromium contexts only. They verified local font load, exact portrait measures above, actual synthetic audio playback/paused controls, native body spacing, the Settings/mini pointer relationship and focus isolation, one Settings fullscreen entry and exit, and a 412×860 → 860×412 transition without horizontal overflow. JavaScript syntax passed. No native input, personal browser, broad test suite or new agent was used in this follow-up.

Final follow-up web evidence (comparison images, not Android truth):

- [Settled episode rows](alignment-native-episodes-settled.png)
- [Final native-scale full player](alignment-native-player-final.png)
- [Short landscape player](alignment-native-landscape-final.png)
- [Settings above mini-player](alignment-native-settings-mini.png)
- [Empty beans and orange arcs](alignment-native-empty.png)

## Limits and owner handoff

The owner remains responsible for the final native/web comparison, durable reference inventory, different independent cleanup pass and publication verification. This agent inspected the owner's current native captures and actual source callers; it did not personally operate the emulator. Native-only controls omitted by the agreed static scope were not replaced with disabled imitations.

Finger-driven hold/reorder behavior was not verified on real touch hardware. Mouse dragging, keyboard controls and responsive layout were checked; the owner's native group verification used real menu actions. Browser-native output selection, Android headset/One Breath integrations, automatic downloads/cleanup and background work remain outside the agreed static scope. Their omissions were preserved.

Frontend ownership is released to the owner at completion of this follow-up. Source edit scope remained app.js/style.css/index.html and this report; the owner handled the local font assets and deployment/offline packaging.
