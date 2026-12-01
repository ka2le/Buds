# Cover caching and Downloaded toggle

30 November 2026. Checked on emulator-5554; no physical phone was changed.

## Cover caching

- Art loads independently per URL, with at most three concurrent image transfers. Memory/disk hits do not wait for an unrelated image request. Returning to a mounted image starts with its memory-cached bitmap.
- Subscription covers and downloaded-episode art are retained on disk when trimming disposable cache entries. A successful RSS refresh without art retains previous podcast/episode art URLs.
- Native checks verified all three overview covers by their rendered image pixels during a throttled audio download and repeated feed/home navigation, with no image refetch.
- A successful refresh of fixture RSS that omitted artwork retained all cover URLs and rendered images.
- On a cold process start, two disk-cached covers rendered while the third cover's image server was deliberately stalled. After adding 33 MiB of disposable cache pressure, subscribed covers survived trimming and the disposable file was removed.
- A cold restart with the fixture server returning HTTP 503 rendered all three covers from disk without artwork network requests.

## Downloaded header

- Tapping the header hides/shows the existing shared episode rows. The header has a 48dp minimum target, a direction chevron, button semantics and expanded/collapsed state.
- The saved collapsed state survived process death/relaunch; expanding restored the rows. The same interaction passed at 360dp width and 1.3 font scale.
- Rendered ordinary and compact states were inspected. Captures include expanded.png, collapsed.png, compact-expanded.png, compact-collapsed.png, during-download.png, rss-without-art.png, slow-image-independent.png and offline-restart.png.

## Build and reproducibility

- All 18 JVM contract tests pass, including the new missing/null/blank art merge regression and replacement with new art URLs. The focused rerun is recorded in ../artwork-tests.txt.
- Debug and optimized release builds include the changes. The shared workspace's final release build is recorded in ../playback-groups-back-fix-release.txt. The first combined build encountered a concurrent test-results file lock; the subsequent focused check passed.
- dist/Podcasts.apk SHA-256: E628B5E706E342FAA3F6318AB5CF8D45822B77FC2B787E3529CF78EA4DCC1DC4.
- The optimized release installed over the debug build and reopened the original library successfully (release-home.png). Emulator density/font scale were restored to 420/1.0; no reverse routes remained.
- Run `py -3.11 -u verification/tools/artwork_check.py` with the current debuggable APK installed. It uses only emulator-5554, restores the prior library/display settings, removes its fixture files and closes its fixture server/reverse route. Full output: ../artwork-emulator.txt.

The network failures were deterministic local fixtures. Provider-specific outages and physical-device behavior were not tested.
