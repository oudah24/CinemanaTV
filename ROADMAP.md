# Roadmap to Cinemana TV 2.0

The owner's plan of 24 Dec 2026, matched to where the app really is. Version numbers are provisional: 1.62 was
already released with most of the visual work, so each later phase is one number later than first written.
Status words: **done** (released), **on dev** (built and checked, not released), **next**, **planned**.

| Phase | Version | Status |
| --- | --- | --- |
| 1. Visual consolidation | 1.62, 1.63 (both released 24 Dec) | done; the owner's look at 1.63 on his TV pending |
| 2. Data integrity and account reliability | 1.64 (released 25 Dec as v204) | done; two checks owed by the TV |
| 3. Architecture and codebase refinement | 1.65 (released 25 Dec as v226) | done; tested on the owner's TV (1.65-dev.220) and approved |
| 4. Intelligent playback | 1.66 (released 31 Dec as v239) | done; tested on the owner's TV (1.66-dev.238) and approved |
| 5. Performance and resource intelligence | 1.67 | Stages A and B done; Stage C and the stabilization confirmed or paused; artwork coverage working better on the owner's TV (258); the night's slideshow fixed (test build 261) |
| 6. Search and content discovery | 1.68 | planned |
| 7. Personalization and an intelligent Home | 1.69 | planned |
| 8. Stability and release candidate | 1.70 | planned |
| 2.0 | 2.0 | the stable production release, for the owner's approval |

Order matters: phase 3 (restructuring) waits for the approved visual baseline (phase 1), so later visual changes
show as differences; phase 5's measurements need phase 4's playback behaviour settled first.

## 1. Visual consolidation (1.62 and 1.63, released)

**Done in 1.62:** Google Sans for both scripts; subtitle fonts (5), edges (5), a background per line, spacing by
each font's measured reach (never touching); panels floating, sized to their content; the room as the card's main
colour, one colour per title, 10 % darker; Picture and Episode names with ‹ ›; Arabic line spacing everywhere.

**Done in 1.63 (released 24 Dec as v183):**
- Development builds told apart and delivered safely: "1.63-dev.N", "Cinemana TV dev", the `dev-build` pre-release,
  Settings → About → Test builds; releases only from a push to `main`.
- The approved visual baseline (branch `baseline` = 1.62 as released) and a comparison on every render run
  (`CHANGES.md`, `diff/`); deterministic renders (fixed clock).
- Render coverage for what wasn't drawn: Continue watching (episodes with their own pictures, a show's card, a film
  on its poster, Up next), History's cards, long titles and titles with no picture, loading, error, nothing found,
  Settings → About, the Arabic subtitle settings, the test-build pop-up; in English and Arabic.
- Found by the new renders and fixed: a card's time written over a title's poster (Continue watching, History: now
  beside it); a long name running under the card's badge (now it stops before it); render tests check both, each
  with a control that redraws 1.62's layout and catches the overlap; English
  quotation marks back to front around Arabic searches (now «…»); the render of the update pop-up wasn't the real
  one (now it is). Also the empty and error messages' Arabic line spacing, the sign-in text.

**Acceptance:** every screen of the app drawn in English and Arabic, bright and dark pictures, missing pictures, long
titles, focus, empty/loading/error states, subtitle settings; no known visual regression; the owner approves the
look on his TV (checklist in the phase report); `baseline` updated to the approved state.

