# Episode selection — 30 November 2026

Implemented row overflow actions Select episode, Select all above and Select all below in podcast feeds. Ranges include the anchor, follow the visible sort order and add to existing selection. Selected rows use checkboxes and a subtle orange background. The page overflow offers download deletion, played, unplayed and download actions when applicable. Settings and refresh retain selection; Back clears it before leaving the feed.

Deletion keeps episode metadata. File removal confirms, including marking played with delete-finished enabled. Bulk state updates supersede pending row Undo deletion. Downloads skip completed and active downloads. Bulk deletion cancels and joins selected in-progress jobs before removing selected audio through the existing player-safe path.

Validation:

- `build.ps1`: JVM tests, debug and optimized release builds passed. All 15 contract tests passed, including new range/filter/order and bulk state/isolation cases. Final log: `../selection-final-build.txt`.
- `tools/selection_check.py`: passed on emulator-5554 using the development Field Notes fixture. Checked inclusive above/below ranges, individual checkbox/text changes, selection retained through settings and sort changes, all four bulk choices, missing-audio downloads, delete Cancel/confirm, metadata retained, played/unplayed/reset/filtering and delete-finished Cancel/confirm. Other podcasts' episode records were unchanged. See `interaction-check.txt`.
- System Back separately verified after the menu had dismissed: cleared selection and retained the feed.
- Exported release installed on emulator-5554: range selection and the bulk menu passed a final smoke check (`release-smoke.png`).
- Inspected rendered row menu, selected rows, bulk menu and delete confirmation; inspected and exercised 360dp width with font scale 1.3. Original density/font restored. Captures are in this folder.
- Emulator initially stalled with a startup ANR and subsequently lost ADB. A cold boot with SwiftShader and Vulkan disabled recovered it, preserving its data. Also hardened the UI verification helper against stale XML after failed hierarchy captures. Functional checks then passed on the final debug build.

`dist/Podcasts.apk` is the final release artifact. No physical phone installation or testing was performed. Cancellation of a long-running selected download uses the existing repository job cancellation path and was code-reviewed; the short local fixture downloads completed too quickly to exercise that timing in the UI.
