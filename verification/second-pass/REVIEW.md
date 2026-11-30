# Second UI pass

30 November 2026. Requested comparison against the neighbouring Android apps, guided by Kalle's UI requirements. Baseline: 58b89fc. A fresh GPT-6.1 Sol high agent supplied a bounded read-only comparison; the parent implemented and checked this pass. No unrelated app was changed.

## Comparison and decisions

- Sir Knote's working NoteOverviewEntry keeps titles primary, previews subordinate and related actions local. The podcast mixed rows previously led with the podcast name; they now lead with the episode title, followed by podcast attribution. Feed and Downloaded still use the same EpisodeRow.
- Discgolf's course rows keep frequent object actions adjacent. The podcast right column previously stacked two 48dp actions below metadata whose default line heights added substantial empty space. Play/download and overflow now sit side by side, with explicit readable metadata line heights. The 48dp action targets remain. In the same ordinary fixture feed, seven entries fit where about four previously fit, without reducing title or preview font size.
- Book Reader's BookRow conditionally exposes listening progress for started content (Shelf.kt around line 533). Podcast rows now show saved position/total for an unfinished started episode, including when another episode is selected. Untouched rows retain just duration.
- Cloud Breaker uses subordinate colour and scale to distinguish data from actions. The full player previously had two large orange sliders competing with Play. Seeking now follows the existing light-blue progress language, and speed uses a quieter thin track/smaller thumb. Both remain actual Material sliders, with their native stepped editing, keyboard/range semantics, interaction source, seek preview and release-to-commit contract.
- Blund keeps player expansion connected to the browsing task. That contract remains. The mini player combines podcast and current time on one line and places its small progress bar with that content, reducing height. Full-player artwork scales to viewport and font scale, preserving room for controls at compact sizes.
- A speed override could be made in the full player but only reset in podcast settings. The existing Use default action is now local to the player speed as well, shown only for a custom value. All reset actions have setting-specific accessible names.
- Expanded episode descriptions previously stayed in the narrow column reserved between artwork and controls. They now read below the header/actions across the row's available width, with the exact publication date alongside that detail. Expansion/collapse remains local and saveable.

The requested three-column grid, corner counts, +/settings placement, feed eye, episode controls, all skip controls, orange primary Play and independent per-field settings inheritance remain.

## Interaction correction found during this pass

Restored paused media has no prepared seekable timeline. The old full-player seek commands could therefore do nothing before the first Play. Seeking now repositions the media item with its actual local/remote source in that idle state; ready audio follows the ordinary seek path. It does not prepare or start audio just to move the paused position. A native check moved from 36 seconds to about two minutes without playback, then Play/Pause resumed the correct local source.

## Validation

- Initial debug build and all 10 JVM tests passed (51s). Focused follow-up assembly passed (33s) after the idle-seek/target refinements. Final debug/release builds, release lint and all 10 tests passed (2m55s). Record: final-build.txt.
- Rendered ordinary home/feed, mixed attribution, local detail expansion, primary/overflow actions and paused progress. Before/after captures are in this folder.
- Native speed edit persisted a podcast override; Use default in the player removed only that override. Seeking, subsequent local Play/Pause and selection of a second downloaded episode passed. The first episode retained its noncurrent position above two minutes.
- Exact release APK installed over the existing emulator app. At 360dp width/font scale 1.3, all full-player controls and the custom-speed reset fit without scrolling, including a two-line episode title. Native seek/speed range controls expose 48dp-high bounds while their visual tracks stay thin. Captures: compact-player.png and compact-player-custom.png. Expanded descriptions and settings were also inspected at this scale; density/font settings were restored afterward.
- Material keyboard traversal reached the seek range. A right-arrow key moved the paused position from 6285ms to 8685ms without starting audio. Speed edit/local reset and subsequent Play/Pause also passed on the exact release APK. The mini player's metadata area expands the player, and the shared row overflow remains reachable beside Play/Download.
- Delivery APK: 3,992,712 bytes; SHA-256 B584DA85B2C8ADC57477B2C415FDA5B5CB71FB9589EE10F3779AA2C3CA4CE37F. No physical-phone installation.

Initial debug cold-start/configuration-change captures were taken before rendering settled; these were replaced with settled captures. Native logs showed slow cold debug class compilation rather than a crash. Physical-phone verification and a full TalkBack session are outside this pass.
