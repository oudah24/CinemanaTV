# CLAUDE.md: how Cinemana TV is worked on

Read this first in every session, then ROADMAP.md (where things stand and what's next) and the top of
IMPROVEMENT_LOG.md (the latest entries). Open TECHNICAL_DEBT.md and PERFORMANCE.md when the work touches them.
Each fact lives in one document:

| Document | Holds |
| --- | --- |
| CLAUDE.md | How to work: principles, workflow, verification, security, design standards, the owner |
| ROADMAP.md | Phases toward 2.0: status, priorities, acceptance criteria, open items, checks waiting on the TV |
| IMPROVEMENT_LOG.md | What was done and decided, experiments, rejected approaches, verification results; each version's notes |
| TECHNICAL_DEBT.md | Weak spots, temporary solutions, known limits, decisions to revisit, by priority |
| PERFORMANCE.md | What is measured and how, results over time, budgets, measurements still owed by the TV |
| WHATS_NEW.md | The owner-facing list for the next release (it becomes the release text) |
| README.md | What the app is and does, how it updates |

## The product and its owner

- An unofficial native client for Cinemana (Shabakaty) on Android TV and Fire TV: Kotlin, Jetpack Compose, Media3.
- The owner, Mohammed, is an art director. He decides looks, product direction and releases, and tests on his TV:
  a Fire TV Cube (AFTGAZL, Android 9 / API 28, 4K at 59.94 Hz). He uses the app in English with Arabic subtitles.
- Everything works in English and Arabic (right to left). Every `t("…")` phrase needs its Arabic in `ui/Strings.kt`
  (`TranslationsTest` fails otherwise).
- His data is protected: sign-in, history, My List and Favourites, subscriptions, settings, playback progress. A
  change to how something is stored reads the old form and moves it on; nothing is dropped.
- Each account's own things (places, play log, alerts, hidden titles, searches, waiting changes) are its own, in its
  own file (`AccountStore`, since 1.64); the guest's too. Change them for the right owner (the player saves for the
  account signed in when it opened); a request for an account never goes out with another's sign-in. Settings and
  per-show player choices are the TV's. Anything that moves things between two owners' files goes in steps, each
  written before the next (`AccountStore.moveUnclaimed`, `takeIn`), never as two plain writes; a write's failure is
  known (`unsaved`) and tried again by the store, so don't add retries of your own.

## Principles (the owner's Roadmap to 2.0, 24 Dec 2026)

- A change must do at least one of: fix an identified problem, improve real use, simplify, add reliability, use fewer
  resources, give a measured speed gain, ease maintenance, or add a capability with a clear purpose.
- Remove needless work before optimizing it. Fix causes, not symptoms. Keep what works unless evidence says otherwise.
- Speed, correctness, looks and reliability weigh the same. No speculative optimization or abstraction.
- Within a phase: review → baseline → find problems (known and hidden) → past decisions → best practice →
  alternatives → the best justified approach → build → tests → verify → renders → critical review → again, while
  meaningful gains remain. Stay in the phase; note what belongs to later phases in ROADMAP.md.

## Branches, builds, releases

| Branch | Holds | A push there |
| --- | --- | --- |
| `main` | released versions only | builds, tests, publishes release `v<run>` as "latest": every TV's updater offers it |
| `dev` | all work | builds, tests, publishes the pre-release `dev-build` (never "latest"); draws the screens |
| `screens` | the latest dev renders, `CHANGES.md` (compared with `baseline`), `diff/` | replaced by each Screens run |
| `baseline` | the approved renders (the last version the owner approved) | replaced only on approval |

- **Never push to `main`, merge into it or start a release without the owner's explicit go-ahead for that version.**
  Only a push to `main` publishes (`build.yml`: `event_name == 'push' && ref == main`); a manual run never does.
- Version: `versionCode` = run number + 100 (one counter for all branches). `versionName` "1.NN" is the version being
  worked on: raise it on `dev` with the first change after a release. A non-`main` build is "1.NN-dev.<run>", named
  "Cinemana TV dev". A push that changes only notes (`*.md`) builds nothing.
- A development build can't be swapped back for an *older* release without uninstalling (Android refuses lower
  version codes); the next release installs over it. Say so when handing the owner a dev build.
