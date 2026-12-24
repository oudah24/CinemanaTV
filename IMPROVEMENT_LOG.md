# Cinemana TV: improvement log

Kept so any session can pick up where the last one stopped. Facts here were checked; anything not checked says so.

## Current state (24 Dec 2026, 10:25)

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

## How work is checked here (and what can't be)

| Check | How | Limit |
| --- | --- | --- |
| Compiles | Kotlin 2.3.21 with the Compose compiler against Compose 1.10.3 desktop jars + check-only stand-ins (`/tmp/tc110/check.sh`) | Not the real Android build: Google's Maven is unreachable from here |
| Unit tests | JUnit 4 with an android.jar made like Gradle's (every method returns 0/false/null) and Android's own org.json (`/tmp/ut/run.sh`) | JVM only |
| Tests catch real bugs | Mistakes planted one at a time (`/tmp/ut/mutate.sh`): 8 of 8 caught (1.48) | — |
| Real build | GitHub Actions (each build runs the tests first) | Publishes a release, see above |
| On the TV | Only the owner can | Feel, speed, playback, 4K, frame rate |

No speed, memory or frame measurements have been taken: there is no device here. None are reported as results.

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

## Remaining weaknesses

1. **Security: the original signing key is public** (`app/cinematv.keystore`, its password in `app/build.gradle.kts`).
   Since 1.53 it no longer opens the door on Android 9+: a TV there that has 1.53 accepts updates signed with the new
   key only. On Android 8.1 and older it still does, and nothing can change that short of a reinstall.
2. **The TMDB key is inside every public APK** (it has to be, for the app to use it). Low risk (free key, can be
   regenerated on TMDB at any time).
3. **Startup reads two settings files on the main thread** (`Stores.cachedSession`, `MainActivity` settings).
   Deliberate: the first screen needs the language and the account. The second read comes from memory.
4. **Some in-memory lookups have no size limit** (`Backdrops.arts` and similar): small entries, a few MB at most in a
   very long session. Not worth the risk of changing now.
5. **The downloading of next episodes (1.49) has no automated test**: Media3's real cache classes aren't available
   here. Covered by the TV check below.
6. **Text direction in Arabic is handled place by place** (isolate marks in `Labels`, `SubtitleChoices`,
   `AboutPanel`, the details panel). A new line of numbers and Latin units shown without them comes out reordered
   in Arabic; nothing checks this automatically.
7. **The 4K start (1.50)** relies on the TV decoding 4K well; a box that decodes it but drops frames isn't detected
   (only a decode failure falls back to the next quality).

## Unverified assumptions

- Grid stutter came from 2–3 lines being made in the middle of one long glide (1.50's fix). Judged from the code,
  not measured.
- `LazyLayoutCacheWindow` behaves the same in Compose 1.10.6 for Android as in the 1.10.3 desktop build checked here
  (the 1.50 build on GitHub compiled with it).

## Pending checks on the TV

- 1.49: the next episode starts at once and its timeline shows it fully loaded; Wi-Fi off after it downloaded: keeps playing.
- 1.50: a title starts at its highest quality; with slow internet the note "Slow connection: switched to …"; Movies and
  Series move one line a press, smoothly, also holding ▼.
- 1.51: Home moving down quickly (holding ▼) stays smooth; nothing else on Home changed.
- 1.53: installs over 1.52 like any update; settings, progress and sign-in still there. The update after it is the
  first one Android checks against the new key only.
- 1.52: Playback → Playback details: the panel shows and updates each second; with the controls up it sits below
  the title; in Arabic its values read left to right; the timeline's times show 0–9 (worth a look with the TV's own
  language set to Arabic, if it ever is).

## Decision: the signing key stays as it is (23 Dec 09:33; replaced at 11:27 by the owner's go-ahead for the switch)

The key can't be made secret again: it has been public in the repository's history. What it allows is signing an
APK that Android accepts as an update; to do harm, that APK would still have to reach this TV. The TV gets updates
only from the in-app updater, which reads releases from this repository only, and only the owner can publish those.
- A new key would cost a reinstall and every setting kept on the TV, to close a path no one can use today.
- A private repository would make the updater need a GitHub token inside the app: a new secret in the APK.
**Revisit if** the app is ever given to other people, installed from anywhere but the in-app updater, or the
repository gets other writers. Then: a new key in GitHub's secrets, with a one-time reinstall.

## Needs the owner

- Keep the `SIGNING_PASSWORD` password saved: if the GitHub secret were lost with no copy, a TV on Android 9+ with
  1.53 would need a reinstall.
- Install 1.53 (it should install like any update and keep everything); tell me if Android refuses it.
- The checks on the TV (above), planned for tonight; Playback details → This TV gives the TV's Android version.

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

## Baselines to take on the TV (with Playback details, 1.52)

Nothing measured yet. With the panel on, a film and an episode on the owner's TV give the first real numbers:
dropped frames over 10 minutes, time to picture (first start, and the next episode when it was downloaded ahead),
stops to load, and whether the screen mode followed the frame rate. Later changes are judged against these.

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

## Next highest-value improvements

1. The TV checks and the first baselines (above); anything they show outranks the rest.
2. The key switch (above), once the owner agrees.
3. Startup: judged once there's a baseline (Playback details doesn't time startup; `adb shell am start -W` would).
