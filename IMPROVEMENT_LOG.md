# Cinemana TV: improvement log

What was done, decided, tried and rejected, and how each was verified (newest first), then each version's engineering
notes. Facts here were checked; anything not checked says so. How work is done: CLAUDE.md; what's next: ROADMAP.md;
known weak spots: TECHNICAL_DEBT.md; measurements: PERFORMANCE.md.

## Current state (2 Jan 2027)

- **The owner, 2 Jan 08:16: "Don't release a stable version until I tell you so."** 1.67 waits for his word; `main` stays 1.66 (v239).
- **1.67 Stage D and part of E** (the owner's brief, 2 Jan 10:51), test build 282, four commits after 279 (`e33efba`: the point to go back to). Home's drawing at
  rest wasn't touched. Found in the source, each shown by a test that fails with the old code put back (**tests**: 10 of them):
  (1) a show's episodes and a title's files were asked for twice when its card's loading ahead, its page or Play wanted them at once: `OnePerKey` for all
  (`Catalog`), 4 s patience at most, 1.5 s for Play. (2) My List, Favourites and History asked twice on their first opening. (3) Genres asked for by Movies and
  Series each, and a failure left them empty until the page was made again. (4) Two loads of Home could run together, and the older rows land over the newer
  (after a change of parental level or language). (5) The Arabic filter on a bad connection never showed the titles of the pages before the one that failed.
  (6) "More like this", "Because you watched", a person's titles and the history's refresh could fill all five of the client's places before what you open: `Behind`
  (5 of them together, 3 more places kept free). (7) A TVmaze lookup was asked again when the first who wanted it had left. (8) The watch history's copy was read on
  the screen's thread after each episode watched; History was put in order there, and each of its cards looked through all that's kept. (9) Asleep, three
  workers looked every second whether the app was back: they wait now (`Quiet.untilShown`). TVmaze's episodes in memory: 150 shows at most.
  *Looked at and left*: picture sizes, the two picture caches, retries, the update check, the player's timers, list keys: no fault found. **Expected**, for the TV: fewer
  requests, a shorter wait on Play and pages right after opening a title, a shorter pause on Back after an episode.
- **Home draws at every refresh at rest, whatever is highlighted** (**TV**: his three one-minute tests of 261, 09:22 to 09:27; about 40 % of a core). The cause isn't
  known: nothing made here does it, as Android 9 either. So test build 279 has the TV name it: Performance → At rest (PERFORMANCE.md). Nothing else changed in it.
- **Build 261 on the TV** (his photos, 08:15): the slideshow's loads are down to what's on screen; whether Home draws more than it should at rest is open (PERFORMANCE.md). No code changed.
- **Backgrounds changed all night while the TV slept** (found in the owner's photos of 258, 2 Jan 06:45), fixed in test build 261. 3,837 backgrounds loaded,
  95 % from the TV's copies, in 42 minutes on screen: at the setting's 9 s each that's 9.6 hours, the night. `Slideshow`'s turns wait by the clock, which goes on when
  the app is out of sight (animations stop by themselves). Now none change until the app is back on screen, and the picture on show then has its whole turn.
  Older than 1.67 (**source**). The app's other repeated work was looked through: it waits when hidden, or belongs to the player's own pages. **Tests**: asleep a minute, none change (without the fix: 7). **Expected**: the TV's figures after a night.
- **The owner on build 258** (2 Jan 06:52): "The cards images now working better". The four anime aren't named one by one. His night's test: PERFORMANCE.md.
- **1.67 artwork coverage** (the owner, 1 Jan 20:00: cards showing a poster though the title's page has wide pictures), test build 258. Causes, read in the
  code; what the sites have, read on their public pages (TMDB's picture pages can't be read from here):
  (1) a card took its page's pictures only if the page had been opened *before* the card was first looked up, and only TMDB's; (2) a page's backgrounds
  come from TVmaze too, which a card never asked; (3) a card with no wide picture was then kept so for a month, and nothing told it of a later find;
  (4) Cinemana shortens anime's Japanese names, and a show's other names were only taken when the same in full.
  *The four*: Majutsu wo Kiwamete… and Tensei Shita Daiseijo: TVmaze has one background each (1, 2), and TMDB has the first under its English name (4). Kashita
  Maryoku: TMDB's "Magic Repo Man", also known as "Kashita Maryoku wa Ribo Barai de Kyousei Choushuu" (4). Tsuihou Sareta Tensei Juukishi: TVmaze has
  posters only; it needs TMDB's picture (4) or a still. Whether TMDB's search brings them up by the short name: **expected**.
  *Now*: `CardArt.spare`, for a title TMDB has no plain wide picture for: its page's and TVmaze's backgrounds, then stills of season 1's first three episodes
  (TMDB's at 780, TVmaze's), used only when the text reader sees nothing on them (the title written big: as it is, without a name over it).
  Order: TMDB's picture with the title, plain with the logo, plain with the name, spare, poster, name. `CardLooks.finish` asks for them behind the
  cards on screen, one title every 2.5 s, never during a video; the card on screen changes when they come (`improved`), its old look staying
  until they're read. A page tells its card (`TitleBackgrounds.found`). Kept cards without a picture show as they were and are completed (version 10); then
  due again after 3 days (a month before), or a week with spare ones. `namesSame`: a Japanese name's beginning (two words, 12 letters), spelling evened
  out; the only such result, and only when nothing surer is found. TVmaze's pictures only when its show has the same IMDb id or one of its names: the page itself is
  less strict (the year and TVmaze's search), left as it is.
  *Rejected*: TMDB's pictures marked in other languages (a Japanese title under ours); asking TVmaze before a card first shows (slower cards). *Not
  covered*: a still only Cinemana has (its size isn't known). TVmaze has no card-sized copy: its smallest sharp file is downloaded once and made at the card's size.
  Verified: **tests** 372 + 113 on GitHub (15 new, and a card changing on screen); **renders** 94, 95 (English, Arabic), the others as before. **Expected**: real titles on the TV.
- **The owner on build 254 (1 Jan 18:37): "They worked"**: the four points below are confirmed on the **TV**, in his words, without details (whether a
  whole night of sleep was part of it isn't said). Not a go-ahead to release.
- **1.67 stabilization**, test build 254 (the owner's four points, 1 Jan 17:45; performance work paused, Stage D not begun). Causes, each read in the code:
  *Episode 19 started again after the sleep timer on 20*: the next episode starts inside the player, whose page keeps the address it was opened
  with ("player/19"). The TV asleep, Android closes the app, and later opens it on its saved pages: 19, finished, from its start, and 19's new place
  took 20's in Continue watching. Now a window that was playing when the app was closed starts on Home (`Reopening`, `MainActivity.onCreate`); a
  finished sleep timer (either kind) takes the app back to Home once the TV sleeps; the TV's own Continue watching link is followed once; a title still
  loading when the app is left waits paused, and no next episode starts out of sight. Pages that don't play come back as before.
  *Backgrounds slower*: Stage C's own doing (247, 248): the next visit's picture was fetched after 5 s and a quiet moment, so moving on sooner it never
  was, and each visit starts with another picture: from the internet. Now after 2.5 s, waiting 2 s at most; and a visit whose planned picture isn't
  on the TV starts with one that is (`startOrder`). *The plain colour between titles* (older): the last picture faded out whatever the next one's state.
  Now it stays until the next is ready to draw (2.5 s at most) and is covered by it; a fade is never cut short; only the last title wanted comes; a picture
  that doesn't load gives way to the next, then to Cinemana's. Tried first: starting the next fade at once; it dropped the picture underneath (the new test).
  *No zoom on Back*: it was played only if the picture had been carried on the way in. Now it goes by what's there on the way back, also from a title
  opened from Continue watching.
  *The side menu not lighting the page*: whether the menu opens was decided a frame after the highlight came in, from the last key and 0.7 s; out and in again
  within a frame (or a stall), it wasn't asked at all, and the highlight was on the closed strip. Now the way in itself opens it (`onEnter`), on the page
  you're on; any key on a stuck strip does too; nothing to go back to on the page: offered until it takes it.
  *People*: square photos, 112 dp (round, 96), the cards' corners, growth and ring; cut from below so faces stay; TMDB's larger photos (`h632`); the person's page too.
  Verified: **tests** 357 + 111 on GitHub (the rules of what opens after sleep, not the sleep itself); **renders** looked at (menu frames one frame earlier, Home's picture no longer dims in a change, people). **Expected**,
  for the TV: all four as the owner sees them, and real faces in the squares. The workspace was replaced before this work: no local compiler any more.

- **1.67 Stage C, second build** (the owner's photo of three cold starts, 1 Jan 14:13), test build 248. The season matching seen on Settings led to
  the cause: Continue watching's cards check their episodes' looks 4 s after each start, on the screen's thread. Moved off it
  (`EpisodeLooks.episodeLook`, `episodeExtras`; `DetailsViewModel`), and `SeasonMatch.seasons` counts each season once (the same answers). The thread
  watch passes over classes the build merged (R8 marks them with a field). Nothing of the look changed. 2 more unit tests, 3 planted mistakes caught.
  His photos (15:02): better after the first minute, which itself is as it was (PERFORMANCE.md). No further change until the night's test.
- **1.67 Stage C: pictures, what's kept, background work** (the owner, 1 Jan 13:17, closing Stage B with Home's 5 % outstanding), test build
  247. Nothing of the look, the player or the budgets changed. What was found in 246 and what each change answers: PERFORMANCE.md.
  *One download*: `PictureLoads.Shared` stands before the picture loader's own fetcher: the second to want a picture waits for the first
  one's download, then takes the TV's copy. First written as an interceptor; rejected on review: a card whose picture was already in memory
  would have waited too. What's on screen waits 1.5 s at most behind one fetched ahead. `Tmdb.get` does the same for its questions.
  *Ahead*: `AheadQueue`, three lines: the 4 cards the highlight is going to (the latest wish only), what a page or row has in sight, and the
  rest, one title at a time after 2.5 s of rest. All of it waits while pictures on screen load (4 s at most), an arrow moves, a page
  turns or a big picture fades in. Pictures fetched ahead are kept without being made (they were decoded and let go).
  *The next visit's background*: kept on the TV only; it was made at the screen's size and pushed out pictures in use.
  *Diagnostics*: `MainWatch` names the work on the app's thread instead of the page's guess ("Probably", removed); "Placing" and "Drawing" are
  one; a stall's wait for the frame before it is that one's. Failures by why, and downloads made before, counted.
  13 more unit tests (8 planted mistakes, each caught), 3 tests of the real picture loader on GitHub: all pass. 247's file checked: version
  code 347, both signatures, no compiler warnings; the released v239 untouched. His photos (14:01): PERFORMANCE.md; the
  standard test has Home at 3.5 %, a rough one from a cold start at 12 %. Nothing changed in the code since.
- **1.67 Stage B, measuring the stalls** (the owner, 1 Jan 12:43), test build 246. 245's rendering changes undone: the app's
  screens are 244's line for line (checked with git; the render test of coming back to Home stays). The Performance page lists
  the longest stalls with Android's own parts, and adds all of them up by moment (`Stall`, `Stalls`, `Before`); the figures before it
  are counted as they were; the parts are only asked of Android for a frame of 80 ms or more. What's measured and what's a
  guess, and the standard test: PERFORMANCE.md. Nothing optimised. His photos (13:09): the misses are mostly at rest, not in moving
  or coming back, so 245's guess was wrong; the work in the way isn't named yet.
- **1.67 Stage B, second round** (1 Jan, his photos of 244: PERFORMANCE.md), test build 245. Starts meet the targets; Home's missed
  refreshes didn't (7.3 %). Home come back to from a title was still made whole in one frame: now the highlight's row at once and
  the rows below it a card a frame (`CardsMade(back)`), behind the same fade. ▼ or ▶ pressed in the first moment made all of Home at
  once (the 273 ms of 244): now only the card it goes to (`CardsMade.pressed`). 2 more unit tests, a render test of coming back.
  On his TV (12:37): no gain on Home (9.8 %, worst 558 ms); undone in 246. The
  guess behind it was from the code, not measured: the next step measures first.
- **1.67 Stage B: starting and Home** (the owner, 1 Jan 11:44), test build 244 on `dev`. Nothing of the look changed; the
  measuring (`perf/`) untouched.
  *Starting*: Home's saved rows are read while the window is being made; what the first screen doesn't need waits until
  Home answers the remote (`HomeReady`: the player's parts, the videos kept, pictures further down, the whole history,
  Cinemana's fresh Home while the saved one shows; 4 s at most). Home's rows stay in memory (`Catalog.homeNow`): a window
  opened again has them at once, and the settings, places and alerts start as last read instead of empty.
  *Home*: on screen a card a frame, the top row's first two and the highlight first (`CardsMade`); ▼ in that moment makes
  the rest and goes down. A row below the screen is made between frames, card by card: `TvRow` was in a
  `BoxWithConstraints`, which hides its cards from Compose's making ahead, so a whole row was made in one frame (found in
  Compose 1.10.3's code). Home's page no longer reads the highlighted card, so a step along a row redraws the top only.
  Fresh rows equal to the shown ones stay the same objects (`keepSame`). The history is put in order off the screen's thread.
  *Requests*: the watch history's first and last page tell whether it changed (`WatchedMark`, each account's own; read whole
  once a day, and whenever they differ); Home sent less than 10 minutes ago isn't asked for by a window opened again
  (only if every part came; Home in the side menu always asks); the update check likewise, if it found nothing (a cold start
  and Settings always ask); a title's details asked for by two at once is one request.
  *What to know*: an episode taken out of the history on another device and one watched there at the same moment still show
  (either page differs); fresh Home rows may come up to a second later than before, after the highlight is there.
  Rejected: holding the first picture until Home is ready (a dark screen for longer); splitting the saved file to read the
  top rows first (the whole read now runs beside the window's making).
  Verified: 331 unit tests (6 new, `HomeOpeningTest`); render tests open the real Home: the highlight there within 8 frames,
  ▼ at once and later, ▶, ▲ (render 90); 146 renders the same, 83–84 as before by their memory figure; 0 build warnings;
  signed as 1.66; 30,025,824 bytes. Every gain in time is **expected** until the TV shows it. Build 243 wasn't published (a
  storage test failed by the clock on a slow machine: TECHNICAL_DEBT.md).

- **1.67 Stage A: measuring on the TV** (the owner, 31 Dec 17:53), on `dev`. New `perf/`: `PerfCounts.kt` (plain counting,
  tested), `Perf.kt` (what listens), `PerfReport.kt` and `PerfScreen.kt` (the page). Uses what's there: Android's frame
  times, Coil's and OkHttp's own listeners; no dependency added. Only in test builds. Nothing optimised. What each figure
  is and isn't: PERFORMANCE.md. Rejected: JankStats and Macrobenchmark (a dependency; a computer needed); a log file to
  send (a photo does). 10 tests (`PerfTest`), four planted mistakes caught; renders 85–89.
  Renders 83–84 differ from the approved ones by one number: the Memory line shows the drawing computer's own memory.
  Test build 241 (240 failed on a wrong check in a new test, nothing published): 325 tests, 0 build warnings, 146 approved
  renders the same, 30,009,440 bytes, signed as 1.66. Every figure on the TV is still to come; that a release leaves the code out is expected (from the constant), not checked.
  **His photos (1 Jan, 22 of them)** gave the starts and showed three mistakes of the measuring, corrected in 242: "slow" was
  100 % with 1.2 % missed (Android's frame time holds the wait for the screen, two refreshes on the Cube: now the app's own
  work, and misses from the refresh a frame was really drawn for); "opening a page" could be the frame before it (16 ms:
  now the first whose work ended after the page was opened); "graphics 0 MB" is "the TV doesn't tell". Starting has its own
  row, apart from Home's. The third tab's columns no longer run together; the session's length in minutes and seconds.
  **The baseline (1 Jan 11:36, 242)**: browsing and an hour, in PERFORMANCE.md. The corrected figures agree with each other
  ("slow" 4–5 %, missed 5–6 % in all). Stage A is complete.

- **1.66 released as v239** (the owner, 31 Dec 12:26: "I have completed physical testing of 1.66-dev.238 and approve it for
  stable release"), from build 238's code (release commit 3d59db6: 8b4a93c and notes only). Checked here:
  `releases/latest` = v239 (not a pre-release, tag = 3d59db6), its text WHATS_NEW.md; the APK 1.66.239, versionCode 339
  (1.65: 326; the last test build: 338), com.cinematv.app; v2 1c9ff4f6…603f87, v3 71545bc3…8060 with its rotation record
  (as 1.65: it installs over 1.65 and every test build); the four fonts stored and the source's byte for byte, the five
  licences, the text reader and its 21 model files as 1.65's; 29,993,056 bytes. Against build 238, entry by entry: only
  what the channel and number change. 315 unit tests, no build warnings; Screens for 8b4a93c: 139 as approved, 9 new.
  Source backed up before (`/home/claude/CinemanaTV-v226-pre1.66`); `baseline` = 1.66's 148 renders. His test brought no
  figures: the numbers of PERFORMANCE.md end at build 231's. versionName 1.67 since Stage A.

- **1.65 released as v226** (the owner, 22:25: "I have completed physical TV testing of version 1.65-dev.220 and
  approve the architectural refinement work"), from build 220's code (release commit c975bc6: `app/` back to 34adc87,
  notes besides; the three changes made after 220 set aside for the next version: "The release" under 1.65).
  Checked here: `releases/latest` = v226 ("Cinemana TV build 226", not a pre-release, tag v226 = c975bc6), its text
  WHATS_NEW.md; the APK 1.65.226, versionCode 326 (1.64: 304; the last test build: 325), package com.cinematv.app,
  "Cinemana TV"; v2 1c9ff4f6…603f87, v3 71545bc3…8060 with its rotation record (as 1.64: it installs over 1.64 and over
  every test build); the four fonts stored and byte-identical to the source's (Google Fonts' files; the 3 KB library
  one besides), the five licences; the text reader for both chips and its 21 model files, the same bytes as 1.64's;
  29,960,288 bytes (1.64: 29,943,904), a different file. Against the tested build 220, entry by entry: only what the
  channel and number change (manifest, signatures, `classes.dex`'s build constants, resources' app name, the start-up
  profile). Before publishing: 264 unit tests here and in GitHub's builds 225 and 226; Screens 106 (the release
  commit): the 80 render tests passed, 137 renders byte for byte the approved ones, 51 within its known 3 pixels,
  render 80 new. Source backed up before (`/home/claude/CinemanaTV-v204-pre1.65`); `baseline` = 1.65's 139 renders
  (Screens 106, on top of 1.64's). versionName stays 1.65 on dev until 1.66's first change. 1.66 not started (the
  owner: "Do not begin version 1.66 until I provide its dedicated development instructions").

- **1.64 released as v204** (the owner, 25 Dec 15:19: "I think we can publish the update, it is ready"), from build
  203's code (release commit e41ec7a: notes only on top of 52aef7f). Tried on his TV through the test builds 196–202
  (his reports under "New in 1.64"); not tried there: 203's two fixes (removing from Continue watching keeps the
  place; Line spacing from ×1.15), and two accounts with signing out and in (tests here only). Checked here:
  `releases/latest` = v204, not a pre-release, its text WHATS_NEW.md; the APK 1.64.204, "Cinemana TV", v2 1c9ff4f6…
  603f87, v3 71545bc3…8060 with its rotation record; the four fonts stored and byte-identical to the source's
  (Google Fonts' files; the same five font files as 1.63, the 3 KB library one besides), the five licences; the text
  reader for both chips and its 21 model files, the same as 1.63's; 29,943,904 bytes (1.63: 29,894,752), a different
  file. Source backed up before (`/home/claude/CinemanaTV-v183-pre164`); `baseline` = 1.64's 138 renders (Screens
  85, on top of 1.63's). versionName stays 1.64 on dev until 1.65's first change. 1.65 not started.
- **The owner's first look at 1.63 on his TV** (18:29–22:42: his reports with photos): fixed on dev, each in a test
  build; he chose the darker panels (B, 22:08). Details: "1.63 on the TV" under "New in 1.64".
- **1.64 on dev: data integrity, account isolation and the app's logic** (the owner's brief of 12:29, which named it
  "version 1.63": the next version, 1.64 here). What was found and done: "New in 1.64" below. Then a second,
  independent review of it (the owner, 13:46: "assume that the previous implementation was created by a different
  engineering team"): "1.64's second review"; then a last, targeted one of an external review's findings (15:22):
  "1.64's last review". Waiting: the owner's test of the test build on his TV (ROADMAP.md, phase 2). Not started:
  1.65 (the owner's next prompt, 13:45, is kept until he has tried 1.63 and 1.64 and says so).
- **1.63 released as v183** (the owner, 12:13–12:16: "Why not do it as a normal update?", "it is actually only on my
  TV, no one else uses it": the app is on his TV alone). His 1.62 can't see test builds (the switch comes with 1.63),
  so 1.63 went out as a normal release; from 1.64 every version reaches his TV as a test build first and is released
  only on his yes (CLAUDE.md). Checked here: `releases/latest` = v183, its text WHATS_NEW.md; the APK 1.63.183,
  "Cinemana TV", both keys (v2 1c9ff4f6…, v3 71545bc3… with its rotation record); the four fonts stored and the same
  files as the source's (Google Fonts'; a 3 KB font of a library's, also in 1.62, besides), the five licences; the
  text reader for both chips and its 21 model files; 29,894,752 bytes (as 1.62: the file rounds up), `classes.dex`
  7,299,576 (1.62: 7,292,716). Source backed up before (`/home/claude/CinemanaTV-v175-pre163`); `baseline` = 1.63's
  74 renders (Screens 60, on top of 1.62's). versionName stays 1.63 on dev until 1.64's first change: raised alone
  it would make a test build with nothing in it, and the TV (Test builds on) would offer it. He hasn't seen 1.63 on
  the TV yet: the phase 1 checklist applies to the release.
- **The owner's "Roadmap to 2.0" (24 Dec 10:43)** set the way forward (ROADMAP.md). Done on dev so far:
  - Reviewed: branches (main, dev, screens; leftovers build-node24, check-room), 65 releases (v175 = 1.62 latest),
    104 commits on main since 17 Dec, 59 Kotlin files / 21,909 lines, 117 unit tests + 49 renders, two workflows,
    17 deprecation warnings, no TODOs; findings in TECHNICAL_DEBT.md.
  - Found: a manual run of the build on main would have published a release (the condition was the branch only);
    development builds read exactly like releases ("1.62.172"); the renders drew the player's "Ends at" from the
    real clock, so 8 player renders changed every run (found by the new comparison: run 53 → 54).
  - Done: releases only from a push to main; development builds "1.63-dev.N", "Cinemana TV dev", published as the
    pre-release `dev-build` (build 177 checked here: version 1.63-dev.177, the name, both keys; `releases/latest`
    still v175); Settings → About → Test builds; renders compared with the approved ones (`baseline` = 1.62, run 56,
    the same as 1.62's renders but for the fixed clock: checked by the comparison); `WallClock` for the renders.
  - Documents: CLAUDE.md, ROADMAP.md, TECHNICAL_DEBT.md, PERFORMANCE.md new; README trimmed to what the app is; its
    "New in" notes moved to the end of this log; this log's weaknesses, assumptions, TV checks and next steps moved to
    those documents (no fact kept twice).
  - New renders (50–59) and what they showed (renders, read at full size):
    - A title with no wide picture shows its poster at the card's end. On Continue watching and History cards the
      time left ("62m left") was written over the poster's bottom, where posters carry their own title and credits.
      Now the bar and the time stay beside the poster, as the name does (`CardProgress` reserves the poster's room,
      `posterRoom`, told by `PosterBanner` through the card's `BadgePlace`; read while laid out, so it's right from
      the first frame). A History show at an episode has no room left for the time beside the episode and the bar:
      the time is left out there (the bar says how far). Measured in Google Sans 12 sp semibold: "62m left" 43 dp,
      "S2 · E4" 35 dp, the Arabic "62 د متبقية" 55.5 dp; beside a poster a 190 dp card leaves 97 dp, a History cell
      (201 dp) 104 dp. Test: `StatesShots.timeBesidePoster` draws the card as 1.62 did (overlap found) and as now
      (none); the Continue watching render checks both of the film's times.
    - A long name in a card's top corner ran under the card's badge (Continue watching's UP NEXT, NEW EPISODE;
      History's WATCHED): the name's box was three quarters of the card (or up to the poster), and a badge takes up to
      about 105 dp of the end (the Arabic "تمت المشاهدة"). Now the name's box ends where the badge begins
      (`badgeRoom` measures the badge as `CardBadge` draws it, from the same sizes; `clearOfBadge` for names on
      pictures, `PosterBanner`'s end beside a poster), 10 dp before it. Test: `StatesShots.nameBesideBadge` draws
      1.62's box (overlap found); the Continue watching render has long names with Up next and Watched (none).
    - Searched words were quoted “…” in Arabic too, where they stand back to front; Arabic quotes «…» now
      (`Labels.quoted`, as the Arabic phrases already did), the Google-account message's Arabic too.
    - The update pop-up's render was a copy, not the real body (its wrapped notes didn't hang under their words; the
      app's do): `WhatsNew`, `releaseNotes`, `updateSubtitle` now shared by the pop-up and its render (and tested).
    - The test build's notes on GitHub began with two lines meant for a person reading the page; the TV lists the
      notes under "What's new", so they're WHATS_NEW.md alone now, as a release's are. Settings → About → Test
      builds' line shortened to one line ("Updates also offer versions still being tested").
    - Checked and fine: Arabic brackets turn correctly (pixels read: the opening one faces the words it opens);
      Continue watching's Up next, progress bars right to left in Arabic, long titles (two lines, "…"), names on
      cards with no picture, loading placeholders, the exit pop-up.
    - Screens 59 drew "48-settings-subtitles-classic" with Google Sans instead of the stored "TV default" (nothing
      in the change touched it; 57 and 58 drew it right): the settings come from the TV's files on their own thread
      and the page had been drawn first. The render now waits until the page shows "TV default" (`page(shows=…)`,
      at most 8 s of the screen's clock, else it fails). TECHNICAL_DEBT.md #11.
    - Sign-in screen rendered (60, 61) for the first time.
    - A push that changes only notes (`*.md`) no longer builds (it made a new test build identical but for its
      number). A release push to main carries all of dev's changes since the last release, so it always builds.
  - The test build for the owner: dev-build 182 (431a41a), checked here: version 1.63-dev.182, named "Cinemana TV
    dev", signed with both keys (v2 1c9ff4f6…, v3 71545bc3… with its rotation record); `releases/latest` still v175.
    - Rejected: a narrower error message for narrow places (every use is a full page; the render's half-width column
      was the test's own layout, now given the page's margin).

- **Published: 1.62** (owner's go-ahead 24 Dec 10:24; README "New in 1.62"): everything in the entries below, done on
  dev since 1.61. Release v175 (1.62.175, main bb483ae), built and tested on GitHub (116 tests; 49 render tests on
  dev), checked here: version 1.62.175; the original key for Android 8.1 and older, the new key with its record for
  Android 9+; the four fonts stored uncompressed, byte-identical to Google Fonts' files (Google Sans 4,974,940,
  Cascadia Code 727,940, Lateef semi-bold 242,260, Alyamama 220,572), their five licence files, IBM Plex gone; the text
  reader inside (21 model files). 29,894,752 bytes (1.61: 24,123,173; classes.dex 7,273,140 → 7,292,716). Not yet
  seen on a TV.
- **09:58, the owner:** uses the app in English with Arabic subtitles: "make sure it always looks good". Done on dev:
  subtitle lines by each font's measured reach (Arabic, Arabic with marks, Latin), never touching at any Line spacing;
  background boxes fitted to each line's letters (joined when close, separate when far apart); 116 unit tests here
  (each rule shown to fail its test without it); a new render of Arabic subtitles at the settings' edges. Build 172
  green, 49 render tests green (Screens 54, 4590b3a), looked at here: plain and vowel-marked Arabic, ×2.0 (separate
  boxes), ×0.9 (close, not touching), 140 % with outline and background, Lateef; a mixed English/Arabic cue's boxes
  each fitted to its line and joined.
- **09:43, the owner on the renders:** Arabic lines too close (Google Sans's Arabic is taller than Plex's). Done on
  dev (3cc147d): lines with Arabic 1.7 times the size apart (subtitles by each font's own Arabic); 114 unit tests
  here; build 170 green, 48 render tests green (Screens 53), looked at here: Home's Arabic story, About in Arabic,
  the subtitles (Google Sans, and per-line backgrounds) clear of each other; English spacing unchanged.
- **09:20–09:24, the owner:** Google Sans as the app's font; five subtitle fonts; subtitle edges (outline, sharp
  shadow…); the subtitles' background per line. Done on dev (05597fd; README "New in 1.62"); 111 unit tests here; build
  168 green, 47 render tests green (Screens 52), looked at here: the whole app in Google Sans, English and Arabic
  (weights distinct, no Arabic letter cut); the five subtitle fonts each with their Arabic (05-subtitles); the five
  edges and the background per line over a bright picture (09-subtitle-edges). The fonts are Google Fonts' own
  files, unchanged (google/fonts ba5b6e5). The APK's size is measured at release (expected about 30 MB: the fonts
  are 6.2 MB, kept uncompressed; Plex's four files were 1 MB).
- **08:53, the owner on the renders:** panels too wide for their content. Done on dev (d355c4c): the side menu as
  wide as its longest name (168–280 dp), every side panel as wide as its lines (260–400 dp, stretching when they
  change). Build 166 green, 46 render tests green (Screens 51), looked at here: the side menu 168 dp in English
  (its minimum; the names need a little less) and about 190 dp in Arabic; a short list of choices 260 dp; a series'
  card menu fits "Mark the whole series as watched" in full (about 362 dp); About 400 dp; the episodes 360 dp.
- **07:12–07:23, the owner:** the room about 10 % darker (Oklab lightness
  0.19 → 0.17), as the owner asked after checking 1.61 (07:12); one room colour per title (Continue watching's cards
  give their title's own picture, 07:14); Picture ‹ › and Episode names ‹ › in the card menus (07:18); the side menu and
  side panels floating with rounded corners, a step lighter (07:23). README "New in 1.62". 107 unit tests here;
  on GitHub (dev 5cff844): build 164 green, 44 render tests green (Screens 50), looked at here: the card menu and the
  side menu float with rounded corners in English and Arabic, as do the player's panels and the Subtitle style panel;
  a Continue watching card with a blue episode picture lights the room purple, its title's own colour. Renders use
  made-up pictures, not the TV.
- **The owner's checks (07:12):** Fire TV Cube (AFTGAZL), 3.47 GB free of 12.83 GB inside: not short of space, so
  the cache being cleared (the last suspicion for slower pictures) is unlikely; speed left as it is. Continue
  watching's names at once: yes. The room follows the cards: yes, "good now most of the time". Download speed:
  changes every second, "nothing downloading" when idle (36.9 Mbps measured on House).

- **Before that: 1.61, a card's main colour** (owner's go-ahead 24 Dec 00:09; README "New in 1.61"): release v157
  (1.61.157, main 0b7da45), built and tested on GitHub (106 tests; 39 render tests on dev), checked here: version
  1.61.157; the original key for Android 8.1 and older, the new key with its record for Android 9+; 5 fonts, the
  licence and the text reader inside. 24,123,173 bytes (a different file from 1.60: classes.dex 7,272,516 →
  7,273,140). Checked on stand-ins for the owner's cards; on the owner's TV: "Amazing" (24 Dec 00:36).
- **Before that: 1.60, the room's colour from the highlighted card** (owner's go-ahead 23 Dec 23:18; README "New in
  1.60"): release v152 (1.60.152, main 30ae6a2), built and tested on GitHub (102 tests; 39 render tests on dev, the
  new `roomFollowsTheCards` among them), checked here: version 1.60.152; the original key for Android 8.1 and older,
  the new key with its record for Android 9+; 5 fonts, the licence and the text reader inside. 24,123,173 bytes (a
  different file from 1.59: classes.dex 7,268,944 → 7,272,516). Not yet seen on a TV: whether the colour still
  stops while moving along a row is for the owner to see (its cause on the TV wasn't seen; the release notes say
  it no longer does, which is expected, not checked).
- **Before that: 1.59, the room deep and dark** (owner's go-ahead 23 Dec 22:17): each title's room its cover's hue at
  one deep lightness (Oklab 0.19), richer colour (README "New in 1.59"). Release v148 (1.59.148, main 7bb5edb), built
  and tested on GitHub (101 tests; 39 render tests on dev), checked here: version 1.59.148; the original key for
  Android 8.1 and older, the new key with its record for Android 9+; 5 fonts, the licence and the text reader inside.
  24,123,173 bytes (a different file from 1.58: classes.dex 7,267,760 → 7,268,944). Not yet seen on a TV.
- **Before that: 1.58, the owner's TV reports after 1.57** (owner's go-ahead 23 Dec 21:14; see "After 1.57"): release
  v144 (1.58.144, main 3617fb4), built and tested on GitHub (98 tests; 39 render tests on dev, the room's new one shown
  to fail on the old code), checked here: version 1.58.144; the original key for Android 8.1 and older, the new key
  with its record for Android 9+; 5 fonts, the licence and the text reader inside. 24,123,173 bytes, the same as 1.57
  to the byte by the 16 KB alignment (a different file: classes.dex 7,257,912 → 7,267,760). Not yet seen on a TV.
  Leftover: the throwaway branch `check-room` on GitHub (this session can't delete branches).
- **Before that: 1.57, the owner's three TV reports** (owner's go-ahead 23 Dec 19:31): the reports of 19:02–19:04 (see
  WAITING_LIST.md and README "New in 1.57"): subtitle font choice; room colour 0.15 → 0.30; Home not held by the sign-in
  renewal, "Reconnecting" counting only Cinemana's servers. Release v138 (1.57.138, main 7ca4236), built and tested on
  GitHub (97 tests; 38 renders on dev), checked here: version 1.57.138; the original key for Android 8.1 and older, the
  new key with its record for Android 9+; 5 fonts, the licence and the text reader inside. 24,123,173 bytes, the same as
  1.56 to the byte by the 16 KB alignment (a different file: classes.dex 7,254,620 → 7,257,912). Not yet seen on a TV.
  The cause of the slow start on the TV is not known (no logs); the changes remove two possible causes found in the code.
- **Before that: 1.56, the first engineering pass** (owner's go-ahead 23 Dec 18:45; see "Engineering phase"): release
  v133 (1.56.133), built and tested on GitHub (97 tests), checked here: version 1.56.133; the original key for Android
  8.1 and older, the new key with its record for Android 9+; fonts, licence and the text reader inside. 24,123,173 bytes
  (classes.dex 7,253,712 → 7,254,620). Not yet seen on a TV.
- **Before that: 1.55, the player** (owner's go-ahead 23 Dec 17:32; see "The player"): release v122 (1.55.122), built and
  tested on GitHub (84 tests), checked here: version 1.55.122; the original key for Android 8.1 and older, the new key
  with its record for Android 9+; the fonts and their licence inside. 24,123,274 bytes, the same as 1.54 to the byte by
  the native libraries' 16 KB alignment (a different file: classes.dex 7,244,076 → 7,253,712 bytes). Not yet seen on a TV.
- **Before that: 1.54, the new design** (owner's go-ahead 23 Dec 15:44; see "Next-generation design"): built and tested
  on GitHub (78 tests, signed and checked), 13 render scenes pass. Release v107 (1.54.107): checked here — version, the
  original key for Android 8.1 and older and the new key with its record for Android 9+, the four fonts and their licence
  inside. Not yet seen on the owner's TV.

## After 1.57: the owner's TV reports (23 Dec 19:49–20:03)

The TV: Amazon AFTGAZL, Android 9 (API 28), 3840×2160 at 59.94 Hz (from Playback details in the owner's photo).

1. **"The ugly gray wasn't solved, even single title have the same grade of gray."** Measured in the four photos:
   the page between the rows (114,118,141) against a black card's (16,15,20) in the same photo: the app drew a
   grey, not the plain dark; its tint the same for a warm title (The Good, the Bad and the Ugly), a red one
   (Proxies), a teal one (Bad Day) and a blue one (The Cat in the Hat). **Cause found in the code** (not seen on the
   TV): `rememberArtTone` used `produceState(initial, url)`; Compose's `produceState` keeps its value when the key
   changes, and the producer returned at once when the value wasn't null, so once Home's first title had its
   light, every later title kept it (a title's page, a new composition, was right). The renders never caught it:
   each scene drew one title. **Shown:** a render test changing the title on one Home failed on the old code
   (expected the second title's light, got the first's red: run 37) and passes with the fix (run 38). Fix:
   `produceKeyedState`; also where the same pattern could keep a previous title's card pictures, background
   pictures, story, About details or the Episodes panel's watched list. A grey light now leaves the plain dark
   (`ArtTone.casts`); strength 0.24 (owner: "go back to the darker shade"); the colour from the smaller poster.
   **Expected on the TV, not seen:** each title its own colour.
2. **"Opening for the first time still take time to load the episode title in continue watching even if the
   supposed to be cashed."** Confirmed in the code: the cards' names, stills and lengths were remembered only while
   the app ran; each start asked Cinemana for each show and all its episodes (and TVmaze, from its copy on the TV)
   before a card had its name. Now kept between starts (`episode_looks.json`, app's own files) and shown at once.
3. **"The titles images were loading faster yesterday, and I'm sure it is not internet issue."** Nothing found in
   the changes since yesterday (1.52–1.57) that slows the cards' pictures; not measured on the TV. One possibility
   that can't be checked from here: the cache cleared by Android when the TV runs short of space (videos kept there
   take up to half the free space): Home's last rows and the cards' database then start from nothing. Those two are
   now kept in the app's own files. Asked the owner for the TV's free space.
4. **Playback details' download speed** read 1.6 Mbps at 0:30 and again at 6:00 with the whole episode on the TV:
   it was Media3's estimate, which sees only the player's own reads. Now measured from the video downloads
   (`VideoTraffic`, `SpeedMeter`).

## State at 12:10

- **Published:** 1.52 (build 85, release v85, approved 23 Dec 11:27; tests passed on GitHub, version checked in the
  APK). **1.53** (the signing-key switch, owner's go-ahead 23 Dec 11:27) is published with this version of the log.
- **Releases:** only `main` publishes (since 1.51); other branches are built and tested without a release.
- **Signing:** since 1.53, the original key for Android 8.1 and older and the new key for Android 9 and newer; every
  build checks the result (see "Signing key switch (1.53)").
- **Toolkit:** Kotlin 2.3.21, Compose BOM 2026.03.01 (Compose 1.10.6), Media3 1.10.1, AGP 8.13.2, compileSdk 36,
  targetSdk 34, minSdk 23.
- **Tests:** 73 JVM unit tests on `dev` (71 in 1.51), run by every GitHub build before the app is made (since 1.48).

## Next-generation design (from 23 Dec 2026, 14:11; owner's brief: art direction, motion, performance)

Worked on the `dev` branch; published as 1.54 on the owner's go-ahead. Verified = seen in a render or a test; expected =
not seen on a TV.

### The tool: pictures of the real screens (Screens workflow)
- `app/src/testDebug/.../screens`: Robolectric's native graphics (Android's own Skia and text engine) draw the app's real
  composables at a TV's 1920×1080 (960×540 dp, xhdpi), with made-up titles and made-up artwork (generated scenes,
  invented names: `testDebug/resources/art`). Roborazzi saves the pictures; the Screens workflow publishes them, with
  the test results, on the `screens` branch. Test-only: nothing of it is in the app (ui-test-manifest: debug only).
- Not the TV: no TMDB pictures (titles fall back to their own poster, a real case), no text reader, no motion seen
  (single frames), desktop-class GPU behaviour unknown. The title page is the real one, its data seeded in memory
  (`seedForTests`).

### What the renders showed (before)
- The hero's poster fallback stood in the middle of the picture area and the first row cut through it.
- A flat, colourless page: every title looked the same; the art was shown as an object, it didn't light anything.
- The system font (Roboto here; Fire TV has another), a flat hierarchy.
- The highlight relied only on a thick white ring and a 5% grow: the other cards were just as bright.
- Arabic subtitles in an English page put a line's final full stop / comma / "!" at its start (and an English
  subtitle's "?" in an Arabic page) — a real bug in the shipped app, found by the side-by-side render.

### Done (dev)
| Change | Why | Verified |
|---|---|---|
| IBM Plex Sans Arabic for everything, both scripts (4 weights, OFL in assets/licenses), every style with its own line height; loaded in the background at start | Latin and Arabic drawn together (mixed-language screens read as one voice); the same on every TV; distinctive without noise. Compared on a specimen sheet against Readex Pro, Alexandria, Noto Kufi, Almarai, Cairo | Renders; compiles; the published app is 442,682 bytes bigger (1.53: 23,680,592; 1.54: 24,123,274; the fonts compress to about 420 kB) |
| The icon's red (#DC2026) as the accent, a neutral black base, warm white words | Our own red (not Netflix's #E50914); the colour of the room comes from the titles | Renders |
| The room's light (`RoomLight`, `ArtTone`): Home's top and a title's page take a deep shade of the title's own colour (from its poster, decoded at 24×36 off the main thread, kept per picture), changing in 700 ms; everything that fades into the page reads the same colour (no seams); the title's page keeps it from Home | Each title creates its own atmosphere inside one identity | Renders: White Silence slate, Neon Tide plum, Red Season wine; 4 unit tests (a mutation of the weighting caught) |
| Cards without the highlight sit in the dark (20%, eased); the ring 2 dp | The highlight reads at once from the sofa without a heavy frame | Renders |
| A poster-only hero stands alone in the lit room: inside the top's space, no shading, no blurred copy, no slow zoom | No collision with the rows; no uneven shading; stays in the safe area | Renders |
| Subtitles in Plex, each line its own direction (TextDirection.Content: centred, so nothing moves) | The punctuation bug above | Render: three columns, before / Plex / now |
| Stories and names in their own direction (`Labels.own`: first-strong isolate), the page keeping its alignment | Arabic stories in an English page, English titles ending in "?" in an Arabic page | Renders (06, 07); Java's Unicode bidi; a unit test |

| A title's page (seen for the first time: the real page, data seeded): a poster alone stands above the episodes, unshaded, and steps back while browsing; tiles without a picture made of the room's light | The poster sat behind the episodes, murky under the shading | Renders 10–12 |
| Motion that follows the pace: Home's top fades through after a pause (out 90 ms, in 220 ms from 3 % below), swaps at once within 220 ms of the last card; a poster alone fades through (160 + 300 ms), a wide picture dissolves (450 ms) | Frames showed two titles over each other ("Roots Silence") on every step, and two posters over each other | Motion frames (one press 0–900 ms, five presses 110 ms apart): row slide ~120 ms, no overshoot, nothing queued; instant swaps clean; fade-through checked; strict fade-throughs (90 / 160 ms) checked in frames (run 14: header and poster never overlap); the poster's choice made by the picture leaving (a slip found in frames) |

### The player (dev, after 1.54; not published)
The controls were made drawable from the player's state alone (`PlayerControls`, `ControlsFocus`, `ControlsActions`;
the screen passes its focus requesters and actions, the same code as before) and rendered for the first time: 10 scenes
(`PlayerShots`: series episode and film, English and Arabic, the highlight on Play / the timeline / the first and last
buttons, a bright snowy picture, Up next alone and over the controls).

What the first renders showed (before), and what was done:
| Found | Done | Verified |
|---|---|---|
| Arabic: ⏩ +10 s sat on the left and ⏪ −10 s on the right, under a timeline running left to right (◀ ▶ move along it) | The three playback buttons keep left-to-right order in Arabic, as the timeline | Render 21, before/after |
| Arabic: skipping back with the controls hidden showed the ⏪ ripple on the right (the "start" side) | The ripple on the side of the arrow pressed, the screen's left or right (`rippleSide`) | Unit test in both directions; mutation to the old placement caught |
| Arabic: Skip intro and Up next (bottom-left in Arabic) slid in from the right, across the picture | From the edge they sit at | Code (motion not rendered) |
| The first and last buttons sat 8 dp inside the margin the times and the title start on | Circles exactly on the margins; a button's name, under it while highlighted, runs inward at the ends | Renders 20, 23–25 (an Arabic slip found in render 23: a name ran off the screen; fixed: a box with no width isn't mirrored) |
| "HQ" said nothing about the quality | The quality in use as the button ("1080p"); "Quality" under it when highlighted | Renders |
| The timeline had no "now" until highlighted | A dot always; larger, ringed, its time above it when highlighted | Renders 20, 22 |
| Over snow the time left read 2.43:1 (WCAG asks 4.5:1) | A deeper eased shade (full from ¾ of 320 dp; no visible edge) and a soft shadow under the times | Measured on the render: 5.70:1 (elapsed 16.6:1) |
| — | "Ends at 22:41" in the top corner (the TV's 12/24-hour clock, Arabic ص/م, at the speed chosen; follows the clock while paused) | Unit tests (speed, midnight/noon, Arabic); renders |
| Up next: words only | The next episode's still (else its number on a tile, as the Episodes panel), its number and name; the button's line fills as the countdown runs | Renders 27–29; with the controls open it clears the highlighted timeline's time (`CONTROLS_CLEAR`, also used by Skip intro and the subtitles) |
| A button's line (Up next, a film's Resume) filled from the left in Arabic | From its start, as the cards' lines | Render 28 |
| "Next episode in 14s" in Arabic | "… 14 ث" (`Labels.seconds`) | Unit test, render 28 |

| A side panel's first line got the highlight from one try 50–80 ms after opening; in the render (its clock steps 80 ms) that try came before the list was laid out and the Subtitles panel opened with nothing highlighted | `giveHighlight`: asked again every 70 ms until the panel has it (never moved once inside), for every picker and choice list, Playback, Subtitle style, a card's quick options, Episodes (season-aware: a season switched with ◀ ▶ puts it on the new list) | Renders 32 and 33–34 before (no line highlighted) and after (the chosen line; the episode playing). On a TV the single try usually lands; it can miss when the panel takes longer than that to lay out (a slow stick, a busy moment): plausible there, not seen |

Also reviewed with renders, nothing to change: Search (typed, results, suggestions, tabs) and a Movies page (filters,
grid), English and Arabic, beside the side menu (scenes 40–43; the search's data seeded in its model, the page's in its
loader); the Resume question; the Episodes panel (33–34).
The Arabic search keyboard ran its digits right to left after the letters ("4 3 2 1 أ ى" from the left); asked, the
owner left it to judgement (23 Dec 17:32): they now read 1–0 from the left, as on Arabic phone keyboards, in the same
cells (the letters still run right to left from the top right). Two unit tests (the old order caught); render 41.

Not verified: anything in motion in the player; the TV's 12/24-hour setting; how the deeper shade feels on a panel.
Considered, not done: the title's room colour behind the Resume question and while a title starts (now black). The
continuity is real but subtle, and a picture behind it would compete with the video for the connection at its start.

### Engineering phase (from 23 Dec 17:42; owner's brief: audit, cleanup, logic, performance, reliability; dev only)
Audit, measured or checked here:
- **The APK (1.55.122, 23.98 MB stored):** the text reader's native library is 17.84 MB (arm64 11.06 + armv7 6.78; 74%)
  and its models 1.27 MB (5%): 80% of the download. The program itself is 3.34 MB (R8 on; names kept on purpose for
  crash reports), everything else about 1.5 MB. Kept: the reader is a setting (Pictures → Check titles on pictures), and
  the small ML Kit that downloads its model needs Google Play Services, which Fire TV doesn't have. x86 was already out.
- **Dead code:** a scan of every declaration against every use found nothing unused (8 hits, all false: Gson fields,
  overrides, a receiver named in the manifest). No logging, no TODO/FIXME, every resource used.
- **Shared state:** the caches read and written from several threads are concurrent maps or synchronised (`BoundedCache`,
  `PlayWarmer`, the saved store's change sets). Retries are bounded (8 with back-off up to 30 s, then when the connection
  comes back; OkHttp tries a GET twice more). Caches have limits: pictures 220 + 300 MB on disk, 16–22 % / 7–10 % of
  memory (lower on low-memory TVs); videos half the free storage (200 MB–6 GB); progress 300 titles, history 500; the
  small database keeps the newest per store and starts afresh if damaged.
- **Libraries:** `ui-tooling-preview` was unused (no previews): removed. The HLS module has no import but ExoPlayer loads
  it by reflection for `.m3u8` links: kept. `profileinstaller` works from the manifest (the baseline profile): kept.
- **Main thread at start:** the saved session is read with `runBlocking` when the stores are made, and MainActivity reads
  the settings the same way (already in memory by then). Both are needed before the first frame (language, signed in);
  making them asynchronous would only move the wait and risk a "signed out" flash. Not measurable here: left.
- **Compiler warnings 23 → 17:** four needless `!!`, a listener's parameter named unlike the interface. The 17 left are
  deprecated focus (`enter`/`exit`) and bring-into-view APIs: their replacements behave slightly differently, and the
  focus paths they guard can't be tried on a TV here. Left, listed.
- **CI:** build 120 failed on Maven Central's 429 (the build had restored the Screens job's Gradle cache, which lacks the
  release-only jars). The build now tries a refused download again, as the Screens workflow does.

Done:
| Change | Verified |
|---|---|
| The player's 1,199-line file split: the screen (569), its controls (`PlayerControls.kt`, 395), its panels (`PlayerPanels.kt`, 306); moved as they were | Compiles; 84 tests; all 34 renders: 24 pixel-identical, the others differ only where expected (the end time's minutes, the wording below) or by a few pixels of picture sampling in one |
| My List / Favourites: "Sign in to see your My List", "Your My List is empty" → "Sign in to see My List", "My List is empty", "No favourites yet"; the empty text chosen by the list's kind, not by comparing translated titles | Render 46; translations test |
| A side panel showing new lines in the same place hands them the highlight (`giveHighlight` kept per first line) | Compiles; panel renders |
| Searches typed on a Kurdish or Persian keyboard (ی ێ ک ە ھ, ۰–۹: common in Iraq) find the titles written with Arabic letters: `normalizeForSearch` maps them, so the search also asks Cinemana for the Arabic spelling | 4 unit tests (Arabic forms, Kurdish/Persian); the Kurdish mapping removed: caught |
| Regular expressions compiled once (24 were built on every call: search suggestions for every title at every key, every card's name comparison) | Measured on the JVM here, 80 titles per key: suggestions' words 178–207 → 52–87 µs, spaces 70–99 → 40–53 µs (small in absolute terms; less garbage on a TV); 86 tests (names, card art) unchanged |
| CI: Google's copy of Maven Central asked first (`settings.gradle.kts`): Maven Central refused builds 120 and 126 (429) even with three tries | Build 127 first time, no refused download |
| The rules that merge saved positions (Continue watching, finished episodes, "up next") taken out of the storage code into a pure function (`mergeProgress`, `ProgressRules.kt`) and tested: they guard against past bugs (a late save undoing "finished", a placeholder replacing a real position) but nothing checked them | 4 tests; removing any one of the five rules fails a test (the "finished stays finished" test first passed without its rule: fixed to use a position that isn't itself "finished") |
| Mark as watched / not watched (one episode, a season, a show): the two copies of the rules merged into one pure function (`markProgress`) and tested | 5 tests; removing any of its four rules fails a test |
| Skip intro: the button's and the automatic skip's conditions as pure functions (`skipButtonRange`, `autoSkipRange`) and tested (only when playback runs into the intro, never over 3 minutes or after the first quarter, each once) | 2 tests; dropping "its first 3 seconds" fails one |

### Rejected (and why)
- A full-screen hero picture: the picture carried between Home and a title's page (PageMove) depends on today's
  geometry; a change can't be seen in motion here. Revisit with frame renders.
- Melting the picture into the room with alpha masks: an offscreen layer per frame during the 9 s zoom, and the same
  transition risk; the shared room colour gives the same seamless result for nothing.
- An ambient field made of the blurred poster: a 12×18 image stretched full screen shows bilinear creases.
- A glow of each card's colour under the highlight: a picture decode per card for a subtle effect.
- Content direction for all text: start-aligned text would swap sides with its script.

### Not verified (needs the TV)
- How the room light, the dim and Plex look on a real panel from the sofa; the 20% dim strength.
- Plex's load time at start on a slow Fire TV stick (loaded in the background; expected unnoticeable).
- Arabic subtitles in Plex at the user's sizes.

## Completed improvements

| Version | What | Verified |
| --- | --- | --- |
| 1.46 | Toolkit update (Compose 1.10, Media3 1.10.1, Kotlin 2.3.21) | Built (v73); "maybe a bit smoother" (owner) |
| 1.47 | Back to Home without the slide; player time bubble; side menu fade; TV frame-rate matching | Built (v74); "All worked" (owner) |
| 1.48 | 66 automatic tests run by every build | Built (v76): tests ran and passed on GitHub |
| 1.49 | Next 3 episodes downloaded ahead while watching | Built (v78), 69 tests; not yet tried on the TV |
| 1.50 | Highest quality the screen shows (4K only on a 4K TV); one step down by itself on slow internet, that title only; Movies/Series grids move one line a press and make the next screen ahead | Built (v79), 71 tests; not yet tried on the TV |
| 1.51 | Releases only from `main`; Home's rows made a screen ahead; no quality step-down when the TV has no internet at all | Built (v80): 71 tests passed on GitHub; not yet tried on the TV |
| 1.52 | Playback details panel: video, screen mode, dropped frames, loaded ahead, on the TV, download speed, time to picture, stops, the TV's Android version | Built on `dev` (runs 81–83): real compile, tests passed; not on the TV |
| 1.52 | Self-review of the panel: values kept left to right in Arabic; moves below the title while the controls show; no cache lookups of its own | Arabic order checked with Java's Unicode bidi (below); not seen on the TV |
| 1.53 | Signing-key switch: the new key for Android 9 and newer, the old key can't update a TV that has 1.53 | Rehearsed (builds 86–87), key made and checked (build 88), files checked here without the password; not yet installed on the TV |
| 1.52 | Times and speeds written with 0–9 on every TV (they followed the TV's language) | Shown with Java's language data (below); new test under ar-IQ, fa-IR, de-DE fails on the old code (both formats, mutation-checked) |

### Found in 1.52's self-review (how each was checked)

- **Arabic reorders the panel's values.** Compose lays each text out in the screen's direction unless told otherwise
  (`resolveTextDirection`: Unspecified → Rtl in an Arabic layout; androidx source). Java's Unicode bidi gives, for an
  RTL line: "12 / 35212 (0.03 %)" → "(% 0.03) 35212 / 12", and "1920×1080 · 23.976 fps · H.264 · 4.8 Mbps" →
  "fps · H.264 · 4.8 Mbps 23.976 · 1080×1920". With the isolate marks (U+2066…U+2069): in order. Android uses the
  same Unicode algorithm (ICU); not seen on the TV.
- **Numbers followed the TV's language in two places** (`"%d:%02d".format`, `"%.2f".format` with no language given):
  with JDK 21's language data, ar-IQ → "١:٠٥:٠٩" and "٢٫٠٠×", fa-IR → "۱:۰۵:۰۹", de-DE and fr-FR → "1,5×", "2,×".
  The rest of the app already used 0–9 everywhere (`Labels.airDate` converts Arabic-Indic digits back). Only
  these two formats in the app had no language given (searched all `.format(` calls).

## 1.51 decisions and why

- **Only `main` publishes a release** (`.github/workflows/build.yml`). Other branches are built and tested, and their
  APK is kept with the run as an artifact. This makes it safe to try a change on a branch before it reaches the TVs.
  Builds of different branches no longer cancel each other.
- **Home's rows made a screen ahead** (`aheadWindow`, Compose's `LazyLayoutCacheWindow`). Rows already passed are
  let go as before, so Home's own way of keeping each row's place is untouched. The rows' effects that run when a
  row is made early are harmless (picture warm-up, place bookkeeping); the default one-row prefetch already ran them.
- **Grids and Home share one rule**: a screen ahead (half on a TV short of memory), grids also keep half a screen
  passed (none on such a TV).
- **No step-down without internet**: stalls caused by a lost connection no longer lower the quality for the rest of
  the title; the player's own retries handle it.

## Decision: the signing key stays as it is (23 Dec 09:33; replaced at 11:27 by the owner's go-ahead for the switch)

The key can't be made secret again: it has been public in the repository's history. What it allows is signing an
APK that Android accepts as an update; to do harm, that APK would still have to reach this TV. The TV gets updates
only from the in-app updater, which reads releases from this repository only, and only the owner can publish those.
- A new key would cost a reinstall and every setting kept on the TV, to close a path no one can use today.
- A private repository would make the updater need a GitHub token inside the app: a new secret in the APK.
**Revisit if** the app is ever given to other people, installed from anywhere but the in-app updater, or the
repository gets other writers. Then: a new key in GitHub's secrets, with a one-time reinstall.

## Approaches considered and rejected

- **Robolectric to test the downloads of next episodes:** needs Android jars from Google's Maven at test time; heavy
  for one feature. Kept to the TV check.
- **Choosing the quality from the measured download speed (bitrate vs estimate):** the speed estimate is a guess at
  the start of a title; without a device to tune it, a wrong guess would lower quality for no reason. The owner's
  rule (highest first, one step down on real stalls) is simpler and can't be fooled by a bad estimate.
- **Keeping Home's passed rows composed:** Home's rows restore their own place and focus; keeping them alive
  off-screen could change that. Only rows ahead are made early.
- **Moving the startup settings reads off the main thread:** the first screen would draw before it knows the
  language (a flash of the wrong direction in Arabic).

## Signing key switch (1.53; owner's go-ahead 23 Dec 11:27, secret added 11:49)

Android 9+ accepts an update signed with a new key when the APK carries a record in which the old key vouches for
the new one (APK Signature Scheme v3 key rotation). With the old key's "rollback" capability off in that record, an
APK signed with the old key alone can no longer update a TV that has the new-key version. Android 8.1 and older only
know the old key: nothing changes there (and nothing can, short of a reinstall).
- **The owner's part:** one GitHub secret, `SIGNING_PASSWORD`: a long password (24+ characters, enforced) that only
  the owner and GitHub know. This session can't read or write secrets (checked: HTTP 403).
- **`.github/signing/make-key.sh`:** makes the new key (RSA 4096, 10,000 days), locked with that password at
  1,000,000 rounds per guess (key and integrity check; checked with openssl), and the record
  (`apksigner rotate --set-installed-data true --set-rollback false`).
- **`.github/signing/sign-apk.sh`:** signs with both keys (`--lineage`, `--rotation-min-sdk-version 28`: without it,
  apksigner targets the new key at Android 13+ only) and checks the result: Android 8.1 and older must see the
  original certificate (SHA-256 1c9ff4f6…), Android 9+ the record's second certificate, the record inside the APK
  must say rollback false and installed data true, and the native libraries must keep 16 KB alignment. Any
  difference stops the build: nothing published. Tested here against the rehearsal's real output (passes; stops on
  rollback on, a wrong key, no password; make-key refuses a short password); shellcheck and actionlint clean.
- **In the build (`build.yml`):** on `dev`, once the secret exists, "Make the new signing key (once)" makes the key
  and record and saves them in `app/signing` (committed by the build); from then on every build signs with
  `sign-apk.sh`. Until then, `dev` builds rehearse both scripts with a throwaway key.
- **Rehearsed on GitHub** (runs 86, 87; build-tools 37.0.0, apksigner 0.9): as built, v1+v2 with the original key;
  re-signed: Android 8.1 and older → original key (v1, v2); Android 9+ → new key (v3) with the record inside;
  rollback false; 16 KB alignment kept; "Signed and checked".
- **Why the locked key is saved in the (public) repository:** builds need it every time, and GitHub's secrets can only
  be set by the owner by hand (a key file is much harder to paste than a password). Locked with a 24+ character
  password at 1,000,000 rounds per guess, it is useless without the password. Rejected: a key derived from the
  password at each build (home-made crypto), build caches and artifacts (readable by others in a public repository).
- **Afterwards:** the old key stays in the repository (it signs for Android 8.1 and older and vouches for the new
  key). If the secret is ever lost, the owner's saved copy of the password restores it; if both are lost, a TV on
  Android 9+ would need a reinstall (the same as a plain key change).
- **Made** by build 88 (run by hand on `dev` after the owner's secret): new certificate SHA-256 71545bc3…8060
  ("CN=Cinemana TV 2026"); record: original 1c9ff4f6… → new 71545bc3…, original key rollback false, installed data
  true; the build's APK "Signed and checked". The one-time step then left the build (if the record were ever deleted
  it would have made a second key, which TVs with the first couldn't accept); the new key is pinned in
  `sign-apk.sh`, so a replaced key stops the build (tested here both ways).
- **Checked here without the password:** the record holds exactly the two certificates (original, new); the key
  file's protection reads MAC 1,000,000 rounds, key PBES2 AES-256 with 1,000,000 rounds; a wrong password opens
  nothing.
- **Not verified:** the switch on a real TV (1.53 installed over 1.52, keeping the app's data), and the next update
  after it (the first one checked against the new key only).

# Release notes (engineering detail, newest first)

The owner-facing list for each release is WHATS_NEW.md (the release text). These are the full notes.

## 1.66: intelligent playback (phase 4; released 31 Dec 2026 as v239)

Back from the end of 1.65 (made after its tested build, set aside then): the strip beside a page's panel, Arabic arrows
by the app's direction, the build's `Locale` warning (1.65's section, #11).

### Stage A: quality and buffering (source, tests; the TV: not yet)

- **Before**: one quality lower after three stops in two minutes or one over 8 seconds, a step at a time, never up again;
  the connection wasn't measured (Playback details' speed counted the background download too).
- **Now** `player/QualityControl.kt`: plain numbers in, a decision out, asked every half second. It measures what the player
  itself reads from the internet (`NetworkCount` on its own source; the TV's copy isn't counted, the downloads apart),
  how fast the video ahead grows or shrinks, and each file's average bitrate (its size, one byte asked per quality 3 s
  after the start, over its length).
  - *Down*: when what's ahead (loaded, or on the TV) would run out within 10 s and going on would wait longer over the next
    5 minutes (or to the end) than a change costs (the last file's time to picture + 4 s); or at a stop the connection won't
    soon end. Straight to the highest quality it carries with a quarter to spare.
  - *Up*, only to the quality the title started in: the connection 1.5 times what that needs, held for a minute, 2 minutes
    after the last change (4 times longer after each rise that failed within 5 minutes), 10 minutes left; or at a jump to
    a place not loaded, where the file is opened anyway (2 minutes left). The message says which quality.
  - *Never*: picked by hand; the whole file on the TV; nothing coming in at all (another file wouldn't either).
- **Cost of a change**: Cinemana's qualities are separate whole files, so what's loaded ahead is lost and the picture holds
  while the other opens. Hence late, rare, and in one go.
- **By hand** means: picked in this title, or kept for the show and other than the usual start. The usual one picked for a
  show is as none (else there'd be no way back to automatic).
- **Kept**: the start (the highest the screen shows, or the one picked); the loading thresholds (30/90 s, 1.5/3 s: the rests
  are the background download's); each title starts at its highest again.
- **Compared** (`QualityControlTest`: a small stand-in player, 1080p at 6 Mbps; its numbers, not the TV's), 1.65 → 1.66:

  | Connection | Waited | Stops | Average height |
  | --- | --- | --- | --- |
  | 5.6 Mbps, 30 min | 8 → 2 s | 3 → 0 | 743 → 723 |
  | 4 Mbps, 30 min | 11 → 4.5 s | 3 → 1 | 727 → 722 |
  | 1 Mbps, 10 min | 37 → 0 s | 5 → 0 | 402 → 372 |
  | 20, then 2.2 Mbps | 30 → 2.5 s | 6 → 0 | 794 → 744 |
  | 3.5, then 25 Mbps after 4 min | 12.5 → 5.5 s | 3 → 1 | 725 → 1007 |
  | Enough, unsteady, or on the TV | 0 | 0 | 1080 |
  | Gone 20 s three times just after the start, 9 Mbps | 34 → 57.5 s | 3 → 3 | 739 → 779 |

  The last is a choice: through breaks it keeps the quality longer. An average exactly at the file's need, in big swings,
  goes down once where 1.65 stayed (2.5 → 3.5 s).
- 281 tests; 14 mistakes planted in the decisions, all caught.

### Out of memory on the owner's TV (26 Dec 12:49, build 237)

- **Seen**: "Cinemana closed unexpectedly", OutOfMemoryError in the player's tick (only where the last bytes ran out); the
  app's limit there is 192 MB.
- **Likely cause** (source, and his photos): the player's own limit for video in memory is 144 MB whatever the TV, and 4K
  reaches it: his 4K film rested at about 46 s loaded ahead, which is that. 48 MB were left for the rest of the app. 1.65
  has the same setting. What else grew isn't known: no memory picture comes with the message. Players are released, and
  pictures aren't counted in this limit on Android 8 and later.
- **Now** (`VideoMemory.kt`): three eighths of what the TV gives (72 MB there: about 26 s of that film), resting until a
  quarter has been played, so the background download still has its turns; other films, under their limits, as before.
  The rest is on the TV's storage. Not taken: Android's "large heap" (it hides the use, and costs elsewhere).
- Playback details shows the memory used, so a leak, if there is one, would show.
- **Verified**: 315 unit tests (2 new; planted mistakes caught). **Expected, not verified**: on the TV.

### Stage C: the screen's rate, the decoder, the details panel (26 Dec 10:37; source, tests, renders; the TV: not yet)

- **Why 24 and 25 fps stayed at 59.94 Hz** (source): "As the TV is set", the default, asked for nothing before Android 12, and
  the owner's Fire TV is Android 9. A Fire TV has a setting of its own, Match Original Frame Rate, off as it comes; it needs
  Video Resolution on Auto and an app that asks (AFTVnews, 2018; Amazon's guide gives the request the app already had for
  "Always"). Now the default asks a Fire TV (before Android 12) through the window, and its own setting decides. **Not
  known**: whether his setting is on, and what modes his TV offers: the panel now says both.
- Asked for once the file is open, before its first picture; no switch when the screen shows the video evenly already (30 on
  59.94; 23.976 on 24); none between episodes or qualities at one rate; the TV's own mode back as the player closes.
- **Decoder** (`DecoderWatch`): a tenth of the frames dropped in each of six five-second stretches in a row, playing
  undisturbed with 5 s loaded, is proof; then one quality down (not under 720p), once while the player is open, and the
  next episodes start there. By hand: stays, and the panel says so. A format the TV can't play isn't tried again on the
  next episode. Tried first: three stretches of ten seconds; a 20-second rough patch passed for proof (a test).
- **Repeated breaks: Stage B's rule kept.** Going down after the first break instead of the second gave 1.65's waits (30/30:
  17.5 s for 32.5; 60/60: 32.5 for 62.5), as the whole difference is one more break. But after a single break of 20–60 s,
  which it can't tell apart, it lowered the picture (1080p to 686–768p on average over 15 min; 960p on a faster line) and
  saved nothing. Going up sooner after it (90 s) changed little. Simulated, not measured.
- **Audio**: a track picked by hand went back to the file's first after a change of quality and on the next episode (its
  choice was tied to the last file's tracks). Kept now (`audioFor`): by name, label, language, then
  place, never a language known to be another (after 236, where place came before language: a reviewer's find). A subtitle dropped
  because it couldn't be read no longer goes on showing when its timing had been moved. Read and found right: subtitle
  language and look, its timing within a title, speed, place. Sound and picture together: only the TV can say.
- **Review of A, B and C**: one change of quality at a time; the decoder's limit holds for the download ahead, the next
  episode and going up; the panel's own readings run only while it's on.
- **Verified**: 312 unit tests (10 new; four planted mistakes caught), the simulations of A and B unchanged, renders 83 and 84.

### Settings: its icon leaving the strip, and holding ▲ / ▼ (the owner, 26 Dec 10:14)

- **Its icon** still "overlapped with the other icon": the way a page's icon shrinks and fades in place (25 Dec) was made
  for pages under the strip only. Settings', at the bottom, jumped behind the strip's last icon as it was left and faded
  over it. Now it does as the others do, and grows in place when Settings is opened.
- **Holding ▲ / ▼ "isn't smooth", "a weird movement"** (source): (1) lists sharing the sliding highlight (Settings' two
  sides, the side panels, pop-ups, the side menu) had no pace for a held arrow, so each of the remote's repeats was a
  step; (2) the highlight set off from rest at each, so it went in pulses while the list scrolled evenly under it;
  (3) on Settings' left, each page passed was built beside it. Now: the pace of Home's rows and the grids for all of them
  (`glideGroup`; the player's episodes and Settings' Home rows too), the highlight keeps its speed from line to line
  (`carriedSpeed`), and the page opens where the highlight rests. A single press is as before; the search keyboard's
  ▲ / ▼ and a page of text (About this title) aside, whose own pace stays (text) or is now the lists' (keyboard).
- **Tests**: `UiSessionTest` (the pace; the speed carried: planted mistakes caught), `MotionShots.settingsIconLeavesInPlace`
  (GitHub). **Expected, not verified**: how it feels on the TV.

### Home's rows slid to their fifth card: the cause (the owner, 26 Dec 09:51: "still happening even after the update")

- **Seen by him** on 232: Featured, the second Because you watched and, after starting over, Coming soon, each to its 5th.
- **Cause** (Compose 1.10.3's classes; shown by a test on real rows): `FocusMemory` kept one card per key. A card recycled
  for another row comes on screen under its old key first (`LayoutNode.onReuse` attaches it before its modifiers are
  updated), took the place of the card that has that key now, and took it off the list as it got its new key. The row
  then didn't know its own card on screen: an arrow into it had nowhere set to go, 232's guard had no card to name either,
  and Compose took the nearest by places partly left from before the recycling. Why the fifth: recycled cards are handed
  out from the last, so the fifth gets what was the first's (**expected**, from the source; not watched on the TV).
- **Now**: every card on screen under a key is kept; a recycled one leaving takes only itself. 232's guard stays.
- **Tests**: `MotionShots.recycledCardsStayKnownToTheirRow` (real rows recycled; the old way run beside the new one loses
  cards on screen, the new one none), `upAndDownHomesRows` (▼ and ▲ through eight rows at three paces, each landing on the
  first card); `UiSessionTest` (planted back: caught). 300 unit tests. **Confirmed on the TV** (the
  owner, 10:14: "the solution worked").
- **Probably the same cause** as TECHNICAL_DEBT.md 4c (the top row "refusing" the highlight, 25 Dec): it asks through the
  same list. Not shown; its workarounds stay until the TV says.

### Home: ▼ or ▲ into a row sometimes slid it about four cards along (the owner, 26 Dec 09:35)

- **Seen by him**: going down and up from Continue watching, the next row slid and its 4th card or so became the first,
  highlighted, as if ▶ had been pressed four times. Several times, not always.
- **Not the whole cause: see above.** What was found first (source: the row's code and Compose 1.10.3's classes): an arrow into a row makes the row
  ask its own card for the highlight. When the card doesn't take it (his TV refuses some of the app's asks:
  TECHNICAL_DEBT.md 4c) or isn't there, Compose goes on to the card nearest to where the highlight was: under a card
  further along the row above, that's a card further along. It also counts cards made ahead but not placed yet, whose
  place it doesn't know. The row then brings that card to its start. (The rows' move to `onEnter` in 1.65 let a refused
  ask go on this way; the old `enter` stopped the move there.)
- **Now**: while an arrow is coming in from outside, only the row's own card can take the highlight (`TvRow.entryCard`:
  the one left there, else its first, else the one at the highlight). So Compose's own search finds it even when it
  refuses the ask. Within the row, and for the app's own returns to a card, nothing changes. Every `TvRow` has it (a
  title's episodes, cast and More like this too).
- **Tests**: `MotionShots.betweenRows…` (render tests on GitHub: real keys between two rows, from the fourth card, with
  the asks taken and refused); `UiSessionTest` (which card). Not run without the fix: such a build would have gone to
  the TV's test channel.
- **Not checked**: Compose run on this machine (its graphics library isn't here; looking for it was stopped by a safety
  check). Why his TV refuses the asks still isn't known.

### After build 230: resuming a 4K film took 2.1–4.7 s to show a picture (the owner's TV, 26 Dec 09:14–09:17)

- **Confirmed on the TV**: "On the TV" 14–15 min, resumed too: 230's fix holds.
- **Causes** (Media3 1.10's source): a file opened at a place starts at that exact time, so everything from the last
  point the video can start from is loaded and decoded first (5 s of this film is 110 Mbit: 2.5 s at 43 Mbps, worked
  out). And 229 kept only a file's first 4 MB when what's been watched makes room: a long film's index can be longer,
  and its end was then read from the internet at every start. How much each took on the TV isn't known.
- **Now**: a title taken up partway starts at that point, at most 12 s before its place (`START_EARLIER_US`; it can only be
  asked for once the file is open: `PlayerViewModel.opened`). Never later than the place; changes of quality and
  recoveries still go on at the exact second. The first 12 MB (the longest index read ahead) stay on the TV. The details
  panel splits "Picture in": all of it, and the file's opening.
- **Cost**: the seek asks for the file once more when the place isn't on the TV (a round trip or two).
- **Verified**: 298 unit tests (the eviction and panel tests extended; the planted mistake caught). **Expected, not
  verified**: the gain, on the TV; the seek has no automated test.
- **Seen on the TV** (09:30, build 231): 1.3 s, then 0.8 s, of which 0.3 s each after the file was open. Whether the few
  seconds seen again bother him: asked, not answered.

### After build 229: resumed with the room full, nothing stayed on the TV (the owner's TV, 26 Dec 08:41–08:58)

- **Seen**: resumed at 32 min, "On the TV" 0.0 s for at least 3½ minutes at 43–47 Mbps; later 5 min, then 8 min. No stops.
- **Cause** (source; the case reproduced in a test): 229 took as watched only what lies behind where the player last read
  *the TV's copy*. Resumed, it reads from the internet: nothing counted as watched, so with the room full each piece
  downloaded was the furthest ahead and made room for the next one.
- **Now**: where the player has read to from the internet counts too (`RoomEvictor.watching`), from the download's first
  moment. And a download stops, to try again a minute later, when what it has just written is gone.
- **Verified**: 298 unit tests (1 new, which fails with 229's rule). **Expected, not verified**: on the TV; the second
  guard has no automated test.

### After Stage B: a 4K film stopped downloading ahead (the owner's TV, 26 Dec 08:16)

- **Seen**: ten minutes into a 4K film (21.9 Mbps), 7 min on the TV and "nothing downloading"; 0 stops, 3 of 14,519
  frames dropped.
- **Causes** (source): a download that had filled its share of the room (4/5) ended for good, and nothing took it up as
  the film played on; the same after a failure. And within the file playing, what was read longest ago made room first:
  what's coming, never read yet, went before what had been watched. Which of them ended this one isn't known; 7 min at
  21.9 Mbps is about 1.15 GB, which fits a full share of about 1.4 GB of room (worked out, not read on the TV).
- **Now**: a download that ended with more to get is taken up again a minute later, from the first byte missing
  (`fillFrom`, `Filler.endedEarly`); its share is counted ahead of where it's watched. Making room: old videos, then what
  has been watched of this file (its first 4 MB and a little for a jump back stay), then the next episodes, then the
  furthest ahead. "Watched" is the lower of the place worked out from the time and where the player last read the TV's
  copy, so nothing it hasn't read goes by an estimate. Taken up again, the next episodes' files stay protected.
- **Changed on purpose**: `VideoStoreTest`'s older eviction test expected the file playing to lose its longest unread
  part; it now expects the furthest ahead. The rest of its order is as before.
- **Verified**: 297 unit tests (3 new), five planted mistakes caught. **Expected, not verified**: the download itself on
  the TV (no automated test). A jump back past what was dropped reads from the internet again.
- The owner doesn't test with Wi-Fi off (08:16): don't ask for it. Holding ▶ is confirmed on his TV.

### Stage B: caching, the next episode, startup, seeking (26 Dec 07:29; source, tests; the TV: not yet)

- **Repeated breaks** (the owner: Stage A's 34 → 57.5 s). The cause: a break was forgotten once over, so each return went
  on in the quality that couldn't outlast the next one. Looked at further, build 227 was much worse than reported in lasting
  patterns (30 s on, 30 s off at 9 Mbps: 226 s). Now, back from the second break in 5 minutes that stopped the video, the
  connection is judged with its silences counted, and the quality is the one that carries. One break changes nothing, as
  before. No rise within 3 minutes of a break. In the stand-in, waiting 1.65 / build 227 / now:

  | Connection | 1.65 | 227 | Now | Now's average height |
  | --- | --- | --- | --- | --- |
  | Gone 20 s three times at the start, 9 Mbps | 34 | 57.5 | 36.5 s | 685 (1.65: 739) |
  | 30 s on, 30 s off, 9 Mbps | 17.5 | 226 | 32.5 s | 768 (744) |
  | 60 s on, 60 s off, 9 Mbps | 32.5 | 301 | 62.5 s | 792 (756) |
  | 20, then 2.2 Mbps, a 3 MB index in each file | 52 | 13.5 | 2.5 s | 731 (793) |

  Every other pattern of Stage A: as it was. **The trade left**: 1.65 went down at the first break, so it waits less in the
  second; doing that would lower the quality after every single drop-out, which Stage A was made to avoid.
- **The videos' room** (`VideoStore.kt`): set once when the app opened, by how long ago each was read. Now looked at every
  minute, 300 MB always left to the TV (until 1.66 at least 200 MB were taken whatever was left), and what's needed goes
  last: the file playing, then the next episodes. A damaged cache index is dropped and started again (it would have left
  nothing cached from then on).
- **No second download of what the player holds**: the background download began at the place watched, up to 90 s of video
  behind what the player had loaded; now at the very byte the player has read to (its own reads are followed: `NetworkCount.at`).
- **The order** (`fillPlan`): this file for 15 minutes ahead, the next episode's beginning (its index and 90 s), the rest of
  this one, then whole episodes, only with Autoplay on (and not "sleep at the end of this one"). Before: this whole file
  first, then three whole episodes, so on a slower connection the next one had nothing.
- **The next episode's quality**: a title that had to go down hands its quality on (`nextAtMost`), for the download and for the
  start alike (`startStream`), until the connection carries the first one again; the usual file already whole on the TV is
  used as it is. When that changes, so does the download. This replaces "each title starts at its highest again", only
  for the next episode in the same sitting.
- **Startup.** Found: a slow subtitle held up the picture for as long as it took; its limits (1.5 s, 10 s for the chosen one)
  never applied, because giving up waited for the download itself. Now they do, each is downloaded once however many ask,
  and it starts as soon as the title's details are known. An open title's page also gets the file's index (all of it must be
  read before anything plays; a few MB, found from the file's own first bytes) and an episode's show ready; what's
  unfinished stops when the page closes. Not on Home's cards: too much for a glance.
- **Quality changes**: the other file's index is read beforehand, from 45 s before what's ahead runs out. Its pictures aren't:
  where a second is in the file is only in the index, and a guess would miss by minutes in a file whose bitrate varies.
  Media3's `PreloadMediaSource` could do all of it (keyframes, sound, subtitles) but can only be judged on a TV; not taken.
- **Seeking**: only the last place of a row of presses is opened; holding ▶ no longer opens one at its first press (the wait was
  0.45 s, a button repeats after 0.5: now 0.55), and a place already here comes sooner (0.25). The background download stops at
  the first press and goes on 1.5 s after the last jump.
- 294 tests (13 new); 13 mistakes planted, all caught in the end.

## 1.65: architecture and codebase (phase 3; released 25 Dec 2026 as v226)

The owner's brief (25 Dec 16:04): a deep architectural refinement, the product unchanged; no release, no merge to
main, the approved screens untouched, no 1.66 work.

### The release (25 Dec 22:25, the owner: "I have completed physical TV testing of version 1.65-dev.220 and approve")

- **What is released: build 220's code**, the build he tested (dev 34adc87). The release commit puts `app/` back to
  34adc87 (checked: `git diff 34adc87` of `app/`, `.github/`, `gradle/` and the build files: none) and adds only notes.
- **Not in it, on purpose**: the three changes made after 220 at his 21:34 report (the side menu's strip dimmed
  beside a page's panel; Arabic arrows by the app's direction; the Android build's `Locale` warning), with their
  tests. They weren't on his TV, and a release holds only what was ("using the tested implementation"). They stay in
  dev's history (680efc6, 3cfad9f, ae91082, 86293cc; their whole change also in `/home/claude/post220-fixes.patch`)
  and come back as the next version's first test build. Both faults are 1.64's too: not regressions of 1.65.
- **Checked before publishing**: the code compiled here with no warnings and its 264 unit tests passed; GitHub's
  build 220 and Screens 101 had run them and the 80 render tests on the same code (138 renders as approved, render 80
  new); then the release commit itself: dev build 225 and Screens 106 (the same), and the main build 226. Android's
  own build shows two warnings in this code (the audio tracks' `Locale(String)`, there since 1.64; a test's nullable
  folder): both fixed among the changes set aside.
- **Published**: main fast-forwarded from v204 (e41ec7a) to c975bc6; build 226 (3.7 min) made release v226. Its checks:
  "Current state" above.

### Baseline (25 Dec 16:10, checked here)

- **Start**: 1.64 released as v204 (main e41ec7a); dev 22cf8cc = main's app code plus notes (`git diff` of `app/`:
  none). Recovery point: pushing a tag is refused from this session (HTTP 403, as deleting branches is), so it is the
  release itself (v204, the same app code) and a copy of dev (`/home/claude/CinemanaTV-dev-pre165`).
- **Code**: 64 Kotlin files, 23,787 lines (largest: Backdrops 1,915, CinemanaRepository 1,463, Components 1,244,
  PlayerViewModel 1,231, MainScreen 1,110, Sections 940, ViewModels 898, PageMove 826, DesignSystem 810, DetailsScreen
  762); tests 21 files, 3,135 lines, 204 unit tests (JVM) plus the screens (Robolectric).
- **Warnings**: 17, all deprecations: `FocusProperties.enter/exit` 9 (Helpers 4, Components 2, DesignSystem 1,
  Sections 1), `BringIntoViewResponder` 3 (Sections), overrides of `BringIntoViewSpec.scrollAnimationSpec` 6
  (Helpers, TvRow, DesignSystem 2, Sections, DetailsScreen).
- **Dependencies**: Compose BOM 2026.03.01 (1.10.6; Material3 1.4.0, icons-extended), activity-compose 1.9.2,
  lifecycle 2.9.4, navigation-compose 2.9.7, datastore 1.1.1, Media3 1.10.1 (exoplayer, hls, ui, okhttp, database),
  Retrofit 2.11.0, OkHttp 4.12.0, Gson 2.11.0, Coil 2.7.0, ML Kit text-recognition 16.0.1 (bundled), coroutines
  1.9.0, profileinstaller 1.3.1; tests: JUnit 4.13.2, android-json; screens: Robolectric 4.18.1, Roborazzi 1.82.0.
  Every library is used (HLS by Media3 itself for `.m3u8` sources, profileinstaller by the system).
- **APK** (v204, 29,943,904 bytes): the text reader's native code 17.85 MB (arm64 11.08, armeabi-v7a 6.79: 60 %),
  fonts 6.17 MB (21 %; Google Sans 4.97), code 3.42 MB (7.41 MB unpacked), the reader's models 1.27 MB,
  resources 0.92 MB.
- **Renders**: 138 approved (`baseline` 6bd4cd5, 1.64).
- **Performance**: no measurement from the TV yet (PERFORMANCE.md "Owed by the TV").
- **State and threads** (counted): 34 `object`s holding mutable state, 17 of them a screen's or the session's (open
  panels and dialogs, focus memories and restores, page moves, the hero's picture); 325 `runCatching` (which also
  catches a coroutine's own cancellation) and 21 broad `catch`es, 8 of them letting cancellation through; a private
  cancellation-aware helper for lists in the repository only; `runBlocking` 3 (settings at start, the session at
  start, the sign-in renewal on OkHttp's thread); `NonCancellable` 11 (1.64's durable writes); no logging at all.

### Deprecated APIs: 17 warnings to none, behaviour kept (source, tests; the screens: below)

- **How each was replaced, and why it behaves the same**: read in Compose 1.10.3's own classes (the compile check's).
  - `FocusProperties.enter`/`exit` (9 places: the side menu, rows' remembered card, end stops, page stops, pop-ups,
    the search keyboard): Compose 1.10 runs them through one adapter onto `onEnter`/`onExit` (`toUsingEnterExitScope`:
    `Cancel` → `cancelFocusChange()`, `Default` → nothing, a requester → `requestFocus(Enter)`). The places now use
    `onEnter`/`onExit` directly, with that same adapter as `goTo` (Helpers.kt): the same steps as before.
  - `BringIntoViewResponder` (3: a category page's header and first line asking the grid for the page's top):
    Compose 1.10 runs a responder through `BringIntoViewResponderNode`, a `BringIntoViewModifierNode` passing the
    child's rect, in its own space, through `calculateRectForParent` to the parent. `FromPageTop` is now that node
    itself (Sections.kt), reshaping the rect as before.
  - `BringIntoViewSpec.scrollAnimationSpec` (6 overrides): deprecated upstream with no replacement ("customization is
    no longer supported") but still read by Compose 1.10 (`ContentInViewNode.launchAnimation`), so dropping it would
    change how every row and grid glides. The six lists each set the same glide (`Motion.Glide`); now one interface
    sets it once (`GlidingSpec`, Helpers.kt), its override marked deprecated as the compiler asks, with the reason
    (issue 403301605: Google means to bring it back). Not a suppression: the deprecation is passed on, documented.
- Compiles with no warning (17 before); 204 tests. No unit test can hold a focus move or a scroll (they need the
  toolkit's layout): the screens and the TV are their check.
- versionName 1.65 (dev builds "1.65-dev.N").

- Checked (25 Dec): build 205 (1.65-dev.205) passed GitHub's build and tests; Screens 86 against the approved 138:
  "0 changed or new, 138 the same" (the workflow's comparison); by the stricter local one only 51 by 3 pixels (its
  known noise).

### Cancellation goes through (source, tests)

- **The problem**: `runCatching` catches a coroutine's own cancellation like any failure, and the coroutine carries on.
  A load no longer wanted (its page closed, newer work replacing it) could post "empty" or an error over the newer
  one; a loop of lookups went on through the rest. The repository had met this (a private helper for lists, "so stale
  loads can't post empty"), the view models by hand (`catch (CancellationException) { throw e }`), the other 300-odd
  places not at all: three ways for one thing.
- **One way now**: `attempt { }` (Attempt.kt): `runCatching`'s result, except that when the coroutine running it has
  been cancelled, the cancellation goes on. A cancellation of only something inside while the coroutine goes on (a
  scroll cut short by another, a timeout) stays a failure, as before: behaviour changes only for work already
  cancelled. Used in the data layer, the view models, the player's background work and the app's start: 139 places
  (the compiler placed them: every one outside a coroutine went back to `runCatching`); the repository's own helper
  folded into it. Kept as `runCatching` (179): outside coroutines, in `finally` blocks (where the cleanup after it must
  run even while cancelled), and in screens' own code (their coroutines end with them).
- **Checked for cleanup skipped**: no "busy" flag is cleared after an `attempt` outside a `finally`; the markers
  cleared after one are all in the app-wide scope, cancelled only when the app ends.
- **Found on the way** (source, expected on the TV): a card's picture lookup that was cancelled counted as failed:
  the card asked again only after a minute (`ART_RETRY_MS`) and its note said it failed. And `unlessOffline`
  (Backdrops) kept a cancelled lookup's part as "not there", the 1.41 defect's way; it now passes it on.
- Tests: `AttemptTest` (a value or a failure as before; a cancelled coroutine stops and posts nothing, where
  `runCatching` posted "empty"; a timeout and a cut-short inner job stay failures and the coroutine goes on). The
  mistake planted (no check of the coroutine): caught, with the test compiled against it (`attempt` is inline, so the
  mutation tool, which recompiles only the app's file, can't plant it: noted for the tool). 207 tests.

- Checked: build 206 passed GitHub's build and tests (`AttemptTest` among them); Screens 87: 138 the same.

### State kept in objects: whose, how long (source, tests)

- **Audit** (34 objects with mutable state): what belongs to the app stays an app-wide object: settings mirrors
  (`PictureSettings`, `Strings.arabic`), caches (`SeasonMatch`, `BrokenImages`, `MorePictures`, `ArtTone`), the
  connection (`Connection`), the updater, the warmers, the crash note, the input log (`KeyLog`), the renders' clock
  (`WallClock`). What belongs to one window of the app was kept the same way: the card's options (`QuickOptions`),
  the toast, the About panel, pop-ups (`OpenDialogs`, `PanelFocus`), focus memories and returns (`FocusMemories`,
  `FocusRestore`, `PageEntry`), page moves (`PageMove`), the room's cover (`Covers`), the launch update check.
- **The defect**: on Android TV, Back on Home closes the window and the app stays in memory; the next window found the
  last one's state. Seen in the source: the update check "at each start" (README) was made only once per process
  (`checkedOnLaunch`), so opening the app again never looked for an update until Android had ended it, which on a
  Fire TV can take days. Also a closed window's opener (`PanelFocus`) and pop-up held, rows remembering the last
  window's cards (a cold start begins at the first), and a page move cut short by Android closing the window left
  `PageMove.running` on (the app's background work waits while it is: `Quiet`) and its carried picture drawn over
  the next window.
- **Now**: each window-level object can be reset (`reset()` beside its state), and `UiSession.start()` resets them all
  when a window opens fresh (`MainActivity.onCreate` without saved state); a window Android recreates keeps its
  state. Not reset, on purpose: Home's hero zoom and picture (`HeroZoom`, `ShownPicture`: private to Home, only ever
  for the same title), the grids' registry (`PageEntry.grids`).
- Tests: `UiSessionTest` (each part set through its own functions, then cleared by a fresh window); three resets left
  out in turn (the update check's, the focus memories', the opener's): each caught. 208 tests.

- Checked: build 207 passed GitHub's build and tests; Screens 88: 138 the same (no pixel changed at all this time);
  the APK 1.65-dev.207, both keys, code 9.7 KB smaller unpacked, the APK the same size (PERFORMANCE.md).

### Second stage (25 Dec 17:32, the owner's brief: "move from investigation into implementation")

#### 1. CinemanaRepository, regrouped by responsibility (source, tests, renders: below)

- **How it was cut**: by members, not sections. Each of its 145 members, what it declares and which others it uses
  (/tmp/arch: a script over the source). Seen that way, most of the old sections' "uses" were false: a parameter
  named `episodes` (`watchedEpisodeIds`), a parameter named `person` (`search`), a local helper named `safe`. The real
  edges between groups were few; every one is now a call through a small contract.
- **The parts** (data/repo), each owning its state, arrows only downward:
  - `Library` (411 lines): My List, Favourites, the history lists, their live copies, changes waiting for the internet
    (the outbox), one show's watched episodes, the history shown. Uses nothing above it.
  - `Catalog` (317): a title's details, episodes, files, Home's rows and their saved copy, pages, categories. Uses
    nothing above it.
  - `Recommendations` (144): titles like one, "because you watched" (uses Catalog's details, Library's history).
  - `TitleSearch` (246): search (uses Catalog, and the titles Library and Recommendations hold, through
    `knownTitles()`, in the order the old method read them, so the first copy of a title kept is the same).
  - `People` (85): a person's page and stand-ins (uses Catalog, TitleSearch).
  - `Subscriptions` (167): subscriptions and new-episode alerts (uses Catalog).
  - `EpisodeLooks` (229): Continue watching's episode looks kept between starts, a show's episode names and stills.
  - `CinemanaRepository` (now about 120 lines): builds and wires them, and keeps the two jobs that span parts: a title
    page made ready (`prefetchDetails`) and another account shown (`accountChanged`: each part forgets its own state,
    `forgetAccount()`, then the new account's history and waiting changes are asked for).
- **Moved verbatim**: every member's code and comments as they were, but the calls into another part, qualified
  (`catalog.info`, `library.watchedServer`, `titles.search`), and three one-line helpers every part shared, now one
  each (`Stores.contentLevel()`, `Stores.signedInUserId()`, `listOrNone`). Callers (18 files, about 120 calls) now
  name the part (`repo.catalog.info`): no layer of forwarding functions left behind. Two members only used inside
  became private (`cachedStill`, `cachedEpisodeLength`).
- Tests: the 210 ran unchanged in what they check (the repository tests reach the parts through the fake server:
  search, Home, details, episodes, people, files); new `RepositoryLayersTest` holds the direction (a part reaching up
  fails it: planted, caught). 211.
- Checked: build 210 passed GitHub's build and tests; Screens 91: "0 changed or new, 138 the same" (strict comparison:
  only 50's and 51's known 2 and 3 pixels).

#### 2. PlayerViewModel: its parts given owners, its decisions made plain (source, tests)

Before: 1,232 lines, one class of 105 members (53 fields) doing everything a title's playing needs; above it, 15
helpers of three kinds in one file (how failures are named, the player's decisions, the screen's state). After: the
view model runs the player (759 lines: its lifecycle, Media3's player and listener, a title's load, the controls, the
tick) and asks parts that each own their state:
- `PlaybackRules.kt` (202): every decision as a plain function, until now inline in the tick, the load or the listener:
  finished (93 % or the credits), a marked scene and where playing goes on after it, enough played for the history,
  time to save again, still watching, the pause that closes the player, the place saved and the next episode's "up
  next" entry, what a finished episode writes, the intros and credits from Cinemana's list, the subtitle a title starts
  with, where it starts (or asks), the step back after a pause, a file cut short; with the stream choices that were
  already functions. What 1.66 makes smarter changes there.
- `Recovery.kt` (149): what a playback error leads to (`recoveryFor`: the order of the seven cases of the listener, the
  TV's copy looked for only when it matters, as before), the dropped connection's tries again and waits, the slow
  connection's stops (`ConnectionWatch`: the three state fields, the tries and the last jump that were the player's),
  the error words.
- `TvCopy.kt` (78): the TV's copy of the file playing and the background download (the six fields the player kept).
- `WatchRecord.kt` (142): what's written down for the account the player was opened for: places, finished and up
  next, the history, the show's last episode (seven fields and six functions of the player). It reads what's playing
  through one narrow snapshot (`NowPlaying`) when it writes. The account rule now lives in one class.
- `PlayerTracks.kt` (206): the subtitle tracks (attached at once, shown, moved in time) and the audio tracks: the
  Media3 track handling that was spread through the listener, `prepare` and five functions.
- `PlayerState.kt`: `PlayerUi` and `Start`, what the screens draw.
- `Failures.kt` (app's package): how a failure is told apart and named (`emptyAnswer`, `asking`, `LoadFailed`,
  `reasonLine`, `triedAgain`): pages and the data layer used them from the player's file; now neutral ground.
- **One duplicated rule made one**: "finished" at 0.93 was written twice, in the player's tick and in the saved
  places' `ProgressEntry`; now `FINISHED_AT` (Stores.kt), used by both; a test holds them equal.
- **Moved verbatim**, each change of place read again in the diff: the same order of checks and writes (the load's
  resets, the error cases, the tick's steps), the same moments for reading the player (snapshots taken on the main
  thread, at the call, as before), the record declared before `init` as the old fields were (else the first title's
  viewing number is overwritten: the bug the old comment named).
- **Kept in the view model, deliberately**: the Media3 player itself and its listener (the parts are called from it),
  the load and `prepare` (they sequence the parts), the controls (each a few lines on the player), the sleep timer and
  the playback details (`stats`: it reads the parts; a class of its own would hold three numbers).
- Also removed: 17 imports nothing used, 12 files (three were 1.65's own `attempt` imports).
- Tests: `PlaybackRulesTest` (15) and `RecoveryTest` (9) pin today's behaviour for every moved decision; 26 mistakes
  planted, each caught (one survived at first, the stops' two-minute window: a test added for it). `PlayerPartsTest`
  holds the shape: no part uses the view model, the decisions use neither the player nor the screen state, and the
  view model writes nothing about watching itself (each planted in the real file: caught). 238 tests.
- Not verifiable here: playback itself (the renders draw the player's screen from made-up state, not the view model).
  For the TV: a title starts where it was, subtitles switch and move, audio switches, the next episode follows, the
  place is kept (the checklist in the report).
- Checked: build 211 passed GitHub's build and tests; Screens 92: "0 changed or new, 138 the same" (strict: the known
  2 and 3 pixels of 50 and 51).

#### 3. Backdrops: one class of 1,919 lines made parts that each own their state (source, tests, renders)

Before: 13 sections in one class (164 members), every one reaching the same three things: TMDB's `get`, the matcher
(`findOnTmdb`) and the small database (`changed`, one `row` and one `readSaved` that knew every section's maps). After,
in data/repo, arrows only downward (a test holds them):
- At the bottom: `TitleNames.kt` (107: names evened out, by alphabet, by year; plain functions, now tested on their
  own), `Tmdb.kt` (70: the key, `get`, the turns, the Settings check; the key given only by tests, so the lookup tests
  no longer set a private field by reflection) and `KeptFacts.kt` (140: `FactKeeper`, the database's timing, and
  `Kept`, the contract each part keeping something implements: its stores, its rows, its reads, its earlier files).
- `TitleLanguages` (213): titles' languages and the Arabic version / Arabic original / DUBBED rules.
- `TmdbMatcher` (399): which entry on TMDB a title is (IMDb id, names, people, TVmaze, collections, a title filmed
  twice). It tells `TitleLanguages` what it learns; it no longer reaches into its sets.
- `TitleBackgrounds` (246), `CardLooks` (376: cards, the look chosen by hand, where a card's pictures came from),
  `PictureWriting` (121), `EpisodesOnTmdb` (184), `TitleExtras` (207: story, cast photos, trailers): what pages use.
- `CardArt.kt` (184): the card types and their rules, until now at the end of the file.
- `Backdrops` (106): builds the parts, and keeps what spans them: a title's cast noted (`noteCast`: the languages,
  then the matcher and the card forget the title, in the old order), a DUBBED sign made sure (`checkLanguage`), the
  database read and saved, TMDB checked. Callers name the part (`backdrops.cards.cardArt`): 70 calls in 16 files.
- **The database's format is unchanged**: each part writes exactly the rows the old `row` wrote for its stores, and
  reads them as `readSaved` did (same limits, same order within a store); the move from earlier versions' files reads
  them in the old order and deletes the same six files. Tests pin the kept forms byte for byte: a card's look
  (`["w780\/a.jpg",…,9]`) and a text reader's answer (`3Bl`), each written and read back.
- **Made testable**: the background order (TMDB's plain ones, TVmaze's when few, written ones last), when a kept card
  is looked up again (a month; a week when not found; at once when an older version found nothing wide), the codecs
  above, the name rules. `TitleNamesTest`, `PictureWritingTest`, `CardLooksTest` (24 tests); 14 mistakes planted, each
  caught (two survived at first, at a boundary: the tests sharpened). The 9 TMDB lookup scenarios (The Message, common
  names, a director's films) run against the matcher directly. `RepositoryLayersTest` holds the parts' direction (an
  upward use planted in the matcher: caught). 255 tests.
- The review: every line of the old file accounted for: 148 lines changed, each a call routed to its part, a
  visibility, a database row now written by its own part, or a doc link; nothing else.
- Size: 2,353 lines in 12 files for 1,919 (headers, a contract, the parts' own descriptions).
- Checked: build 212 passed GitHub's build and tests (the renders' own code, which uses the parts, compiled there);
  Screens 93: "0 changed or new, 138 the same" (strict: 51's known 3 pixels).

#### 4. The screens' big files split by what they draw (source, renders)

Moves of whole declarations between files of the same package, verbatim (a tool takes each with its comments): no
caller changes, nothing else changed but five file-private helpers now shared between two files, made `internal`
(`rememberGridPivot`, `rememberGridState`, `GridHeader`, `HeroBackdropOf`, and the view models' own `app` line, written
again in each new file).
- `Components.kt` 1,242 → 376 (focus, buttons, chips, rows): the side menu to `SideMenu.kt` (476), the cards and what's
  drawn on them to `Cards.kt` (472).
- `MainScreen.kt` 1,110 → 182 (the screen, the menu's items, leaving the app): Home to `HomeSection.kt` (719), the
  picture behind the pages to `HeroBackdrop.kt` (306).
- `Sections.kt` 955 → 216 (Browse, a category, My List, History): the titles' grid to `VideoGrid.kt` (360), Search to
  `SearchSection.kt` (474).
- `ViewModels.kt` 900 → 417: Home's to `HomeViewModel.kt` (214), a title page's to `DetailsViewModel.kt` (307).
- `PageMove.kt` 841 → 695: where the moving parts are on each page to `PageSpots.kt` (159). The move itself stays one
  object: its timings and the parts it carries are read only by its own steps; cut in two, each half would reach into
  the other's.
- Kept whole: `DesignSystem.kt` (808): CLAUDE.md names it the design system's one home.
- 101 imports the split left unused, removed. No file of the app over 800 lines now (the largest: DesignSystem 808,
  PlayerViewModel 757, DetailsScreen 759).

#### 5. The screens' cancellation, and "the show's current episode" (TECHNICAL_DEBT.md #4d, #4e) (source, tests)

- **#4d**: the screens' `runCatching` inside coroutines, each one read (57; a script found them by the blocks around
  them). 35 wrapped a suspending call (a title's details, a card's pictures, the update check, a list's glide): now
  `attempt`, so a screen that has left stops there instead of carrying on into its next steps. While it's there,
  nothing changes: Compose cancels an interrupted scroll's own scope, not the coroutine that asked, so the glides still
  carry on after one (a test holds it). The other 22 wrap only calls that don't suspend (focus requests, a parse) and
  stay: they can't swallow a cancellation. Two faults found: **the update check cut short** (leaving Settings during
  "Check for updates") was taken for a failed one, and About then said it couldn't check; now nothing is concluded and
  "checking" ends however it ends (`UpdaterTest`: the old code and a half fix each planted, both caught). **The text
  reader's worker**, if it were ever cancelled, would have answered "nothing found" for its whole queue in a loop; it
  runs on the app's scope, so it wasn't happening, and it now follows the rule. The convention in CLAUDE.md now says
  it for every coroutine.
- **A second pass** (after 6 below): the script had cut each block's opening line before its brace, so blocks opened on
  the line of their `launch {` / `async {` were missed: 14 more, all now `attempt` (the quick options' marks, the
  accounts' write on leaving, a person's titles, three glides). One fault among them: **loading ahead of a highlighted
  title**, cut short because the highlight moved on, still counted the title as loaded, so it was never loaded ahead
  again in that run of the app; its page then opened at the normal speed. Now it's loaded the next time its card is
  highlighted (`PrefetchTest`; the old line planted: caught). The 22 left wrap nothing that suspends; the data layer
  has none.
- **#4e**: the show's current episode had one rule written five ways (`inContinue || upNext`, in a title page's Play,
  Recently watched's card, History's card, the quick options and the page's "under way" check; the page's with "unless
  Cinemana has it as watched"). Now one: `ProgressEntry.standsForShow`, the watched check asked only of an up next as
  before. What each place knows still differs (the cards don't have Cinemana's history): that's phase 7's, as it
  changes badges. Test: the rule's table, and that the history isn't asked for an episode under way; the rule
  loosened in the real file (an inline function): two tests failed.
- Also noted (TECHNICAL_DEBT.md #20): the owner's I, Claudius, its second episode with a numbered tile. No source has
  a picture for it (TVmaze: "No image yet"; TMDB counts the first night's double episode as one, so it has no entry of
  its own); and TMDB isn't asked to fill a few gaps of TVmaze's, which would need the two numberings compared first.
- 258 tests.

#### 6. Who owns the state kept in objects (TECHNICAL_DEBT.md #2) (source, tests)

- Inventory: 31 objects hold state; 18 are the app's (settings mirrors, caches, background workers, the connection,
  the crash note), 13 a window's (pop-ups, the toast, focus memories and returns, the page move, the update prompt…).
- **Two hooks a window lends the app now go back with it**: `AppNav.openDetails` (the quick options' "More info") was
  the last drawn window's, and `PageMove.backKey` (Back during a page's opening) was taken back by a closing window,
  so after a second window of the app closed, "More info" in the first went to the closed one's pages and that Back
  was lost. Now the window in front takes both (when it draws, and when it comes to the front again), and a closing one
  gives back only its own (`AppNavTest`; each wrong release planted: caught).
- **Two objects the window's reset had missed**: the last picture Home showed and its slow zoom
  (`ShownPicture`, `HeroZoom`). Reopening the app after Back (it stays in memory) carried both on; a cold start shows
  the picture planned for the next visit, from the start of its zoom. Now a fresh window does too (`UiSessionTest`;
  each reset dropped in turn: caught).
- Not done, with the reason in TECHNICAL_DEBT.md #2: a holder per window passed to every screen.
- 259 tests.

#### 7. A person's page (the owner's TV, 25 Dec 19:31: Ahmed Zaki) (source, tests; renders: below)

- **The name in Arabic touched the line under it.** Google Sans's line ends 0.29 of the size below the baseline;
  the tail of "ى" in bold reaches 0.32 (measured in the app's font file, shaped with HarfBuzz). Compose drops a line
  height's extra room at the top of the first line and the bottom of the last, so a single line keeps none, and
  `linesFor` alone changes nothing for a one-line name. The name now uses Arabic's line height with only the top
  trimmed: about 6 sp more under an Arabic name, centred against the photo as before. English names: unchanged.
  New render 80 (the case: English app, Arabic name).
- **No photo on the person's page, while the title's cast row had one.** The page asked only Cinemana's person
  page, which had none for him; the cast row's photo came from TMDB. The card now passes its photos along (in the
  page's route, as the trailer's picture is), and the page tries Cinemana's first, then the card's, the next one when
  one fails (`personPhotos`; a test of the order, each once; the card's dropped and the order swapped: caught).
- 260 tests.

#### 8. What nothing used, and the dependencies (source, tests)

- Every declaration in the app looked up by name across the app and its tests: two were used by nothing, both in
  `Stores`: `progressFor`, and `saveProgress`, which saved places for whoever was on show. Removed: the player saves
  for the account it opened with (`saveProgressFor`, the only way left), so a sign-in in between can't take its save.
  The rest that looked unused are called by Android or the libraries (a receiver named in the manifest, overrides,
  fields filled from Cinemana's answers).
- The dependencies, each checked against what imports it: all used. Media3's HLS has no import: Media3 loads it
  itself when a stream is HLS, so it stays.
- Files: 1.64 had 64, nine over 800 lines (Backdrops 1,915, CinemanaRepository 1,463, Components 1,244,
  PlayerViewModel 1,231, MainScreen 1,110…). Now 100, one at 808 (DesignSystem.kt: the design system's parts, kept
  together on purpose). Lines 23,787 → 25,357: the new files' headers, the decisions written as functions, and their
  notes.
- 261 tests.

#### 9. The independent review (a reviewer that hadn't seen the work; source)

- Its verdict: no serious defect; every moved function matches its original (compared one by one by script), and
  nothing writes places, history or alerts for another account than the one named before. Checked sound: locks,
  `@Volatile` fields, one `Tmdb` (one pair of gates), one database, the 11 stores' owners, the old files read and
  deleted, `Recovery` against the old chain, `WatchRecord`'s owner taken at the player's start, the resets, the flags
  that must end in `finally` (Home's `walking`/`gliding`, `UpdateUi.checking`), `AppNav`.
- Four small findings, and what was done:
  - **The page moves' scope stayed with the window that drew last** (older than 1.65; 6bf0147 had fixed the two other
    hooks): after a second window of the app closed, titles in the first opened without the move until it was made
    again. Now the window takes it each time it starts (`LifecycleStartEffect`) and gives back only its own
    (`PageMoveScopeTest`; a release that ignores the owner planted: caught).
  - **A person's photos were split at spaces** on the way to the page: an address with a space (Cinemana's have them)
    was lost, and one without "http" dropped. Now a line each, whole (`Routes.photosArg`/`photosFrom`, tested; the
    old split planted: caught). The name decoded twice is older and stays (a name with "%" is unlikely).
  - **The data layer reached up for the search's text rules** (`plainForSearch`, `normalizeForSearch`, in the
    keyboard's file): moved to `data/repo/SearchText.kt`, and `RepositoryLayersTest` now holds that the data layer
    uses no screen, no part of one and not the player (a reach planted in the real file: caught). Left, and why
    (TECHNICAL_DEBT.md #21): the app's words (`ui/Strings.kt`) are every layer's; three parts use the app's own scope;
    a title's details and its cast's languages call each other through a hook, by design.
  - **One `runCatching` missed** (a picture fetched for Home's slideshow: an expression-bodied function the scan
    couldn't see): `attempt` now; nothing after it relied on the old way. And `Backdrops.languages` is open to the
    whole app, and three test hooks are writable: noted in #21.
- Also fixed by it: two doc links still naming `CinemanaRepository` after the split.

#### 10. Back in a Home row on the owner's TV (25 Dec 20:06: "it took me to the first card, Back again does nothing")

- **Cause** (source; the TV's side not seen here): a row's Back glides the row to its first card, then asks that card
  for the highlight. His TV refuses some of the app's own asks (TECHNICAL_DEBT.md 4c: the top row refuses them
  always). Then the row stood at its start with the highlight left on the card Back was pressed on, out of sight;
  the ring is drawn at the row's start either way, so it looked right. That card still counted as "along the row",
  so every Back after it was the row's again, with nothing left to do: Back did nothing.
- **Now**: when the first card refuses, the highlight goes back as ◀ takes it (◀ works on his TV), a card a frame,
  the row staying where it is meanwhile (its pin paused); from a card out of sight the first step lands on the last
  card on screen. If even that stops short, the row goes back to where the highlight is, so it's never hidden.
  When the first card takes it, nothing changes.
- Test: `MotionShots.rowBackWhenACardRefusesTheAppsAsk` (a render test: the TV's refusal stood in for through the
  row's `FocusMemory.ask`; six cards along, Back must end on the first card and the next Back go on to the page).
  It runs on GitHub (Robolectric), not here: passed in Screens 101 (2.8 s), with the 138 renders the same. Without
  the walk it can't pass: the refused asks are then the only way the highlight could reach the first card (source;
  not run that way, as a build without the fix would have gone to the TV's test channel).
- Checked: build 220 passed (1.65-dev.220, "Cinemana TV dev", v2 1c9ff4f6…603f87, v3 71545bc3…8060 with its rotation
  record); Screens 101: 138 the same, 80 new (the person page). 264 tests.

#### 11. Two more from the owner's TV (25 Dec 21:34, photos): the strip beside a panel, and ▶ in Arabic Settings

(Made after build 220, the one he tested and approved: not in the 1.65 release; see "The release" above.)

- **A lighter strip down the screen's edge while a choice is open in Settings** (and a sort in Movies, a filter in
  a list). A page's own panel dims only the page (its dim is drawn inside the page, which starts 24 dp in), so the
  screen's edge and the side menu's icons stayed lit. Now the panel tells the side menu (`LocalPageShade`, given by
  MainScreen), which dims its icons and the edge the page doesn't cover, at the same pace as the page. A card's
  options were already right (their dim covers everything). Renders 81 and 82 (Settings → Language & content → Home
  rows language, English and Arabic): the edge as dark as the page (measured: the same brightness).
- **In Arabic, ▶ from Settings' list went into the page instead of the side menu**, ◀ from an option jumped back to
  the list, and the grids' last card (Movies, a search) stopped ▶ instead of ◀. Cause, reproduced by a new render
  test before the fix: Compose reads a focus rule's `start`/`end` by the window's direction, and the app turns Arabic
  on only inside it (`LocalLayoutDirection`), so they came out mirrored. Now `towardStart`/`towardEnd` (Helpers.kt)
  name the screen's side by the app's direction, in the four places that used `start`/`end`. Test:
  `DiscoveryShots.settingsArrows`/`settingsArrowsArabic` walk Settings' arrows both ways (the Arabic one failed before:
  "highlight before: الحساب, after: تسجيل الدخول"); both pass. Noted (TECHNICAL_DEBT.md #22): what else Compose reads
  by the window's direction.
- **Android's own build had one warning the local check couldn't see** (`Locale(String)`, deprecated, moved with the
  player's tracks): now `Locale.forLanguageTag`, which also names a tag like "en-US" as English (tested; the old call
  planted: caught). And one in the new layers test (a nullable folder): fixed. The build now has none.
- Checked: Screens 104: 138 the same, 80–82 new; 265 unit tests. Build 224 (1.65-dev.224, v2 1c9ff4f6…603f87, v3
  71545bc3…8060 with its rotation record): no warnings in Android's own build; Screens 105 the same as 104.

### Final review of 1.65 against 1.64 (25 Dec 17:06, the owner: "assume you have inherited this project")

Read again: all 35 changed files (+457 −210 before this review), with Compose's classes for the replaced APIs.
- **Lifecycle: a second window cleared the first's state** (source). `UiSession.start()` ran on every fresh window.
  MainActivity is `singleTop`, so a link from the TV's own Continue watching row opens a second window when something
  else is on top of the first (the YouTube app, for a trailer): it would have cleared state the first window, still
  open below, was using (its pop-ups, focus memories, a page move). Now MainActivity reports each window opened and
  closed (`UiSession.opened`/`closed`), and the reset runs only when no other window of the app is open; a closing one
  (Back on Home, its end not yet reported) doesn't count. Test: a second window keeps the first's state, a recreated
  one keeps its own, the app opened again alone starts afresh; the reset made unconditional again: caught.
- **Two cancellation rules side by side** (source). `attempt` decides by the coroutine's own state; 15 `try`s in the view
  models, the repository, a person's page, the banners and the update download still let a `CancellationException`
  through by its type, and the player's load re-checked the type after `attempt`. By type, a timeout or a job cut
  short inside, the coroutine going on, ended a load without a word (a page left loading); and it was two rules for
  one thing. Now all use `stopIfCancelled()` (Attempt.kt) in their `catch`: one rule; the player's extra check is
  gone. Only Backdrops' `unlessOffline` keeps the type (it isn't a coroutine). Found besides: Home's rows load, a
  cancelled one, still set an error and asked for a retry until `attempt`; its leftover type check removed. Test:
  `stopIfCancelled` stops a cancelled coroutine and leaves a timeout inside to the `catch`; made to do nothing (the
  test compiled against it, as it's inline): caught.
- **A dependency pointing upward** (source). `UiSession` was in `ui.components` (the shared pieces) yet reached into
  `ui.screens` for the update check. It is the window's own business: now beside MainActivity (the app's package).
- **A state reset written twice** (source). `PageMove.reset()` repeated, field by field, what a move's end sets;
  both now go through one `atRest()`.
- **Kept, after challenging them**: `attempt`'s 139 places (none skips a cleanup outside `finally`; sign-in, sign-out's
  4-second limit, the account files' writes and the player's load read again); `GlidingSpec` and `goTo` (one place
  each instead of six and nine, doing what Compose did); the explicit list in `UiSession.start()` (each window-level
  object registering itself would hide what a window owns); `UpdateUi.checkedThisWindow` settable within the module
  (for its test; nothing outside the module sees it). Not converted: screens' own `runCatching` (TECHNICAL_DEBT.md #4d).
- Tests: 210 (2 new), all passing; three mistakes planted for the new parts, each caught.
- Checked (25 Dec, 17:25): build 209 (1.65-dev.209, "Cinemana TV dev", v2 1c9ff4f6…603f87, v3 71545bc3…8060 with its
  rotation record) passed GitHub's build and tests (4.0 min); Screens 90 against the approved 138: "0 changed or new,
  138 the same" (by the stricter local comparison only 51's known 3 pixels); `baseline` untouched (1.64's, 6bd4cd5);
  `releases/latest` still v204. The APK: 29,943,904 bytes as 1.64's; code 9.2 KB smaller unpacked; fonts, native code
  and the reader's models byte for byte 1.64's (34 files).
- **1.65 against 1.64, all told** (measured): no warning (17); one deprecated hook kept on purpose (17 uses); 210 tests
  (204); cancellation by the coroutine's own state everywhere but screens' own code (checked by type in 18 places
  before, 1 now: the non-coroutine helper); `runCatching` 302 → 168, `attempt` 140, `stopIfCancelled` 15; 66 files,
  23,968 lines (64, 23,787: the new lines are mostly why-comments); the largest files as they were (TECHNICAL_DEBT.md
  #1: measured, regrouping first).

### Second review of the first pass (as another team's work)

- **Found**: `FromPageTop`, the node replacing the grid's responder, answered requests before it had been placed;
  Compose's responder node ignored them until then (`hasBeenPlaced`, set in `onPlaced`). A grid's very first layout
  could have been measured from unplaced coordinates. Now the same gate (and, as there, no redraw when its settings
  change: `shouldAutoInvalidate` false). Found by reading Compose's class again, not by a render (the renders matched
  without it): the kind of difference only the TV would have shown.
- **Checked, kept**: `goTo` does what Compose's adapter does (one requester asked with Enter); `GlidingSpec` changes no
  glide (the same `Motion.Glide` every list had); `attempt`'s 139 places: none skips a cleanup outside `finally`;
  `UiSession` touches only a window's state (settings, caches and the crash note stay). No new dependency, no new
  interface but `GlidingSpec` (it replaced six copies), two new small files (Attempt.kt, UiSession.kt) with one job each.
- Checked: build 208 (the review's fix) passed GitHub's build and tests; Screens 89: 138 the same (51 by 3 pixels,
  its noise); the APK 1.65-dev.208, both keys; `releases/latest` still v204.
- **Not done in this pass, on purpose** (TECHNICAL_DEBT.md #1, #4d, #4e): splitting the large files; measured first,
  the repository's sections reach into each other too much to cut along today's lines without making it worse.

## New in 1.64 (released 25 Dec 2026 as v204)

Each finding says how it was established (source: read in the code; tests: a test that fails on the old code).

### 1.63 on the TV: the owner's first look (24 Dec, 18:29–22:42)

He installed 1.63 and reported ten things, with photos. Each, its cause and what was done:

- **The side menu's opening** ("a lot is going on"): the icons glided from the middle of the screen to their places,
  the panel slid in from the edge with a fade, the names came one after another sliding 14 dp, and everything moved
  16 dp along (source). The cause: closed, four icons (and the page you're on) sat centred on the screen (#176);
  open, eight entries sat higher up and 16 dp further in, so something had to travel. The first try (test build
  189) faded the strip where it was and brought the open menu in as one piece, like a side panel; the owner (20:45):
  it "just slides another copy of the icons over the current ones". The second (build 190) had one set of entries and
  showed every icon in the strip, where it is in the open menu, so nothing moved; the owner (21:28): he doesn't want
  them all visible, and asked for "a cool animation that works". Now (third): the strip as it was (four icons and the
  page you're on, centred), and the strip itself becomes the menu in one motion (a container transform): a capsule
  around its icons grows into the panel (full height, 16 dp from the edges, its corners from the capsule's round to
  24 dp), the icons ride it to their places in the list (up and 16 dp in), the other entries unfold from behind the
  strip's last icon (drawn under the strip's, and showing only once they've come apart, past 45 % of the motion:
  stacked, their icons showed through one another, renders 69; growing from 80 % of their size), the names are uncovered by the
  panel's edge as it widens and fade in, and the highlight settles on the page you're on last; the page dims evenly.
  One progress value drives all of it, 340 ms with a long soft landing (`MenuEase`, 0.2, 0, 0, 1); closing runs it
  back into the strip in 260 ms. Everything inside is clipped to the growing panel while it moves. The highlight
  follows its entry as it travels (it reads the entries' live places: `GlideHighlight.follow`). One set of entries
  (no copy), `RailItem.strip` back. Motion frames `motion/c-*` (opening) and `motion/d-*` (Back), every 32 ms:
  renders. Checked (21:50): build 192 (1.64-dev.192, both keys; `releases/latest` still v183); Screens 70: every
  still identical to Screens 66 (the strip and the open menu as before; only the motion changed). The owner (21:54),
  from the animation: "I liked this". On the TV: not yet.
- **Back with the menu open scrolled Home to its top** (source): the app sends Back to the newest handler, and Home's
  "back to the top" (enabled when a row below the first has the highlight) was added after the app's own, which closed
  the menu. Now the menu adds its own handler as it opens (`SideRail`), so it answers first; when it closes, Back is
  the page's again. Tests: `PanelShots.backClosesTheMenu` (a page handler added before the menu opens doesn't answer)
  and `MotionShots.menu` (◀ as a real key from the first card opens it; Back closes it).
- **The menu's highlight changed width with each name**: now one width for every entry, as in Settings (the entry is
  as wide as the open menu).
- **Panels "more modern"**: two other looks drawn for him to choose from, beside today's grey (renders 70–75: darker,
  near black with a faint edge and a deeper dim; tinted, the room's colour a step lighter). Real blur behind panels
  needs Android 12 (the Cube has 9). He chose to try the darker one (22:08, after a clearer sheet: one row per look):
  it's now the panels' only look (`Ui.PanelBg` 0xFF111114, `Ui.PanelEdge` a 1 dp hairline 0x1AFFFFFF, `Ui.PanelDim`
  0xB3000000), for every side panel, the side menu (its edge drawn with its growing shape), pop-ups, Up next and
  sign-in; the switch (`PanelLook`), the tinted colour (`RoomLight.panel`) and renders 70–75 are gone. Going back to
  the grey: 0xF71E1E23, no edge, the dim 0x8C000000. Checked (22:25): build 193 (1.64-dev.193, both keys;
  `releases/latest` v183); Screens 71: 13, 19 identical to the darker renders he chose from (70, 72), 15 within a
  hairline (71: its edge now follows the corner); every panel surface changed with it (13–20, 27–35, 56–57, 60–61).
- **The colour difference between the menu and the options panel he saw**: the same colour in code and in the renders
  (both #1E1E23 at 97 % over the same dim; the text behind both measured 77,76,78 in renders 13 and 15). The TV's
  difference is expected to be its backlight around bright content, not the app (not verified).
- **A shadow inside the top and bottom of short lists (Quality)**: `fadeEdges` shaded both ends of every list,
  over the highlight too, whether or not there was more to scroll (renders: the Quality picker's first highlight went
  from 190 to 255 over its top 16 px). Now each end is shaded only when there's more beyond it (`fadeEdges(scroll)`:
  `canScrollBackward`/`Forward`). And a list's dividers ran into the highlight's edge (a 2 px grey line on its top,
  renders: 58,58,62); now a divider fades as the highlight comes near it (`GlideHighlight.nearLine`).
- **Search froze while results came, then the highlight jumped** (source, measured here): the search ran its matching
  on the screen's thread: each of the TV's known titles (all lists in memory, up to thousands) by four names, each
  made plain with three patterns, then again as each of up to ~10 requests returned. Meanwhile the remote's arrows
  waited in a queue and were all applied at once afterwards. Measured on this computer's JVM (not the TV): making
  the names plain for 4,000 made-up titles took 25–52 ms (131 ms the first time); the TV is slower by an unknown
  factor, and each pause in typing starts a search. Now `CinemanaRepository.search` runs on a lane of its own away
  from the screen's thread (one step at a time, so results arrive in the same order), each title's match is worked out
  once per search, and the page shows what's found from the screen's thread only while that search is the current
  one (`showingFound`): a replaced search never shows its results over the new one's. Tests: `SearchFoundTest`.
- **The blur behind cards built from a poster looked pixelated** (source, renders): the poster was decoded at 12×18
  and stretched about 30 times with no blur: each pixel became a band, the stretch's creases showed, and a single
  bright spot (a lit doorway) a blotch. Now `softPoster`: decoded at 48×72 and blurred (three box passes each way,
  radius 6: close to a true blur), once per poster away from the screen's thread, kept with the pictures, and shared
  by the card and the title's page (whose top used the same trick, stretched across the screen). 0.28 ms a poster on
  this computer's JVM. Tests: `SoftBlurTest` (neighbours differ by at most 16 of 255 across a hard edge; fine detail
  averages without drifting darker; edges keep their colour); render 76 (a hard-contrast poster made for it, at a
  card's size and twice it).
- **Up next changed width with every second** (source): the button's text "Next episode in 22s" changed width as the
  figures changed (Google Sans' figures differ: "1" is two thirds of "0") and the button eased to each new width. Now
  the button keeps the width of the countdown's first second, its figures all one width (`tnum`; the font has it).
  Test: `PlayerShots.upNextKeepsItsWidth` (one width from 22 to 1; drawn as 1.63 drew it, it changes).
- **"Couldn't play this video: Can't reach Cinemana" before the next episode, and Retry played the episode just
  watched from its start** (his photos; source). Retry loaded the title the player was opened with once a load had
  failed (`ui.video` was empty): now `retry()` loads the one that failed. The failure itself happens while the next
  episode's details and files are asked for (no code line under the message, so not playback). Its cause isn't
  confirmed (no record from the TV). What the code showed: a read was tried again only if it failed before its answer
  began; one that broke off while it came reached the page at once. Now `RetryReads` reads Cinemana's whole answer
  inside its tries, and a title's load tries again by itself twice (after 2 and 5 seconds, as playback already did)
  before the message; the message now says what failed under it (`failureName`), as playback errors do, so a photo
  of it names the cause. Tests: `RetryReadsTest` (a small server here cuts answers off midway or hangs up: the real
  network library and JSON reading get the whole answer; three cuts reach the page; a write is never repeated; the
  load's own retries). Not verified on the TV.
  **The cause, found (22:21–22:25):** the reason line on his TV (build 193) read "EOFException: End of input at line
  1 column 1 path $": what the JSON reader says of an answer with nothing in it (`RetryReadsTest`: a local server's
  empty answer through the same network library and reader gives exactly that line). Cinemana answered, empty, three
  times over seven seconds. And the official Cinemana app, on his phone at the same moment, failed on Bob's Burgers
  too ("خطأ بالاتصال"). So it's Cinemana's servers failing for that show, not the connection and not the app. A first
  guess (a sign-in that ran out during the episode, renewed ahead and on an empty answer) was written and taken out
  again before it shipped: the official app's failure ruled it out. What stays: an empty answer's message says
  "Cinemana isn't answering right now. Try again in a moment." (`emptyAnswer`), the line under it names the request
  that failed ("files · …" or "details · …": `asking`, `LoadFailed`), and the next episode is got ready again as Up
  next shows (`PlayWarmer.warm`; the first time, as the episode began, was too long before for its files to be used:
  they're used for 2½ minutes), so it starts from what was got then and a moment's trouble is more likely to have
  passed. Tests: `RetryReadsTest` (189 in all; a mistake planted in `emptyAnswer` is caught). Checked: build 194
  (1.64-dev.194, both keys; `releases/latest` v183); Screens 72 identical to 71.
- **Titles opened from a person's page showed their sharp picture with hard edges** (22:40, his photos: What We Do in
  the Shadows; "All the other titles are sharp": Adam at the Wedding). A title's page takes its shading off when
  Cinemana's poster is its only picture (it then stands alone, at the top: since 23 Dec, 0014c75, so in 1.63 too).
  Opened for the first time, a title shows Cinemana's small picture while its sharp ones come in, and each tells the
  page what it is. The small one told once it had loaded; when that was after the sharp ones had come (Cinemana's
  pictures were slow that night), its "a poster alone" was the last word, and the shading came off the wide picture
  (source). Opened from search at 22:42, The Last Man on Earth was shaded (his photo): the same race, the other way
  round. Now only the picture on show tells: once sharp pictures are there, the one underneath says nothing. Tests:
  `DetailsShots.sharpPicturesKeepTheShading` (the real backdrop, its sharp pictures there before the small one has
  loaded: the last word must be the wide picture's); with the fix held back (Screens 73) it failed as the TV did
  (told: [false, true]), the other 75 passed. `DetailsShots.sharpPicturePage` (render 77): the first render of a
  title page with a sharp picture (the made-up titles have none: `Backdrops.answerForTests` gives one), checking
  that the picture shows and that its edge fades into the room (the snow at its near edge reads about 31 on 0–255
  shaded, about 168 without, by the picture's own pixels). Found on the way: a big picture fades in from the first
  time it's drawn, and the renders draw only when they take the picture, so in Screens 73 and 75 the sharp picture
  never showed (TECHNICAL_DEBT.md, Low); render 77 now draws once, lets the fade run, then takes it (Screens 76: the
  picture shows, shaded; checked beside where a poster alone would stand, where the poster can't pass for it, as it
  did in run 75's first check). Run 75 already showed the page keeping its shading: the poster under it was dimmed
  (its brightest pixels 198 against its file's 239), while in run 73, fix held back, it wasn't (238 against 238).
- **The Last Man on Earth didn't open from Kristen Schaal's page** (22:40, his photo: "Can't reach Cinemana. Check
  the connection and try again."); from search it opened (22:42, his photos). The page says that for any failure to
  read the title from Cinemana (`allVideoInfo`) and nothing more, so the photo can't tell why. Two causes fit, and
  neither can be settled here (Cinemana can't be reached from here): Cinemana's trouble that night (empty answers, as
  for Bob's Burgers; the page tries again by itself after 3, 6, 12… seconds), or the person page pointing to another
  Cinemana entry for the show (her page lists Gravity Falls twice). Done: a page that can't load says what the player
  says, "Cinemana sent an empty answer. Try again in a moment." when that's what came, and under it, smaller, what
  failed (`friendly`, `EmptyState`; renders 78, 79). A person's page showed Cinemana's raw error text (`e.message`):
  now the same plain words. The empty-answer check was too broad: a request that got no answer at all (the connection
  closed first) also has an EOFException inside it, from reading the answer's first line, and would have been called
  an empty answer; now only the JSON reader's words for an answer with nothing in it count. The player's message
  follows ("sent an empty answer" for "isn't answering"). The sign-in error and the subscriptions row keep one line.
  Tests: `RetryReadsTest.noAnswerAtAllIsNotAnEmptyAnswer` (the local server hangs up three times: an EOFException is
  inside, and it isn't an empty answer), `aPageSaysWhatCinemanaSent`; three mistakes planted, each caught; 191 in all.
  Render 79 (Arabic) then showed the line under the message with its "$" at the wrong end: a right-to-left line moves
  a trailing sign to its other end. The player's line (from earlier tonight) is built the same way. Now the line is
  kept left to right as one piece (`reasonLine`: isolate marks, as the app's numbers in Arabic text have), on pages
  and in the player; `aPageSaysWhatCinemanaSent` checks it (the marks taken out: caught).
  Checked (24 Dec, 23:40): build 196 is the test build (1.64-dev.196, "Cinemana TV dev", v2 1c9ff4f6…603f87, v3
  71545bc3…8060 with its rotation record; `releases/latest` still v183). Screens 77 passed: against run 76 only 79
  changed (the line now reads left to right, "$" at its end), and 50 by 2 pixels (its known noise); 78 is the same.

Checked (24 Dec, 19:25): build 189 passed its tests and is the test build (1.64-dev.189, "Cinemana TV dev", v2 key
1c9ff4f6…603f87, v3 71545bc3…8060 with its rotation record; `releases/latest` still v183, 1.63). Screens 66 passed
(the Back, menu and Up next checks with it): 60 changed or new against 1.63's approved renders, each traced. New:
62–66 (earlier in 1.64), 70–76 and the menu's frames. Changed: 15/16 (the menu: one highlight width), 19 (the
Quality list: the highlight's top went from 190 rising to 253 to 255 throughout), 13/14/32 (the 2 px line on the
highlight's top edge, 58,58,62, now the panel's own 30,30,35), 18/20 (About's fades only where it scrolls), 27–29
(Up next's figures one width), Home, Search and the motion frames a/b (the cards' blur: the band left of Roots'
poster gone), 58 (the version reads "1.x" in renders since earlier in 1.64). Unit tests: 187.

### Build 202 on the TV (25 Dec, 14:55–14:59): checks without signing out

- **Seen right on the TV**: a glance at a watched episode leaves it WATCHED (1); Back inside a row, then to the top,
  then exit (3); holding ▼ and ▲ on Home, the page keeping up (4); a place saved right after the TV restarts (5).
  No new-episode alert to try (6). Offline changes (7): he chose not to try it; covered by tests here (the queue of
  waiting changes and the clock rule, "1.64's second review"), not tried on a TV.
- **"Remove from Continue watching" deleted the show's places** (2, his words: House, E10 watched, E11 under way; E10
  marked not watched, the show removed, E10 marked watched again: "it didn't appear in continue watching again, and
  the progress in E11 was gone"). E10's mark stayed, as the last review made it. But the removal took the row's
  places with it, by design since before 1.64 (`removeFromContinue` dropped them), so E11's place went: lost on his
  TV by the test I gave him, and it can't be brought back. Now the places stay, off the row (`ProgressEntry.offRow`):
  the title resumes there, its bar shows on its page, and it comes back to the row when it's played (the player's
  saves are new entries; finishing the episode before it brings it back through its "up next", which doesn't replace
  the place). Marking alone doesn't bring it back (`markProgress` counts only what's on the row). Android TV's Watch
  Next leaves it out too. Saved before: read as on the row (no field). Tests: `ProgressRulesTest` "keeps the place -
  House" (his steps), "comes back when played - not when only marked", "read from the saved form", and the not-watched
  test now checks the place stays; five mistakes planted (the old removal, no return through "up next", marking
  counting what's off the row, the not-watched pointer, `onRow` ignoring the mark), each caught.
- **Line spacing: "between 1.15 and 0.90 looks identical, above 1.15 it starts increasing"** (14:59, two photos,
  Arabic in Google Sans at ×1.15 and ×0.90). Exactly so: with Arabic the space between lines is the letters' reach
  plus an eighth of the size at ×1.25, a twentieth less a step, never under a thirtieth (lines never touch); the
  thirtieth is reached at ×1.16, so ×0.90 to ×1.15, six steps, were all the same (English: ×0.90 to ×1.05, its own
  floor). An oversight of 24 Dec, when the floor was added to a range made before it. Now the setting runs from ×1.15
  (`LINE_SPACING_MIN`) to ×2.0; a value saved lower is read as ×1.15, which looks as it did with Arabic (English
  saved under ×1.15 is a little looser). Test: `ArabicLinesTest` "every Line spacing step moves the lines" (each
  step further apart than the one before, by over a fiftieth of the size, Arabic, with marks and English, in every
  typeface); two mistakes planted (the old start, a saved value not brought into range), each caught. 204 tests.
- Checked (25 Dec, 15:15): build 203 passed its tests on GitHub and is the test build (1.64-dev.203, "Cinemana TV
  dev", v2 1c9ff4f6…603f87, v3 71545bc3…8060 with its rotation record; `releases/latest` still v183). Screens 85:
  against run 84 only 50/51 by 2–3 pixels (their known noise).

### Build 201 on the TV (25 Dec, 14:28)

- **Back on Home: "worked"; The Last Man on Earth from Kristen Schaal's page: "finally worked"** (TV).
- **The stand-in's report trimmed** (TECHNICAL_DEBT.md 4a1, done): a title page whose entry has no other copy says
  "no other copy found" and what failed, as before the report; the names, entries and what the search brought are
  gone (`standInReport`, `standInSeen`, `standInFacts`). Compiles (17 warnings, the baseline); 200 unit tests.
- Checked (25 Dec, 14:50): build 202 is the test build (1.64-dev.202, "Cinemana TV dev", v2 1c9ff4f6…603f87, v3
  71545bc3…8060 with its rotation record; `releases/latest` still v183). Screens 83 drew three screens differently
  from every run since 72 (33/34: an episode's picture at another quality, its thin lines broken, 307 px; 17: 62 px),
  which the trim can't reach; run 84, started again on the same commit, is the same as 82 in all 174 files: the test
  machine's noise, once, not the app.
- Asked for checks without signing out (14:28): sent 7 (a glance at a watched episode, "not watched" after removing
  from Continue watching, Back inside a row, holding the arrows, the clock after a restart, an alert going, changes
  made offline). Two accounts and signing out remain, asked for before release.

### Build 200 on the TV (25 Dec, 14:05)

- **The strip's page icon**: "good now" (TV).
- **The Last Man on Earth: the report found it.** His photo: `card “The Last Man on Earth” “The Last Man on Earth”
  24169 2015 k2 a? ep · seen: 90906 1964 k1 a?, 24165 2015 k2 a7 ep`. The entry on Kristen Schaal's page is an
  episode, and so is the entry search brings (24165: search opens it by its own id and it opens, the show with its
  4 seasons, his second photo; `isEpisode` calls it one, as a show's first entry can be). The rule turned down every
  episode (`!it.isEpisode`, since build 197): the cause, all three times. Now an entry Cinemana answers with nothing
  opens, in turn, as its own show when it's an episode (its `rootSeries`), then as each copy found, as search opens it
  (its own id), then as that copy's show (`standInTargets`). He said (14:05) to drop it without a clear method; this
  is one, from the report. Test: `TitleMatchTest.anEpisodeOpensAsItsShow` (the report's own entries); four mistakes
  planted (episodes turned down again, the episode's own show left out, copies only by their show, the dead entry not
  left out), each caught; 200 in all. Seen in his photo, not checked: season 1 lists episodes 1, 3, 4, 5. The app
  shows every episode Cinemana sends (source: `loadEpisodes` drops only entries without a number), so Cinemana's list
  has no episode 2; probably the entry her page names (expected).
- **Back on Home: "the highlight stays hidden for around 3 seconds, then appears in the second row, and switches to
  the first row after a moment"** (his words). So the walk up as ▲ goes reaches the top on his TV; the wait was 200's
  order: the glide to the top, then asking the top row for 1.2 s (24 tries), then the walk, each row starting its own
  glide (the second row brought itself to the top, then the first). Now the page glides to its top while the
  highlight goes up a row every other frame, as ▲ takes it, the rows not following it meanwhile (`walking`): the top
  row has the highlight by the time it slides in. Asking the top row directly comes only if the walk stops below it;
  then the page goes back to the highlight and the next Back asks to exit (the row the walk stopped on, not the one
  Back was pressed on: 200 kept sliding again from a row part way up). Not tried here: the renders' Home is a
  stand-in. Why the top row won't take the highlight when asked is still unknown (TECHNICAL_DEBT.md 4c).
- **Actors**: he rarely uses the actors section (14:05): TMDB's cast is not added.
- Checked (25 Dec, 14:25): 200 unit tests; build 201 is the test build (1.64-dev.201, "Cinemana TV dev", v2
  1c9ff4f6…603f87, v3 71545bc3…8060 with its rotation record; `releases/latest` still v183). Screens 82 passed:
  against run 81 only 50 changed, by 2 pixels (its known noise): nothing drawn changed, as expected.

### Build 199 on the TV (25 Dec, 13:45)

- **Back on Home "worse": it went up and then back down to where he was** (his words). That is 199's way out: the
  top row didn't take the highlight, so the page went back to it. With 198 the page stayed up and the highlight below:
  the same refusal, unseen. So on his TV the top row refuses it every time, and the honest answer (`tryFocus`) wasn't
  the cause, only what showed it. Why it refuses isn't found from the source (the cards register, the row and Home
  share the handle, no row stops a move the app makes); the renders' Home is a stand-in, so it can't be tried there.
  Now Back, when the top row doesn't take it, goes up a row at a time as ▲ does (which works on his TV), and only then
  falls back to going back down. On the TV: whether this reaches the top.
- **The page's icon leaving the strip "overlapping with the other icons before disappearing"**: the slide behind the
  strip's last icon crossed it. Now it shrinks and fades where it is, and the strip waits until it's gone before it
  settles; joining, the strip makes room first and the icon grows and fades in, in its place (`MENU_JOIN_WAIT_MS`).
  Film: `MotionShots.menuPageLeaves`.
- **The Last Man on Earth: "no other copy found" again**, with the short words left out and "the last man" asked too:
  so the search brought the show (it does for him) and the rule turned it down, by its name, kind, year or audio as
  her page gives them. Guessed twice; now the page says what her page gives (names, year, kind "k", audio "a") and
  every title of that name the search brought (`standInReport`). For the test build only: trimmed before release
  (TECHNICAL_DEBT.md).
- **No actors on the show's working entry**: Cinemana lists no cast for it. TMDB's cast is already fetched for the
  photos of Cinemana's cast; showing it where Cinemana has none, and whether its people open a page, is asked of him.
- Checked (25 Dec, 14:30): 199 unit tests; build 200 is the test build (1.64-dev.200, both keys; `releases/latest`
  still v183). Screens 81 passed: only the strip's film changed (20 frames); looked at frame by frame: leaving, the
  icon shrinks and fades in place (0–160 ms) and the strip settles after (190–450 ms); joining, the strip makes room
  (to 190 ms) and the icon grows in (190–350 ms); nothing crosses anything.

### Build 198 on the TV (25 Dec, 13:13–13:22): the test list

- **Seen right on the TV** (his answers to the list): search "the last ma" finds The Last Man on Earth and Y: The
  Last Man (Series 2: his photo); the side menu's motion and one highlight width ("I liked it this way"); the darker
  panels ("I liked it"); short lists; Search not freezing; the poster blur; titles opened for the first time; Up next
  and the next episode; everything kept after the update; watched and not-watched marks kept. Not done yet: two
  accounts, signing out (12, 13).
- **The Last Man on Earth: "no other copy found"** (his photo): the fallback ran and searched, and recognised nothing.
  The search that works for him says why, most likely (not verified): Cinemana's search for shows found nothing for
  "the last ma" and both shows for "the last man", so it seems not to take a word under 3 letters; the show's whole
  name has "on" in it. Now the fallback also asks for the name without its short words ("the last man earth") and
  its first three words ("the last man"), still taking only the whole name; and a show's year may be 3 years off (its
  first season's or its last), a film's 1, the nearest first (`withoutShortWords`, `sameTitleElsewhere`). Search does
  the same for a kind that finds nothing while the other finds titles. Tests: `TitleMatchTest.aShowsYearMayDifferALittle`,
  `shortWordsLeftOut`; three mistakes planted, caught; 199 unit tests.
- **Home stuck: Back slid to the top again and again, the highlight left on Recently watched, cut off at the
  bottom, and nothing asked to exit** (his photo). Back below the top row slides Home up and gives the top row the
  highlight; until a row other than the top has it, that's what Back does, so the exit question can't come while the
  highlight stays below. Giving a row the highlight asked its card with `requestFocus()`, whose form without
  arguments returns nothing in Compose 1.10 (`javap`: `void requestFocus()`, `boolean requestFocus(int)`): "it didn't
  fail" was taken for "it came" (`runCatching { … }.isSuccess`). A card that didn't take it counted as done, so the
  tries stopped at the first, and Home believed the top row had the highlight. Why the card didn't take it on the TV
  isn't known. Now `tryFocus()` asks with the form that answers, in the eight places that trusted the other (Home's
  rows, the grids' Back to the top, a card's return, the side menu's hand-back, the search field, the trailer). And
  Home's Back, if the top row still won't take it, puts the page back where the highlight is and lets the next Back
  ask to exit. Test: `PanelShots.aRefusedHighlightIsNotTakenForOne` (a card that won't take it: the old way says it
  came, `tryFocus` says it didn't); Home's own wiring: source.
- **The side menu: the page's icon under the strip "can be better" as it leaves** (his words; Back from My List): it
  faded where it was while the strip slid to centre itself. Now it goes back behind the strip's last icon (one place
  up, smaller, fading), and comes out from behind it when you go to that page, as the menu's entries do when it
  opens. Film: `MotionShots.menuPageLeaves` (e- leaving, f- joining): looked at frame by frame (renders); for one
  frame, faint, it shows through the hollow of the TV icon it goes behind.
- Checked (25 Dec, 14:00): build 199 is the test build (1.64-dev.199, both keys; `releases/latest` still v183).
  Screens 80 passed (`aRefusedHighlightIsNotTakenForOne` with it: in Robolectric too the old way calls a refusal a
  success): the 143 renders as in run 79, and the 31 new frames.

### Build 197 on the TV (25 Dec, 09:49–09:50)

- **Gravity Falls' dubbed copy on Kristen Schaal's page says DUBBED, with its Arabic logo** (his photo): TV.
- **The Last Man on Earth still didn't open from her page** (his photo: the same empty answer, no line about another
  copy). The fallback ran (build 197 can't show a page error any other way for that entry) and found nothing. Most
  likely (not verified): Cinemana's list for a person doesn't say whether a title is a show (`kind`), as it doesn't
  say its language, so the fallback searched films, found the 1964 film, and rightly didn't take it (another year).
  Now it searches as the search page does (the search that found the show for him: its fallbacks too), shows and
  films, by each name the person's page gave; where the kind isn't said, the year has to be there and the same
  (`sameTitleElsewhere`). When it runs and finds nothing, the line under the message now begins "no other copy found",
  so a photo tells the two cases apart. Tests: `TitleMatchTest.withNoKindSaidTheYearDecides` (build 197's rule put
  back, a kind required: fails; the year rule taken out: fails). 197 unit tests. Checked: build 198 is the test build
  (1.64-dev.198, both keys; `releases/latest` still v183); Screens 79 as run 78 but 51 by 3 pixels (its noise).

### Build 196 on the TV (25 Dec, 08:20–08:37): a person's page, search

- **The Last Man on Earth still didn't open from Kristen Schaal's page**, ten hours on (his photo: "Cinemana sent an
  empty answer", the line under it "EOFException: End of input at line 1 column 1 path $"); from search it opens.
  So not passing trouble: her page names an entry Cinemana answers with nothing, every time. Cinemana entries carry
  an `isDeleted` field (a public write-up of Cinemana's API, SANDRO00O/Xmana, API.md), and the show's entry that
  opens has no cast at all (his photo: no actors on it): it fits the show being put up again as a new entry without
  its cast, the old one, with her name on it, gone. Now a title page whose entry comes back empty, when a person's
  page listed it, opens the same title's other entry: found by search from what the person's page called it, the
  same name, kind, year and audio (`CinemanaRepository.standIn`, `sameTitleElsewhere`; once found, kept; Cinemana
  answering with no other entry isn't searched again while the page retries). Tests: `TitleMatchTest` (the show's
  other entry before a dubbed copy, never a film of that name and year, nor another year; a dubbed entry opens as
  the dubbed copy); the kind and audio rules taken out: caught. The page's wiring (`DetailsViewModel.opened`):
  source only (no screen test can make Cinemana answer with nothing).
- **The working entry of The Last Man on Earth has no actors' row**: Cinemana lists no cast for it (the row comes
  only from Cinemana's cast; TMDB adds photos to it). Cinemana's data; not changed.
- **Gravity Falls twice on her page, neither saying which is dubbed**; on every other page the dubbed copy says
  DUBBED and has its Arabic logo (his photos, 08:36: "The issue was only on the actress page"). Cinemana's list for a
  person doesn't give a title's language, which the cards' badge and Arabic art go by; a title's full details give
  Cinemana's own category for a dubbed copy ("Arabic dubbed": on the copy's page, in the line under its name; the
  app has no such words of its own: source). Now that category counts as dubbed (`Video.saysDubbed`), and a person's
  page gives the titles its list says no language of their full details, newest first, eight at a time, at most 80
  (`PersonViewModel.fill`: the requests opening them would make, kept as those are). Tests: `TitleMatchTest`
  (the category, not the name, says it; taken out: caught). Expected on the TV: the dubbed copy's card on her page
  says DUBBED with its Arabic logo, and the copy's own page shows the Arabic logo too, as its card does elsewhere.
  First built as a rule for every grid (cards of one name told apart); undone once he said the other pages were
  right: only her page's data was short.
- **"the last ma" found four films and no show; "the last man" finds both shows** (his photos). The films found
  match each typed word by its start ("Making", "Black Man"), so Cinemana's answer for shows didn't take the
  unfinished word, or failed (each search request's failure is passed over in silence: `attempt`). Now when one kind
  finds nothing while the other finds titles, the last word is finished as the titles found finish it ("ma" → "man",
  from the 1964 film) and that is asked for the missing kind; what it brings still has to match what's typed
  (`finishedPhrases`; one request more, only then). Tests: `TitleMatchTest` (a whole word isn't finished again:
  taken out, caught). Expected, not verified: Cinemana can't be reached from here. Found on the way: the same
  write-up says the web app's simple search sends its words encoded (Base64URL), while the app's second search
  request (`titleSearch`, from the first upload) sends them as typed: whether it finds anything isn't known
  (TECHNICAL_DEBT.md).
- Checked (25 Dec, 09:00): 196 unit tests; four mistakes planted in the new rules, each caught. Build 197 is the test
  build (1.64-dev.197, "Cinemana TV dev", both keys; `releases/latest` still v183). Screens 78 passed, every render as
  in run 77 but 51 by 3 pixels (its known noise): the made-up titles touch none of this.

### 1.64's last review (24 Dec, 15:22–16:10): writes that fail, moves between two files

The owner passed on an external review's findings, to be verified, not assumed. Each was checked in the code and,
before any change, with faults put in from outside it (a folder where a file's new copy is written makes its write
fail); the same probe was run again after. The fault-injection tests (`DurabilityTest`) put faults into the file
system's steps (`FileSteps`: a write failing half way, the TV switched off between two steps, a file that can't be
read); "started again" is a new store on the same folder. Each fix has a test that fails with the old way planted
back (12 plants, each caught).
- **A failed write was tried again only with the owner's next change** (confirmed: probe). The change stayed shown
  (in memory) while the file kept the state before; with no further change (the app left there, or closed), it was
  lost. Probe before: shown 50 min, the file 10 min; the storage fine again, 3 seconds, no other change: still 10.
  Now the owner is known not to be in its file (`unsaved`); a failed write is tried again by itself after 1, 5 and 30
  seconds (once per spell of failing), with every later change, and when the app goes to the background (`flush`,
  from `onStop`); if it still fails then, the screen says so once ("The TV couldn't save what you watched: its
  storage may be full.", renders 65 and 66). Nothing is tried for ever, nothing on the screen's thread. Probe after:
  written by itself within the 3 seconds. A change made while its file is being written is never taken as saved (each
  owner's changes counted). Tests: a full disk; a lasting fault (the write and 3 tries, said once, nothing more by
  itself, then a later change and the background each try once, written when it passes); 50 changes during failing
  writes; a change during a write.
- **"Earlier viewing on this TV" moved in two writes, one after the other** (confirmed: probe). The account's write
  failing and the guest's succeeding: after a restart the viewing was in neither file (lost). Cut the other way: the
  account had it and the guest's file still offered it to any account (the same viewing given twice). Now three
  steps, each in its file before the next (`AccountStore.moveUnclaimed`): the guest's file says where it's going
  (`movingTo`: offered to no one else from then on), the account's file takes it, the guest's lets it go. A move cut
  anywhere is finished at the next start, after the next successful write, or by OK again (`finishMoves`). Probe
  after: nothing lost, not offered to another account, finished at the next start, one copy. Tests: each step failing
  or cut, started again.
- **The move from 1.63 was marked done even when a file couldn't be written** (confirmed: source). The part only in
  memory was gone at the next start (the settings file still had it, but it was no longer read). And done again
  after a cut, it decided again whose the pool was, from what the TV knew then: a cleared cache shows one account
  fewer, so the pool could go to an account while the guest's file still offered it. Now whose the pool is, is
  decided once and kept in the settings file before any file takes it (`poolOwner`); each owner's part is marked
  taken in, in the same write as the part (`movedIn`), and skipped when the move is done again (what moved on since
  isn't brought back); the move is marked done only when every file has its part. Test: cut (B's file failing), the
  guest's pool taken by A meanwhile, started again with one account known: the same owner, nothing doubled, nothing
  brought back, nothing more on a third go.
- **A file that couldn't be read (an I/O fault, not damage) was left in place** (test): the next two writes went
  over it. Now it's put aside as a damaged one is (`.bad-…`, never written over).
- Checked and right as they were (now tested): a damaged file put aside and the copy before read; a file under an
  account's name that is another's never read as theirs; the TV switched off at each step of a write: the old copy
  or the new, never half, never none, and writing goes on; many changes from several threads to two accounts while
  the one on show switches: none lost, none in the other's file. The writes ran off the screen's thread already.
- What still holds (TECHNICAL_DEBT.md 13h): while writes keep failing, the change is shown but lost if the app is
  closed before one succeeds (the screen has said so); switched off within the moment of a write, the newest change
  can be lost (an older one never, half a file never); the file system records the new copy's name a few seconds
  after (ext4 commits every 5 s by default), so a power cut just after a change can bring back the one before.

The known limits, evaluated again:
- **400 changes waiting for Cinemana**: marking a show of more episodes as watched lost its first ones before they
  were even sent (the whole list is kept first, then sent), online too. Now 2,000 (about 130 bytes each; the list is
  long only while Cinemana can't be reached or it's being sent); the sent ones are taken off 25 at a time (a round
  wrote the account's file once per change: 1,000 writes for a show of 1,000 episodes; if the app closes meanwhile,
  up to 25 are sent again, which Cinemana takes as the same). Test: 1,000 kept.
- **1,000 places**: left. Only a show of over 1,000 episodes marked at once reaches it; the account's oldest finished
  places go first, and Cinemana's history keeps those for an account.
- **"Mark as not watched"**: "Remove from Continue watching" took the mark with the row's entries (the episode then
  showed as watched again, Cinemana's history deciding): it stays a mark now, off the row (`removeFromContinue`;
  test). Every other path keeps it (checked: glances, the limit, the claim, the move from 1.63, a replaced copy).
- **Whose earlier viewing is, guest and accounts apart**: above; tested again.
- **A rewatch's up next** (13f): left for phase 4. Only the guest's mark of an episode watched before is affected (an
  account keeps it in Cinemana's history), and the up-next card is what a rewatch wants.
- **A wrong clock**: a run of the app was its start time; after a power cut the clock can start from the same value
  each time, and a run sharing an earlier one's would have its first saves taken as older. Now a random number
  (`runId`; test). The clock still orders what's shown (13g): left, only the order, only in the seconds before the
  TV sets its clock.

Documents corrected to what the code guarantees: "a change shown is a change saved" (ROADMAP.md), "always kept" and
"never waits" (WHATS_NEW.md), the second review's "written whole" and 1.64's "done again without doubling anything"
(below), the store's own comments ("the TV never shows a change its file doesn't have").

Tests: 170 unit tests (15 new: 13 in `DurabilityTest`, 2 in `ProgressRulesTest`), 12 plants; renders 65 and 66.
All 170 passed 7 times in a row here (the timed ones included).

Checked on GitHub: Build APK #188 and Screens #65 passed. Renders compared with the approved ones (1.63's): 73 the
same, 58 the version as "1.x" (as since 186), 62 to 66 new; 62 to 64 identical to the last run's (compared pixel by
pixel); 65 and 66 looked at: the message in one line at the bottom, the red style, in Arabic from the right. The test
build: dev-build 188 (cf27a5c), checked here: 1.64-dev.188, "Cinemana TV dev", both keys (v2 1c9ff4f6…, v3 71545bc3…
with its rotation record), the new parts in its code, its notes the 14 lines of WHATS_NEW.md (written before the build
this time), 29,927,520 bytes (`classes.dex` 7,372,720); `releases/latest` still v183, `main` and `baseline` untouched.

### 1.64's second review (24 Dec, 13:46–14:40)

The owner asked for 1.64 to be reviewed as another team's work. Each change below has a test that fails with the old
way planted back (11 plants, each caught; the views' plant in 3 of 5 runs, being a race), unless it says otherwise.
- **Account files were read on the screen's thread, and twice** (source): signing in or out (their work runs on the
  screen's thread) and Settings → Account (its "Earlier viewing" line reads the guest's file) read and understood a
  whole account file there the first time, each file twice (once to check it, once to use it). Now on the I/O
  thread, once. Measured here (not the TV): a full file (1,000 places, 500 plays, 300 alerts, 300 hidden titles,
  made-up long titles and addresses) is 480,031 bytes, read in 8.2 ms; the second reading removed took 5.5 ms. The
  Cube is slower (expected several times; not measured).
- **A change shown but not saved** (tests): a change made as its page closed (its work cancelled: OK, then Back at
  once) was kept in memory, so the TV showed it, but the cancelling landed on the write: gone at the next start.
  Now a change is made and its write tried whole even then (`AccountStore.edit`, `replace`). (Not "saved" if the
  write itself fails: the last review, above, found that and made it tried again.)
- **The account's views a moment behind a switch** (tests): each part on show (places, plays, alerts, hidden titles)
  was handed on by a coroutine of its own, so a list made right after another account signed in (History, Home's
  Recently watched after signing out) could be made from the account before's. With the old way planted, the test
  read the account before's in 3 of 5 runs here. Now each part is read straight from the account on show
  (`AccountStore.view`): four always-running coroutines fewer.
- **New-episode alerts stopped for good after Cinemana replaced an episode's copy** (source, tests): a finished
  show's last episode was looked for by its id only. Cinemana replaces copies now and then (a new id: #195, 1.38),
  and when it was that episode, each check took the new episodes in as known: that show never announced again. Now
  it's found by its id, else its season and number (kept from now on: `lastSeason`, `lastEpisodeNo`), else, for a
  record from before, by how many episodes there were; the record then follows the new id (`afterCheck`). An extra
  episode listed before it (a special) doesn't fool it. An alert is cleared by the episode's id or by its show,
  season and number: a new episode whose copy was replaced after its alert kept the alert after it was watched.
- **The player started a replaced episode from its beginning** (source, tests): the show page found the place kept
  under the episode's earlier copy (`WatchedRule.withSlots`, 1.38) and showed it, but the player looked the place up
  by the id alone, and the old copy's place stayed behind for good (a card of a copy that's gone could come back to
  Continue watching). Now the player starts there and keeps the place under the new id (`earlierCopy`,
  `movePlace`); never over a place of the new copy's own, never when both copies are listed.
- **Changes waiting for Cinemana given up by the TV's clock** (source, tests): a waiting change (My List, Favourites,
  the history) was dropped unsent once a month old by the clock, before it was even tried. A TV started without the
  internet sets its clock later (after a power cut with the router off too), so a change made then looked years old
  and went the moment the clock was right. Now only a change Cinemana has had trouble with for a month is given up
  (`troubleSince`, kept the first time Cinemana answers with trouble: online, the clock set). Changes are told apart
  by what they are and when they were made (`isThe`), whatever happened to them since.
- **Signed out by Shabakaty without a word** (source; renders 63, 64): when Shabakaty itself ends the sign-in (an
  expired or revoked sign-in), the TV signs out; since 1.64 the account's Continue watching, history and alerts here
  go with it, which would look like a loss. Now the screen says why for 8 seconds, in the red message the app uses
  for trouble: "Your Shabakaty sign-in has ended. Sign in again to see your Continue watching and lists."
  (`AuthRepository.signInEnded`). Its Arabic is checked by a test (the phrase is kept in a constant).
- Removed: 1.63's helpers left unused (`parseProgress`, `parseOutbox`, four type readers, `AccountStore.hasFile`);
  the settings file's note no longer says the player saves into it.
- Considered and left as they are (TECHNICAL_DEBT.md 13d–13g): marking a show of over 400 episodes as watched; the
  "Earlier viewing" line counting episodes as titles; a rewatch's "up next" taking a watched next episode's record
  (the guest's mark); the clock still ordering what's shown.
- Tests: 155 unit tests (9 new; 11 plants), renders 63 and 64 (the message, English and Arabic).
- Checked on GitHub: Build APK #187 and Screens #64 passed. Renders compared with 1.63's: 73 the same (40, search,
  the same this time), 62 to 64 new, 58 the version as "1.x" (as at 186). 63 and 64 looked at: the message in one
  line at the bottom, in the red style, clear of the side menu; in Arabic from the right, its mark on the right.
- The test build: dev-build 187 (764ae3b), checked here: 1.64-dev.187, "Cinemana TV dev", both keys (v2 1c9ff4f6…,
  v3 71545bc3… with its rotation record), the new parts in its code, 29,927,520 bytes (`classes.dex` 7,359,584);
  `releases/latest` still v183. Its notes were set to WHATS_NEW.md as it is now (the notes changed after the build).

- **One pool for every account** (source: 1.63's `Stores`: the places were one map by video id in the settings
  file, beside the play log, the new-episode alerts, the titles taken off Recently watched and the recent searches;
  `AuthRepository.logout` removed only the sign-in). Account B signing in saw A's places, Continue watching, History
  order, alerts, hidden titles and searches, and changed them; A's alerts for shows A followed were even dropped
  while B was signed in (`watchFollowedAndRecent` compared them with B's bells). The independent review's finding
  was right. Now each account's own things (places, play log, alerts, hidden titles, searches, changes waiting for
  Cinemana) are kept in a file of its own (`AccountStore`: `files/accounts/u-<hash of the user id>.json`, the
  guest's `guest.json`), and the one on show follows the sign-in. The TV's own things stay the TV's: every setting,
  per-show player choices (a show's subtitle, quality, skipping its intros: how this TV plays it), the parental
  level, the keyboard's language, Test builds. The guest (no one signed in) is an owner of its own; what a guest
  watches never moves into an account. Test: the owner's scenario (A half a film, signs out; B opens it; A back to
  A's place), a late save for A after B signed in, each part per account, files per owner; with one pool again
  (`Owner.of` always the guest, as 1.63 was) seven of these tests fail.
- **Moving what each TV already holds** (`splitLegacy`, once, at the first start of 1.64): changes waiting for
  Cinemana name their account and go to it. The rest was one pool: when exactly one account is known to have used
  the TV (the one signed in, those named by waiting changes, those with a saved copy of their Cinemana history), it
  was that account's and goes to it (the owner's TV: his account). With none or several known it can't be told whose
  it was: it stays with the TV (the guest), marked unclaimed, shown while no one is signed in as it was, and Settings
  → Account offers it ("Earlier viewing on this TV": OK adds it to the account signed in); nothing is given to an
  account by a guess. A place at exactly 0:00 with its length known is read as "Mark as not watched" (the player
  never saves 0:00 there). The old copy stays in the settings file, untouched (TECHNICAL_DEBT.md). A move cut short
  is done again on the next start without doubling anything. (The last review, above, found it could still lose a
  part that wasn't written, and give the pool to another owner on the next go: both fixed there.) Tests with a
  settings file as 1.63 wrote it (every part, and one damaged part).
- **Requests crossing accounts** (source): the 401 handler retried a request with whatever sign-in was current, so a
  request made for A went again with B's after a switch; the changes waiting for Cinemana were sent in rounds that
  read the account once, so a round under way when B signed in sent A's changes with B's sign-in. Now a request
  that names its account (Cinemana's `user_id`) never goes out with another account's sign-in (`AccountChanged`:
  not sent, kept for its account), a request is retried only for the account it went out for, and each waiting
  change is sent only while its own account is signed in. Answers that land after a switch (the Cinemana history,
  subscriptions, a show's watched episodes, My List and Favourites) are kept for the account they belong to only.
- **Sign-in kept through trouble** (source): any 400 or 401 from Shabakaty's token server ended the session (a
  hotel Wi-Fi's page could). Now only Shabakaty's own "this sign-in is over" (invalid_grant, invalid_client,
  unauthorized_client). A refresh or a name lookup that lands after a sign-out or another sign-in no longer brings
  the old session back or renames the new one; signing out waits at most 4 seconds for Cinemana.
- **A glance unmarked a watched episode** (source, tests): any record of this TV decided "watched" ("even 10
  seconds in, the TV's record wins", as a test said), so an episode watched on the phone and opened here by mistake
  for a few seconds became "not watched", and a finished one opened again for a moment too. Now a glance (half a
  minute or less, not finished, not marked) never replaces a finished place and says nothing about "watched"
  (Cinemana's history decides); "Mark as not watched" is a mark of its own (`unwatched`), kept while it's only
  glanced at. The old test, which asserted the defect, now asserts the rule.
- **The TV's clock lost places** (source, test): a save older by the clock than the one kept was thrown away; Fire TV
  sets its clock from the internet a while after it starts, so after a correction backwards every place was lost
  until the clock caught up. Now the saves of one run of the app are ordered by when they were made
  (`ProgressOrder.stamp`: the run and a counter, taken as each save is made); a save of this run is newer than any
  earlier one. The clock now only orders what's shown. Fails with the clock rule.
- **The 300-place limit** (evaluated): the 300 newest places of everything on the TV were kept, so a binge pushed
  out a film paused weeks before, and "not watched" marks went with the oldest. Now 1,000 per account, dropped in
  order: glances, then finished places (Cinemana's history knows them), then places to resume and marks, oldest
  first. A place is about 260 bytes as saved (1,000 ≈ 260 KB; expected, not measured on the TV); each save now
  writes the account's own file only, not the whole settings file with everything in it.
- **New-episode alerts stopped for most finished shows** (source, test): the shows due a check were taken newest
  check first, 12 a time, so with more than 12 finished shows the same 12 were checked each time and the rest never
  again. Now the longest unchecked first; at most 300 shows watched (those with a new episode waiting kept first).
- **Two settings changes close together lost the first** (renders: Screens 62 drew the "TV default" font screen with
  Google Sans again; source): a change took the settings as last read (a moment behind the file) and wrote all of
  them back, so a second change made before the first had been read back wrote the first one's setting back as it
  was (on the TV: two settings changed quickly, the first undone). Now each change takes the settings from the file
  in the same step it writes them, one change at a time (`updateSettings`). The render that caught it waits for its
  setting and now holds it.
- **Files written safely** (`SafeFile`): written whole beside the old, synced, moved in place; the copy before kept
  (".bak"); a damaged file put aside (".bad-…") and the copy before read. Tests: cut mid-write, switched off between
  the moves.
- Tests: 146 unit tests (25 new; every new rule shown to fail with its mistake planted, 11 plants), and a render of
  Settings → Account offering this TV's earlier viewing (62).
- Renders compared with 1.63's (Screens 63): 72 the same; 62 new; 58 (About) shows the version as "1.x" now (the
  screens' pictures no longer change with each version); 40 (search) 0.03 %: the posters' own lettering drawn a
  hair differently (their pictures decoded at another size, a matter of what an earlier render left loaded; looked
  at side by side: the same to the eye; TECHNICAL_DEBT.md #11).
- The test build: dev-build 186 (6d9304c), checked here: 1.64-dev.186, "Cinemana TV dev", both keys, the new parts
  in its code, its notes the six lines of WHATS_NEW.md; `releases/latest` still v183.

## New in 1.63 (released 24 Dec 2026 as v183)
- Development builds are told apart from releases (since 24 Dec, the owner's "Roadmap to 2.0"): a build of any branch but main is "1.63-dev.N" and is named "Cinemana TV dev" on the TV. Only a push to main publishes a release (a manual run of the workflow, even on main, no longer does). Each push to dev replaces one pre-release, "dev-build" (never "latest": the TVs' updater doesn't see it), whose APK is always at https://github.com/oudah24/CinemanaTV/releases/download/dev-build/CinemanaTV-dev.apk. Settings → About → Test builds (off unless turned on) makes the updater offer it too when it's newer, titled "Test build available … not a release".
- The screens are compared with the approved ones (branch "baseline", the last version the owner approved): each render run lists what changed in CHANGES.md on the "screens" branch, with diff pictures (the approved screen in grey, the changed pixels in magenta). The player's "Ends at" reads a fixed time in the renders (`WallClock`), so the same screen draws the same picture each run.
- A card's time left stays beside its title's poster (a title with no wide picture shows its poster at the card's end): Continue watching and History wrote "62m left" over the poster's bottom. The bar and the time now keep to the side of the poster, as the name does (`CardProgress` leaves the poster's room, `posterRoom`, told by `PosterBanner`); beside a poster with the episode at the start ("S2 · E4", History) there's no room for the time as well, so it's left out (the bar says how far).
- A name in the same band as the card's badge (UP NEXT, NEW EPISODE, WATCHED, DUBBED…) ends before the badge: a long name in the top corner ran under it. The badge's width is measured as it's drawn (`badgeRoom`, the same sizes as `CardBadge`), the name's box ends 10 dp before it (`clearOfBadge`; beside a poster, `PosterBanner`).
- Arabic quotation marks around words typed in search («الأفق», `Labels.quoted`; English keeps “…”), and in the Google-account sign-in message.
- The update pop-up's notes, subtitle and list are shared with its render (`WhatsNew`, `releaseNotes`, `updateSubtitle`); the test build's notes are WHATS_NEW.md alone, as a release's are; Settings → About → Test builds' line on one line.
- Builds: a push that changes only notes (`*.md`) doesn't build.
- Renders: 74 (12 new: Continue watching with episodes' own pictures, a show's card, a film on its poster and Up next; History's cards; long titles and missing pictures; loading, error and nothing found; the test-build pop-up and leaving; Settings → About; the Arabic subtitle settings; signing in), each run compared with the approved ones; the one that depends on a stored setting waits for it. Render checks: the time never on the poster and a long name never under a badge, each with a control drawing 1.62's layout (the overlap found).
- Tests: 121 unit tests (quotation marks, the release notes' lines, the pop-up's subtitle, the poster's room; each shown to fail with its mistake planted) and 63 render tests.
- Documents: CLAUDE.md (how the work is done), ROADMAP.md (phases to 2.0), TECHNICAL_DEBT.md, PERFORMANCE.md; README trimmed to what the app is.

## New in 1.62
- The room about 10 % darker: `ArtTone.ROOM_LIGHTNESS` 0.19 → 0.17 (the plain dark is 0.15), the colour still up to 72 % of what that lightness can hold (owner, 24 Dec 07:12 on 1.61: "it is good now most of the time … overall it could be 10% darker or so, not very darker, just slightly"). E.g. a blue room #051525 → #04101E, a red one #280707 → #210505.
- One colour per title (owner, 24 Dec 07:14: "Titles have different colors on continue watching and other places because of the episode image": House maroon on Continue watching, blue elsewhere). A card that shows another picture than its title's own (Continue watching: the episode's picture, or the plain one) no longer reports that picture for the room; it reports the picture the title's own card shows everywhere else (`TitleCover`: the same choice as `BannerArt`, `rememberCardPick`), worked out only while that card is highlighted (`CardCover.lit`), so Home's first load reads nothing more for it. A title's page opened from Continue watching takes the same colour.
- Change picture with arrows (owner, 24 Dec 07:18: "I need to smash ok 14 times or so to back to the one I liked, why isn't it having arrows to change both ways like other settings do"). The card menu's line is now "Picture ‹ Automatic ›" / "‹ 3 / 14 ›": ◀ ▶ step back and on, round at either end, OK steps on; the value on the line replaces the toast. Episode names got the same ‹ › line. In a side panel, the arrow pointing away from it closes it as before, except on a ‹ › line, which keeps ◀ ▶ (`PanelArrows`).
- Floating panels (owner, 24 Dec 07:23, with photos of Fire TV's own menus: "can we put them in a rounded edges container … instead of covering the sides fully, it is more elegant that way"). Every side panel (card menus, About, pickers, the player's panels) and the open side menu float 16 dp clear of the screen's edges (`Ui.PanelInset`) with 24 dp rounded corners (`Ui.PanelShape`). Their colour is a step lighter (`Ui.PanelBg` #121218 → #1E1E23, 97 %), so the rounded edge shows over the dimmed page; pop-ups, sign-in and Up next share it. The side menu's entries glide 16 dp into its panel as it opens (closed, the strip keeps its place).
- Panels as wide as their content (owner, 24 Dec 08:53, on the renders: "there is a huge space on the right of the pages' names … create the side menus to be just as wide as the content in them … set logical maximum and minimum widths"). The side menu, open, is as wide as its longest name needs: the icon, the name and the highlight's room, with the same 8 dp margin after the longest highlight as before it (168–280 dp; it was 236 dp for any names). Every side panel is as wide as its lines need to show in full, asked of the lines themselves (Compose's intrinsic widths), between 260 and 400 dp (`Ui.PanelMin`, `Ui.PanelMax`; all were 360 dp): a short list of choices is narrow, About and a card menu with a long line wide. Lists that can't be asked line by line say it themselves (`WantsWidth`: the choice lists measure their names; a show's episodes keep 360 dp); anything else that can't say gets 360 dp. When a panel's lines change while it's open, it stretches to its new width over 220 ms, its outer edge staying put and its corners rounded. The player keeps its subtitles clear of the widest panel.
- Room between lines of Arabic (owner, 09:43, on the renders: "the two lines of Arabic are very close together and they're even overlapping, it should look good in both Arabic and English"). Google Sans's Arabic reaches much higher and lower than its Latin: from the top of an alef to the bottom of a yeh 1.49 times the size (1.57 semi-bold), English 1.13 (measured with HarfBuzz on real sentences), so line spacing set for English (Plex's, 1.3–1.4 times the size) let Arabic lines touch. Now text with Arabic gets at least 1.7 times its size from line to line (`linesFor`), English keeps its own: Home's and a title page's story, About, a card menu's and Settings' notes, pop-ups, the player's episode names, the names drawn on cards. Subtitles with Arabic are set further apart than the Line spacing says by each typeface's own need (Google Sans ×1.34: at ×1.25 its Arabic lines are 1.67 times the size apart; Cascadia Code ×1.17, Alyamama ×1.11, Lateef ×1.04, the TV's own as before).
- Arabic subtitles at any setting (owner, 09:58: "I'm using the app in English, but subtitle in Arabic, so I don't need to compromise the look for anything"). Lines of a cue are now set by how far its letters reach in the chosen typeface (`SubtitleChoices.reach`, measured from each font file with HarfBuzz: Arabic as usually written, Arabic with its vowel marks, Latin; the TV's own measured on Android's Noto Naskh Arabic UI and Roboto): with Arabic, the reach plus an eighth of the size at ×1.25, each Line spacing step adding or taking a twentieth, never closer than a thirtieth, so at no setting (×0.9 to ×2.0), in no typeface, do two lines touch; text written with its vowel marks (tashkeel; a stray tanween doesn't count) is set further apart (Google Sans: 1.69 of the size, 2.0 with marks). English cues keep the setting's spacing exactly as before. The background boxes are as tall as each line's own letters reach (an Arabic line's taller than an English one's), with a little room round them: lines close together share one joined block, lines set far apart (×2.0) each keep their own box instead of one tall slab. Elsewhere in the app, text written with its vowel marks gets 2.0 times its size between lines (1.7 for plain Arabic).
- Tests for the fonts and edges: 111 (the fonts in the owner's order, round both ways, an unknown one counts as Google Sans; their Arabic names; the edges round both ways, the soft shadow first; Lateef set larger). Renders: `05-subtitles` (each typeface, Arabic and English), `09-subtitle-edges` (each edge and the background per line over a bright picture), and every other render now in Google Sans.
- Tests: 107 (◀ ▶ step both ways and go round; only the last highlighted card is lit; each shown to fail without its rule). New renders (PanelShots, 46 renders in all, green; About and a short list of choices too, for the widths): the card menu over Home with its Picture line, checking ▶ chooses the next look, ◀ goes back to Automatic and the menu stays open, ◀ from Automatic gives the last look, and ◀ on About still closes the menu; the side menu open; English and Arabic. `oneColourPerTitle`: a Continue watching card showing a blue episode picture and the same title's own card (a purple city); highlighted, the Continue watching card gives the room the title's own picture, not the episode's, and the title's own card gives the same one (the room is purple, not blue).
- The app's typeface: Google Sans (owner, 24 Dec 09:20: "I want to have the main font as Google Sans instead of IBM"), for both scripts as Plex was (its Arabic has every letter, shaped by its own rules: checked by shaping Arabic text with HarfBuzz, no empty glyph). Google's own, under the SIL Open Font License 1.1 since 10 Dec 2025, with no reserved names; "Google Sans" is Google's trademark, which may name the original font only, so the file is Google Fonts' own, unchanged (`GoogleSans[GRAD,opsz,wght].ttf`, google/fonts ba5b6e5, 4.97 MB, all its scripts), its licence and trademark note in assets/licenses. One variable file, its four weights set from it (`FontVariation.weight`), which Android 8 and later can do; older TVs, which can't, keep the TV's own font (as before 1.54) rather than show every weight alike. IBM Plex Sans Arabic (four files) and its licence are gone. The fonts are kept uncompressed in the APK (`noCompress "ttf"`), so Android reads them from it as needed rather than unpacking each into memory.
- Subtitle typefaces (owner, 09:20): Settings → Subtitles → Font and the player's Subtitle style: TV default (the TV's own, as before 1.54), Google Sans (the default, as Plex was), Lateef (SIL, a Naskh), Alyamama (Mestaratype) and Cascadia Code (Microsoft, fixed-width), each with Arabic and Latin of its own, all SIL Open Font License, the files unchanged, their licences in assets/licenses (Lateef's and Cascadia Code's reserve their names, so they mustn't be altered: they aren't). Semi-bold, as subtitles are: Lateef's semi-bold file, Alyamama's and Cascadia Code's variable files set to 600. Lateef's letters are drawn small in their em (Arabic about 3/4 of Google Sans's, Latin 2/3, measured from the files), so it's set 1.3 times larger to look the size the others do. In Arabic, Lateef and Alyamama show their Arabic names (لطيف, اليمامة); Google Sans and Cascadia Code keep theirs.
- Subtitle edges (owner, 09:22–09:24, with pictures of an outline with a sharp shadow and of an outline alone: "a sharper shadow … or other options … the common styles … doesn't need to include all of them"): a new Edge line (Settings → Subtitles and the player's Subtitle style, Reset sets it back): Soft shadow (as before, the default), Outline and shadow, Outline, Sharp shadow, None. Measured in the letters' own size, so they keep their look at every text size: the outline a black line round each letter (about 1/18 of the size showing outside it), the sharp shadow down and to the right with no blur. (Raised and Depressed, also offered by some players, were left out: rarely used.)
- The subtitles' background behind each line (owner, 09:23: "instead of the one big box that contain the entire text, it should cover each line"): a box as wide as each line, the boxes of a cue joined into one shape so the colour is even where they meet, as on YouTube, Netflix and broadcast TV. The player and Settings' preview draw subtitles the same way now (`SubtitleText`).
- The owner's checks on 1.61 (24 Dec 07:12): the TV is a Fire TV Cube with 3.47 GB free of 12.83 GB inside (and a 124 GB drive): not short of space, so the cache being cleared is unlikely, and speed is left as it is; Continue watching's names show at once; the room follows the cards; Playback details' download speed changes every second and says "nothing downloading" (36.9 Mbps seen).

## New in 1.61
- How a card's colour is found (`ArtTone.tone`), after the owner's photos on 1.60 (23 Dec 23:36–23:40): "This card mostly blue but the tinted color of the background is greenish" (Cyberpunk: Edgerunners), "This one is mostly blue but background is orange" (Geocentric Crisis), and Ray Gunn's blue card with a maroon room. Cause: the bright, vivid parts were averaged (weights s²·v² in RGB), so a vivid yellow logo with a blue city averaged to green-teal, and an orange blast with faces outweighed a blue planet. Now: the picture's **main colour**. Each coloured pixel votes for its hue (Oklab; 36 bins, each counted with its neighbours) by its area and more the more colourful it is (none below chroma 0.02, in full from 0.10: faces and browns count less than a blue sky); nearly black and nearly white pixels don't count. Only the winning colour's own pixels (within 30°) make the light, so colours are never mixed into one that isn't there: its hue from their votes, how much of the picture it covers by area alone (a pale colour covering the picture is still its colour: counted by its votes too, White Silence's icy poster lost its colour, caught by the renders), and its typical colourfulness. Covering under 10 % of the picture's visible tones, or a light under chroma 0.015: no colour of its own, the plain dark. Covering less of the picture gives a quieter light (half at least). The room stays at Oklab lightness 0.19, up to 72 % of the colour it can hold.
- Tests: 106, from stand-ins for the owner's cards (each rule shown to fail its test without it): a mostly blue card with a cyan sky, a yellow logo and red lines is blue (the 1.60 way gives teal for it, worked out with the same formula outside the app); half blue and two fifths yellow is blue, not teal (mixed: teal); three faces and a fire don't outweigh a blue planet, and nor do more faces and browns than blue (counted in full: orange); a grey picture with 5 % blue, or a little faint colour, gives the plain dark; an icy sky with snow and a dark shore is slate blue; nearly black and white with a yellow title is yellow.

## New in 1.60
- The room's colour comes from the highlighted card's own picture (owner, 23 Dec 22:53–22:56 on 1.59: "some doesn't … fit the color of the cover, it feels out of place"; "this is a very blue colored cover, the background color that was selected is purple"; "after scrolling sideways for a while the color stopped and didn't change"). Before: Cinemana's poster (`thumb`), which Home doesn't show (its cards show TMDB's pictures), downloaded for each title the top showed; a slow or failed download left the room as it was. Now each card reports the picture it has drawn (`CardCover`, given to its pictures by `LocalCardCover`: `WideArt`, `PosterBanner`'s `FallbackImage(onShown)`, Continue watching's episode stills) and the highlighted card's becomes `Covers.focused`; Home's room (`RoomFollows`) takes it once the top shows that title, keeps it while the highlight goes elsewhere (another page's cards), keeps its colour while the card's picture is on its way, and takes the plain dark when the title's card has drawn no picture 2 s after it came to the top (`NO_COVER_MS`). The colour is worked out from the TV's copy of the card's picture (`ArtTone.of`: 32×32, picture memory not used, so the card's own copy there isn't replaced by a tiny one). A title's page keeps the colour of the card it was opened from (`pagePicture`, read once); opened from elsewhere, Cinemana's poster as before.
- How a picture's colour is found is unchanged (its vivid, bright parts; the room deep, at Oklab lightness 0.19): on the cards in the owner's photos it gives blue for Drummer Boy's, red for Clayface's, a deep amber for Pulp Fiction's yellow title, teal for Bob's Burgers'.
- Tests: 102 (the card reports: the highlighted card's picture once drawn, a card no longer highlighted says nothing; each shown to fail without its rule). Renders: `roomFollowsTheCards` moves the highlight along a real row (one card, then five quickly) and checks the room takes each highlighted card's picture's light. In the renders the cards show the made-up posters, so this checks the new wiring, not the TV's downloads.

## New in 1.59
- The room's colour (owner, 23 Dec 22:07, on 1.58: "The fade worked, but I don't think I like the lighter shade … the same hue, but it always on the darker side, I don't mind if it is saturated … lighter shades doesn't look good on TV"): each title's room is its light's own hue at one deep lightness for every title (`ArtTone.room`: Oklab lightness 0.19, where the plain dark is 0.15 and 1.54–1.58's rooms were about 0.25), as colourful as the cover's colour is, up to 72 % of the most colour that lightness can hold in sRGB (a vivid cover a rich room, a pale one a quieter room; never at the edge of the TV's colours). Worked out in Oklab so a yellow and a blue room are equally dark. Replaces mixing 24 % of the light into the plain dark (`STRENGTH`, removed), which gave light, greyish rooms. Grey covers keep the plain dark.
- Tests: 101 (every room equally deep whatever its hue, its cover's hue kept, a pale cover a quieter room than a vivid one; each shown to fail without its rule).

## New in 1.58
- The room's colour follows the title on Home (owner's TV, 23 Dec 19:49: "the same grade of gray" for every title). Cause found in the code: `rememberArtTone` used `produceState(initial, url)`, and Compose's `produceState` keeps the value it had for the previous key; its producer returned at once when the value wasn't null, so after Home's first title every title kept that first title's light (a title's page, a new composition, was right). The renders never caught it: each scene drew one title. Fixed with `produceKeyedState` (`KeyedState.kt`: the value starts again from the new key's), also used where the same pattern could show a previous title's card pictures (`rememberCardArt`), background pictures (`ShowBackdrop`), story (`storyOf`), About panel details and the player's Episodes panel watched list. A render test changes the title on one Home and checks the room takes each title's own light (`HomeShots.roomFollowsTheTitle`).
- A title whose poster has no colour of its own (a grey light) leaves the room in the plain dark (`ArtTone.casts`); `RoomLight.STRENGTH` 0.30 → 0.24 (darker, as the owner asked); the colour comes from Cinemana's smaller poster (`tonePicture`: `thumb`, the same picture, a few KB) on Home and on a title's page.
- Continue watching's episode looks (still, names, length) are kept between starts (`episode_looks.json` in the app's own files, the latest 300): the cards show them at once and each is checked again once a start, 4 s later. Before, every start asked Cinemana for each show and all its episodes, and TVmaze, before a card had its name (owner, 19:49).
- Home's last rows (`home_*.json`) and the cards' small database (`saved.db`: card pictures, the text reader's answers) are kept in the app's own files instead of the cache, moved over once (`keptFile`): Android may clear the cache whenever the TV runs short of space, and the videos kept there can take much of it. Not seen happening on the owner's TV (its storage can't be seen from here); this only removes the possibility.
- Playback details' download speed: measured from what the video downloads bring in (`VideoTraffic`, an OkHttp interceptor on `videoHttp`: the player's reads and the background download of the rest), over the last 3 seconds (`SpeedMeter`); "nothing downloading" when nothing came in. Before: Media3's bandwidth estimate, which sees only the player's own reads (on the owner's TV it read 1.6 Mbps at 0:30 and again at 6:00, with the whole episode already on the TV).
- Tests: 98 (the grey light, the download speed; each shown to fail without its rule).

## New in 1.57
- Subtitles' font: "New" (Plex, the default) or "Classic" (the TV's own, as before 1.54), in Settings → Subtitles and in the player's Subtitle style; it reuses the stored `subFont` setting ("default" / "tv"), so nothing to migrate; Reset sets New. (Owner's TV report, 23 Dec 19:04.)
- The room's colour (`RoomLight.STRENGTH`) 0.15 → 0.30: on the owner's TV every title's fade looked the same grey (23 Dec 19:03); renders show the colours apart at both strengths, so the panel's lifted blacks are the likely reason (not verified on the TV).
- Home: the sign-in renewal runs alongside Home's first requests, which wait 4 s at most for it (before: Home waited for the account server's answer, up to its 15 s connect / 30 s read limits). "Reconnecting…" counts only Cinemana's own servers (before: the account server's failures counted too). From the owner's report of a slow first start with "Reconnecting…" (23 Dec 19:02); the cause on the TV isn't seen (no logs).
- Renders: 38 (the Font row in the player and in Settings, Classic chosen).

## New in 1.56
- An engineering review of the whole app (see IMPROVEMENT_LOG.md, "Engineering phase"): no unused code or resources found; caches, retries and the signed-in token's use checked; the APK measured (80 % of it is the text reader's native library and models, kept: the smaller ML Kit needs Google Play Services, which Fire TV lacks).
- Search: what's typed on a Kurdish or Persian keyboard (ی ێ ک ە ھ, ۰–۹) is matched as the Arabic letters titles are written with (`normalizeForSearch`), so those searches also ask Cinemana for the Arabic spelling.
- Regular expressions compiled once instead of on every call (24 places: search suggestions for every title at every key, names compared for every card). Measured on the JVM here: suggestions' words 2–4× less time per key.
- The player's file split into the screen (`PlayerScreen.kt`), its controls (`PlayerControls.kt`) and its panels (`PlayerPanels.kt`), moved as they were (renders unchanged).
- The rules for saved positions (Continue watching, finished episodes, "up next") and for marking episodes watched or not, as pure functions (`ProgressRules.kt`: `mergeProgress`, `markProgress`), and the Skip intro conditions (`skipButtonRange`, `autoSkipRange`): behaviour unchanged, now tested, each rule shown to be needed by a failing test without it.
- My List / Favourites: "Sign in to see My List", "My List is empty", "No favourites yet" (the text chosen by the list's kind).
- Compiler warnings 23 → 17 (the rest: deprecated focus and bring-into-view APIs, kept: their replacements behave differently and can't be tried on a TV here). `ui-tooling-preview` removed (no previews).
- CI: Google's copy of Maven Central is asked first, and a refused download is tried again (Maven Central refused builds 120 and 126 with 429).
- Tests: 97. Renders: Settings, My List, History, Search, a Movies page added.

## New in 1.55
- The player's controls, drawn and checked off the TV for the first time (`PlayerControls`, drawn from the player's state alone): the first and last buttons on the page's margins, their names inside them; the quality in use as its button ("1080p"); a dot on the timeline always (larger, ringed, with its time while highlighted); "Ends at 22:41" in the top corner (the TV's 12/24-hour clock, Arabic ص/م, at the speed chosen); an eased, deeper shade and a soft shadow under the times (over a snowy picture the time left measured 2.43:1, now 5.70:1).
- Arabic in the player: the playback buttons keep −10 s on the left and +10 s on the right, as the timeline runs (they were mirrored); skipping with the controls hidden shows its ripple on the side of the arrow pressed (`rippleSide`); Skip intro and Up next slide in from the edge they sit at; a button's line (Up next's countdown, a film's Resume) fills from the right; seconds in Arabic ("14 ث", `Labels.seconds`).
- Up next: the next episode's still (else its number on a tile), its name, and the countdown as a line filling in its button. With the controls open, it, Skip intro and the subtitles sit above them (`CONTROLS_CLEAR`).
- Side panels give their first line the highlight reliably (`giveHighlight`: asked again until it's there, never moved once inside): every picker and choice list, Playback, Subtitle style, a card's quick options, Episodes. One early try could come before the panel's list was laid out and leave nothing highlighted.
- The Arabic search keyboard's digits read 1 to 0 from the left, as on Arabic phone keyboards (they ran right to left after the letters: "4 3 2 1 أ ى"); the letters still run right to left from the top right.
- Renders (test-only): the player (controls in both languages, a bright picture, Up next, the Resume question, the Subtitles and Episodes panels) and discovery (Search and a Movies page beside the side menu, their data seeded in memory).
- Tests: 84 (the end time, the ripple's side, Arabic seconds, the keyboards' digits).
- The build tries a download refused by Maven Central (429) again, up to three times, as the Screens workflow does; a failing test or code still stops it at once.

## New in 1.54
- A design language of its own. IBM Plex Sans Arabic for everything (its Latin and Arabic drawn together: one voice for mixed screens, the same on every TV; OFL, `assets/licenses`; loaded in the background at start), each style with its own line height; the icon's red as the accent; a neutral black base and warm white words.
- The room's light (`RoomLight`, `ArtTone`): Home's top and a title's page take a deep shade of the title's own colour (from its poster, decoded at 24×36 off the main thread), changing in 700 ms; everything that fades into the page reads the same colour, and a title's page keeps it from Home. Tiles without a picture are made of the same light.
- The highlight: the other cards sit 20% in the dark, the ring is 2 dp.
- A title shown by its poster alone stands in the lit room (Home's top and a title's page): clear of the rows, unshaded, still; on a title's page it steps back while you browse the episodes.
- Motion that follows the pace: after a pause Home's top fades through (never two titles over each other); running along a row it swaps at once; a poster fades through, a wide picture dissolves.
- Subtitles in Plex, each line in its own direction: an Arabic subtitle's full stop, comma or "!" was at the line's start in an English page (and an English "?" in an Arabic one). Stories and names are drawn in their own direction too (`Labels.own`).
- The Screens workflow: pictures of the real screens (Home, a title's page, motion frames) with made-up titles and art, drawn on GitHub by Robolectric (`app/src/testDebug`), on the `screens` branch. Test-only.
- Tests: 78 (the room's colour, words in their own direction).

## New in 1.53
- A new signing key for Android 9 and newer (APK Signature Scheme v3 key rotation; `.github/signing`). The original key (`app/cinematv.keystore`, public in this repository since the start) still signs for Android 8.1 and older and vouches for the new key in a record (`app/signing/lineage.bin`). The new key (`app/signing/cinematv-2.p12`, RSA 4096) is locked with the owner's `SIGNING_PASSWORD` secret at 1,000,000 rounds per guess. In the record the original key has no "rollback": once a TV on Android 9+ has 1.53, an APK signed with the public key alone can't update it. 1.53 installs over 1.52 like any update.
- Every build signs, then checks the result (`sign-apk.sh`): Android 8.1 and older must see the original certificate and Android 9+ the new one (both pinned), the record must say rollback off and data kept, and the native libraries must keep their 16 KB alignment. Anything else stops the build, so nothing unexpected is published. Rehearsed first with a throwaway key (builds 86–87); the real key was made by build 88, and the one-time step was then taken out of the build (`make-key.sh` is kept as the record and must not be run again).
- No change inside the app.

## New in 1.52
- Playback details (Playback → Playback details, a switch kept in the settings): a small panel in the player's top corner, updated every second, with the player's own numbers for the title playing (`PlayerViewModel.stats`, `PlaybackStats.kt`): the video (size, frame rate, codec, bitrate: the file's own, else its size over its length), the screen's current mode (whether the TV switched to the video's frame rate), dropped frames (Media3's decoder counters), how far ahead it's loaded, how much of the rest is on the TV, the download speed (Media3's bandwidth meter), how long the picture took to appear after the file was started (a title or a new quality), how many times the title stopped to load, and the TV's Android version and model. For checking how titles play instead of guessing. Arabic for every line; the values stay left to right in Arabic (isolate marks, as `Labels` does), and the panel moves below the title while the controls show (an animated offset applied when it's placed: nothing is rebuilt while it moves). It reuses the timeline's 2-second reading of the copy on the TV, so it adds no cache lookups.
- Numbers written with 0–9 on every TV: the player's times and speeds were formatted in the TV's own language (a TV set to Arabic wrote the timeline as "١:٠٥:٠٩" and the speed as "٢٫٠٠×"; German or French "1,5×" and "2,×"). Now `clockText` and `speedText` (`PlaybackStats.kt`) always use 0–9 and a point, like the rest of the app, and the speed stays left to right in Arabic.
- Tests: 73 (the panel's numbers; times and speeds under Arabic, Persian and German TV languages).
- Built and tested on a branch first (`dev`): only `main` publishes.

## New in 1.51
- Home's rows a screen further down are made ahead, in the quiet moments between presses, pictures included (#263: `aheadWindow`, Compose's `LazyLayoutCacheWindow`; half a screen on a TV short of memory). Rows already passed are let go as before, so Home's own way of keeping each row's place is unchanged. The grids use the same rule (they also keep half a screen passed).
- The slow-internet step-down (1.50) waits when the TV has no internet at all (`online()`): a lower quality wouldn't load either, and the title would have stayed lower after the connection came back.
- Releases only from `main` (`.github/workflows/build.yml`): any other branch is built and tested, and its APK kept with the run, so changes can be tried without reaching the TVs. Builds of different branches don't cancel each other.
- `IMPROVEMENT_LOG.md`: the project's state, decisions, what's verified and what isn't, checks pending on the TV, and next steps.

## New in 1.50
- Always the highest quality (#117, reworked as asked: "always have the highest quality possible"). A title starts at the quality picked for its show in the Quality panel, else at the highest its files have up to what the TV's screen shows (`maxStartHeight`: the tallest of the display's modes, their shorter side; `startHeightFor`: never below 1080p): 4K files only on a 4K TV. Before: 1080p or lower. A TV that can't play a file still moves on to the next quality by itself, as before.
- Playback that keeps stopping to load (3 times within 2 minutes, or once for over 8 seconds) goes one quality lower by itself from the same spot (`stepDown`), and says so ("Slow connection: switched to 720p"), for that title only: the next title starts at its highest again. Again one lower if it still keeps stopping. This replaces the "Slow connection? Switch to…" offer, which kept the lower quality for the whole show.
- A quality picked in the Quality panel is still kept for the show. Once, at the first start of 1.50, the qualities kept for shows are cleared (`Stores.clearShowQualitiesOnce`): a taken offer was kept the same way as a picked quality, so a show held lower by an old offer starts at its highest again.
- The next episodes got ready on the TV (#121) and a title's page getting Play ready (`PlayWarmer`) pick the same file as the player.
- Smoother grids (#262: Movies and Series "stutter" compared with Home). Every line comes to rest at the same place (`GridPivot`: 12 % down), so each ▲ / ▼ moves the page by one line, as Home's rows move. Before, the page stood still while the highlight went down the lines on screen, then jumped most of a screen at once, and the two or three lines of cards coming into view were made in the middle of that glide. The grids also make the lines ahead (a screen's worth) in the quiet moments between presses, their pictures included, and keep the lines just passed (half a screen): `rememberGridState`, through Compose's `LazyLayoutCacheWindow`. The same for every grid (Movies, Series, My List, Favourites, History, a collection's or a person's titles, Search). (1.30 also moved grids line by line, but with a ring the grid drew itself, which landed in the wrong place on the TV; here the cards draw their own ring, as on Home.)
- Tests: 71.

## New in 1.49
- Next episodes ready ahead (#121): once the episode playing is on the TV (its `Filler` has reached the end), the next episodes download too, in order, up to 3 (`EPISODES_AHEAD`), each from its start. Each is the file the player will pick for it (the show's quality, else 1080p or lower: `PlayerViewModel.fileToKeep`, through `pickStream`) under the same cache key (`MediaCache.key`: the title and its file, whatever the web address), so when its turn comes it plays from the TV's copy: it starts at once and carries on through internet drops. They take only the room left after the episode playing (90 % of the videos' room less its size: `roomForNext`), so only older videos make way for them, never the rest of the one being watched; one that doesn't fit whole is kept from its start as far as the room goes. Like the rest, they download only while the player rests (paused too), and stop when the player closes or another title starts; the next episode, once playing, carries on its own download from where it had got. A file whose address stopped working is asked from Cinemana again, once (`fresh`).
- Tests: 69 (the next episodes' order and room; a file keeps its key whatever its address).

## New in 1.48
- Automatic tests (#258): 66 tests in `app/src/test` (JUnit 4) that every GitHub build runs before making the app (`./gradlew testReleaseUnitTest assembleRelease`): when one fails, no APK is made and no release is published, so a broken update never reaches the TV. They cover how a film is found on TMDB for its pictures (The Message's cases, against a stand-in TMDB: nothing goes out and no key is used), a card's look (`CardArt.decide` / `looks`, `ArtPick` keys), "watched" (`WatchedRule`) and the episode Play starts (`nextUp`), Cinemana's seasons lined up with TVmaze's / TMDB's (`SeasonMatch`), people's and episodes' names and episode pictures (`personKey`, `joinSplitNames`, `episodeName`, `sharedPictures`), what the app reads from Cinemana's titles (cast, subtitles, intro times, scenes marked for families, lengths, age ratings, titles, genres), the player's rules (`resumeStepBackMs`, `pickStream`, `usualRate`, subtitle files in UTF-8 / Windows-1256 / UTF-16, `cleanUrl`), and that every `t("…")` phrase has its Arabic in `ui/Strings.kt`, once. Android's own parts are stand-ins during the tests (`unitTests.isReturnDefaultValues`), with Android's own org.json (`android-json`) for TMDB's answers; a failed test shows in the build's log what it expected and what it got.
- Checked before the first build: all 66 pass here under the same conditions (Android's parts answering 0 / false / nothing, android-json's org.json first); mistakes planted one at a time (an episode finished at 80 %, seasons never shifted, 720p first, the years searched in the wrong order, a tiny title taken as big, a phrase without Arabic, a phrase twice, no screen-size fallback) each made the right tests fail.
- The picture lookups' screen size (`Backdrops.backgroundSize`) falls back to the original size when there's no screen to ask, as in the tests; on a TV nothing changes.

## New in 1.47
- Match the video's frame rate (#257), Settings → Playback. Films are 24 (23.976) frames a second, and a 60 Hz screen shows them with a slight judder (3:2 pulldown), most visible in slow camera pans. **As the TV is set** (the default): on Android 12+ the video's surface asks for the video's exact rate with `CHANGE_FRAME_RATE_ALWAYS` (`Surface.setFrameRate`, `FRAME_RATE_COMPATIBILITY_FIXED_SOURCE`, as Android recommends for films), and the TV's own "Match content frame rate" setting decides whether the screen switches; Android 11 and older keep Media3's own request (it switches only when that is seamless). **Always**: the app picks the screen mode itself (`preferredDisplayModeId`): the same resolution, at the video's rate or 2–4 times it (the closest; the mode the screen is already in when it fits, so 30 fps on a 60 Hz screen never switches; else the lowest such rate), back to the TV's own mode when the player closes; the screen may go black for a moment as it switches. **Off**: the screen is never asked to change (Media3's own request switched off too). The video's rate is the one the stream declares, else measured from its first 48 frames (the median gap between them), snapped to the usual rates (23.976, 24, 25, 29.97, 30, 50, 59.94, 60…), and measured again for the next episode. The request stays while paused (no black screen on pause) and is made again when the video's surface is made again (Home, then back). `player/FrameRateMatch.kt`.
- Back to Home (#259): the row you came from is at the top of the rows at once. Since 1.45 it showed at the bottom of the screen first, then glided up: Home is built again on Back and its rows started from their top (their saved place, kept through NavHost, didn't come back right). Home now keeps its highlighted row itself (`HomeViewModel.homeRow`); on Back the rows are created already at that row (no saved place used), and until the highlight is back on its card (or a key is pressed) anything that moves the rows is undone at once, with no glide. Home opened fresh, from the side menu or started over: its top row, as before.
- The player's time bubble (#260): the white box above the timeline's dot shows the time again. It was sized by the timeline's 26 dp strip and took Material3's body line height (24 sp), taller than the bubble, so the time was clipped away; the bubble is now its own 60 × 22 dp box with the time centred in it (16 sp line height), never squeezed.
- The side menu, closed (#261): a page's own icon (History…, shown as a 4th under the strip) fades in and out instead of appearing and vanishing at once, staying where it was while it fades, and the icons glide to their new centre when the page you're on changes (`Motion.Glide`).

## New in 1.46
- The toolkit update (#256), for a smoother app overall: Jetpack Compose 1.7.0 → 1.10.6 (BOM 2026.03.01; Material3 1.4.0), Kotlin 2.0.20 → 2.3.21, Media3 (the player) 1.4.1 → 1.10.1, Navigation 2.8.0 → 2.9.7, Lifecycle 2.8.5 → 2.9.4, coroutines 1.9.0; to build them: AGP 8.5.2 → 8.13.2, Gradle 8.9 → 8.13, compileSdk 34 → 36 (targetSdk stays 34: the app behaves as before). Compose 1.10 lets lists prepare their next items a little at a time between frames instead of all at once (pausable composition in lazy prefetch); the app's own screens can take part only when built by the Compose compiler that comes with Kotlin 2.2 or newer (`PausableComposition`, on by default in 2.3; Kotlin 2.0's compiler doesn't have it). `kotlinOptions { }` (an error from Kotlin 2.2) is now `kotlin { compilerOptions { } }`. activity-compose stays 1.9.2, so the Back key is handled by the same code.
- Checked before building: the app compiles against Compose 1.10 with Kotlin 2.3 (no errors); the rows', grids' and pages' own glide (`BringIntoViewSpec.scrollAnimationSpec`, now marked for removal) is still what Compose 1.10 animates with; the focus rules (`enter` / `exit`) still apply, passed on to the new `onEnter` / `onExit` (Cancel stops, Default leaves it, any other goes there); the grids' `bringIntoViewResponder` still works; NavHost 2.9 starts a page change the way 2.8 did (the move from Home relies on it); every Media3 call the app makes is in 1.10.1, unchanged; every Compose call inside Coil 2.7 (the pictures) exists in Compose 1.10 with the same signature.

## New in 1.45
- The highlighted line in side panels (#255): it was a thick black block hiding its words (the card's ☰ menu, the player's Playback panel…). Only the words and icons should turn dark under the sliding white pill; that needs them drawn on a layer of their own (`glideInk`), which 1.44 turned on only while the pill was over them, a choice made before the line's place was known and not made again once the pill stood still, so the dark colour filled the whole line. The words now always have their own layer, as the side menu's entries do.
- Back to Home (#254): the highlighted row stays at the top of the rows. Coming back from a title, the highlight was on the card that was opened but the rows had gone back to their top, that row cut off at the bottom of the screen. Home shown again by Back no longer applies its "just opened: start at the top row" rule, and once nothing moves (no page move, no scroll, no Back glide) a highlighted row that isn't at the top of the rows glides there.
- Lighter work while animating: the side menu no longer rebuilds itself on every frame as it opens and closes (its width and fade are read only while laying out and drawing); the loading placeholders of a page pulse on one shared animation instead of one each (Home's had 21).

## New in 1.44
- Opening a title from Home, the end of the move (#252): no more dark flash of the background picture as the move ends. The title page's own picture faded in by itself (`crossfade` 0.7 s, loaded again from the TV's storage at the page's bigger size) while the carried one gave way to it as soon as it was decoded, so the background showed through; now a picture a carried one lands on shows at once, with no fade of its own (`PageMove.landsOn`), and the carried logo and picture give way only once the page's own are fully there (drawn, not fading in). That wait happens after the move (keys free, up to 1.5 s, `handOver` in its own job), so nothing waits for it; a new move, or the page being left, ends it (the carried logo is never drawn over another page). A title whose details come late no longer loses the picture under its placeholders (they had their own background over it, and the real page then faded in from nothing, picture and all): the placeholders draw it too, the page's background and pictures are no longer part of its fade from the placeholders, and the picture's place on a title page is known before the page is there (68 % × 88 % at the far top, `PAGE_PICTURE_WIDTH` / `HEIGHT`).
- The thin white lines during the move (#252): the gliding picture's edges were at fractions of a pixel, its shading's soft edge letting a sliver of the picture through; now the picture and its shading share whole-pixel edges in one clip, the shading reaching a little past them.
- The sliding highlight in more places (#253): the ☰ menu, every side panel (the player's menus, subtitles, quality, speed, audio, sleep timer, subtitle style), the pop-ups (Resume, Exit, Update…), Settings' pages (but Home rows, whose lines show a picked-up line their own way) and a series' season buttons share one white pill that slides and stretches from line to line (`LocalGlide`: a list gives `OptionRow` / `Chip` its `GlideHighlight`). Only the words and icons turn dark under it (`glideInk`): a switch keeps its colours, a season button its lighter pill. Lists that scroll under it have it drawn again as they move (`GlideHighlight.follow`).
- The Message (#251): its card now has wide pictures. Its title page showed pictures saved on the TV by an earlier lookup, while the card's own lookup (done again with each version that changes the cards) no longer found the film on TMDB. A card whose own lookup has no wide picture now takes the title page's saved ones (the first as its picture, all of them in Change picture; About: "The title page's pictures"). A film its names don't find is found through the people Cinemana lists: its director, then its first two actors, searched on TMDB as Cinemana writes them (TMDB knows Moustapha Akkad as مصطفى العقاد too), then their films in the right years: for an Arabic cast the Arabic-language one (The Message's Arabic version), then one named as Cinemana names it, else a director's only film those years. A title page's check that finds nothing keeps the pictures it found before (it wiped them). Cards without a wide picture are looked up again (`ART_VERSION` 9).

## New in 1.43
- The Message (#249): 1.42's About line showed it "Not found on TMDB". Cinemana gives this copy only its Arabic name, and TMDB's search for "الرسالة" lists other titles of that name first (a page holds 20, the best known first; TMDB's Arabic entry no longer has the name as its original title, now "Al-risâlah"). A film's name search (Arabic, and English the same way) whose first page has no match while TMDB has more results now searches again among that year's titles (TMDB's `year`: any release date that year; Cinemana's year, then the one before, then the one after; it stops at the first that finds it). Shows keep their TVmaze and collection ways in. Names go to TMDB without invisible marks (direction marks, joiners, tatweel; odd spaces as one). Cards saved as not found or without a wide picture are looked up again (`ART_VERSION` 8).
- Card pictures: a lookup TMDB didn't answer (busy, as when many cards ask at once just after an update) is asked again while the card stays on screen (up to 4 times, a minute or so apart); before, the card stayed a poster until it was shown again.
- Opening a title from Home (#250): the logo and the picture no longer jump at the end. The move turned the page change's own fade and zoom (from 97 %) back on as soon as any page was placed, and Home, the page being left, counted; NavHost picks its transition a frame or more after the change, so the title page could come in zooming while the carried logo and picture headed for where its own were at the start. The page change's own transitions now stay off until the move ends; the move waits for the page it opens (`PageMove.placed(page)`: the page left doesn't count; group and person pages report themselves too); and the carried logo and picture head for where the page's own are on every frame, so they land exactly on them. Back works the same way.

## New in 1.42
- Gliding highlight (#246): the side menu, Settings' pages, Search's All / Movies / Series tabs and the search keyboard have one white highlight each (`GlideHighlight`) that slides and stretches from item to item with a spring (`Motion.Slide`; the keyboard's quicker, `KeySlide`), instead of each item fading its own in and out; the words and icons turn dark exactly where it lies (each item on its own layer, darkened with `SrcAtop` inside the highlight's shape). The open menu's highlight wraps the icon and the name; the names slide out beside their icons one after another as the menu opens.
- Page changes (#247): a page chosen in the side menu fades through (`AnimatedContent`: the page left fades quickly, the new one fades in rising 18 dp; two busy pages are never mixed). Settings' right side fades in when you move to another of its pages. Group and person pages, the player and the trailer fade through as well (`NavHost`), and titles opened from them use the page move.
- A title's page from Home (#238, #239): what's on both pages is carried, not drawn again. Home's words, rows and the side menu fade away (sinking a little) around the title's big picture and logo; the title page is built out of sight with what's known of the title (it waits up to 0.35 s for its details); then the picture glides and resizes from Home's place to the page's, drawn in the page's own picture place under its words (`PageMove.PictureSlot`: cropped as the pages crop it, never stretched; Home's slow zoom easing out; Home's shading changing to the page's), while the logo glides and the page's words rise in from where Home's words were, then its buttons and rows. Both are handed over to the page's own picture and logo once those are drawn (the same image, from memory). Only taken when Home's picture is the title's and settled (not mid-fade); otherwise the page fades through. About 0.65 s.
- Back to Home (#239): the same the other way: the page fades around its picture and logo, which glide back to Home's top while Home's words come down from the page's and its rows rise; Home's slow zoom carries on from where it was (`HeroZoom`), so the picture never jumps in size.
- Other openings (#243): from Movies, Search, More like this, a group or a person: the page you're on fades out, then the title page's parts rise in (no empty page between, so no double flash).
- Back during a move (#244): keys still wait while a move runs, but Back is kept: during the fade it cancels the opening (the page you were on comes back), once the title page shows it goes back as soon as the move ends.
- A title's page settles without jumps (#248): late parts slide in and push the rest smoothly: the Trailer button (no longer popping in during the first 0.6 s), the watched and airing lines, the episodes replacing their placeholder and the cast (`animateItem`); a page shown first with placeholders fades to the real one.
- The Message (#240): a lookup that fails half way (TMDB not answering in the twin and wide-picture checks) fails as a whole and is asked again after a minute, instead of being kept as "no wide picture"; looks saved without a wide picture are looked up again (`ART_VERSION` 7). The About panel has a Pictures line: the TMDB entry the card's pictures came from (or not found / no answer and why) and how many wide pictures the card has.
- Cast (#241): two one-word names of the same role side by side that share a photo nobody else has are one person even when TMDB doesn't list them ("Yasuhiko Yoshikazu"); pairs TMDB's credits don't name are looked up as one person on TMDB (both ways round, a person known for that kind of work: "Takashi Imanishi").
- Search (#242): known-name matches of equal rank are ordered by TMDB's votes (known for all of them), Cinemana's views only between equals (known only for titles in memory: Demon Slayer's series came 7th).
- DUBBED (#245): the reader's corners are as wide as the label (46 % of the card, was 36 %: a title starting at 39 % was missed); corners read by 1.41 are read again when a card needs them (saved as a letter from `g` now).

## New in 1.41
- Opening a title (#225, #229, #235): the 1.40 shared move is gone (`SharedTransitionLayout` made the scrolling lists crash: "Placement happened before lookahead"). Opening a title's page is now staged the way Prime Video does it (`PageMove`): the page you're on dims under the app's background colour while only the title's logo stays (Home's rows sink a little); the title page is built out of sight, with no page fade; the logo glides to its place on it while its top, buttons and rows rise in one after another, and its picture comes back last (about 0.65 s). Back plays it the other way, quicker; Home keeps its top (the card's details and picture) while a title's page is open, so Back finds it as it was, and the background picture on screen carries over between Home and the title's page. Only fades and moves are animated (graphics layers: no layout or composition per frame); keys wait while it runs and background work pauses (`Quiet`). TVs short of memory keep the plain fade.
- Card pictures (#227): TMDB's pictures marked "no language" with `xx` count as plain pictures (The Message's wide pictures were all marked so); looks saved without a wide picture are looked up again (`ART_VERSION` 6).
- Arabic titles (#233): big writing the reader can't read on a plain picture is the title for a title made in Arabic (TMDB's own language "ar": Wanees's Diaries, Al Khawali), so no name is written over it; an Arabic copy of a foreign title still gets its Arabic logo (Toy Story).
- Badges (#234): the reader also notes which corners of a picture have writing in them (kept with its answer as one more digit); a card's badge (DUBBED…) goes to the other top corner, or the bottom one, when the title is written where it would go. Pictures read before are read again for it, behind the cards' own looks, only for cards with a badge.
- Change picture (#226, #230): one stop per picture: the pictures with the title on them, the plain picture and the title's other plain pictures on TMDB (looked up as the menu opens), each with the logo as the card puts it, then the poster. A chosen look is kept as it is (it no longer has to be one of the current list). A card's quick options open on the half of the screen the card isn't on.
- Search (#228, #237): known-name matches are ranked (the name itself, then starting with what's typed, a word starting with it, every word; then the best known) before the best 16 are kept, and stay in that order as they arrive. A title found by Cinemana's search by actor / director is kept only when one of its people really is who was typed (a name of two words or more: the people of a few titles are looked up when the search doesn't give them); one whose people aren't known only when nothing is found by name.
- Cast (#232): one person Cinemana lists as two (one word each, same role) is joined when TMDB lists the title with that full name ("Takashi Imanishi"), keeping the half with a photo; on the cast row, "Starring" and the About panel.
- Pictures (#236): a picture that fails on the way (not one the server says doesn't exist) is tried again a minute later, when its card shows again (`BrokenImages`); a title whose only picture is a poster shows it whole at the side of its page over its own colours blurred, not stretched across it; Cinemana's "uncategorized" isn't shown as a genre.
- No compiler warnings left (the trailer's file check, the pre-loader's disk-cache look, the mirrored list icon).

## New in 1.40
- Change picture (#210): ☰ on a card → "Change picture" steps through the title's looks (pictures with the title on them, each plain picture with each logo or the name, the poster card) and back to "Automatic"; the menu stays open so the card changes behind it. Kept per title in the database (`look`) and used by every card of it (Continue watching / History cards skip looks with the title written on them).
- Search by known names (#212): TMDB's English and Arabic names of the titles the TV has looked up are searched too; a title whose TMDB name starts with what's typed, or has every word typed, comes first, then Cinemana's own results, no doubles (Arabic spellings evened out as before).
- Episode names (#213): ☰ on an episode → "Episode names" cycles Automatic / In order (counted on whatever the seasons) / As numbered / Off, per show (`epnames`); the page shows the names again at once.
- New episodes in Continue watching (#214): followed shows (their bell) and shows watched in the last 3 weeks are watched for new episodes too (from their episodes now); a show you're in the middle of keeps its own card with the NEW EPISODE label. Dropped when unfollowed, or not watched for 2 months.
- Home → title page (#217): Home's top picture and logo were shared elements with the title page's (`SharedTransitionLayout`); replaced in 1.41 (it crashed scrolling lists).
- The Message (#220): an Arabic film found directly whose TMDB entry has no wide picture takes its English version's (same year, same director); never DUBBED (`ART_VERSION` 5).
- Arabic logo on dubbed cards (#223): big writing the reader can't match counts as the Arabic title only on TMDB's Arabic titled picture, never on a plain one (Buzz Lightyear's box on Toy Story).
- Written twice (#224): the reader's answers carry its version (`READER` 3); older ones are read again before a card uses them. Lines stacked close together are one place ("THE / 1989 / WORLD / TOUR").
- Episode names (#222): seasons TMDB names only in Japanese get TMDB's Arabic names; "nostaff" and similar are hidden from the cast (#221).

## New in 1.39
- Crash on a title's page opened a second time (#201): the title page's model made its cast-photos holder after it had started loading; a title opened again finds its details and photos in memory at once (nothing to wait for), so they were set on a holder not made yet. Everything the loading touches is now made before it starts (Home's row state too). The build keeps class and method names (`-dontobfuscate`, with file names and line numbers; still shrunk and optimised): the crash screen shows the error, up to three of the app's own steps as file:line, the cause and the version.
- Weak internet (#200, #211): a page that fails never ends a list: `PagedViewModel` tries it again after 3, 6, 12, 24, 30 s…, when the grid nears its end, and at once when the TV's connection comes back (`Retry`, `Connection.back` from the network callback). Category pages, "see all" pages and searches report a failure instead of an empty list. Home, a title's page (its episodes too: the ones shown stay), search and a person's page retry the same way, quietly (the message stays until the page comes); Home is never replaced by a copy holding only the banner. "Reconnecting…" shows in the top corner while Cinemana doesn't answer (`Connection`, from an OkHttp interceptor; never over a video).
- The Message (#199): a title filmed twice takes TMDB's Arabic version only when that has wide pictures of its own; otherwise the English one's pictures stay. Such titles are never DUBBED (`twins`). Saved looks without a wide picture from older versions are looked up again (`ART_VERSION` 4).
- DUBBED (#206, #209): a cast written in Arabic outweighs TMDB only over an English entry with few votes (under 25: sloppy entries such as Mawkib Al-Ebaa's), or while that isn't known yet; a Japanese, Korean, Turkish… original stays DUBBED whatever its cast (Your Name's and Captain Majid's Arabic voices).
- Shows found by a shorter name (#204: "Slam Dunk: Suramu danku"), after TVmaze and collections; a show named twice is the one show of the first part's name.
- One long season (#205): several seasons on Cinemana and one long season on TMDB / TVmaze (Captain Tsubasa) are counted on in order when the totals agree within two (`SeasonMatch.inOrder`), for names, pictures and lengths.
- Text reader (#203): "written twice" = two places naming the title with the same words (two of them for a title of four main words or more, so a stylised "VVORLD" doesn't hide it); a logo in two parts is one title. Answers kept by older versions count as unknown and are read again before a card uses them.
- Details (#202, #207, #208): the rating shows only when it reads as an age rating (PG-13, TV-14, +13…); Cinemana's stand-in names ("Several Directors", "Unknown"…) are hidden; TMDB's cast photos are asked whenever a title has a cast, so a Cinemana photo that doesn't load falls back to TMDB's.
- Saved data (#218): the cards' looks, the reader's answers, the titles' languages and first pictures live in a small SQLite database (`SavedStore`): read at start, only what changed written, in one transaction (a crash can't spoil the rest). The JSON files are moved over once and deleted.
- Lighter (#215, #216, #218): the text reader and picture pre-loading wait while a key was pressed in the last moment and while the app is hidden (`Quiet`); TMDB's answers are kept on the TV for 3 days and TVmaze's for 12 hours (OkHttp cache); backgrounds come at 1280 wide on screens no wider; TVs short of memory keep fewer pictures in memory and pre-load one at a time; big backgrounds leave memory when the app is hidden (`onTrimMemory`); list pages are kept 5 minutes; highlight colours, fades and the title page's header change in the drawing and layout steps only; Home's rows reuse their parts by kind; the network clients are made in the background; Home's saved copy is read off the main thread, side by side with the saved pictures.
- Build (#219): checkout@v6, setup-java@v6, setup-gradle@v5 (v6 moved its caching under separate terms), upload-artifact@v6, action-gh-release@v3, all on Node 24.

## New in 1.38
- Season numbering (#177): `SeasonMatch` lines up Cinemana's seasons with TVmaze's and TMDB's for names, pictures, lengths and the "next episode airs" line. A season keeps its own number when its episode numbers are there (as before); a shift is used only when the episode counts clearly line up with it (one side counting films or specials as a season), found as the best-scoring pairing in order. TMDB's seasons around Cinemana's are fetched too (lengths saved by older versions are asked again once).
- Finding titles on TMDB: an IMDb id TMDB doesn't know no longer stops the search (#184: it goes on by name, TVmaze, collections); titles named in Arabic are searched in Arabic with the spelling evened out (#181: أ إ آ → ا, ة → ه, ى → ي…); a long film name is searched again by its first part, checked against the rest in the results' names and other names, and the other way round (#185: "Kimetsu no Yaiba Movie: Mugen Ressha-hen"). Titles an older version didn't find are looked up again once (`ART_VERSION` 3).
- DUBBED (#196): not on titles TMDB lists as Arabic originals by their country (an Arab country; for an English-language title only with Arabic spoken too) or spoken languages (Arabic, when the original language isn't English), nor on titles whose cast Cinemana writes mostly in Arabic (checked in the background for a card marked DUBBED). Decided from TMDB's full details, which a later search result never undoes (kept in `languages.json`). A title filmed twice (The Message) with an Arabic cast takes TMDB's Arabic version when there is one.
- Cast photos (#183): cast and crew Cinemana has no photo of take TMDB's, matched by name (no accents, any order, long vowels written once).
- Short answers from Cinemana (#195): an episode list shorter than the last one seen (counts kept in `episodecounts.json`), a show's watched list missing episodes, or a History list that got shorter is asked for again after 3 s; a shorter answer is only taken when it comes twice. An episode whose copy Cinemana replaced keeps its watched mark and place (`WatchedRule.withSlots`: same show, season and number).
- Text reader (#182/#186): it also says when the title is written in two places or more (`Writing.TWICE`: never used as the card) and when there's big writing it can't read (`OTHER`: counts as the title on Arabic titles' cards). Answers from older versions are kept and read again when their card shows.
- Card looks: a picture marked as titled is used only when the title is seen written big on it, else the plain picture with the logo (#188); cards whose bottom says where you are (Continue watching, History) never use a picture with the title written on it (#190); a slow picture shows the name meanwhile, and a card is never blank (#187).
- History (#190): the episode at the bottom's start, the bar and the time left at its end, like Continue watching; the name in the top corner gets three quarters of the card.
- Long names (#191, `FitName`): on one line when they fit; else split at the last ":" or dash with the rest smaller under it; up to two lines, smaller step by step, "…" only at the smallest size. On cards, at the top of a title's page (which may use the header's whole width) and Home; the player's title slides along when too long.
- A title's page: one header that scales the logo in place and folds the other lines at the same pace (#194); Cinemana's own name only when it adds something; tighter spacing; the list below stops at its end (#193) and runs to the screen's bottom (#197).
- About panel (#192): a cut story can be highlighted (▲ from the buttons; "OK: more"), and OK opens the About side panel with the whole story, the year, length or seasons, genres, rating, audio and the full cast and crew. Also "About" in the ☰ quick options of every card and Continue watching.
- Side menu: filled icons again (20 dp), as in the rest of the app (#178; the remove and error icons are filled too; the heart and bell keep their outline when off); the dim covers the whole screen as the menu opens, so the panel's place is never lighter (#198).
- Settings → Home rows (#189): the lines run to the edge; ▲▼ replace the ⠿ dots on the highlighted line; ▶ picks a row up (MOVING), ▲▼ move it, OK, ◀ or Back put it down.
- Player: Skip intro lands 3 s before the end Cinemana gives, never before the start (#179); Play after a pause steps back only when the player left the screen during it (screensaver, sleep, another app) or after 30 minutes (#180).

## New in 1.37
- One rule for everything that comes in from the side (#174): the side menu, the pages' side panels and the player's panels are the same solid dark panel (`Ui.PanelBg`) over an even dim (`Ui.PanelDim`; in the player the lighter `Ui.PlayerDim`, so the paused picture stays clear), and they come in the same way (half a panel's slide and a fade, `Motion.IN_MS` / `OUT_MS`). The open side menu is no longer a fading shade.
- The player's panels follow their button (#175): Subtitles, Quality and More (and the panels they lead to) sit at the screen's start, where their buttons are (the left; the right in Arabic); Episodes at the end. The arrow pointing away from a panel closes it (`LocalPanelAtStart`), and the subtitles keep clear of whichever side is covered.
- Closed side menu (#176): what shows (the strip, and the page you're on under it) is centred on the screen's height, then glides to its place in the list as the menu opens; the menu uses one family of outlined icons (22 dp), so none looks heavier or off-centre.
- Card bottoms (#173): where a card says where you are (Continue watching, a title's episodes), its bottom darkens well (drawn with the picture as one layer, so the rounded corners stay clean); the bar runs across the card (a dim see-through track with round ends, the watched part red and never shorter than a short dash) with the time, smaller, at its far end and centred on it; not started, the length alone at the far end. Mirrored in Arabic.
- A series' page (#172): the details line is back to rating, year, genres and seasons; once an episode was watched, a line of its own under it says "25 of 176 episodes watched" (or "All 176 episodes watched") beside a short bar. Not on the compact header.
- Settings → Home rows (#169): every switch sits at the far end; ▲▼ show only beside the highlighted row (the others keep their room); the "Because you watched" rows are named after their titles; the hint says how to move a row ("▶ then OK").
- Finding titles on TMDB (#170): a show TMDB knows as a set of films is found as their collection (by name, or through a film's IMDb / TVmaze number): its pictures, story and poster are the show's, its films are the episodes (names and pictures), its first film's trailer is the show's. Otherwise, a show whose TMDB name only goes on after Cinemana's ("… The Origin - Advent of the Red Comet"), the only one in the right years, is taken. Titles an older version didn't find are looked up again once.
- Pictures and episodes (#171): a background list TMDB had nothing for is looked up again (at once for lists saved before this version, then after two days), so titles TMDB now finds get all their pictures. Episode names and pictures come from TVmaze, and from TMDB where TVmaze has few (the same season answers that give the lengths), on a title's page, Continue watching and the player.

## New in 1.36
- One design everywhere (`DesignSystem.kt`): every list (Settings, side panels, the player's panels, ☰ quick options, pop-ups) is plain lines with a thin line between them (`Ui.Divider`), a small icon at the start of each, the value, switch, ✓ or › at the far end, and a white pill on the highlighted line (`OptionRow`, no filled blocks). ‹ value › lines share one value width per list (`PickerColumn`, with every value a line can show: `values`), so their arrows sit one under the other; the subtitle style's values are written once for Settings and the player (`SubtitleChoices`). The accent colour only means "on" (switches) and "how far" (bars). Every side panel is one width (`Ui.Panel`, about a third of the screen), the player's too; in Arabic the player's panels come from the left. Pop-ups (`AppDialog`) list their choices the same way. Empty, error and "nothing found" screens share one plainer look (`EmptyState`). New text styles: `Txt.listLine`, `listNote`, `listValue`, `panelTitle`, `pageHeading`, `cardTime`.
- Settings, Prime Video-style: its pages as plain words on the left (the highlighted one on a white pill, the open one in white), the open page on the right with its title and a grey line saying what it's for, then its options. Lines up with the other pages.
- Settings → Account shows who's signed in: Shabakaty's name, else the username (`AuthRepository.nameOf`; a session saved without a name asks again: `ensureName`). The account is no longer in the side menu.
- Side menu: Search is part of the closed strip, at the top in its own place (`strip = true`), so choosing it never moves anything; the open menu's shade is solid behind the menu (nothing of the page shows through).
- Search: the typed line in the page title's size, at every page's start; suggestions are plain pills with an icon (an earlier search: the clock); All / Movies / Series are pills like Settings' pages; before anything is typed, "Popular now" (Cinemana's Featured titles, then its first row).
- Cards: the badge (UP NEXT, NEW EPISODE, WATCHED, DUBBED…) is always in the top corner opposite the title, with a short detail before it (a year); the ▶ on the highlighted card is gone. Where you are goes at the bottom (`CardProgress`): a short bar with the time left beside it, or just the length; a title barely started shows a sliver, never a dot.
- Continue watching (#153): the title's logo (else its name) small in the top corner (`titleTop`), the badge in the other, the short bar and time left at the bottom; one not started (up next, new) just shows its length. A film's line under the card is its name.
- A title you were watching and rewound to the start (or started over) stays in Continue watching, without a bar and with its full length, and plays on from where it was left (`ProgressEntry.kept`, `inContinue`). One opened by mistake and left within seconds still isn't added.
- Bars only where they mean something (#157): Continue watching and a title's episodes (and the player's Episodes panel). Recently watched, Because you watched, Cinemana's rows, History, search, My List, Favourites, More like this and people's pages have none. History says where you are at the bottom of the card instead ("S1 · E19 · 18m left"). A series' page says "8 of 24 episodes watched"; its Resume button has no line (its episode's card has the bar); a film's keeps it.
- Season buttons (#156): there's room after the last one, so whichever is highlighted comes right to the start (no button cut in half); the row is at the season shown on opening and coming back from the player, follows the episodes, goes back to it when you leave the buttons, and entering lands on it.
- "Movie" / "Series" is only said at the top of Home (where the rows mix both).
- Home's top always shows a story: the full details are asked for when a saved card has no story; with none on Cinemana, TMDB's (`Backdrops.story`, in Arabic with Arabic titles when it has one).
- Clean names: cards, the top of Home and a title's page, and the quick options show TMDB's name (`cardName`, in Arabic with Arabic titles when TMDB has one), else Cinemana's; a title's page also shows Cinemana's own name under the logo when it differs.
- Text reader (#163/#164, Settings → Pictures → "Check titles on pictures", on by default): Google's ML Kit (`com.google.mlkit:text-recognition`, bundled, works without Play services) reads each card picture once on the TV (`TitleReader`, results kept in `titletext.json`): a picture marked as titled where the title is tiny is passed over for the plain picture with the logo; a plain picture with the title written big shows as it is (no second name). It reads Latin letters only (Arabic pictures keep TMDB's marks), runs one picture at a time (cards on screen first, nothing while a video plays) and switches itself off if it fails on a TV. Cards wait at most 1.5 s for its answer (usually read ahead by `PosterWarmer`). Titled pictures are now picked by TMDB's votes (best liked, most voted, sharpest). Only the ARM parts ship (`abiFilters`).
- Finding titles on TMDB (#165): when the name doesn't match, the first results' other names are checked (with the year: "Sousou no Frieren" is "Frieren: Beyond Journey's End"); a show still not found is looked up on TVmaze (its name or other names, the right years) and found on TMDB by its IMDb or TheTVDB number. Finds are remembered for the session. Card pictures are now kept in `cardart2.json` with names and a date each; titles not found are looked up again after two weeks (all of them once after this update).
- Cards built from a poster no longer have a light, jagged edge (#166): the card is drawn as one layer on the cards' dark colour, then cut by the rounded corners once (the same for the wide pictures' shades).
- Player: an open panel moves the subtitles into the part of the screen still in view (#167).
- Faster start (#116): a title's files, its subtitles and the first byte of the file it will play are got ready while its page is open or you rest on its Continue watching card (`PlayWarmer`; the next episode too while one plays); the player uses files asked for within 2½ minutes (`freshStreams`), asks for a show's details and episodes at once, starts once 1.5 s is loaded (3 s after a stall) and waits at most 1.5 s for the subtitles not chosen.
- Warm connection (#120): connections to Cinemana's servers stay open 10 minutes after their last use (instead of 5), so Play finds them ready.

## New in 1.35
- Continue watching: an episode's card shows the episode's own picture again (TVmaze, `EpisodeArt`), with its show's logo (else its name) in the bottom corner as on the titles' cards, above its bar. A movie, or an episode without a picture of its own, keeps its title's wide card. While the picture is being looked up the card shows the name on a plain background, so it never swaps from the show's card to the episode's.
- Logos show at once: `PosterWarmer` now also downloads each title's big logo (the one at the top of Home and of the title's page) with its card pictures, and Continue watching's shows' card-size logos. A logo that isn't on the TV yet still shows the name meanwhile (after half a second, so a quick one never flashes the name first). A logo on a card waits the same way before its name shows.
- Rows: the cards that slid past the highlight are hidden from just past the highlighted card's ring (`HIDE_BEFORE` = the gap between cards less 1 dp), so no sliver of the card before it shows (Home, a title's episodes, cast, More like this).
- Side menu, closed: the page you're on, when it isn't Home, Movies or Series, sits right under them (it moves to its place as the menu opens); its icon is white, the others grey (no more red, open or closed).
- A title's page fits: tighter spacing at the top (logo 76 dp, smaller gaps), so the episodes, their names and the season buttons show whole under the buttons. The details line leaves out "Series" when it says the seasons and episodes, and shows two genres, so it fits (it ends with "…" if not).
- Season buttons behave like every row (`ItemPinToStart`): the highlighted one comes to the start and the others slide into it, the ones it passed hidden; moving along the episodes into another season brings that season's button to the start. The season you're in is a lighter pill with bold words (no more red). Search's suggestions slide the same way.
- The big picture behind a title's logo (Home's top, a title's page): TMDB's pictures without writing come first; TVmaze's (some have the show's name on them) only when TMDB has fewer than three; pictures with the title written on them only when there's nothing else. Saved lists from before are dropped and looked up again (`backdrops3`).
- Season pictures: TMDB keeps only posters for seasons (no wide pictures), so cards can't change with the season from there; left for a decision.
- Cleanup: the poster lookups cards no longer use are gone (`Backdrops.poster` and its saved list; titles' own languages, for DUBBED, are now kept in `languages.json`), with the round arrow buttons, the poster card size, the "Season posters" setting and the translations nothing uses any more. Home no longer takes a `play` it doesn't use.

## New in 1.34
- New look, from the approved mockup. Every title is a wide card (16:9, `Ui.Wide` = 190 dp, about 4½ across) with its name on its picture, the same way everywhere (Home's rows, Movies, Series, My List, Favourites, History, search, More like this, a person's page, collections), with nothing written under it (`BannerCard`, `BannerArt`). Its picture, in this order: TMDB's wide picture with the title written on it (a backdrop marked with a language; the Arabic one first with Arabic titles); else the plain wide picture with the title's logo at the bottom corner over a soft shade, always the same box; else the plain picture with the name in one fixed style; else (not on TMDB, no wide pictures) a card built from the poster: its colours blurred behind (the poster decoded tiny and stretched, which works on every TV), darkened on the name's side so white words read on a light poster too, and the poster itself at the far side. Never a stretched poster. The pictures and logos come from one TMDB `images` call per title (`Backdrops.cardArt`, kept on the TV in `cardart.json` for a month, looked up ahead by `PosterWarmer`); a logo is only used when it's light enough to read on a dark picture (checked once on its smallest size). SVG logos are asked for as PNG.
- Home: the rotating Featured banner is gone (the Featured row stays). The top (`HomeHeader`, always the same height) shows the highlighted card: the title's logo (its name while it loads or when it has none, `TitleLogo`), a line about the card (UP NEXT · S2 · E3 · the episode's name, or the time left), the details and two lines of the story, over the title's big picture. Continue watching and Recently watched both show the year of the episode the card is about. Home opens on its top row (Continue watching); Back from a lower row goes back up to it (`TvRowHandle`), the next Back asks to exit.
- Continue watching cards are the same size as every other card and keep their bar, badge, length or time left, and the episode's line under them.
- Side menu (`SideRail`): closed, a slim strip of small icons at the screen's edge, in the middle of its height, with no panel: Home, Movies, Series, and the page you're on. ◀ opens it over the page (it no longer pushes anything) with a dark shade, every entry with its name, your account at the top and Settings at the bottom; the icons stay in their places. The highlighted entry has a white rounded square behind its icon and its name in bold; the page you're on has a red icon. The app's own icons are kept.
- One spacing system: every page's content starts at `Ui.PageStart` (72 dp, past the menu's strip; a title's page and a person's page line up with it too), cards 12 dp apart, the same row titles everywhere.
- A title's page: its logo at the top, the details on one line (with its seasons and episodes), two lines of the story and the cast; Resume with its progress line, then round icon buttons (Start over too). Episodes are the same size as Home's cards, with their number and name under them and the length or time left on them.
- Resume steps back after a long break, as YouTube does (`resumeStepBackMs`): about 5 seconds after several minutes, about 10 after an hour or more; a quick pause is unchanged. For a saved place (Continue watching, a title's page, Watch Next) it counts from when it was saved; in the player, from when it was paused.
- Search: titles the server only loosely relates are never shown. Nothing found says so, and the shorter searches that do find something (the first words of it) are offered (`SearchViewModel.shorterSearches`). Every word typed counts, in any order, other words allowed between ("gundam hathaway", "spider man home"); when the whole phrase finds nothing, its longest words are searched too and what has every word is kept. Suggestions only come from real matches. Titles with the same name show their year.
- Settings → Pictures: "Sharp posters" is now "Sharp card pictures" (off: cards built from Cinemana's posters); "Season posters" is gone (cards no longer show posters).

## New in 1.33
- A title's page: Trailer, My List, Favourites and Subscribe are round icon buttons that show their words while highlighted (`TvButton(compact)`, the size change animated), so the whole row fits on the screen. How far the title was watched is a thin line along the Resume button (`TvButton(progress)`) instead of a separate strip after the last button, which ended up cut off at the screen's edge.
- An episode only started elsewhere: Cinemana adds an episode to the history as soon as it starts playing (phone, website) and keeps no position. The furthest episode of a show in the history, when this TV has no record of it nor of any later one, no longer counts as watched (`DetailsState.startedElsewhere`): no WATCHED mark, and Play offers it again; the ones before it stay watched.
- Continue watching: up-next and new-episode cards show the episode's length on the picture (Cinemana's, else TMDB's, looked up with the still and name in `episodeLook`); started ones keep "18m left". The TMDB-length matching moved to `CinemanaRepository.minutesById` (shared with the title page).
- The season buttons glide along as the highlight moves through the episodes into another season, so the season shown (with the one before it) is always in view.

## New in 1.32
- Videos are kept on the TV while they're watched (`MediaCache`: Media3's `SimpleCache` in the app's cache folder, LRU, half of the free storage counting what it holds, 200 MB–6 GB). The player reads through it without writing (`CacheDataSource` read-only: a writing player would lock the rest of the file), so it reads the TV's copy where there is one and the internet elsewhere, switching to the copy as soon as it's there. A `Filler` downloads the rest of the file being watched (its first 4 MB, then from a little before the spot being watched to the end, at most 80 % of the room) with `CacheWriter` through a `PriorityDataSource`: the player registers with a shared `PriorityTaskManager` while it loads, so the download only runs while the player rests and gives way at once when it loads. The player now loads up to 90 seconds ahead and rests until 30 are left (`DefaultLoadControl`), which leaves those rests for the download — also while paused. The timeline's loaded part shows how far the TV has the file. A copy that doesn't play is dropped and the file read again; the video connection gives up on a silent server sooner (20 s), so the player turns to the copy instead of waiting. New dependency: `media3-database` (the cache's index).
- Skipping with ◀/▶ lands on the nearest spot the video can start from at once, at most 4 seconds further in the direction pressed (`SeekParameters`), instead of decoding its way to the exact second. Skipping an intro or a scene still goes to the exact second.
- Subtitles are fetched ahead (`SubtitleFiles`): the ones of what a title page's Play starts, and the next episode's while one plays. Files are written aside and put in place whole.
- Sync guard: My List / Favourites changes and the watch history go through an outbox kept on the TV (`PendingChange` in `Stores`). A change is kept first, then sent; without internet it stays done on screen (the lists from Cinemana get the waiting changes applied on top) and is sent in order when the connection comes back (a network callback), when the app starts, and again in a while (up to every 10 minutes). Cinemana refusing a change undoes it as before. Resume points were already saved every 10 seconds and on pause or exit.
- Films can be marked as watched or not watched with ☰ (or holding OK) on their poster; this TV's record decides, as for episodes.
- Home's Recently watched: ☰ (or holding OK) on a card offers "Remove from Recently watched". It only takes the title off that row (kept in `Stores.recentHidden`, with when): nothing is marked as not watched, History keeps it, and it comes back once it's watched on this TV again. "Because you watched" follows the row as shown. Rows can add options to their cards' ☰ (`MediaRow(menuExtra)`).
- Continue watching shows each episode's name under its picture ("S2 · E5  ·  name", sliding along on the highlighted card when it's long), looked up with its still (`episodeLook`: Cinemana's own name, else TVmaze's, as on the show's page). How much is left moved onto the picture's corner, so the cards keep their height; a film still says it under the picture.
- A row whose highlighted card is taken out of it (Remove from Continue watching / Recently watched) gives the highlight to the card now in its place (`TvRow`), instead of losing it.
- The quick-options panel hands the highlight straight back to the card before it closes (`PanelFocus.giveBack`), and its rows — like a picker's choices — no longer record themselves as the panel's opener (`OptionRow(opensPanel = false)`). The highlight used to be left without a place for a moment and land on a card of the row above, so Home jumped up a row after "Add to My List". A picker's choice now also returns the highlight to the row that opened it.
- The slow-connection offer goes 2.5 seconds after the video moves again (15 seconds at most).
- Pop-ups never grow taller than the screen: a long body (the update's notes) scrolls with ▲ on the first button and ▼ on the last, with a soft edge where more is hidden; the buttons always show. The update lists every note in full.
- The side menu has no logo: with the menu open its top shows CINEMANA and the account, in a header of the same height (the icons don't move).

## New in 1.31
- Scrolling up and down works as it did in 1.29 again. 1.30's way (grids drawing their own highlight ring and keeping it still while the page slid under it, `GridGlide`, and Home's and a title's rows doing the same through `PageGlide`) put the ring in the wrong place on the TV, so it's gone: grids bring the highlighted card into view themselves again (`GridPivot`, `FromPageTop`), Home and a title's page follow the highlight with `followFocus`, and Settings scrolls as before.
- Typing on your phone is removed (the QR code on the search line and the sign-in page, `PhoneTyping`, and the QR code generator). The phone's page opened, but on some phones nothing it sent reached the TV. The search line's ⌨ key still opens the TV's own keyboard (with voice typing).
- Kept from 1.30: More like this going round both ways, Home rows keeping their place, episode lengths sooner, pictures on the TV without a fade, and the logo only with the menu open.

## New in 1.30
- Scrolling up and down now feels like Home's rows going sideways: the highlight stays where it is and the page slides the next line under it. Grids (Movies, Series, My List, Favourites, History, a collection's or a person's titles, search results) draw the highlight ring themselves (`GridGlide`; the cards only grow): every line comes to rest at the same height (12 % down, the first line at the page's top), the ring stays put while the page slides, and along a line it glides to the next card. Home's rows and a title's sections slide up under the ring the same way (`PageGlide`, given to the rows as `LocalPageGlide`: a row's ring is drawn where the row comes to rest, carries on from the row before without growing in again, and starts from that row's place). The glide keeps its speed when the next press comes before it ends, so holding ▲/▼ slides the page along evenly instead of starting again at every step (or jumping, as Home did while an arrow was held). Settings' long lists keep the highlighted option in the middle (`CenterPivot`, as the side panels).
- A title's page: More like this goes round both ways (`TvRow(bothWays)`: the row starts in the middle of its rounds and moves back to them when it stands still), so ◀ on the title it starts with goes on to the last one; Back there is the page's own.
- Home: a row shows where you left it after you open a title from another row. A page keeps the places of only the rows on screen when it's left, so a row further up came back at its first card, and entering it jumped to the card it remembered. A row's place is now kept with its memory too (`FocusMemory.rowIndex`…), and dropped when Home starts over.
- Episode lengths show sooner: they're looked up while the show's card is highlighted (with its details), the ones already known show as the page opens, and TMDB's seasons are asked all at once (four at a time) instead of one after another.
- Type on your phone works more reliably: the phone sends what's typed with plain page requests (`/t`, `/go`; sign-in still posts its form), each answered with a short OK; the TV keeps answering if a phone drops a connection, closes each connection gently (a sudden close could reach the phone as an error), and the page checks it can reach the TV as it opens ("Connected to the TV"), trying again before it says it can't.
- Pictures already kept on the TV show at once; only pictures coming over the network fade in (`NetworkFade`).
- The side menu's logo only shows while the menu is open (its place is kept, so the icons don't move).

## New in 1.29
- Smoother scrolling up and down, on every page (as smooth as Home's rows going sideways). Every page now moves with Home's soft spring (`Motion.Glide`): the grids (`GridPivot`), the title's page (`CenterPivot`, `KeepClear`), the side panels, and every other list through one shared setting (`GlideInView`, a `BringIntoViewSpec` given to the whole app in `MainActivity`). A list that follows the highlight glides by the distance left (`followFocus`), and holding ▲ / ▼ moves one line every 110 ms (`steadyHold`, `Motion.HELD_STEP_MS`), a pace the page keeps up with.
- Back to the top glides instead of jumping, everywhere. Grids (Movies, Series, My List, Favourites, History, a collection, a person's titles) work out exactly how far the top is and glide there, faster when it's near (`LazyGridState.glideToTop`: 260 ms plus 40 ms a line, at most 600 ms; from more than 8 lines away they first jump to 4 lines away). Home's rows and a title's page glide the same way (`LazyListState.glideToTop`, landing exactly at the top). While they glide, the arrows and OK wait, then the highlight lands on the page's first button.
- A title's page: More like this goes round like Home's rows (after the last title the first comes again), and Back glides it back to its first title.
- Episode cards show how long each episode is (`CardNote`, at the picture's top corner: `52m`, `1h 2m`): Cinemana's own length, else the length of the file played on this TV, else TMDB's runtime for that season (`Backdrops.episodeMinutes`, kept on the TV for 7 days in `lengths/`; a season counts only when 80% of its episodes match).
- A show's page says when the next episode airs on TV (`AiringLine`, from TVmaze's air times: today, tomorrow, a weekday, else the date; up to 120 days ahead). Since Cinemana often adds an episode later than it airs, an episode that aired in the last 60 days but isn't on Cinemana yet is said so ("Aired on TV …, not on Cinemana yet"). A show still running is checked again after 20 hours.
- Player: a sleep timer (More → Sleep timer: 15 / 30 / 45 / 60 / 90 minutes, or at the end of this episode / title). A moon sign shows the minutes left; when it's time, the sound fades out over 3 s, then the video pauses (at the end of a title it simply stops there, no next episode).
- Player: when the connection can't keep up (3 stops within 2 minutes, not counting the moment after a skip, or one stop longer than 8 s), one button offers the next lower quality ("Slow connection? Switch to 480p"); it goes away by itself after 15 s and is offered once per title.
- Player: subtitle timing (Subtitle style → Timing): ◀ ▶ shows the subtitles 0.5 s earlier or later each press, up to a minute either way. The app reads the subtitle file itself (`SubtitleLines`: .srt and .vtt) and shows each line at the moved time; choosing another subtitle starts from the file's own timing again.
- Mark as watched, beyond one episode: ☰ (or holding OK) on an episode can mark the episode, its whole season, or the whole series (all its episodes) as watched or not watched, in one change (`Stores.markEpisodes`); the episode after them comes up next in Continue watching, and the episodes are added to Cinemana's history (`logWatchedAll`). A show's poster has "Mark the whole series as watched" in its ☰ options too.
- Dubbed titles: a DUBBED badge on posters when Cinemana's title says it's dubbed (مدبلج), or when the audio is Arabic but TMDB says the title's original language isn't (known once its sharp poster has been looked up). Movies and Series have an Audio filter: All / Arabic (dubbed and Arabic titles), asked of Cinemana (`langNb=9`) and checked on the TV, loading pages until 12 titles are found (at most 8 pages).
- Type on your phone: the search line has a phone key, and the sign-in page a "Sign in with your phone" button. They show a QR code: scanned with the phone (on the same Wi-Fi as the TV), it opens a small page from the TV itself (`PhoneLink`: a random address that only works while the code is on screen; nothing leaves the home network). What's typed in the search box there shows on the TV as it's typed, and its Search key searches; signing in there signs the TV in and says on the phone how it went. QR codes are drawn with Nayuki's QR Code generator (MIT, in `io.nayuki.qrcodegen`).
- Search: a long search shows its newest letters (faded where it's cut off) instead of ending with "…" (the typed line is shorter with the phone key).
- Continue watching on the TV's own home screen ("Play Next" on Android TV, "Continue watching" on Google TV; Android 8 and later, not Fire TV, which doesn't let apps add to its home screen). The same titles as Home's row, one card per title (an episode or movie under way for at least 2 minutes, the next episode, or a new one), at most 10. The row catches up when the app is left (only the cards that changed), choosing a card opens the title and plays on from where it was left (`cinematv://play`, Back returns to the title's page), and a card removed there stays away until that title is watched again (`WatchNext`, `WatchNextRemoved`).

## New in 1.28
- The trailer page, reworked (`TrailerScreen`): the player's own controls instead of YouTube's (whose few buttons and "More videos" couldn't be reached with the remote). YouTube doesn't let anything be drawn over its player, so the controls never cover the trailer: while they show, the trailer goes on playing in a smaller frame above them (rounded, at the top, scaled as a whole so YouTube's player keeps its size and picture), and it grows back to the whole screen 4 s after the last key. They show while the trailer loads (the title, `Trailer`, the timeline and ⟲10 / Play / 10⟳, the Play button ringed; the trailer takes the whole screen a moment after it starts), after any key (▲ ▼ bring them with the highlight on Play; ◀ ▶ land on the timeline, where they skip, holding goes faster; OK also pauses, as in the player), and they stay while it's paused. ▲ from the timeline or Back hides them while it plays; Back otherwise closes the page, which also closes by itself when the trailer ends. YouTube's own buttons are off (`controls=0`), and a paused YouTube trailer isn't shown at all: its frame shows the title's sharp picture (else the video's own picture from YouTube) with a pause sign, so YouTube's paused screen with its links never appears; playing again, the player comes back as soon as it moves. Cinemana's own copy of a trailer plays the same way (drawn on a `TextureView`, so it shrinks and grows with the frame; its paused picture stays).
- Grid pages (Movies, Series, My List, Favourites, History, a collection's titles): coming back up, the page returns exactly to where it started, with its title whole. The grid parks what it brings into view a little way down from its top (`GridPivot`), which for the filter buttons and the first row of cards was a little higher than where they start, so the title stayed cut off and nothing further up could be reached to show it. Now the header and the first row ask the grid for the page itself, from its top (`FromPageTop`, a `BringIntoViewResponder`): the grid glides right back to the top and eases out exactly there.
- One design system, everywhere (an alignment pass over every page). The timings and sizes live in the theme now (`Motion`: the highlight's 140 ms fade, 90 ms for the search keys, 220 / 160 ms for pages, panels, pop-ups and messages coming and going, one soft spring for whatever grows: 5% for cards and buttons, 10% for round ones; also `Ui.Ring` / `RingGap`, `Ui.PanelDim`, `C.Error`). Buttons, chips, the side menu, search suggestions and tabs, Settings' categories and arrows, and the player's round buttons fade their highlight in like the option rows (they used to switch at once) and grow with the cards' spring. Every side panel comes and goes the same way (`PanelLayer`, shared by the pickers and the quick options); in Arabic, where panels sit on the left, they now slide in from the left (a slide is measured on the screen, never mirrored). Home's banner and a title's page swap their full and compact headers alike (`headerSwap`). Corners come from the theme (the side menu, Settings' rows, the search keys; placeholders have the cards' corners). The same icon for the same thing: a bookmark for My List (as in the side menu and the quick options), a heart for Favourites (`In Favourites` once added, like `In My List`), the filled info sign for More info, the player's check on WATCHED. One separator (`Labels.SEP`) and one way to write a length (`52m`, `1h 52m`; Arabic `52 د`, `1 س 52 د`) on the banner, a title's page, episodes, Continue watching, History, a person's page, Settings and the player. A person's page loads like the grid pages (the name heads it at once, placeholders where the titles go, the usual empty message), and the grid placeholders stand exactly where the cards' titles will be. The trailer's controls have the player's spacing. Texts no longer used are gone.

## New in 1.27
- Trailers, played inside the app: a title's page has a Trailer button (after Play) whenever a trailer is known. Cinemana's own trailer comes first (the title's `trailer` field: a video file on Cinemana's servers is played with the app's player; a YouTube link or id joins the YouTube list), then the trailers and teasers TMDB lists on YouTube (`/videos`, with the details asked along to know the title's own language: English and Arabic first, else that language). Trailers before teasers, official ones first, Arabic first for an Arabic title or with the app in Arabic (else English), the newest first, up to 6. What TMDB said is kept on the TV for two weeks ("none" for two days, `trailers.json`), so the button is there as the page opens; one found later slides in.
- The trailer page (`TrailerScreen`): YouTube's own player, full screen, embedded the way YouTube asks of apps (YouTube's rules for embedded players): a WebView page whose address is the app's id, so YouTube gets it with every request as the `Referer`; nothing of the app's is drawn over the player (YouTube shows its own loading sign, title and timeline; related videos only from the same channel). The remote works as in the player: OK pauses, ◀ ▶ skip 10 s (holding goes faster), Back returns to the title's page with the highlight on Trailer, and the page closes by itself when the trailer ends. The app asks the page how playback goes a few times a second (no bridge from the page into the app). A video YouTube won't let other apps show, or that doesn't start within 15 s, gives way to the next one; when none can be played here (or the TV has no working WebView), the YouTube app opens instead, and Back from it returns to the title. Cinemana's own copy plays with the app's player and its signs (loading ring, title and timeline at the bottom, dimmed while paused, the same play/pause and skip feedback).
- A title's page: the buttons' row slides along when there are more buttons than fit (all stay reachable; the row only moves when the highlighted button would come closer than the page's edge to the side of the screen, `KeepClear`).
- Grids (Movies, Series, History, My List, Favourites, search results, a person's titles, collections): a highlighted card is never cut off any more. A grid scrolls only when the highlighted card isn't fully on screen, and that used to mean only its picture (the part that asks to be brought into view): a card on the top row could sit right at the screen's edge, losing the top of its ring as it grew, and one on the bottom row could keep its title below the screen. "Fully on screen" now counts 24 dp above the picture (its growth, the ring, and the sliver many TVs hide at the screen's edge) and 88 dp below it (up to three lines of title and episode); any other card is brought near the top as before (`GridPivot`). A grid without a header also starts a little lower (24 dp), and search results 16 dp.

## New in 1.26
- Rows: the highlighted poster really sits inside the highlight now, and the poster before it is fully hidden (1.25 didn't fix it). The real cause: when a card asks to be brought into view, the toolkit takes its size before growing but its corner after growing (`localRectOf` = the card's own rect moved to the grown card's top-left), so every highlighted card was placed half its growth too far in, whichever point of it the row placed. The card now grows inside its own layout step (`tvFocusable`: the focus and click part sits outside the scaled layer, behind a plain `layout` step), so rows, pages and grids see every card at its normal size and place.
- Back on the first poster met again by going round takes you back to the real first poster (the row glides back over the round), not to the top of Home.
- Home chosen again in the side menu while you're on Home: Home starts over. It loads everything fresh (the rows as Cinemana has them now, holding only their first titles again), every row goes back to its first poster (gliding back if it's on screen: `LocalRowsRestart`), and the page glides back up to the banner, open on its first title, with the highlight on Play. Coming back from a title never counts as starting over (the counts are kept with the page's place).

## New in 1.25
- Rows: the highlighted poster now sits exactly inside the highlight, and the poster before it is fully hidden. A highlighted card is drawn 5 % bigger and the toolkit measures it at that size, so placing its edge at the row's start left every card after the first a few dp too far in (off the ring, with a sliver of the card before it and the end of its title showing). The row now places the card's middle (`PinToStart`), which doesn't move as the card grows.
- Rows that go round no longer pile up copies of their cards. The row still holds its cards in rounds (so the first card simply comes after the last), but once it stands still on a card of a later round it moves back to the same card of the first round: the cards keep their keys (the list keeps them in place by key), so nothing changes on screen. ◀ and Back then only ever go back to the real first card (at most one round), and ◀ from it opens the side menu. The first card reached by going round stays one round in, so ◀ still steps back to the last card; Back on it goes up the page like on any first card. Back from far along a long row jumps to a few cards from the start, then glides.
- Recently watched really follows the next episode now (fixed): it shows the same episode as Continue watching's card for that show (a new episode or season first, else the latest one under way or up next). It used to look only at the show's very latest saved position, which is usually the finished episode itself, saved again after its "up next" was made, so House showed its season 1 poster with S2 · E1 up next.
- Search: the TV keyboard key opens the TV's keyboard (fixed). The text field that takes the typed line's place reported "not highlighted" once as it appeared, and that was taken as leaving it, so it closed straight away; it now only closes once it has had the highlight, and asks for the keyboard as soon as it has it.

## New in 1.24
- Rows with a fixed highlight, as on Prime Video (`TvRow`, used by every row on Home and on show pages): the highlighted card sits at the row's start and the cards slide into it (`PinToStart`, a `BringIntoViewSpec` that brings the focused card to the row's start instead of just into view). The row draws the ring itself at that spot, so it stays put while the posters glide under it (`LocalRowRing` tells the cards not to draw their own; they still grow). Cards that slid past it are hidden just before it. At the end of a row that can't slide any further, and in a row whose cards all fit on the screen, the ring itself glides on over the last cards. Holding ◀ / ▶ moves one card every 110 ms, a pace the sliding row keeps up with.
- Home rows go round smoothly: after the last card the first one comes again, as if the row carried on (the row holds its cards in repeated rounds, each card in a later round with a key of its own), instead of the highlight jumping back to the start. Only rows that don't fit on the screen go round. Replaces `wrapAround` / `rowPlace`.
- No more "See all": a Home row loads the rest of its category as the highlight nears its end (`HomeViewModel.loadMore`, `repo.rowPage`: the official app's `videoListPagination`, 12 a page from page 0, a collection's titles for rows that are one; pages that only repeat titles the row has are skipped, up to three at a time). It goes round only once the category is complete. A failed page is tried again after 8 s (▶ at the very end asks again), and after three failures in a row the row makes do with what it has; a row keeps what it loaded unless its own titles change when Home refreshes. Collections still open their page.
- Back inside a Home row slides the row back to its first card and puts the highlight on it; the next ◀ (▶ in Arabic) opens the side menu, and Back on the first card goes up to the banner as before. The side menu brings you back to that first card. Rows on a show page (episodes, cast, More like this) slide the same way but don't go round, and Back still closes the page.
- Search, simpler like Prime Video's: what you typed on one plain line; a narrow keyboard below it with a–z then 1–0 six to a row, just the characters (only the highlighted key gets a shape), and one row with space, delete (hold OK to clear) and Clear. Arabic has its own letters in the same style (the 28 letters, ء ة ى أ, then 1–0, read right to left). ع / EN and the TV's own keyboard sit at the end of the typed line. Suggestions are one row of chips above the results: the word you typed first, then your earlier searches and completions (nothing typed: your recent searches). The results fill the rest of the screen under a small All / Movies / Series heading with the counts. ◀ from the keyboard's first column opens the side menu, ▶ from its last goes on to the suggestions and results, and ◀ (or Back) from them returns to the key used last.
- Search matches titles without their punctuation, since the keyboard has none: "spider man" and "spiderman" find "Spider-Man", "greys" finds "Grey's Anatomy" (`plainForSearch`).
- Recently watched follows the next episode: when the episode watched last was finished and the next one is waiting (UP NEXT in Continue watching), the card shows that episode's season poster and "Up next: S2 · E1", since opening the show goes on with it. Only an "up next" newer than the episode watched last and after it counts.
- Fixed: pop-ups couldn't be used (the update pop-up at start and from Settings → Check for updates): the highlight stayed on the page behind and the arrows moved it there. The cause in Settings: a page's ▲ / ▼ stop (`verticalStop`) also refused the app's own focus moves ("Enter"), so a pop-up could never take the highlight from a Settings page; it now only stops arrow presses. Pop-ups also hold the highlight in every case now (`AppDialog`: it takes it as soon as its buttons exist and back whenever it loses it, it can't be left with the arrows, and a key pressed while the highlight is elsewhere only brings it back: `OpenDialogs.reclaim()`). While an update downloads, the pop-up keeps a Stop download button, so the highlight never sits on the page behind.
- Rows and the side menu tell your own moves from the app's by the move's direction ("Enter" for the app's own requests) instead of the time since the last key press (`enterRemembered`).

## New in 1.23
- Poster titles on up to two lines (`CardTextBlock`): a title shows in full without highlighting its card. The room for two lines is always kept, so every card of a row is the same height and a row never grows while you scroll along it; the rating stays at the end of the first line (`alignByBaseline`), never over the artwork. Collections cards too. Wide cards (Continue watching, episodes) and cast keep one line that slides when highlighted.
- Posters load faster:
  - Sharp posters at the size a card needs (`Backdrops.cardPoster`: TMDB `w342`, or `w500` on very dense screens) instead of `w780`: about a quarter of the download, as sharp on a card.
  - Got ready ahead of time (`PosterWarmer`): when Home's rows arrive (first cards of every row first), when a row or a grid page is shown, and for the first search results, the titles' sharp posters are looked up on TMDB and downloaded at card size in the background, newest request first, two at a time, in a download lane of their own (`Network.aheadHttp`) so what's on screen always loads first. Paused while a video plays. Lookups made ahead take turns at their own gate, and one lookup per poster is shared by a card and the warmer.
  - The saved list of sharp posters is read before Home shows its cards (`loadPosters` now waits for the read): cards no longer start with Cinemana's poster at app start just because the list wasn't read yet.
  - No late swaps: a sharp poster found after its card appeared only replaces Cinemana's if it's ready within 1.2 s (or Cinemana's isn't there yet); next time the card shows, it's the sharp one from the start.
  - Big background pictures (full-size, often 4K) have their own loader (`CinemaApp.bigPictures`): own download queue (`Network.bigPicturesHttp`), own memory and own 300 MB on the TV (`images-big`). Before, they shared everything with the posters: posters waited behind them for a connection and were pushed out of the TV's copies, so they downloaded again on the next start.
- The first start after updating downloads the posters once at the new size (in the background).

## New in 1.22
- Settings → Subscriptions: the series this account subscribed to (`get_subscriptions`, as the official app's Profile → Subscriptions), with a switch each: OK unsubscribes (`remove_subscriptions/`) or subscribes again. The last list shows at once while a fresh one loads; a series switched off stays listed until you leave the page, so a slip is undone with one more press. The change finishes even if you leave the page straight away, and the show page's Subscribe button follows it. Not signed in: a Sign in button. What the app knew about one account's subscriptions is dropped when another account signs in.
- Home rows go round: ▶ on the last card of a row (or its "See all") brings the highlight back to the row's first card (◀ in Arabic). Only a fresh press does: holding ▶ along a row still stops at its end, so a fast run never loops round (`wrapAround`, `rowPlace`). Rows on other pages are unchanged.
- Holding ▲ / ▼ on Home: the rows follow the highlight. Each row change used to start a new smooth scroll, and the next repeated press cancelled it before it moved, so the list stood still while the highlight (and the title at the top) raced on below the screen. Now a single press still glides; while the key is held the list goes straight to the row (`followFocus`, `KeyLog.holding()`), one row every 110 ms so the rows keep up on a TV stick and nothing carries on after you let go. Rows that appear while you hold skip their fade-in ripple. The show page's lower sections follow the same rule.
- Card titles too long for the card (often Arabic ones) slide along while the card is highlighted until their end shows, rest, and slide back (`CardTitleText`): posters, wide cards, collections and cast. The slide starts and moves in the title's own reading direction (an Arabic title from its right edge), in the English or Arabic layout, and only moves the drawing (no new layout per frame). Other cards keep "…".
- The WATCHED badge on episode cards draws the same Material check icon as the "In My List" button instead of a ✓ character (`CardBadge(icon = …)`).

## New in 1.21
- Remote (D-pad) polish: ▲ on the top option of a Settings page stays there (it used to jump back to the categories, like ◀), and ▼ on the last one no longer jumps into the category list. On every page ▲ / ▼ never leave the page for the side menu (`verticalStop`, the page group's `exit`); the side menu opens only with ◀ (▶ in Arabic). ▶ on the last card of a row, the last button of the banner or of a show page, or the very last card of a grid stays there instead of jumping to some card of another row (`enterRemembered` / `endStop`: the row's `exit` toward its end is cancelled). Search results keep ▲ ▼ inside them.
- From the official app: Home's "Recently added" (`newlyVideosItems`, after the first two rows) and "Collections" (`collectionsId`, the franchises: each card shows the collection's poster, name and number of titles; OK opens its titles, `groupPage("collection:<id>")` → `getCollection`). Both can be moved or hidden in Settings → Home rows like any other row.
- Subscribe / Subscribed on a series' page (signed in): Cinemana's own subscriptions (`get_subscriptions`, `add_subscriptions/`, `remove_subscriptions/`), used by the official app to announce new episodes.
- Watched episodes per show straight from Cinemana (`highlightEpisode/`, what the official app marks on its show page): the show page and the player's Episodes panel know every episode watched on any device, however long ago (the History list only reaches the newest entries). Cached 2 minutes per show; this TV's own record still decides first (`WatchedRule`).
- The player asks Android for audio focus: the voice assistant pauses the video (it goes on after), notifications play quietly over it.
- Fixed (1.20): error pages showed "Something went wrong" for the app's own messages, e.g. a wrong password at sign-in; they show the real message again. Sign-in messages are translated and no longer mention a "Phone / Google" option that the TV doesn't have.
- Robustness: a damaged settings file (a TV unplugged while saving) starts over empty instead of stopping the app (`ReplaceFileCorruptionHandler`); the in-memory caches of title details, episode lists and "More like this" keep only the most recent entries (`BoundedCache`), so a TV left on for days doesn't fill its memory; the background "get the next page ready" list is used under a lock (it was touched from two threads).

## New in 1.20
- Fixed: an episode could be saved as finished (and the next one put "up next", and the episode sent to the Cinemana history) when it had only just been opened. Moving on to another episode (autoplay, Next episode, the Episodes panel) set the new episode's details at once, but its file only replaced the old one after the subtitles downloaded; meanwhile the old file, at its credits, was read as the new episode. Now the previous file stops at once (`stop()` + `clearMediaItems()`), every file carries its title's id (`MediaItem.mediaId`), and nothing is saved, marked finished or logged unless the file playing is the current title's and has started (`playingCurrent()`). A file that ends long before its length (cut short) isn't counted as watched and doesn't autoplay the next one.
- Fixed: "Intro skipped" in the middle of an episode. Cinemana sends two lists: `introSkipping` (the intro, sometimes also the end credits: what the official app's Skip intro uses) and `skippingDurations`, the scenes it marks as unsuitable for families (the official app 5.3.4 skips those only with "Skip inappropriate scenes", off by default: `ParentalSkipHandler`). The app read both as intros, so a family-marked scene in the middle of an episode was skipped as "the intro" (once per viewing, which is why going back didn't repeat it). Now intros come only from `introSkipping` (`Video.introScenes`) and the family list is `Video.markedScenes`. Auto-skip also acts only as playback reaches an intro (a resume or a seek into the middle of one gets the Skip intro button, with auto-skip on too), never jumps more than 3 minutes or to an intro after the first quarter, and one skip never sets off another.
- New: Skip inappropriate scenes (Settings → Playback, and the player's More panel on titles that have such scenes). Off unless you turn it on, as in the official app; a short "Scene skipped" says when it acts.
- Up next appears when the end credits start, when Cinemana marks them (an `introSkipping` range starting in the last fifth and running to the end); the episode counts as watched from there (else at 93%, as before).
- Playback after a dropped connection: the same file is tried again at the same spot (2 s, 4 s … up to 10 s apart, about a minute), then a plain message with Retry. It used to turn the subtitles off, then lower the quality. Only a subtitle the player has to fetch itself (its download failed earlier) is dropped first. Messages say what went wrong in plain words, in Arabic too, on the player and on every page.
- Faster start: a title's details and its files are fetched together; the video has its own download queue (`Network.videoHttp`), so pictures loading in the background never hold it up.
- Fixed: the first title of each viewing was saved with session 0 (two fields declared after `init`), so "finished stays finished for the rest of the viewing" didn't protect it.
- Fixed: opening an "Up next" card from Continue watching (or the banner's Play on a series) passed that episode to the show page as "the last one watched", so the page pointed at the one after it. Now the show page picks exactly the episode Continue watching shows (the latest under way or "up next" on this TV), then the one after the furthest watched.
- New: ☰ / hold OK on an episode (show page) → Mark as watched / Mark as not watched. Not watched leaves this TV's own record (it decides over the Cinemana history; `WatchedRule` now also reads "up next" records that carry a length), and if Continue watching already points at a later episode of the show, it points back at this one. Watched also makes the next episode "up next" when this one was the show's current one.
- The same card logic everywhere: the ▶ shows on the highlighted card whenever OK plays it (Continue watching and episodes, started or not); the bar shows how much was watched; badges say UP NEXT / NEW EPISODE / ✓ WATCHED (the show page no longer adds CONTINUE WATCHING — the bar and "m left" say it, as on Home).
- One way to write things (`ui/Labels.kt`): episodes "S2 · E5" (specials "SP · E5") on cards, buttons, the show page and the player; "18m left", "52 min", "★ 8.6", "Season 2"; History's lines read like the Continue watching cards.
- Alignment: the show page's episode row uses the same spacing as every other row; its loading placeholder starts where the page starts (no jump).
- Smoother: pictures download 8 at a time per server (was 5); Home's background pre-download fetches the poster each card will really show (the sharp one when known).
- Cleanup: unused imports and functions removed, saved-position code shared in one place (`Stores.parseProgress/putProgress`, `PlayerViewModel.progressEntry`), the deprecated list icon replaced.

## New in 1.19
- A copy whose name says it's dubbed ("DUBBED", "مدبلج", "دبلجة") counts as an Arabic version too, even when Cinemana gives it the original's language number.

## New in 1.18
- Arabic-dubbed copies recognised by Cinemana's language field (`language_lighttigerNb`: 9 = Arabic, 7 = English; `Video.isArabicAudio`). A dubbed copy often has the same English name as the original (Coco, The Lion King, WALL·E), so 1.17's "named only in Arabic" missed it; now it gets TMDB's Arabic poster, or else Cinemana's own, like the other Arabic versions.

## New in 1.17
- Arabic versions: Cinemana lists a title's Arabic (dubbed) version as a title of its own, named only in Arabic (Arabic films and shows come the same way). Its card now shows TMDB's Arabic poster (best rated, `include_image_language=ar`), or else Cinemana's own poster — never the English one. Kept under `<id>:ar` (also "none", so it isn't asked again every start).
- Poster cards: the rating moved from the artwork to the title line (gold, at the end), so it never covers the poster's own title.
- Highlight: poster and wide cards get a thin ring just outside the picture, with a small gap (`tvFocusable(ringOutside = true)`), instead of a border drawn over its edges; they lift a little less (1.05) so the ring fits within the rows' and grids' padding (search grid top padding 12 dp); a little more space under the picture.

## New in 1.16
- Background order, fixed: 1.15 preferred pictures already on the TV for the first one, so after short visits a title kept swapping between the same two. Now each visit plans the next visit's first picture at random (not one of the latest first pictures: about half of them, at most 4), and fetches it quietly 2.5 s into the visit so it appears at once; the rest come shuffled. Kept per title in `backdrops2/_first2.json`.
- Pictures fetched ahead (next visit's first, the next one in turn) are fetched at screen size: the files can be 4K, and decoding them whole was heavy for small TV sticks.
- Sharp posters for series: a series usually comes in lists as one of its episodes (its newest), and those cards were skipped. Now all of a show's posters come in one TMDB answer (`/tv/{id}`: the show's and each season's, w780), kept under the show's id. An episode's card shows its season's poster (the show's when TMDB has none for that season); Settings → Pictures → "Season posters" off = always the show's. An episode's own IMDb id is followed to its show; when the episode's details find nothing, the show's page on Cinemana is asked.
- Home background: an episode stands for its show (looked up and kept once per show, not per episode).
- TMDB search by name (titles without an IMDb id): same name ignoring punctuation, and a year that fits (a show's first year can be earlier than Cinemana's year; a movie's can be a year off), closest year first. Titles not found before are asked again.

## New in 1.15
- Background pictures: only a title's own background pictures (TVmaze's and TMDB's), never padded with episode stills however few there are; picked by size, sharpest first (TMDB at its original size, TVmaze's original files, nothing under 1280 px wide; TMDB pictures with writing on them only when there are no others), up to 10. Old copies (`backdrops/`, smaller sizes) are dropped; a result missing one of the two sources (no key, offline) is asked again on the next visit instead of being kept for two weeks, and nothing is remembered when neither could be asked.
- Every visit shows a title's pictures in a new order, never starting with the picture it started with last time (remembered on the TV, `_first.json`); a picture already downloaded is preferred for the first one so it appears at once. With "one picture", the next one is fetched quietly so the next visit can start with it.
- Sharp posters at w780; for cards without an IMDb id the other kind (show/movie) is tried by name too.
- Settings → Pictures → "TMDB pictures": checks TMDB on the TV (key in this build, key accepted, server reachable, pictures downloadable) and says which part fails; OK checks again.

## New in 1.14
- Sharp backgrounds for movies too: TMDB pictures (found by IMDb id, else by English title + year), up to 8 per title, best rated and without writing first, at 1280 px; for shows they join TVmaze's (TVmaze's main picture first). Kept on the TV for two weeks (`Backdrops`), looked up while a card is highlighted, and taking turns like the show pictures. Cinemana's own picture is only used when a title has none.
- The TMDB key comes from the repository secret `TMDB_API_KEY` (passed to the build in `.github/workflows/build.yml`, written into `BuildConfig`, never into the code). Without it TMDB is skipped. Either the short API key or the long read-access token works.
- Sharp posters on the cards: TMDB posters (w500), looked up for cards you rest on (found by IMDb id, else title + year), kept a month in one small file; while one is being looked up Cinemana's poster shows and the sharp one fades in over it; once known it's the card's picture.
- Settings → Pictures (`PictureSettings`): sharp backgrounds on/off, change background pictures (several taking turns / one), change every 5–60 s (◀ ▶), sharp posters on/off.
- Settings → About: credits for TMDB (required notice and wordmark) and TVmaze.

## New in 1.13
- Show page: with several seasons in the one episode row, each card's number includes its season ("S3 E1", "SP E1" for specials).
- Show backgrounds (`ShowBackdrop`): up to 8 full-size pictures per show (TVmaze backgrounds, plus a few episode stills for shows with few) take turns every 9 s with a slow fade, each loaded before it fades in; Cinemana's small picture is only shown for a show whose sharp pictures aren't known yet, and never again once they are (they're kept on the TV). Movies keep Cinemana's picture.

## New in 1.12
- Show page: every season's episodes sit in one row, so ▶ past a season's last episode simply continues into the next season (nothing is swapped under the highlight, so the page no longer jumps); the season named above the row and the season tab follow the highlighted episode; choosing a season tab slides the row to that season's first episode.
- Sharper backgrounds for shows: the full-size background picture from TVmaze (looked up with the episode names, kept a week) fades in over Cinemana's small one on the show page and the Home banner (`HdBackdrop`); the small one stays if there is none.

## New in 1.11
- Home: the small header above the rows shows the highlighted card's title at once (only the big background picture waits), so moving down from the banner no longer flashes the previous title.
- Choosing a page from the side menu: the request names the page (`PageEntry.request(section)`, `LocalSection`), so the page fading out no longer pulls the highlight back (Settings no longer flickers on "Account"); poster pages wait up to 3 s for their first poster before the top of the page is offered; "where you were" (`FocusMemories.page`) only remembers places you moved to with the arrows, never one the app chose.
- ◀ (▶ in Arabic), away from a side panel, closes it like Back: ☰ quick options, Sort / Genre / Show pickers, the player's Subtitles, Quality, More, Speed and Audio panels (Subtitle style and Episodes keep ◀ ▶ for their values / seasons).
- Show page: episodes first with the season named above them, season tabs under the episodes; ▶ on a season's last episode goes to the next season's first (◀ on the first goes back to the previous season's last), the tab follows; sections are as tall as their content (Home's row gap), the highlighted one still slides to the top.
- Search: the keyboard's shortcut to the tabs only applies while the tabs are on screen (`SafeRequester`).

## New in 1.10
- Crash fix: the toolkit's experimental `focusRestorer` is gone from every row and page. It could fall back to an item that was no longer on screen (a row reopening scrolled, after closing a title), which closes the app. Rows, the show page's seasons / episodes / cast, the search keyboard and the side menu now use `FocusMemory`: it remembers the last item but only ever points at items attached to the screen (tracked by the item's own modifier node), and redirects only arrow-key moves, never the app's own focus requests.
- Side menu: choosing a page never redirects its first item (Settings opens on its first category, not Sign out); choosing the page you're on returns to where you were; a loading page receives the highlight as soon as it has something (up to 15 s) unless you reopen the menu; ▶ or Back out of the menu returns to the last item (`FocusMemories.page`), else the page's top; nothing imitates a key press any more.
- Settings: Right from a category only moves to the options when the first option exists (`SafeRequester`).
- Continue watching: a few seconds of an "Up next" episode no longer replace its placeholder.
- Player: with the controls hidden, the first ◀ / ▶ only shows the timeline; pressing again or holding moves through it.
- Home: Continue watching cards show the episode's TVmaze still.
- Episode names / stills load faster: started while a show's card is highlighted and alongside the show page's own episode list, shows looked up side by side (no global lock), the IMDb redirect read instead of followed, the TVmaze number kept, an old copy shown at once and refreshed in the background.
- Crash report: if the app ever closes on an error, the next start shows "Cinemana closed unexpectedly" with the error and where it happened (`CrashReport`).

## New in 1.9
- Side menu hand-over: choosing a section no longer presses "right" for you (that sent Settings straight to Sign out and pulled the highlight out of a menu you had just reopened). Each page takes the highlight itself; a page with nothing of its own gets it at its top (`RailController.page`); nothing moves once the page has it or you reopen the menu. The page area remembers its last highlighted item (`focusRestorer`), so ▶ or Back from the menu returns exactly there.
- Search: ◀ (▶ in Arabic) from the tabs or results always goes back to the keyboard key you last used (exit redirect + `focusRestorer` on the keyboard), never past it to the side menu.
- Episodes panel: the name gets the row's full text width and up to two lines (all of it on the highlighted row), with "E18 · 43 min" on the line under it; show-page episode cards scroll a long name while highlighted.
- Skip intro: only intro ranges that make sense are used (inside the video, 5 s – 6 min long, starting in its first 40 %; millisecond values converted; Cinemana's "start/end" arrays also read as two segments), and only once the video is playing at its position, so a resumed episode no longer shows "Skip intro" mid-episode or near the end.
- Episode pictures: TVmaze stills where the numbering matches (`EpisodeExtras`), else Cinemana's own picture unless it's shared with other episodes or is the show's own, else the numbered tile; a failed picture falls back to the tile.

## New in 1.8
- Episode names: looked up on TVmaze through the show's IMDb id (or by name when the year agrees), used only where the season / episode numbering lines up (season by season, or in order for a show Cinemana lists as one long season); kept on the TV for a week (`EpisodeTitles`). Shown on the show page, in the Episodes panel, under the player title and in "Up next".
- Search: results ranked by how well the title matches (whole title → start → start of a word → anywhere), then by popularity; loosely related server results are left out while real matches exist; titles already known on the TV are searched instantly; short searches also read the next pages of the server's list; "Keep typing" for one letter; suggestions only from real matches (best known first, no accented transliterations, at most 5).
- Search keyboard: Arabic uses the same 8 columns as English (28 letters + ء ة ى أ); every letter and digit row wraps both ways; ▶ from the bottom row (◀ in Arabic) goes to the tabs; tabs keep a fixed width.
- Side menu: entering it lands straight on the current section (no other item lights up); choosing a section closes it and puts the highlight on the page's first card.
- Player: after a panel the highlight returns for real (the last-highlighted button is no longer mistaken for the current one); if the screen itself holds the highlight while the controls show, the first press moves it to the buttons; button labels have room for letters below the line and follow the TV's text size.

## New in 1.7
- Search: All / Movies / Series tabs above the results (with counts, instant), search-engine style completions with your own recent searches first (the completed part in bold), Arabic keyboard in alphabetical order read right to left with the extra letter forms on their own row, every letter row wraps both ways, ▶ from the digits row goes to the tabs.
- Side menu opens only when you press ◀ into it (▶ in Arabic); a highlight that lands there by accident is handed back to the page. Back never opens it: Home rows → banner → "Exit Cinemana?"; other pages: panel → top → Home.
- My List / Favourites: one live copy shared by every screen (`listFlow` / `setInList`), so adding or removing shows everywhere at once and is undone if Cinemana refuses; a removed card hands the highlight to its neighbour; quick options always offer the right action.
- Player: every subtitle is attached up front, so switching is instant; quality changes keep the last picture on screen; the highlight returns to the button that opened a panel (with retries while the video reloads) and is rescued if lost; only the last episode picked loads.
- Auto-skip intro is chosen per show (More → "Skip this show's intros"), with "Intro skipped · press ◀ to undo"; Settings → Playback lists those shows.
- Sort / Genre / History filters keep the grid on screen while the new list loads, then jump to the top; the highlight returns to the button.
- Posters: when every picture of a card fails, the title's own page is asked for another; numbered tiles on the show page when episodes share the show's picture.
- Sign-in: token refresh retries without a scope (sessions that signed in with a narrower scope are no longer signed out after an hour), only one refresh when several requests fail together.
- Updates: the dialog shows the release notes, downloads to a temporary file (a broken download is never installed), Back cancels a download, Install continues by itself after allowing "unknown apps", and "Check for updates" says when GitHub can't be reached.
- Performance: saved values are read once and shared (a progress save no longer re-parses everything), Home's banner and collapse animation no longer redraw the rows, episode lists refresh after 20 minutes.

## New in 1.6
- One watched rule (`WatchedRule`): this TV's own record decides (finished = watched, anything less = not), the Cinemana history only for episodes never played here. The history log is sent only after ~2 minutes of real playback. The Episodes panel loads the same history as the show page.
- Focus: every row remembers its last card and starts at the first card on the first visit (`focusRestorer`); the show page's episode row starts at the episode Play points at.
- One Back rule: panel/picker → top of the page → side menu → Home → exit (Settings and Search return to their own menu/keyboard first).
- Search: keyboard + word suggestions / recent searches on the left (rows wrap around on the side away from the results, ⌨ key for the TV keyboard), results grid on the right (Top results, Movies, Series).
- Layout: shared margins (TV safe area 48 × 28 dp), one row-title style, show page aligned to the same margin, grids fill the width at about the Home card size (`PosterCells`), skeletons match.
- Player: settings left / playback centre / Episodes + Next right, top and bottom animate separately with fade-only shadows, one loading ring, controls inside the safe area, numbered tiles when episodes have no pictures of their own.
- Settings → Subtitles: full-width labelled ◀ ▶ rows under a sticky neutral preview strip at TV proportions; Back/Up return to the category list.
- Performance: baseline profile shipped (`baseline-prof.txt`), warm-up at launch, banner waits until you rest on a card, 16-bit posters, panel fades without off-screen layers, lighter shadows and page transitions, Arabic layout from the first frame.
- Clean-up: unused QR sign-in code and the zxing library removed.

## New in 1.5
- Search redesigned: slim search bar (OK opens the TV keyboard, highlighting it doesn't), compact 8-column keyboard with an always-visible digits row and ع / EN, suggestions with posters, Top results / Movies / Series rows, progressive and cached results (no reload when switching type).
- Player: compact bottom controls (timeline with times beside it, seek-time bubble, grouped buttons with a label only on the highlighted one), 60 fps play/pause and seek animations, Episodes panel at a third of the screen with ◀ ▶ season switching and short rows.
- One watched rule everywhere (show page, Episodes panel, History, Home); finished episodes can no longer be overwritten by an older save; "CONTINUE WATCHING" vs "UP NEXT" badges.
- Show page: each lower section fills the view, only the next title peeks in.
- Settings → Subtitles: inline ◀ ▶ values, Reset to default, real-proportion 16:9 preview with a scene from your history.
- Right-to-left: start/end navigation in Settings, mirrored fades, left-to-right episode labels and values.
- Grids use fixed card sizes matching Home; skeletons match the grid; History loads in parallel and is cached on the TV.
- Image fallback for missing posters, no first-card glitch on return, no side-menu flash at launch, Back twice exits.

## New in 1.4
- One design system across the app (shared rows, panels, pop-ups, switches; larger TV-readable text; TV-safe margins).
- Player: Settings-style side panels, live subtitle-style rows (◀ ▶), new Episodes panel, shared pop-ups.
- Search: built-in on-screen keyboard (English / Arabic with ع / EN), live results, recent searches, Arabic-aware matching.
- Quick options with ☰ or holding OK (My List, Favourites, Go to show, Remove from Continue watching).
- Back jumps to the top first; banner Play starts a series directly; Genre / Sort filter bar.
- Fixes: progress bar under the highlight, series shown as "Movie" in the banner, cut-off carousel counter.

## New in 1.3
- Back returns the highlight to the exact poster you opened, on every screen.
- Show pages open instantly (details load while a poster is highlighted) and open on the right episode from History / Recently watched. Play never points at the wrong episode.
- History "All" shows one card per show. Cast shows Director / Actor. Posters without an image show the title.
- Smarter "More like this" (Shabakaty + franchise + director + genre, scored, already-watched removed) and "Because you watched…" rows on Home.
- Home appears instantly from the last saved copy; loading placeholders everywhere; automatic retry on network drops.
- New two-pane Settings with a cleaner Home rows editor and a live subtitle preview.

## New in 1.2
- Collections ("4K …" rows): real titles under every poster, working "See all" on every row.
- Player: focus stays where you are, seeking works while paused, Play/Pause shows your choice (with a
  spinner while loading), one press of OK = pause, "Resume or start over?", "Are you still watching?",
  speed, audio tracks (when a file has several), auto-skip intros (off by default), remembers subtitle
  and quality per show, screen stays on only while playing.
- History: newest first, All / Movies / Series (one card per show), works offline; plays are logged
  reliably. Recently watched on Home shows one card per show.
- New season / new episode alerts at the front of Continue watching.
- Cast & crew with actor pages, "More like this" (Shabakaty's recommendations).
- Home rows: hide / reorder. Arabic interface. Built-in updates from this repo's Releases.

## Remote controls in the player
| Key | Controls hidden | Controls shown |
|---|---|---|
| OK | Play / pause | Press focused button |
| ◀ / ▶ | Seek −/+10 s (hold to go faster) | Move between buttons (seek when the bar is focused) |
| ▲ / ▼ | Show controls | Move between bar and buttons |
| Back | Exit player | Hide controls |

## Build
**Easiest – GitHub Actions:** push this folder to a GitHub repo → *Actions* tab → "Build APK" → download the `CinemanaTV-apk` artifact.

**Android Studio:** open the folder (Ladybug or newer), let Gradle sync, then *Build → Build APK(s)*.

**Command line:** `./gradlew assembleRelease` (JDK 17 + Android SDK 34). APK: `app/build/outputs/apk/release/`.

Every build is signed with the project's own key (`app/cinematv.keystore`), so new versions install
over old ones. Each GitHub build is also published as a Release, which the app's built-in updater
reads (the repository must be public for that). Sideload with
`adb install app-release.apk` or a file manager / "Send Files to TV".

## How it talks to Cinemana
Endpoints were taken from the official Cinemana Android app (v5.3.4):
- Auth: `POST https://account.shabakaty.cc/core/connect/token` (OAuth password grant, client `Cinemana.Mobile.Id`).
- API base: `https://cinemana.shabakaty.cc/api/android/` — `videoGroups`, `banner`, `video/V/2`, `AdvancedSearch`,
  `allVideoInfo/id/{id}`, `videoSeason/id/{id}`, `transcoddedFiles/id/{id}`.
- Lists: `history/`, `addToHistory/`, `removeFromHistory/` with `kind` 1 = watched, 2 = watch later, 3 = favourites,
  plus `user_id` (the account's `sub`). The token goes in the `authorization` header **without** a `Bearer` prefix,
  exactly like the official app.

## Notes
- Cinemana is normally only reachable from supported Iraqi ISPs; the app shows a clear error otherwise.
- This is an unofficial personal-use client and isn't affiliated with Shabakaty / Earthlink.