**Where it stands (24 Dec, v183):** 74 renders, all approved (`baseline` = 1.63). Not drawn yet: a person's page, My
List and Favourites with titles, Subscriptions, a collection, History's whole grid (its cards are), the player's error
and loading states (→ phase 8's visual review, or sooner when a phase touches them). Waiting: the owner's look at
1.63 on his TV (the checklist).

## 2. Data integrity and account reliability (1.64)

**On dev (24 Dec):** each account's own things apart (and the guest's), this TV's things from before moved without a
guess, requests and refreshes that can't cross accounts, glances that don't unmark, marks that stay, places ordered
without the clock and kept longer, new-episode checks in turn, safe files. Details: IMPROVEMENT_LOG.md "New in 1.64".
**Second review (24 Dec, 13:46):** account files read off the screen's thread and once; a change's write tried even
when its page closes at once; the account's views never a moment behind a switch; alerts and places follow an
episode's replaced copy; waiting changes given up only after a month of trouble, never by the clock; the screen says
when Shabakaty ends the sign-in. Details: "1.64's second review".
**Last review (24 Dec, 15:22, an external review's findings verified):** a failed write tried again by itself
(bounded) and the screen told once if it can't be; moves between the guest's file and an account's in three steps
that can't lose or double; the move from 1.63 marked done only when written, its owner decided once; unreadable files
put aside; up to 2,000 waiting changes, taken off in batches; a not-watched mark kept when its show leaves Continue
watching; a run's number random. Fault-injection tests for each. Details: "1.64's last review".
**1.63 on the TV (24 Dec, 18:29–19:06):** the owner's ten reports, fixed on dev (IMPROVEMENT_LOG.md "1.63 on the TV"):
the menu's opening, Back with the menu open, the menu's highlight width, shading in short lists, Search freezing, the
poster blur, Up next's width, and the next episode's "Can't reach Cinemana" with its Retry; and the panels darker, the
look he chose to try. Then (22:40) hard-edged pictures on titles opened for the first time, and a title that didn't
open from a person's page: its page's error now says what Cinemana sent. Then (25 Dec) that title opens as its other
entry, a person's page says which copy is dubbed, and search finds shows while the last word is being typed.
Build 198 on the TV (25 Dec 13:22): his list 1–11 seen right but for The Last Man on Earth (fixed again in 199), plus
Home's Back getting stuck (fixed in 199) and the strip's page icon leaving (reworked). Build 200 (25 Dec 14:05): the
icon right; The Last Man on Earth's report showed the cause (an episode, turned down) and Home's Back reached the top
too slowly: both done again in 201, and both seen right on the TV (14:28). Build 202's checks without signing out
(14:55): right but for "Remove from Continue watching" deleting the show's places, and Line spacing's lowest steps
doing nothing: both fixed in 203. Released as v204 on his yes (15:19). Owed by the TV: 203's two fixes (removing from
Continue watching keeps the place, Line spacing from ×1.15), and two accounts with signing out and in (12, 13).
What isn't guaranteed (TECHNICAL_DEBT.md 13h): while writes keep failing, a change is lost if the app is closed before
one succeeds; switched off within seconds of a change, that change can be lost (an older one never, half a file never).
Left for the TV: the checklist in the phase report (two accounts on the TV).

