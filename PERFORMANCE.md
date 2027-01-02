# Performance record

Only measured numbers go in the tables, each with how and when it was taken. Anything judged from the code is marked
**expected**. No speed, memory or frame measurement has been taken on a TV yet: there is no device in this
environment, and the owner's TV is the only one. Phase 5 (ROADMAP.md) works from the baselines below.

## How things are measured

| What | How | Where it runs |
| --- | --- | --- |
| APK size | the release asset's size (`gh api repos/oudah24/CinemanaTV/releases`) | GitHub |
| What's inside the APK | `unzip -l`: `classes.dex`, fonts (stored or compressed), native libraries, models | here |
| Build and render time | the workflow run's start and end (`gh api …/actions/runs/<id>`) | GitHub |
| Playback on the TV | Playback → Playback details (1.52): video and screen mode, dropped frames, loaded ahead, download speed, time to picture, stops, the TV's Android version | the owner's TV |
| Startup, answering the remote, smoothness, memory, processor, pictures, requests | Settings → About → Performance (1.67, test builds only: next section) | the owner's TV |

### The Performance page (1.67, `perf/`; test builds only)

Three tabs, each made to fit one photo. "Typical" is the middle value; "95 %" is what 95 of 100 stayed within.

| Figure | What it is | Limits |
| --- | --- | --- |
| Cold / warm start | from the process's start (warm: the window's) to the first picture after Home's card has the highlight. Last 8 of each kind kept over restarts | Not counted: signing in, a link from the launcher, a place Android restores, leaving before Home is ready. Android 6: from the app's own first line |
| Coming back | from the return to the app to its first picture | |
| Arrow to picture | from the remote's press as Android dates it to the end of the first frame begun after it; held repeats excluded | An arrow that changes nothing isn't counted (0.7 s without a frame); up to one refresh too long when the app was busy; the TV set's own delay isn't in it |
| Opening a page | from letting go of OK or Back to the page's first frame | Its pictures may come later |
| Slow, missed, 95 %, worst | Android's frame times (`FrameMetrics`), since build 242 the app's own work on a frame only (241 counted the wait for the screen too: its "slow" and "95 %" say nothing). Slow = longer than one refresh; missed = refreshes that passed while the app was busy. "While starting": until Home answers, in no other row. "While moving": within 0.6 s of an arrow | App frames only, not the video's (Playback details has those). Pop-ups aren't counted (windows of their own); nor a window's first frame, nor this page. Android 7 and newer |
| Memory | the app's own (its limit: 192 MB on the Cube) and native, every 5 s; in all and graphics (Android's PSS) once a minute | The Cube doesn't tell graphics memory ("—"; 0 MB in 241), so "in all" is without it. A peak between two looks is missed |
| Clean-ups, processor | the runtime's own counts; processor time while on screen, 100 % = one core | |
| Over the session | a minute each at first; never more than 12 lines (two become one) | |
| Pictures | Coil's listener: from memory, the TV or the internet | |
| Requests | OkHttp's listener, by kind of server; "asked again": the same address over the internet within 10 minutes | Known by a number in memory, never kept; shown by kind only (no title, name or search) |