- The dev APK: `https://github.com/oudah24/CinemanaTV/releases/download/dev-build/CinemanaTV-dev.apk`. On the TV:
  Settings → About → Test builds on, then Check for updates (the updater then offers the newer of release and test).
- **Every new version reaches the owner's TV as a test build first** (the owner, 24 Dec 12:13): Settings → About →
  Test builds on, then Check for updates offers it like any update. It's released (pushed to `main`) only after he
  has tried it and said yes. Not by hand (no Downloader): 1.62 can't see test builds, so 1.63 itself, the version
  that brings the switch, comes as a normal release once he says yes.
- Keep a recovery point before a large change: the last release is on `main`; before structural work, tag `dev`
  (this session can't push tags, 403: when `dev`'s app code is the release's, the release tag is the point).
- Leftover branches `build-node24`, `check-room`: this session can't delete branches (403); the owner can.

### Release routine (after the owner says yes)

1. Recheck GitHub (`git ls-remote`). Back up `origin/main` with `git archive` to `/home/claude/CinemanaTV-v<old>-pre<new>`.
2. Check `versionName`, README, WHATS_NEW.md (owner-facing, one plain line per change), the log's state ("Being
   published"). Commit "1.NN: version and notes"; check `main` fast-forwards to it; push `dev`, then `main`.
3. Wait for the `main` build; check `releases/latest`; download the APK
   (`gh api -H "Accept: application/octet-stream" repos/oudah24/CinemanaTV/releases/assets/<id>`) and check: the
   version in the manifest (UTF-16LE); signatures (`python3 -I /tmp/sigcheck/apksigblock.py`): v2 certificate
   `1c9ff4f6…603f87`, v3 `71545bc3…8060` with its rotation record; the four fonts stored and byte-identical to Google
   Fonts' files, the five licence files; the text reader (`libmlkit_google_ocr_pipeline.so`, 21 model files); size;
   differs from the previous release.
4. Zip the released source (`git archive --format=zip` of the release commit) and send it; record the release in the
   log and ROADMAP.md; empty WHATS_NEW.md; set `baseline` to the release's renders (the owner approved them with the
   release), as a commit on top of the last one. Raise `versionName` on `dev` with the next version's first change,
   not alone: alone it would make a test build with nothing in it, which the TV (Test builds on) would offer.

## Verifying work

Say for every claim which of these established it: **source** (read in the code), **tests** (unit tests ran),
**renders** (looked at), **TV** (the owner saw it), or **expected** (not verified). Never present expected as
measured; never invent a number; never weaken a test to make code pass; add a regression test for every defect found.

| Check | How | Limit |
| --- | --- | --- |
| Compiles | `/tmp/tc110/check.sh <src> <log>`: Kotlin 2.3.21 + Compose compiler against Compose 1.10.3 desktop jars and stand-ins (no warnings since 1.65: a new one is a regression unless its reason is written beside it) | Not Android's build: Google's Maven is unreachable here |
| Unit tests | `/tmp/ut/run.sh skip-main` (JUnit 4 against a stub android.jar) | JVM only |
| Tests catch bugs | `/tmp/ut/mutate.sh <file> '<old>' '<new>'`: plant the mistake, the new test must fail | Recompiles only the app's file: for an `inline` function compile the test against it by hand |
| Real build and tests | `build.yml` on every push (tests run first; a failure publishes nothing) | — |
| Renders | `screens.yml` on dev pushes touching `app/**`: Robolectric draws the real composables at 1920×1080; read `CHANGES.md`, investigate every unexpected change | Made-up titles and pictures; not the TV's fonts or speed |
| On the TV | Only the owner | Feel, speed, playback, memory |

- `/tmp` tools belong to this container and may be gone in a new one (they are since 1 Jan 2027). Then check on the branch `check-167`
  (`git push origin HEAD:check-167`, `gh workflow run screens.yml --ref check-167`): built and tested, nothing published; `dev` gets one push at the end.
- Renders: `git fetch origin +refs/heads/screens:refs/remotes/origin/screens && git archive origin/screens | tar -x -C <dir>`.
  Keep them deterministic: fixed clock (`WallClock` in `PlayerShots`), local pictures (`Fake`), `settle()` not sleeps.
- Workflow artifacts can't be downloaded from here (their host is blocked); release assets can.
- Unknown fonts or files from outside go in their own folder; read them with `python3 -I`.

