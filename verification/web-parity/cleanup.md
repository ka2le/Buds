# Independent Buds cleanup — 4 December 2026

This is the new independent cleanup implementation pass after the different alignment agent, not a self-review by the website creator. No agents, emulator, native device or additional pipeline were launched. Frontend ownership is released to the owner on delivery.

## Authority and scope

Applied `cleanup-ui` and Kalle’s UI pattern proportionately to the existing static website, with Android as the explicit authority. Read the project AGENTS/README/PRODUCT, the shared fullscreen/reference contract, current `Ui.kt`/`Settings.kt` callers, the independent alignment report and the settled original Android captures indexed in [the durable reference README](<E:/Codex/App UI Reference/buds/README.md>). Specifically inspected current native RSS-add, general Settings and episode-options originals; used the owner’s documented real native interactions for context. I did not personally operate the emulator. Recovery/comparison point remains the owner’s clean checkout at `f932e0fa290eb882a1ce0aa2938524535318075b`.

Changes were confined to `web/app.js`, `web/style.css`, `web/index.html` and this report/evidence. Native code, model/store/feed modules, service worker, font assets, workflows, data schema and other apps were untouched. Browser queue/history, import/export, the Settings/mini-player relationship and the single Settings Fullscreen action were preserved.

## Implemented cleanup

- **Reachable local menus:** the last episode’s overflow originally opened at y675 with height310 in a 412×860 viewport, clipping Stream/Mark actions. Native `DropdownMenu` retains its usable popup in the visible area. Web episode, bulk, player, cover-order and playback-group action popups now remain attached to their summary anchor, choose the available side and stay inside the visual viewport with internal scrolling when necessary. Repositioning follows nested browser-action expansion, viewport resize and scrolling. Existing outside dismissal/Escape/focus paths remain intact. Added the actual native separator between episode selection ranges and listening/played actions, preserving their distinct roles.
- **Native Downloaded disclosure:** restored the native chevron after its existing label/rule. It reflects the same persisted `details` open state, rotates closed and retains whole-header pointer/keyboard activation; no new control or duplicate state was added.
- **Direct episode-detail dismissal:** `Ui.kt → EpisodeRow` makes expanded description/date content itself collapse the details. Web now does the same on tap/click, retaining the already working summary keyboard toggle. It does not navigate away or change playback/selection.
- **Leading control explanations:** keyboard/hover help for the left-edge Add/Back/Collapse controls now anchors left so it stays onscreen. A real compact screenshot had exposed the clipped label.
- Removed the unused permanently hidden Done element/handler. Actual native Close-in-header and repeated RSS-add focus stay the entry/exit path. Existing host-blocked feed recovery already revealed only on error and was retained.

## Bounded rendered evidence

All checks used fresh owned isolated Playwright Chromium profiles/contexts against the owner’s task preview `http://127.0.0.1:58146/Buds/`. No personal browser/tabs/profile/downloads were used. Fixtures were the existing original synthetic Field Notes and Between the Pages feeds. Nothing was added to the shipped library.

Observed checks:

- Two consecutive RSS additions via Enter retained the focused empty RSS field after each success.
- Last-row menu fits at 412×860 (after initial fix: y316,h310), nested secondary browser actions fit (y216,h410), Escape closes it; native menu separation was then added and final containment rechecked.
- 360×740 touch context: episode menu, native divider, Select episode, Settings opening/closing with selection retained, then description tap-to-collapse all passed. No page errors.
- Expanded episode description collapses on click; Enter toggles the summary open/closed without extra controls.
- Compact Mark played → Undo restored five visible episodes; synthetic streaming/pause and a download completed. Downloaded header has one chevron, toggles with Enter and retains closed state across Settings navigation.
- Actual Fullscreen entry and exit through the existing Settings action succeeded in the owned Chromium context. No duplicated action was introduced.
- `node --check web/app.js` passed after final edits. This was a focused cleanup check, not a broad suite/native audit.

Web-only screenshots (real rendered comparisons; not Android truth):

- [Before: clipped last-row menu](cleanup-before-menu.png)
- [After: contained last-row menu](cleanup-after-menu.png) — implementation-stage image before the final native divider.
- [Final compact touch menu](cleanup-final-touch-menu.png) — includes the native divider.
- [Downloaded disclosure and mini player](cleanup-downloaded.png) — includes transient save notice and pre-fix clipped tooltip, retained as intermediate evidence.
- [Repeated RSS-add continuation](cleanup-before-added.png) — unchanged flow inspected before cleanup.

## Limits and owner handoff

The owner still performs final native/web comparison, durable library indexing, changed-flow verification and publication. Current native captures/source were inspected; this agent did not run native input, test physical touch hardware, or audit long-running background/native integration behavior. The final touch check is browser touch emulation. No native output routing/headset/One Breath, automatic-download/cleanup/background-job capability was added or claimed. Existing browser-only queue/data paths remain secondary and functional.


## Additional requested check: long-feed return state

The owner separately requested one bounded native `LazyListState` contract check with the synthetic `/feed/signal.xml` fixture (105 episodes). Confirmed a real web regression: after Show more revealed 105 rows and browsing to episode91 at scrollY9114, library → return reset the rendered range to60 and clamped scrollY to5724.

Fixed only the presentation/navigation state in `app.js`: retain the revealed limit alongside each existing per-view scroll entry, and initialize the view key from the actual current route. No model/schema/feed changes, new UI, or persistent-data migration were needed. Each feed/history context keeps its own range.

Focused fresh-owned-context verification passed: signal105 → reveal105 → episode91 at scrollY9114 → Settings open/close → library → independent Field Notes5 → library → signal returns with **105 rows and exact scrollY9114**. No page errors; syntax check passed after this final change. [Return-state screenshot](cleanup-long-feed-return.png). The owner retains final changed-flow suite/publication responsibility. Frontend edit ownership is now released.