**Stalls** (since build 246, corrected in 247; every figure above is counted as before): a stall is a frame of 80 ms or more in all
(the Cube's easiest take about 33), its wait for the frame before it left out. The Speed tab lists the 6 longest; the Stalls tab adds
all of them up by moment, and lists what the app's thread was seen doing.

| Column | | |
| --- | --- | --- |
| In all | measured | Android's total, the wait for the screen included: so longer than "Worst" above, which is the app's own work. Without the wait for the frame before (247; 246 counted that time in both) |
| Other work, Making, Placing and drawing, Handing over | measured | Android's parts: the app's thread busy with something else when the frame was due (246's "Waiting"); keys and Compose making what changed; placing, lists making their cards, and writing the drawing down, one figure since Compose does all of it in Android's drawing step; handing it over with new pictures |
| No processor | measured | how long of it the app's thread wanted a processor and none was free (Android's count, every 30 ms); part of the others, not added to them |
| Seen at | **seen**, by samples | what the app's thread was doing when looked at during the stall, by the app's own function nearest to it; a look is taken only after 30 ms busy without a break, at most one in 50 ms. "—": not caught. The release keeps its names (`-dontobfuscate`, checked in 247's file), but a function folded into another by the build shows as that other |
| Graphics | measured, as what's left | the graphics chip and the wait for the screen |
| Page, When | told by the clock | the moment is what came just before: starting; within 3 s of a start; within 1.5 s of a page coming on by Back, or by opening it; within 0.6 s of an arrow; none of these |

"What the app's thread was seen doing" adds the same looks up over the whole session, in stalls or not. A look stops the thread for
a moment (**expected** 1–2 ms), so 247 is a little slower in its busiest moments than without it.

**Pictures**, since 247: those that failed, by why (not there: the server said so; not readable; on the way: the connection); and
how many downloaded ones had been downloaded on this TV before (let go by its room for pictures, or never kept): known by a number in
a file of their own, test builds only, counted from 247 on, so the first days say little.

### The standard test (3 minutes; the same way for every build)

Before: the build installed, opened once and left a minute on Home; then Settings → About → Performance → Reset, and Back to Home.
One press a second (not held) unless it says so.

1. **Rows, 40 s**: from the top row ▼ 10 times, ▲ 10 times; then ▶ 10 times, ◀ 10 times.
2. **Back, 60 s**: on the Featured row's first card: OK, wait 5 s, Back, wait 4 s, ▶. Six titles in all.
3. **Pages, 50 s**: side menu → Movies: ▼ 10, ▲ 10. Side menu → Series: ▼ 10, ▲ 10.
4. **Nothing, 20 s**: side menu → Home, hands off.
5. Settings → About → Performance: photograph Speed and Stalls (the other two when asked; Stage C: Pictures and internet too).

Starts are a test of their own: Reset, then three times force stop and open, three times Back → Exit and open; photograph Speed.
Compare only tests done this way; what was measured before 246 wasn't.

Its own cost: one background thread, whose processor time the page shows ("Of it, this measuring"); the few counts
made on the app's own threads aren't in that figure. **Expected** negligible; the TV's figure is owed. A release has none
of it (`Perf.on` = `DEV_BUILD`, a constant).

## Results

### APK size (release assets, measured)

| Release | Version | Bytes | Why it changed |
| --- | --- | --- | --- |
| v73 | 1.46 | 23,667,466 | toolkit update (Compose 1.10, Media3 1.10.1) |
| v80 | 1.51 | 23,683,846 | |
| v90 | 1.53 | 23,680,592 | signed with two keys |
| v107 | 1.54 | 24,123,274 | IBM Plex Sans Arabic, four weights (≈0.96 MB of fonts, compressed) |
| v138–v157 | 1.57–1.61 | 24,123,173 | the same size each time (16 KB alignment rounds the file) |
| v175 | 1.62 | 29,894,752 | Google Sans and three subtitle fonts, stored uncompressed: 6,165,712 bytes of fonts |
| dev-build 181 | 1.63 (dev) | 29,894,752 | unchanged to the byte: the file rounds up (its `classes.dex` grew 6,872 bytes) |
| v183 | 1.63 | 29,894,752 | the same: the file rounds up (`classes.dex` 7,299,576) |
| dev-build 186 | 1.64 (dev) | 29,927,520 | two 16 KB steps more: the accounts' own files, the migration, the new rules (`classes.dex` 7,350,604, +51,028) |
| dev-build 187 | 1.64 (dev, second review) | 29,927,520 | the same: the file rounds up (`classes.dex` 7,359,584, +8,980) |
| dev-build 188 | 1.64 (dev, last review) | 29,927,520 | the same: the file rounds up (`classes.dex` 7,372,720, +13,136) |
| dev-build 218 | 1.65 (dev, second stage) | 29,960,288 | one 16 KB step more than 1.64's v204 (29,943,904): `classes.dex` 7,427,040, +14,676 on v204's |
| dev-build 220 | 1.65 (dev, after the independent review) | 29,960,288 | the same: the file rounds up (`classes.dex` 7,429,780, +2,740) |
| v226 | 1.65 | 29,960,288 | build 220's code released: one 16 KB step more than 1.64's v204 (`classes.dex` 7,429,768, +17,404 on v204's) |
| v239 | 1.66 | 29,993,056 | build 238's code released: 32,768 more than 1.65's v226 (`classes.dex` 7,479,384, +49,616) |

### Code size (`classes.dex` in the release APK, measured here)

| 1.58 | 1.59 | 1.60 | 1.61 | 1.62 | 1.63 |
| --- | --- | --- | --- | --- | --- |
| 7,267,760 | 7,268,944 | 7,272,516 | 7,273,140 | 7,292,716 | 7,299,576 |

### Tests (measured on GitHub)

| Version | Unit tests | Renders |
| --- | --- | --- |
| 1.48 | 66 | — |
| 1.51 | 71 | — |
| 1.60 | 102 | 39 |
| 1.61 | 106 | 39 |
| 1.62 | 116 | 49 |
| 1.63 (dev 181) | 121 (run here; GitHub's build ran them too) | 74 (63 render tests, with the checks they make) |
| 1.64 (dev 186) | 146 (run here; GitHub's build ran them too) | 75 (64 render tests) |
| 1.64 (dev 187) | 155 (run here; GitHub's build ran them too) | 77 (66 render tests) |
| 1.64 (dev 188) | 170 (run here 7 times; GitHub's build ran them too) | 79 (68 render tests) |
| 1.65 (dev 218, second stage) | 261 (run here; GitHub's build ran them too) | 139 (79 render tests): 138 as approved, 1 new |
| 1.65 (dev 220, after the review) | 264 (run here; GitHub's build ran them too) | 139 (80 render tests): 138 as approved, 1 new |
| 1.65 (dev 224, the owner's TV checks of 25 Dec evening) | 265 (run here; GitHub's build ran them too) | 141 (84 render tests): 138 as approved, 3 new |
| 1.65 (v226, released: build 220's code) | 264 (run here; GitHub's builds 225 and 226 ran them too) | 139 (80 render tests): 138 as approved, 1 new; now the baseline |
| 1.67 (dev 261, asleep) | 372 | as 258's; 114 screen tests |
| 1.67 (dev 258, artwork) | 372 | the same as 254's, 4 new; 113 screen tests |
| 1.67 (dev 254, stabilization) | 357 | 132 as approved, 25 changed or new, each looked into; 8 tests of real screens (artwork, menu, pictures) |
| 1.67 (dev 248, Stage C) | 348 (run here; GitHub's build runs them too) | as 247 |
| 1.67 (dev 247, Stage C) | 346 (run here; GitHub's build ran them too) | 155: 146 as approved, 7 new (the Performance page, Home opened), 2 differ by the live memory figure; and 3 tests of the real picture loader |
| 1.66 (v239, released: build 238's code) | 315 (run here; GitHub's builds 238 and 239 ran them too) | 148: 139 as approved, 9 new; now the baseline |

### Build times (GitHub runs, 24 Dec 2026)

Build APK on `main` (#175, 1.62): 3.7 min; (#183, 1.63): 3.9 min. On `dev` (#172): 3.9 min; #181 (with the test build's release): 4.7 min.
Screens (#54, 49 renders): 3.3 min; #60 (74 renders and the comparison): 3.1 min.
1.64 on `dev`: Build APK #186 4.9 min; Screens #63 (75 renders) 3.7 min; after its second review, Build APK #187 4.9
min, Screens #64 (77 renders) 3.7 min; after its last review, Build APK #188 4.2 min, Screens #65 (79 renders) 4.1 min.
The unit tests take about 4 s here now (1 s before): the fault-injection tests wait for the store's own tries again
(made short in them: 60, 120 and 180 ms).

### On the TV (reported by the owner)

| When | Version | What | Reading |
| --- | --- | --- | --- |
| 24 Dec 07:12 | 1.61 | Playback details, download speed (House) | 36.9 Mbps, changing every second |
| 24 Dec 07:12 | 1.61 | Free storage, Fire TV Cube | 3.47 GB free of 12.83 GB (plus a 124 GB drive) |

### Saved places (1.64, worked out, not measured on the TV)

A place as saved is about 260 bytes of JSON (its title and picture's address are most of it). Each account's file
holds at most 1,000 places (≈260 KB) with its play log (500), alerts (300), hidden titles (300), searches (8) and
waiting changes (400). During playback the player saves every 10 seconds; each save writes that account's file once
(1.63 rewrote the whole settings file, 300 places and everything else, each time). Owed: the time to write it on the
Cube (phase 5).

Measured here (1.64's second review; this machine, not the TV): an account file with every part full (1,000 places,
500 plays, 300 alerts, 300 hidden titles; made-up long titles and picture addresses) is 480,031 bytes; reading and
understanding it takes 8.2 ms (mean of 50, after 30 to warm up), and the second reading 1.64 did of each file took
5.5 ms more. Since the review a file is read once, on the I/O thread (it was on the screen's when signing in or
out). The Cube's time is owed (phase 5).

### Search and the poster blur (1.64, this computer's JVM, not the TV)

Making the names plain the way a search matches them, for 4,000 made-up titles (16,000 names, English and Arabic):
25–52 ms per search after the JVM warmed up, 131 ms the first time (`/tmp/probe/SearchCost.kt`). Until 1.64 this ran
on the screen's thread at every search; now on a lane of its own. The TV's time is owed (phase 6).
The poster blur (48×72, three box passes each way): 0.28 ms a poster warmed up, 6.9 ms the first time
(`/tmp/probe/BlurCost.kt`); once per poster, kept with the pictures. The TV's time is owed (phase 5).

## Budgets

| Budget | Limit | Now |
| --- | --- | --- |
| APK size | 32 MB | 29.9 MB (1.62) |
| `classes.dex` | 8 MB | 7.29 MB |
| Build on GitHub | 6 min | 3.7–3.9 min |
| Time to picture, dropped frames | set from the first TV baseline | 1.1 s, 0.3 s; 0 (26 Dec, 1080p) |
| Startup | set with Stage B | cold 1.6–1.8 s, warm 0.36–0.52 s (1 Jan, 241) |
| Memory | 192 MB (the Cube's limit for the app's own) | 75 MB at most in an hour, no growth (1 Jan, 242) |
| Missed refreshes on Home | set with Stage B | 10 % (the other pages 1.6–3.5 %; 1 Jan, 242) |

## Measured on the TV: the app itself (the owner's photos of the Performance page)

1 Jan 2027, 10:02–10:10, 1.67-dev.241 (1.66's code and the measuring), the Cube. Home and Settings only: no title opened,
nothing played, 3 minutes at the longest.

| Figure | Measured |
| --- | --- |
| Cold start, until Home answers | 1.7, 1.8, 1.6 s (window 142–168 ms, first picture 672–795 ms, Home's rows 1.2–1.3 s) |
| Warm start | 370, 516, 384, 358 ms |
| Arrow to picture | typical 33 ms, 95 % 80 ms, worst 262 ms (79 presses) |
| The longest frame at a cold start | 806, 698, 683 ms: once each time, on Home |
| Missed refreshes | 29 % in the minute of a cold start, 2.3 % in the next, 7.2 % in the third (two warm starts in it). 241's way of counting: may be a little high |
| Memory | the app's own 25–47 MB of 192; in all 93–112 MB (without graphics) |
| Processor | 31 % of one core over 3 minutes, mostly starting; the measuring 0.48 % |
| Cards' pictures | 184 asked: 84 % from memory, 16 % from the TV, none from the internet; from the TV typically 220 ms |
| Requests at a cold start | 45–63 to Cinemana, 1.4–3.6 MB, typically 0.47–0.69 s, 95 % 0.9–1.6 s |
| Asked again within 10 minutes | 28 after one cold and three warm starts: each warm start asks for all of Home again (banner, collections, newest, groups) and GitHub twice; `allVideoInfo` 2–3 times within one cold start |

Not valid in 241, corrected in 242: "slow", "95 %" of frames, "opening a page" (it could take the frame before the
page's: 16 ms).

**The baseline**: the same day, 1.67-dev.242. 10:30 after 3 minutes of browsing (Home, titles, Movies, Series; not Search);
11:36 after 1 h 01 min, watching included, without a reset between.

| Figure | Browsing (3 min) | After 1 h 01 min |
| --- | --- | --- |
| Arrow to picture: typical / 95 % / worst | 35 / 61 / 89 ms (131) | 36 / 63 / 89 ms (159) |
| Opening a page | 210 / 272 / 272 ms (18) | 200 / 250 / 272 ms (24) |
| Missed (and the worst frame): while moving | 2.5 % (192 ms) | 2.3 % (192 ms) |
| … Home | 10 % (328 ms; 95 % 37 ms) | 10 % (328 ms; 95 % 34 ms) |
| … a title's page | 3.2 % (279 ms) | 3.5 % (536 ms) |
| … Movies, Series | 1.6 %, 2.3 % (188, 208 ms) | the same |
| … Settings, Player | 6.9 %, — | 3.4 %, 2.5 % (388 ms) |
| … while starting (17 frames) | 78 % (689 ms) | the same |
| Cold start | 1.8 s (the fourth) | |
| Coming back to the app | | 105 ms (once) |
| The app's own memory, highest | 51 MB | 75 MB; 50–72 MB in each stretch, not growing |
| In all (without graphics) | 162 MB | 150 MB, highest 176 MB |
| Clean-ups | 44 (11.3 a minute) | 77 (1.3 a minute); never held the app up |
| Processor (one core) | 90 % | 16 %; 0–21 % in the stretches after the browsing |
| The measuring | 0.86 % | 0.23 % |
| Cards: memory / TV / internet | 50 / 35 / 15 % of 2,538 | 51 / 34 / 15 % of 2,603 |
| Pictures downloaded | 816, 76.9 MB (typically 0.55 s, 95 % 4.0 s) | 820, 77.0 MB |
| Cinemana, TMDB requests | 224 (5.9 MB), 331 (1.0 MB) | 279, 331 |
| Asked again within 10 minutes | 106: TMDB pictures 37, history 28, Cinemana posters 11, `allVideoInfo` 8, TMDB find 6 | 108 |
| Kept pictures: memory, TV | 56 of 61 MB, 518 of 520 MB | 22 MB, 518 MB |

**What it points to for Stage B** (nothing changed yet; the causes from the **source**, their share **expected**):
1. Home, the least smooth page, and its one frame of about 0.7 s at a cold start: header, rows and cards are all made in
   the frame the saved Home arrives, and remade if the fresh one differs.
2. Requests made again: every return to Home asks for the whole watch history (`HomeSection` → `refreshHistory` →
   `watchHistory`, several pages), whether or not anything was watched; every warm start makes a new `HomeViewModel`, which
   asks for all of Home.
3. Pictures asked for twice: the card, the warmer (`PosterWarmer`) and the text reader each fetch the same address by
   themselves, and nothing joins two downloads of one picture under way.
4. The room for pictures on the TV is full (518 of 520 MB), so older ones are deleted and downloaded again; whether more
   room helps is to be measured.
Not worth work now: memory (no growth, 39 % of the limit), processor while watching, answering the remote.

**Stage B (1 Jan, build 244) works on 1 and 2.** Measured on the TV at 12:14–12:20, minutes after installing it, as 242 was:

| Figure | 242 | Target | 244 |
| --- | --- | --- | --- |
| Cold start | 1.6–1.8 s | under 1.3 s | **1.0 s** (typical of three; window 169 ms, first picture 616, Home's rows 867) |
| Warm start | 0.36–0.52 s | under 0.35 s | **258 ms** last, 306 typical of three; 227 in the next session |
| The longest frame while starting | 689 ms | | 352 ms |
| Missed refreshes on Home, browsing | 10 % (95 % 37 ms) | under 5 % | **7.3 %** (95 % 25 ms; worst 272 ms): not there |
| … in 49 s of one cold and three warm starts | | | 16 % (the cards coming one a frame count as Home's, not as starting) |
| Requests to Cinemana, one cold and three warm starts | 45–63 for the cold one alone | fewer | 31, none asked twice |
| Asked again, browsing | 106 (history 28) | fewer | 49 (history 6; Home, GitHub none) |
| A title's page; Series | 3.2 %; 2.3 % | | 5.4 %; 3.8 % (45 pages opened, not 18: not like for like) |
| Search (its first figures) | not measured | | 5.3 % (95 % 26 ms) |
| The app's memory, highest; processor | 51 MB; 90 % | | 66 MB; 71 % |

**Build 245** (12:37, 3 minutes, more titles opened from Home and closed than before, as asked): Home 9.8 % (95 % 27 ms, worst
558 ms), while moving 1.2 % (worst 134 ms), a title's page 3.5 %, Movies 3.0 %, warm start 314 ms, asked again 56 (TMDB pictures 25,
history 6). Making Home's rows a card a frame on coming back didn't bring its figure down. What the figures do say: of about 320
refreshes missed on Home, at most 65 came within 0.6 s of an arrow (all pages together), so what's left is not in moving about but
when Home is opened or come back to. What in those frames takes the time isn't known: the page gives a frame's length, not its
parts (making, laying out, drawing, sending pictures to the screen), which Android does tell. The share also rises with every title
opened, so two sessions compare only with about as many.
Seen and left for Stage C: 21 cards' pictures failed with no request failing (a picture Cinemana or TMDB doesn't have, or one
that can't be read: not known which), 4 video requests failed, clean-ups held the app up 140 ms once.

Compare like with like: a few minutes after installing, as 242 was. Android compiles an app's code when the TV is idle, some
time after an install; until then it runs slower (**expected** from Android's documentation; not measured on the Cube).

### Build 246 (244's app, with the stalls), 1 Jan 13:09, 5–6 minutes

More than the standard test (Search, Favourites, History and My List too, 34 pages opened): a good reading, not yet the strict
reference. Home 7.4 % missed (95 % 29 ms, worst 328); moving 1.0 %; a title's page 1.8 %, Series 2.3 %, Movies 4.6 %, Search 2.2 %;
all pages 4.3 %. Arrow to picture 34 / 52 / 69 ms; the app's memory 66 MB at most; the measuring 0.93 %; asked again 107 (TMDB
pictures 51, TMDB series 20, history 9).

| Moment | Frames | Refreshes missed | Share of the 864 | Stalls | Waiting | Making | Drawing | Graphics |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Nothing pressed (from 0.6 s after an arrow) | 7,746 | 477 | 55 % | 38 | 2.3 s | 0.65 s | 1.2 s | 0.55 s |
| Opening a page | 1,723 | 145 | 17 % | 32 | 1.6 s | 0.39 s | 1.6 s | 0.26 s |
| After Back | 1,031 | 128 | 15 % | 27 | 2.0 s | 0.38 s | 1.9 s | 0.31 s |
| Moving | 8,605 | 114 | 13 % | 16 | 0.61 s | 0.45 s | 0.42 s | 0.22 s |

**Measured**: over half of the misses come while resting; in the longest stalls the app's thread was busy with something else
when the frame was due (10 of 12: 122–275 ms); handing over pictures takes next to nothing (21 ms in 113 stalls), nor is the
graphics chip the limit. 9 of the 12 longest are on Home.
**How to read it**: "Placing" is 0 throughout: Compose measures and places within Android's drawing step (**expected** from its
source), so "Drawing" holds the lists' making of cards too, and the page's guess "drawing it" says too little. A long frame also
shows as the next one's "Waiting" (293 ms drawing, then 293 waiting): the sums count some of it twice.
**Not known**: what the other work is. On resting, the big picture comes in, the rows below are made ahead, and the picture warmer
and text reader start (**source**): any of them may be it. Android can name each piece of work on the app's thread; nothing
is to be changed before it has.

### Stage C (build 247): what was found, what changed, what to look for

246 is the reference, though its session was longer than the standard test and had more pages: compare shares, not sums.

| In 246 (**TV**) | Cause (found in the **source**; how much of it each one explains isn't known) | Change | In 247's photos |
| --- | --- | --- | --- |
| TMDB pictures asked again: 51 of 726 in 6 minutes | the card, the warmer, the text reader and the room's colour each ask; none knew another was at it | one download for all (`PictureLoads.Shared`) | "asked again", tmdb/t/p |
| TMDB series asked again: 20, find 8 | a title's card and its background look it up side by side | the second waits for the first's answer (`Tmdb.get`) | "asked again", themoviedb |
| some of the 51 too: small logos | each lookup downloads a title's logo to see if it's light, again after its cast is known | the answer is kept while the app runs | the same |
| 278 pictures made ahead, all downloaded | every card of every row of Home queued, started at each rest | the cards ahead of the highlight, then what's in sight, then the rest one at a time after 2.5 s of rest | "Made ahead"; Cards' "from the internet" shouldn't grow |
| 55 % of misses with nothing pressed | not known: everything above starts at rest | the same, and the thread is now watched | Stalls: "Nothing pressed", and what was seen |
| backgrounds 52 % from the internet | the next visit's first picture was downloaded and made at the screen's size after 2.5 s | downloaded only, after 5 s and when nothing else loads | Backgrounds: memory's share |
| 12 pictures failed | not known | counted by why | Pictures that failed |
| the TV's room full (518 of 520 MB) | not known if it costs anything | counted; no budget changed | Downloaded, and of them before |

Every line of the change column: **tests** and **source**; its effect on the TV: **expected**, owed by 247's photos.

### Build 247, two tests, 1 Jan (the owner's photos)

| | Standard test (13:54, 3 min) | Rough test (14:00, 4 min, from a cold start, 43 pages) | 246 (5–6 min, mixed, 34 pages) |
| --- | --- | --- | --- |
| Home missed / 95 % / worst | **3.5 %** / 14 ms / 241 ms | 12 % / 23 ms / 770 ms | 7.4 % / 29 ms / 328 ms |
| All pages missed | 3.2 % | 7.3 % | 4.3 % |
| Moving missed | 1.7 % | 2.8 % | 1.0 % |
| Arrow to picture, typical / 95 % / worst | 32 / 50 / 68 ms | 33 / 61 / 286 ms | 34 / 52 / 69 ms |
| Missed with nothing pressed | 37 of 367 | 264 of 1,013 | 477 of 864 |
| Asked again | 3 | 21 (history 8, tmdb/t/p 3) | 107 (tmdb/t/p 51) |
| Made ahead | 10 | 201 | 278 |
| Failed card pictures | 4, all "not readable" | 16: 13 "not readable", 3 not there | 12 |
| The app's memory, highest; clean-ups a minute | 56 MB; 7.2 | 60 MB; 11.5 | 66 MB; 11.4 |
| Processor; the measuring | 68 %; 1.78 % | 94 %; 2.13 % | 93 %; 0.93 % |
| Cold start | not in it | 1.3 s (one) | — |

**Measured**: with the standard test Home is under 5 % for the first time, but no earlier build had that test, so how much of it is the
build's and how much the test's isn't known. Questions asked again are down in both. The rough test is worse than 246 on smoothness: its
first minute missed 14 % (processor 135 %), the next ones 5.2, 5.5 and 3.5 %. The seconds of the start are only 158 of its 1,013; without them
it's still above 246. It was quicker browsing too (43 pages in 4 minutes): not a like-for-like comparison.
**What's left**: coming back to Home is one frame of 212–229 ms, nearly all placing and drawing (170–187); opening a title, up to 579 ms;
after a start, other work on the thread while Home's lists make their cards (stalls of 350–641 ms).
**The names**: kinds ("a list's cards", "drawn") are usable, the functions only in part. The build merges small pieces of code (checked in
247's file): "ConnectionWatch" and "WatchRecord.save" are such merged pieces, and "NetworkFade.getCacheValue" is the picture loader looking in its memory.
"SeasonMatch.seasons" is real: a show's seasons are lined up with TMDB's on the app's thread (`DetailsViewModel`, **source**).
**Not known**: what "not readable" pictures are (damaged, or an empty address counted as one); whether 1.3 s is a slower start than 244's 1.0 s.

### Build 247, three cold starts, 1 Jan 14:13 (the owner's photo)

**1.1 s**, last and typical of 3 (target under 1.3; 244: 1.0): window 142 ms, first picture 650, rows 932. So the 1.3 s of the rough test was one
slow start. In the 24 s in use, Settings stalled 115 ms, 104 of it other work, seen in `SeasonMatch.seasons`: away from any title's page.

### Build 248: episodes' work off the screen's thread

**Source**: 4 s after every start each Continue watching card checks its episode's look (`EpisodeLooks.episodeLook`), and did it on the screen's
thread: the show's whole list lined up with TVmaze's and TMDB's (up to three times over) and every episode named. That's when the rough test
stalled "with nothing pressed"; how much of it this explains is **not known** until 248's photos. A title's page did the same as it loaded.
Now both are done elsewhere, and "More like this" is scored elsewhere too. Lining up a show, on this computer (not the TV), without compiling, as a
fresh install runs: 25 seasons 89 → 11 ms, 12 seasons 17 → 4.6 ms; the same answers in 3,000 random shows (**tests**).
The Stalls page passes over names the build merged, and the next name in the code is given; "Not readable" says what kind.
**Compare with 247**: the rough test's first minute (missed 14 %), "Nothing pressed" (264, other work 2.4 s), the cold start (1.1 s).

### Build 248, rough test from a cold start, 1 Jan 15:02 (the owner's photos)

| | 248 (4–5 min, 40 pages) | 247 rough (4 min, 43 pages) |
| --- | --- | --- |
| By the minute | 13, 2.2, 3.5, 3.4 % | 14, 5.2, 5.5, 3.5 % |
| Home / all pages missed | 11 % / 5.4 % | 12 % / 7.3 % |
| Moving; arrow to picture, worst | 2.0 %; 83 ms | 2.8 %; 286 ms |
| Movies / Series / Search / a title's page | 2.2 / 2.2 / 3.0 / 4.5 % | 4.4 / 7.1 / 4.8 / 4.4 % |
| Nothing pressed: missed, other work in its stalls | 212, 1.3 s | 264, 2.4 s |
| Cold start | 1.1 s | 1.3 s |
| Asked again | 26 (tmdb/t/p 9, history 8, videoSeason 5) | 21 |
| Memory highest; clean-ups a minute | 59 MB; 12.5 | 60 MB; 11.5 |

**Measured**: better after the first minute, in moving and on the lists' pages; the first minute is as it was. `SeasonMatch` isn't among what was seen
any more. One rough test each: differences of a point or two say little. Worst: 708 ms on Home 2.4 s after the start (466 other work).
"Not readable": 9 of 2,977, `IllegalState`: the picture loader had no usable address, or what came wasn't a picture it can read (**source**: it says
both that way); not the connection.
**The first minute, what's known**: (1) every test was run minutes after installing. Android 9 compiles a new app when the TV is idle (**source**: its
documentation; not seen on this TV), and until then much of its code runs slowly the first time. The app's list for that (`baseline-prof.txt`) is whole in
248's file: 26,259 functions, 5,914 the app's, 9,365 Compose's (**checked**). (2) Home's rows are all gone through again each time a part comes after the
start: the history, "Because you watched", Cinemana's fresh rows (`allRows`, **source**); what that costs isn't measured.
**Owed, before any change**: the same build, same test, after a night in standby. If the first minute is then smooth, it's (1) and only follows an update.

### Build 258: everyday use, then the rough test after a night, 2 Jan 06:45 and 06:51 (the owner's photos)

| | Rough test, 258 after a night (3–4 min, 38 pages) | 248 rough, just installed | Everyday use, 258 (42 min, 61 pages) |
| --- | --- | --- | --- |
| By the minute | 10, 3.7, 3.1 % | 13, 2.2, 3.5, 3.4 % | 2.9, 4.7, 6.2 % …, then 0–1.4 % (4 min each) |
| Home / all pages missed | 8.4 % / 5.0 % | 11 % / 5.4 % | 0.5 % / 0.8 % |
| Moving; arrow to picture, worst | 1.7 %; 87 ms | 2.0 %; 83 ms | 0.9 %; 109 ms |
| Movies / Series / Search / a title's page | 3.8 / 3.0 / 3.3 / 3.9 % | 2.2 / 2.2 / 3.0 / 4.5 % | 1.1 / 0.7 / — / 2.1 % |
| Nothing pressed / after Back / opening a page: missed | 181 / 157 / 152 | 212 / — / — | 136 / 304 / 335 |
| Cold start | 1.1 s | 1.1 s | 1.2 s typical of 3 |
| Asked again | 23 | 26 | 39 |
| Memory highest; clean-ups a minute | 57 MB; 12.0 | 59 MB; 12.5 | 70 MB; 44.5 (the night's, below) |

**Measured**: the night helped the first minute a little (13 → 10 %), no more: the TV compiling the app isn't the main cause. The artwork work of 258 shows no cost.
Everyday use's percentages are over many quiet frames (90,526 of 106,828 with nothing pressed): not to be compared with a test's. What's left in both: coming
back (16 stalls, 2.2 s of placing and drawing) and opening a page (16, 1.3 s), then the first seconds after a start (8 stalls, 0.5 s of other work).
**Clean-ups and backgrounds of the everyday session** (1,876, 512 s of them; 3,837 backgrounds) are the night's: the slideshow went on while the TV slept
(IMPROVEMENT_LOG.md; fixed in 261). They're counted since the last Reset, not only while on screen.

### Build 261, everyday use, 2 Jan 08:15 (the owner's photos, 27 min)

Backgrounds loaded: 141 (258 over a night: 3,837); clean-ups 1.4 a minute (44.5); memory 69 MB at most; asked again 2. Home missed 0.1 %, all pages 0.3 %;
the worst: a title's page after Back, 442 ms, Home after Back, 266. The gap since installing was about an hour, so a whole night is still to be seen.
**Open: Home keeps drawing at rest.** 36,781 of its frames, nearly all with nothing pressed: about 10 minutes at every refresh, or more minutes at less (the page
doesn't say how long it was on each page). Processor 18–19 % in the first 16 minutes, 41 % in the last 10; which of them was the video isn't known.
Looked for on GitHub, counting what changes each second at rest: Home's top with its pictures taking turns, Home's rows, Home after Back, the whole app on Home,
and Series: nothing but the pictures' own fades (1.2 s in 9). Not tried with success: a card with a long episode name, which slides for as long as it's highlighted
(**source**): the likeliest on Home, not on Series (40,685 frames in 258's session). Suspected and ruled out: a carried logo left over after a stopped opening
(`PageMove.finish` lets it go already; a test passes on the code as it is). The three tests he was asked for: below.

**One minute at rest, three times** (build 261, **TV**, his 12 photos, 2 Jan 09:22 to 09:27; a Reset before each):

| Highlighted | Home's frames | With nothing pressed | Processor, in the minute / in all | Backgrounds loaded |
| --- | --- | --- | --- | --- |
| A short name | 4,030 | 3,793 | 43 % / 38 % | 19 |
| A long name | 4,500 | 4,145 | 47 % / 40 % | 27 |
| (Series was meant; the page says Home) | 4,984 | 4,734 | 47 % / 40 % | 24 |

Home draws at every refresh whatever is highlighted: the long name isn't why. Series at rest isn't measured. On GitHub nothing does it (**tests**): Home made like
his (Continue watching with bars, badges and logos, his TV's settings), also as Android 9: 0 redraws and 0 changes a second between the background's turns.

**The look at rest** (build 279, development builds only: `perf/RestLook.kt`; Settings → About → Performance → At rest). A page on for 14 s with nothing pressed is
looked at for 2 s, twice a minute at most: frames a second, what the app's thread is at, what changes and what made it, which view asks to be drawn, whether something
waits for the next frame, and which known movers run. The busiest look at a page is kept, with how many of its looks were busy. Its cost is in "Of it, this measuring".
**Tests**: a page that pulses names the pulse; the same page still says nothing. **Next**: his photo of it, after a minute on Home and a minute on Series.

## Measured on the TV (the owner's photos of Playback details)

26 Dec 2026, 08:04, just after 1.66-dev.228 was offered (the panel doesn't name the build). Bob's Burgers, 1080p, 25 fps, H.264,
on the Fire TV Cube:

| | Episode 1 (two photos) | Another episode, just past its skipped intro |
| --- | --- | --- |
| Picture in | 1.1 s | 0.3 s |
| Stops to load | 0 | 0 |
| Dropped frames | 0 | 0 |
| Loaded ahead / on the TV | 1 min / all of the rest | 1 min / all of the rest |
| Download speed | 40.7 and 42.5 Mbps | 30.7 Mbps |
| The file's bitrate | 1.2 Mbps | 997 kbps |
| Screen | 3840×2160, 59.94 Hz | the same: not matched to 25 fps |

"Picture in" counts from the file being opened, its subtitles included, not from the press of Play (the title's details
and files come before). No such numbers were taken on 1.65, so no gain can be claimed from them. The connection is 30 to
40 times what these files need: quality changes aren't expected here in normal use.

26 Dec 2026, 08:16 (his photo): a 4K film, 3840×1920, 24 fps, H.264, 21.9 Mbps, about ten minutes in (14,519 frames):

| Picture in | Stops to load | Dropped frames | Loaded ahead | On the TV | Download speed | Screen |
| --- | --- | --- | --- | --- | --- | --- |
| 1.4 s | 0 | 3 of 14,519 (0.02 %) | 45 s | **7 min** | **nothing downloading** | 3840×2160, 59.94 Hz: not matched to 24 fps |

The download ahead had ended while there was more to get: a defect, fixed after build 228 (IMPROVEMENT_LOG.md, 1.66).
Not measured again yet.

26 Dec 2026, 08:41–08:58 (four photos, "I Play Rocky": the same size, rate and bitrate as above), taken after build 229 was
offered, resumed at about 32:15 (worked out from the frames shown):

| Photo taken | At | Loaded ahead | On the TV | Download speed | Dropped frames |
| --- | --- | --- | --- | --- | --- |
| 08:41 | 32:22 | 14 s | 0.0 s | 47.0 Mbps | 0 |
| 08:44 | 35:45 | 46 s | **0.0 s** | 42.8 Mbps | 0 |
| 08:54 | 43:22 | 33 s | 5 min | nothing downloading | 4 of 16,009 |
| 08:58 | 47:46 | 39 s | 8 min | 39.1 Mbps | 5 of 22,325 |

Picture in 4.7 s, 0 stops, 59.94 Hz. The download is taken up again while watching (5 → 8 min: seen on the TV); the 0.0 s
at 35:45 is a defect of 229's, fixed after it (IMPROVEMENT_LOG.md, 1.66). 4.7 s against 1.4 s earlier: one start, the
cause not known (it was resumed partway, soon after an update); to be looked at again.

26 Dec 2026, 09:14–09:17 (four photos, the same film, after build 230 was offered):

| Photo taken | At | On the TV | Download speed | Picture in |
| --- | --- | --- | --- | --- |
| 09:14 | 59:45 | 15 min | 43.0 Mbps | 2.1 s |
| 09:16 | 1:01:46 | 14 min | changing as the photo was taken | 2.1 s |
| 09:17 | 1:03:04 | 14 min | nothing downloading | 2.1 s |
| 09:17, resumed again | 1:03:11 | 14 min | 7.2 Mbps | **3.2 s** |

0 stops, 0 dropped frames. The download ahead holds (229's defect is gone, seen on the TV). Resuming is slow to show a
picture even with the place on the TV: changed after 230 (IMPROVEMENT_LOG.md, 1.66), not measured again yet. From the
next build "Picture in" also says how much of it was opening the file.

26 Dec 2026, 09:30 (two photos, the same film, build 231 or later: the panel splits "Picture in"), resumed twice:

| Resumed | Picture in | Of it, the file's opening | After it | On the TV |
| --- | --- | --- | --- | --- |
| First | **1.3 s** | 1.0 s | 0.3 s | 15 min |
| Again (at about 1:13) | **0.8 s** | 0.5 s | 0.3 s | 15 min |

Up to build 230 the same film resumed in 2.1, 3.2 and 4.7 s. Few samples, at different places: a clear gain, not an exact
one. 0 stops, 0 dropped frames. What's left is mostly the file's opening.

**Stage C (26 Dec), nothing of it measured on the TV yet.** Simulated: repeated breaks 32.5 s (30/30) and 62.5 s (60/60),
kept as they are (IMPROVEMENT_LOG.md). Expected: 24 Hz for a 24 fps film once the Fire TV's Match Original Frame Rate is
on. The panel now gives the match and why not, the TV's rates, the decoder, the background's share of the download, how
long the stops lasted, and the time from pressing Play.

**Memory**: the video loaded ahead takes at most 3/8 of the app's limit (72 of 192 MB on the owner's TV; until 1.66 144, and
the app ran out there on 26 Dec). Owed by the TV: the panel's Memory line at the start of a 4K film and an hour in.

## Owed by the TV (the first baselines)

With Playback details on, the owner's TV gives the first real numbers; later changes are judged against them:
1. Time to picture: a film's first start; the next episode when it was downloaded ahead (1.49).
2. Dropped frames over 10 minutes of a 4K title and of a 1080p one, and whether the screen mode followed the frame rate.
3. Stops to load during an episode on the usual connection.
4. Settings → About → Performance: the baseline is complete (1 Jan, 242); again after Stage B. Search hasn't been measured.

## Expected, not measured

- Fonts kept uncompressed (1.62) are mapped from the APK rather than unpacked into memory, and the four weights of
  Google Sans share one file (Compose sets each weight on the loaded font): **expected** from Android's and Compose's
  sources, not measured on the TV.
- Grid stutter came from 2–3 lines being made in the middle of one long glide (1.50's fix): judged from the code.
- `LazyLayoutCacheWindow` behaves on Android 1.10.6 as on the 1.10.3 desktop build checked here (it compiled on
  GitHub; behaviour on the TV not measured).

## APK contents (measured on the release files)

| Build | APK | Code (dex, unpacked / in APK) | Text reader native (both chips) | Fonts | Reader models | Resources |
| --- | --- | --- | --- | --- | --- | --- |
| 1.64 (v204) | 29,943,904 B | 7,412,364 / 3,415,571 B | 17.85 MB (60 %) | 6.17 MB | 1.27 MB | 0.92 MB |
| 1.65-dev.207 | 29,943,904 B | 7,402,636 / 3,412,347 B | the same | the same | the same | the same |
| 1.65-dev.209 (final review) | 29,943,904 B | 7,403,124 / 3,412,460 B | the same (byte for byte) | the same | the same | the same |
| 1.65-dev.218 (second stage) | 29,960,288 B | 7,427,040 / 3,426,726 B | the same (byte for byte) | the same | the same | the same |
| 1.65-dev.220 (after the review) | 29,960,288 B | 7,429,780 / 3,427,958 B | not compared again | not compared again | not compared again | not compared again |
| 1.65 (v226, released) | 29,960,288 B | 7,429,768 / 3,428,007 B | the same as 1.64 (byte for byte) | the same (byte for byte) | the same (byte for byte) | the same (`resources.arsc` byte for byte) |

GitHub's build (tests included): 1.65's release (#226) 3.7 min, its dev build (#225) 4.8 min, Screens 106 3.5 min; 1.64's release 5.5 min; 1.65's builds 3.7–4.9 min (209: 4.0). 1.65's first pass made
the code 9.7 KB smaller unpacked (9.2 KB after the final review); the APK's size is unchanged to the byte (its entries are
aligned, and the 3 KB fewer fall within the padding). The text reader is the largest part by far (TECHNICAL_DEBT.md #17).
The second stage (dev.218 against v204, entry by entry): 9 of the 640 entries differ (the code, the version in the
manifest and resources, the signatures, the start-up profile); the native code, fonts, models and pictures are the
same bytes. The code grew 23.9 KB unpacked over dev.209 (34 more files, each its own class; the decisions written as
functions; `Recovery`'s cases): 14.7 KB above 1.64's (+0.2 %), and the APK one 16 KB step larger. Speed on the TV:
not measured; expected the same (from the source: the moves do the same work, nothing added to a frame's path).