## Security (never break)

- The TMDB key lives only in the GitHub secret `TMDB_API_KEY` → `BuildConfig.TMDB_API_KEY`. Never in chat, code,
  logs or tests; the owner never sends it. Look things up on public pages only.
- Signing: the secret `SIGNING_PASSWORD` locks `app/signing/cinematv-2.p12`. Never run `.github/signing/make-key.sh`
  again. This session can't read secrets.
- No paid services, nothing destructive (branches, releases, data) without the owner. Cinemana's servers are
  unreachable from here: don't route around it.

## Code conventions (1.65)

- One rule for cancellation (Attempt.kt): in any coroutine (the data layer, view models, background work, screens),
  a block that suspends is caught with `attempt { }`, and in a `try`'s `catch` call `stopIfCancelled()` first. The
  coroutine's own cancellation goes on; anything else, a timeout or an interrupted scroll inside included, is a failure
  to handle. Never check a `CancellationException`'s type (only in a non-suspend helper, as TmdbMatcher's
  `unlessOffline`). `runCatching` stays for blocks that don't suspend (a focus request, a parse), outside coroutines,
  and in `finally` blocks (cleanup that must run while cancelled). State that must end however a step ends (a
  "checking" flag) is reset in a `finally`.
- State a window of the app shares through an object (a pop-up, a toast, a focus memory) gets a `reset()` beside it and
  a line in `UiSession.start()` (UiSession.kt, beside MainActivity, which reports each window opened and closed); what
  belongs to the app (settings, caches) doesn't.
- Cinemana is asked once for what several want at once (`OnePerKey`, in `Catalog`); requests no one waits for go through `Behind.ask`, the request alone;
  work that waits for the app to be on screen uses `Quiet.untilShown()`, never a look every second (1.67).
- What the first screen doesn't need waits for it: `HomeReady.await()` (1.67). No `BoxWithConstraints` around a lazy row inside a
  list: its items can't be made ahead (a page tells its rows' width with `LocalRowWidth`).
- A picture loader gets `PictureLoads.Shared` as its first fetcher (one download for all who want a picture; 1.67), and pictures wanted
  only later go through `PosterWarmer` or `PictureLoads.keep`, never a request of their own. A picture on show stays until the next is ready
  to draw (`HeroBackdrop`); what's fetched ahead never waits for a quiet moment without a limit.
- A page's address says what it was opened with, not what it has come to: one that plays is never restored (`Reopening`).
- A list that places its items its own way implements `GlidingSpec` (the app's glide, set once); a focus group that
  redirects uses `onEnter`/`onExit` with `goTo` (Helpers.kt), as Compose runs them.

## Design standards

- One design system: `ui/theme/Theme.kt` (colours `C`, sizes and shapes `Ui`, text `Txt`, motion `Motion`),
  `ui/components/DesignSystem.kt` (`OptionRow`, `SidePanel`, `AppDialog`, `ChoiceList`, `EmptyState`), one sliding
  white highlight per list (`Glide.kt`). New screens use these, not new one-offs.
- Type: Google Sans for both scripts (the original variable file, unmodified: it's Google's trademark; Android 7 and
  older use the TV's font). Text that can wrap uses `linesFor(text)`: Arabic gets 1.7 times its size between lines
  (2.0 with vowel marks), English keeps its spacing.
- People: `PersonPhoto` only (square, the cards' corners, cut from below).
- Subtitles: `SubtitleText` only (fonts, edges, a background per line, line spacing by each font's measured reach).
- Panels float 16 dp from the edges with 24 dp corners, as wide as their content (side panels 260–400 dp, the side
  menu 168–280 dp). The room behind pages takes the highlighted card's main colour (Oklab, lightness 0.17).
- Looks are the owner's decision: show renders before publishing a visual change; no unrelated redesign during
  engineering phases.

## Working with the owner

- Short, plain sentences; no jargon unless it changes a decision. Don't ask him to pick between routine technical
  options: decide, and say why in a line.
- End of a phase: discovered, improved, removed or simplified, verified, unverified, tests, known limits, the dev APK,
  a TV checklist, the recommended next step. The TV checklist holds only what needs the TV; for each: what to do,
  what to look for, what's expected, what to report if it fails.
