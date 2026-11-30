# First emulator check

30 November 2026; Android 17 emulator-5554, 1080x2400, no physical-phone install. Baseline f366ceb. Deterministic development-only HTTP feeds/audio/art from verification/tools/fixture_server.py on port 8765, adb reverse.

Observed passing:

- Fresh empty native launch, RSS Add, real cover loading, 105 episodes displayed as 99+.
- Four subscribed fixture feeds; 3-column grid and fourth cover on next row; mixed Downloaded divider/list uses the feed episode row.
- Downloaded two actual 4-minute WAV files; download buttons became Play. Playback and mini player worked.
- Full player opened/collapsed; Pause and +30 seconds worked. Player speed changed to 1.5x and same podcast settings showed 1.5x; persisted nullable override verified.
- Per-feed auto-download=true, deleteFinished=false, newest order persisted independently. Unsubscribe with downloads opened confirmation; Cancel preserved subscription/files.
- Holding After Hours on second row and dragging to second position persisted Field Notes, After Hours, The Long Signal, Between the Pages.
- Pull refresh after /advance discovered A brand new morning and actually downloaded it under Field Notes override.
- Global sort Newest opened Update custom orders too?; Keep custom preserved the Field Notes override.
- Force-stop/relaunch preserved subscription order, chosen episode, position and overrides. With adb reverse removed (fixture audio unreachable), explicit Play after controller readiness played local .audio, media session state PLAYING at speed 1.5, position advanced from 59066 to >70000. Paused and reverse restored.

Observed issues for independent cleanup:

- Repeated RSS Add loses input focus: success clears focus and requests it while the field is still disabled by busy. Subsequent typing without manually tapping URL did nothing. Manual field tap allowed the next add.
- Dark system status icons on dark header are unreadable.
- Relative ages include 1 months.
- Ordinary settings have persistent explanatory prose; review combined framing, duplicated title/podcast labels and row/control overhead against Kalle's requirements while preserving explicitly requested controls.
- Cold launch Play before MediaController connection completes silently does nothing (play currently returns when controller==null); a subsequent Play after readiness succeeds. Keep the first explicit play intent or present a meaningful connection state/recovery so a normal first tap is respected.
- Cover cache is memory-only: after offline process restart real art becomes initials. Retain bounded cover files locally so downloaded content keeps its identity offline.

Captures before cleanup: before/empty.png, home-populated.png, feed.png, settings.png, full-player.png, custom-order-question.png. Note before/player.png was captured before expansion settled and shows the feed, not full player. Full-player.png is the actual expanded view, captured during offline art fallback.

Remaining focused checks after cleanup: repeat addition without re-focusing; ordinary rendered UI at compact width/larger font; played+downloaded eye filtering; actual completion delete vs retain; scheduled refresh auto-download path; subscription confirmation removal; brief final build/10 JVM tests. Do not reset or wipe any unrelated app/device data.