Goals: account separation (one account's history never shown to another, sign-out clears what it should); the
sign-in lifecycle (renewal, expiry, a server that's down; where the highlight starts on the sign-in screen: nothing
is highlighted until a key is pressed, seen in the 1.63 renders); who owns viewing progress (TV vs server); consistent sync
(history, lists, subscriptions); offline changes queued and replayed in order (exists since 1.3x: re-verify);
watch-history accuracy; Continue watching rules (finished, rewound, up next, removed); episode completion; data kept
across updates (safe migrations of DataStore and files: `keptFile`, `episode_looks.json`, `saved.db`); recovery
from interrupted writes (written to `.new` then renamed: extend where missing).
Known inputs: TECHNICAL_DEBT.md #6 (unbounded maps), the cache-vs-files moves of 1.58.
**Acceptance:** tests for each rule (progress ownership, completion, sync order, migration from the previous
version's files); a forced kill during each write leaves readable data (tested at each step since the last review);
sign-out/sign-in with two accounts on the
TV checked by the owner.

## 3. Architecture and codebase refinement (1.65)

Goals: split the oversized files by responsibility (TECHNICAL_DEBT.md #1), consolidate duplicated logic, remove
dead code, clearer state ownership (the global UI singletons, #2), concurrency review, the deprecated focus APIs
(#3), dependency simplification. **Before starting:** tag `dev`; renders must come out unchanged (the baseline
comparison proves a refactor changed nothing visible). **Acceptance:** no file over ~800 lines without reason; zero
deprecation warnings; every render identical to the baseline; all tests pass.
**First pass (25 Dec, the owner's brief of 16:04)**: baseline measured; no deprecated API left (17 warnings to none,
each replacement what Compose itself ran); cancellation goes through in coroutines (`attempt`, one way instead of
three); a window's state reset when a window opens fresh (`UiSession`: the update check at each opening again).
Every render identical to the approved 138; 208 tests. **Next**: regroup `CinemanaRepository` by responsibility and
take out its narrow-edged groups (TECHNICAL_DEBT.md #1), then Backdrops, then PlayerViewModel's seams for phase 4;
the "current episode" rules (#4e) and the screens' own `runCatching` (#4d) when their screens are touched. Not 1.65's
end: the file-size acceptance isn't met yet.
**Final review (25 Dec 17:06, the owner: "as if inherited")**: four weaknesses of the first pass corrected (below in
IMPROVEMENT_LOG.md: a second window clearing the first's state, two cancellation rules left side by side, UiSession's
dependency pointing upward, a state reset written twice); 210 tests; the renders compared again.
**Second stage (25 Dec 17:32, the owner: "move from investigation into implementation")**: the repository regrouped
into seven parts, Backdrops into eleven, the player's decisions, recovery, tracks, the TV's copy and its record made
parts for phase 4, the screens' big files split, the cancellation rule applied everywhere (49 places), one rule for a
show's current episode, ownership of the shared state, what nothing used removed; six faults found and fixed (two the
owner's, on a person's page). **Acceptance met**: one file over 800 lines, with its reason (DesignSystem.kt, 808); no
warnings; the 138 approved renders identical (one new: the person page); 264 tests. Then an independent review
(IMPROVEMENT_LOG.md): no serious defect, four small findings acted on; and the owner's Back in a Home row (its first
card refusing the app's ask on his TV) fixed with a fallback to ◀'s move. **Released 25 Dec as v226**, from build 220's
code, the build the owner tested and approved; three later changes set aside for the next version's first test build. The report: "Cinemana TV 1.65: second stage report" (a doc). Left for later, with reasons:
the facts behind a show's current episode (phase 7), I, Claudius's missing still (TECHNICAL_DEBT.md #20), speed and
memory on the TV (owed measurements).

## 4. Intelligent playback (1.66)

Goals: smarter quality choice, buffering ahead, faster start, adaptive network behaviour, next-episode preparation
(1.49's downloads), cache priorities, recovery from errors and stalls, decoder compatibility (4K, frame-rate
switching), subtitle and audio reliability. Known inputs: TECHNICAL_DEBT.md #4 (untested downloads), #9 (4K drops).
**Acceptance:** the TV numbers in PERFORMANCE.md (time to picture, stalls, dropped frames) taken before and after.

**Stage A done (26 Dec)**: which quality, and when to change it (`player/QualityControl.kt`; IMPROVEMENT_LOG.md, 1.66).
**Stage C done (26 Dec)**: the screen's rate, the decoder, the details panel, audio kept (IMPROVEMENT_LOG.md, 1.66).
**Stage B done (26 Dec)**: caching, the next episode's preparation, startup, seeking. For later: a change with no pause at all
(Media3's `PreloadMediaSource`), to be tried on the TV.

## 5. Performance and resource intelligence (1.67)

Goals: startup, rendering smoothness, memory, network use, image loading, storage, adaptive prefetching, background
work, APK size (29.9 MB in 1.62: fonts 6.2 MB). **Acceptance:** each claim measured on the TV against
PERFORMANCE.md's baselines; budgets met.

**Stage A (31 Dec)**: measuring on the TV, Settings → About → Performance (test builds only). Nothing optimised.
**Stage A done (1 Jan)**: the baseline is in PERFORMANCE.md, with four causes for the stages after it.

**Stage B (1 Jan, test builds 244, 245)**: starting and Home (IMPROVEMENT_LOG.md). Cold 1.0 s and warm 0.26–0.31 s on the TV
(targets met); Home's missed refreshes 7.3 % in 244 (target 5 %): 9.8 % in 245, with more titles opened and closed:
not met, the cause not yet known (PERFORMANCE.md). Moving about: 1.2 %.
246 (244 with the list of stalls): Home 7.4 %, over half of it all while nothing is pressed, the app's thread busy with other
work not yet named (PERFORMANCE.md).
**Stage B closed by the owner (1 Jan 13:17)**. Outstanding: Home's missed refreshes under 5 % (7.4 % in 246), looked at again after Stage C.

**Stage C (1 Jan, test build 247)**: pictures, what's kept and background work. One download for all who want a picture; TMDB asked once;
what's fetched ahead follows the highlight and waits for what's on screen; the thread's work seen by name; stalls counted once.
**Stage D and part of E (2 Jan, test build 282)**: requests, what's read on the screen's thread, work while asleep (IMPROVEMENT_LOG.md). Waiting on the owner's TV.

**Waiting on the TV (279, in 282 too)**: what keeps Home drawing at rest (Performance → At rest: a minute on Home, a minute on Series, a photo).

**Done when**: the work behind the stalls at rest is named on the TV; fewer pictures and TMDB questions asked again than 246's;
no more card pictures waited for; starts as in 244; then Home's 5 % is measured again. After it, only if the photos show it: the
work named, the room for kept pictures, pictures that fail for good.
**247 on the TV (1 Jan 14:01)**: standard test, Home 3.5 % (under 5 %); asked again 3 and 21 (246: 107). Rough test from a cold start: Home 12 %.
Three cold starts: 1.1 s. **Test build 248**: Continue watching's and a title's episodes worked out off the screen's thread; the Stalls page's names.
248 on the TV (15:02): first minute 13 % (14), then 2.2–3.5 % (3.5–5.5). Next: the same test on the same build after a night in standby; then the
first minute (Home's rows gone through again as each part comes) only if it's still rough; then Home come back to (one frame of about 0.2 s).
**Artwork coverage (1 Jan 20:00, test build 258)**: cards without a wide picture take their page's, TVmaze's or an early episode's still. **Done when** the
owner's four anime show one on the TV, no card shows a wrong title's picture, and the standard speed test is as on 254.
**Paused by the owner (1 Jan 17:45) for stabilization**: playback after sleep, backgrounds, the side menu, square people. Stage C's two open points above wait.

## 6. Search and content discovery (1.68)

Relevance; Arabic and English matching, alternative titles, transliteration, typo tolerance; suggestions, history;
related titles; browsing improvements. Existing pieces: Arabic-name search (1.3x), Kurdish/Persian letters (1.56).

## 7. Personalization and an intelligent Home (1.69)

Local recommendations, personal row order, Continue watching intelligence, new-episode discovery, preferences from
viewing, relevant collections, less repetition, Home customization (exists: Settings → Home rows), privacy (all
on the TV).

## 8. Stability and release candidate (1.70) → 2.0

Full regression tests, long sessions, edge cases, dependency review, security hygiene, accessibility, English and
Arabic consistency, visual regression review, performance verification, cleanup. 2.0: consolidated, documented,
upgrade from 1.x checked, release notes, the stable release for the owner's approval.

## Open items

- **Waiting on the owner** (latest first): three one-minute rests (PERFORMANCE.md, build 261); his word before any stable release (2 Jan 08:16); test build 261 (the backgrounds still change, also after sleep); any of his four anime still a poster; his word on releasing 1.67. The stabilization's four points work (1 Jan 18:37).
- **Waiting on the owner's TV** (latest first): 1.66 tested and approved as a whole (31 Dec), without figures: a photo of the panel in a long 4K film (Memory, Frame rate match) would give 1.67 its start; (a 4K film resumed partway and its downloads ahead: seen working, 26 Dec 09:17 and 09:30; no Wi-Fi-off tests: he doesn't do them); 1.66's Stages A and B (the next episode's start, holding ▶, Play from a title's page; a slow connection: one change, said on screen; up again
  once it recovers; a picked quality stays), Settings' arrows in Arabic and the strip beside a panel; 1.64 (v204: removing from Continue watching keeps the place and the
  title comes back when played; Line spacing from ×1.15, each step moving the lines; two accounts with signing out
  and in); 1.63 (v183: the phase 1 checklist: cards beside posters and badges;
  Settings → About → Test builds turned on, which every later version needs); 1.62's looks (fonts, subtitle edges
  and backgrounds, floating panels, the side menu, one colour per title).
- **Owed measurements** (PERFORMANCE.md): time to picture, dropped frames, stalls, startup, memory.
- **Earlier TV checks never reported** (low priority, likely fine from daily use): next episode from the TV's copy
  with Wi-Fi off (1.49); 4K start and "Slow connection" step-down (1.50); holding ▼ on Home and the grids (1.50–1.51).
- **Seen on the TV and approved:** 1.65 (the owner tested 1.65-dev.220 on his TV, 25 Dec 22:25).
- **Seen fine on the TV through use:** the key switch (every update since 1.53 installed), Playback details (1.52,
  owner's photos), Continue watching names at once and the download speed (1.58, 24 Dec), the room following the
  cards (1.60–1.61).
- **For the owner when convenient:** delete the branches `build-node24` and `check-room`; keep the
  `SIGNING_PASSWORD` saved somewhere safe (losing it means a reinstall on Android 9+).
