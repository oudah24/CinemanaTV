# Technical debt

Weak spots, temporary solutions and known limits, most important first. Each says how it was found and which
ROADMAP.md phase should take it. When one is resolved, delete it here and record the fix in IMPROVEMENT_LOG.md.
Sizes are lines of Kotlin, counted 24 Dec 2026 (59 files, 21,909 lines in `app/src/main`).

## High

1. **Oversized files mixing several jobs** (source). `data/repo/Backdrops.kt` 1,911 lines (TMDB lookups, card art,
   chosen looks, episode-name modes, card pictures, caches and their files); `CinemanaRepository.kt` 1,318;
   `player/PlayerViewModel.kt` 1,146; `ui/components/Components.kt` 1,083 (cards, the side menu, rows, states);
   `ui/screens/MainScreen.kt` 1,072 (Home, Continue watching, the header, the exit pop-up). Hard to review and to
   test in parts. → Phase 3: split by responsibility, renders unchanged. Measured in 1.65's first pass (sections by
   what they declare and use): `CinemanaRepository`'s 12 sections each use 2 to 6 others, and the one headed "saved
   copy of Home" holds 457 lines of Home's rows, categories, search and episodes; a cut along today's lines would make
   small files that all reach into each other. First regroup it by responsibility (content: titles, rows, search,
   episodes; the account's library and its sync: lists, waiting changes, watched episodes, history; alerts and
   subscriptions; people and stand-ins), then take out the groups with narrow edges. Then Backdrops (discovery, TMDB
   matching, selection, the owner's choices, persistence), then PlayerViewModel's seams for phase 4.
   **Done (1.65's second stage)**: the repository in seven parts, Backdrops in eleven, the player's decisions,
   recovery, tracks, the TV's copy and its record in parts of their own, the screens' big files split; one file over
   800 lines left, on purpose (DesignSystem.kt, 808: the design system's one home). IMPROVEMENT_LOG.md, "Second stage".
2. **Screen state in global singletons** (source). `Covers`, `QuickOptions.request`, `AboutPanel`, `PanelFocus`,
   `UpdateUi`, `Toaster`, `RoomLight`, `KeyLog`, `WallClock`, `PictureSettings`, `Strings.arabic`. Simple and fast,
   but any screen can change any other's state, and tests must reset them by hand (`Covers.reset()` and the like).
   → Phase 3: give each an owner; keep the ones that are truly app-wide. **1.65, first pass**: sorted into the app's
   (settings mirrors, caches, the connection, the updater, the input log) and a window's (pop-ups, the toast, focus
   memories and returns, page moves, the cover, the launch update check); a window's are reset when a window opens
   fresh (`UiSession`), which fixed the update check made once per process; only when no other window of the app is
   open (final review: a second window opened over the first by a link from the TV's row must not clear the first's).
   **Second stage (inventory)**: 31 objects hold state. The app's own (18: `PictureSettings`, `Strings`, the caches
   `BrokenImages`, `MorePictures`, `PlayWarmer`, `SubtitleFiles`, the background workers `TitleReader`,
   `PosterWarmer`, `Prefetch`, `Quiet`, `KeyLog`, `Connection`, `VideoTraffic`, `ProgressOrder`, `CrashReport`,
   `WallClock` for the renders, `UiSession` itself): owned by the app, kept. The window's (13): reset by `UiSession`
   when a window opens fresh; two it had missed now are (`ShownPicture`, `HeroZoom`: reopening the app after Back
   carried on the last visit's picture and zoom, a cold start doesn't). The window's hooks (`AppNav.openDetails`,
   `PageMove.backKey`) are now taken by the window in front and given back when it closes: after a second window
   closed, "More info" in the first went to the closed one's pages, and Back during a page's opening was lost.
   Considered and not done: a holder per window passed down to every screen (13 objects, about 130 uses, 52 of them
   the page move's): with one window at a time (the usual case) it changes nothing a person sees, and its risk is in
   the page move's feel, which only the TV shows. Kept for when two windows at once need their own state.
3. **Deprecated focus and scrolling APIs** (compiler: the 17 warnings). `FocusProperties.enter/exit` (use
   `onEnter/onExit`), `BringIntoViewResponder` (use `BringIntoViewModifierNode`), in `Components.kt`, `Helpers.kt`,
   `DesignSystem.kt`, `TvRow.kt`, `Sections.kt`, `DetailsScreen.kt`. They work in Compose 1.10; a future Compose
   update may remove them, and focus is the app's most delicate behaviour. → Phase 3, with the renders and the TV.
   **Done in 1.65** (none left): each replaced by what Compose 1.10 itself ran the old one through (read in its
   classes). One deprecated hook stays on purpose, in one place: `GlidingSpec`'s scroll animation, deprecated with no
   replacement and still used by Compose (dropping it would change every list's glide). The TV still has to confirm
   the focus moves.
4. **Next-episode downloads (1.49) have no automated test** (source: Media3's cache classes aren't available to the
   JVM tests). Only daily use covers them. 1.66: their order, room, sizes and quality are tested (`VideoStoreTest`); the
   downloading itself still isn't.

## Medium

4a. **Cinemana sometimes answers with nothing** (the owner's TV and the official app, 24 Dec, Bob's Burgers): its
   servers' trouble, which the app can't fix. It tries again (twice, after 2 and 5 s), gets the next episode ready
   while Up next shows, and says plainly that Cinemana sent an empty answer, naming the request (pages too, since
   22:40). If it keeps happening on one show only, a longer wait before giving up could be weighed with his TV's
   numbers. → Phase 4 (playback). A title that didn't open from a person's page was an entry Cinemana answers with
   nothing every time (The Last Man on Earth, 24–25 Dec): it now opens as the same title's other entry, found by
   search (`standIn`); a person's titles with no other entry still can't open. → Phase 6 if more turn up.
4c. **Home's top row won't take the highlight when asked** (the owner's TV, 25 Dec; not in the renders, whose Home
   is a stand-in). Back now walks the highlight up as ▲ does, which works there, so it doesn't show. The same request
   puts the highlight on the top row when Home opens and when Home starts over (`focusTop`): if those ever miss on
   the TV, this is why. The cause isn't found from the source (`TvRowHandle.focus`, `FocusMemory.request`).
   A row's own Back met it too (25 Dec 20:06: its first card refused, the highlight stayed out of sight and Back then
   did nothing): it now falls back to ◀'s move the same way (1.65). Any other place that asks a card directly can
   miss on his TV for the same unknown reason.
   ▼ / ▲ into a row too (26 Dec): the highlight went to a card further along; the rows now let an arrow reach only
   their own card (1.66). **Probable cause found (26 Dec)**: the row's list of cards on screen lost some when others were
   recycled (`FocusMemory`, fixed in 1.66). → Once the TV shows no refusals, take the walks in Back out.
4b. **The app's second search request may find nothing** (found 25 Dec): `titleSearch` sends the words as typed,
   while a public write-up of Cinemana's API (SANDRO00O/Xmana) says the web app's simple search sends them encoded
   (Base64URL), on a route of another shape. It came with the first upload; whether it ever answers isn't known from
   here. Search works through `AdvancedSearch` meanwhile. To settle it: a test build that counts each request's
   titles (on the TV), or someone with Cinemana's answers at hand. → Phase 6 (search).
4c. **Search still lays out its results each time more arrive** (1.64): the matching left the screen's thread and the
   finds are shown at most once per screen update, but up to ~10 partial lists can still each lay the grid out again.
   Expected to be light (not measured on the TV). → Phase 6 (search), with the TV's numbers.

5. **Arabic line spacing is applied text by text** (source, 1.62). Each text that can wrap calls `linesFor(text)`;
   a new one that forgets it lets Arabic lines touch, and nothing checks automatically. Renders catch it only where a
   screen is drawn with long Arabic text. → Phase 3: one text component for wrapping text. **Not done in 1.65, and
   why**: a person's page showed (25 Dec) that `linesFor` gives no room under a single line at all (Compose trims a
   line height's extra at the top of the first line and the bottom of the last), so the right component would also
   change how one-line Arabic sits everywhere: a visual change, the owner's to see first. → Phase 8, with renders of
   it for the owner.
6. **In-memory lookups without a size limit** (source): `Backdrops.arts` and similar maps. Small entries, a few MB in
   a very long session. → Phase 2/5. (TVmaze's episodes have a limit since 1.67.)
7. **Arabic text direction is handled place by place** (source): isolate marks in `Labels`, `SubtitleChoices`,
   `AboutPanel`, the details panel. A new line of numbers and Latin units without them comes out reordered in
   Arabic. → Phase 3 (one helper) and 8 (a test that scans for it). **Not done in 1.65**: the second stage went to the
   owner's list (17:32), and the helper belongs with its test. → Phase 8, both together.
8. **Startup reads two settings files on the main thread** (source; deliberate). The first screen needs the language
   and the account (no flash of the wrong direction). → Phase 5: measure before changing.
9. **A TV that can't keep up with 4K is found out while playing** (1.66: `DecoderWatch`): each time the player opens it
   takes about 35 s of dropped frames to prove, as nothing is kept. No such TV has tried it. → If one turns up, keep it per TV.
10. **The local verification tools aren't in the repository** (`/tmp/tc110`, `/tmp/ut`, `/tmp/sigcheck`: built by
    earlier sessions in this container). A new container must rely on the workflows. → Phase 3: commit the scripts
    and stand-ins with a note on fetching their libraries, or accept the workflows as the only path. **Not done in
    1.65**: the scripts need a hand-fetched compiler and 62 MB of libraries; committed alone they wouldn't run in a new
    container. The workflows stay the path there. → When a new container is needed.
11. **Renders wait on real loading** (renders): `settle()` gives pictures, and the settings stored on the TV, time to
    load on real threads; a slow runner can catch a screen before they arrive. Seen once (Screens 59): the subtitle
    settings drawn with the default font instead of the stored "TV default"; that render now waits until the page
    shows the setting (`page(shows = …)`). The baseline comparison shows any other case as a change. → Watch
    `CHANGES.md`; give a render that depends on stored settings its `shows`.
12. **The app's font is one 5 MB variable file with every script** (1.62): kept unmodified because "Google Sans" is a
    trademark that may name only the original font (a subset would need another name). Android 7.1 and older can't
    set its weights and use the TV's font. → Phase 5 decides if 5 MB matters (APK 29.9 MB).
12a. **A card's pieces agree through one shared object** (source, 1.63): `BadgePlace` carries where the badge goes
    (from the picture), whether a poster takes the card's end (from `PosterBanner`) and how wide the badge is (from
    the card), so the name, the badge and the bottom line keep clear of each other. It works and is tested by the
    renders, but its name says less than it does and the picture writes into it while being drawn up.
    → Phase 3: one card layout that places name, badge, poster and bottom line itself. **Not done in 1.65**: it
    redraws every card, so it wants the owner's eye on its renders, outside an engineering phase. → Phase 8.

13a. **The pool from before 1.64 is still in the settings file** (1.64): frozen, read once to move it, kept in case
    it's ever needed (≈75 KB on the owner's TV, expected). → Remove in 1.66, once the owner has seen 1.64 keep his
    places, history and alerts.
13b. **The settings file has no copy before it** (1.64): a damaged settings file starts empty (settings and the
    sign-in lost; the accounts' own things are in their own files since 1.64, safely written). → Phase 8, or with the
    settings' next change: the same safe writing as the accounts' files.
13c. **"Mark as not watched" stays on this TV** (1.64): Cinemana has a call to remove from the history, but marking
    an episode not watched doesn't use it, so the phone and website still show it watched. → Phase 7 (decide with the
    owner).
13d. **Marking a very long show as watched** (1.64's second review; the last review raised the first limit): an
    account keeps at most 2,000 changes waiting for Cinemana (400 until then: marking a longer show sent only its last
    400) and 1,000 places, so marking a show of over 1,000 episodes at once lets the account's other finished places go
    first (Cinemana's history keeps them for an account), and over 2,000 sends only its last 2,000. → Phase 8, if it
    matters in use (the waiting changes could be kept as one "mark these" change).
13e. **"Earlier viewing on this TV" counts episodes** (1.64's second review): its number counts each episode as a
    title. → With the line's next change (its look is the owner's).
13f. **A rewatch's "up next" takes the next episode's record** (1.64's second review; looked at again in the last:
    left, as only the guest's mark is affected): finishing an episode puts the
    next one up next even when it was watched before (right for a rewatch), and the note takes the place of its
    record: for the guest, that episode then shows as not watched (an account keeps it in Cinemana's history). → Phase
    4 (playback).
13g. **The TV's clock still orders what's shown** (1.64's second review; looked at again in the last): Continue
    watching's order, and which places go first past the limit, follow the clock of each save (saves are applied in
    the order they were made since 1.64, and a run's number is random since the last review). A save made while the
    clock was set back (the seconds after a power cut, before the TV sets it) can sit lower than it should. → Phase 8.
13h. **What a write can't promise** (1.64's last review): a change shows at once and is written a moment after. While
    writes keep failing (the storage full), it's tried again by itself (1, 5 and 30 seconds), with each later change
    and when the app goes to the background, and the screen says so once; if the app is closed before a write
    succeeds, the change is lost. Switched off within that moment, the newest change can be lost (never an older one,
    never half a file); the file system records the new copy's name a few seconds later (ext4 commits every 5 s by
    default), so a power cut just after a change can bring back the one before. Android's own safe files
    (`AtomicFile`, SharedPreferences) promise no more. → Only if it matters in use: sync the folder after each move.

4d. **Done (1.65's second stage): screens' coroutines follow the one rule.** Of the screens' 57 `runCatching` inside
   coroutines, 35 wrapped suspending calls (loads, scrolls): each read, now `attempt`. While the screen is there nothing
   changes (an interrupted scroll stays a failure the glide carries on after: `AttemptTest`); once it has left, they
   stop instead of carrying on to their next steps. Found on the way: the update check cut short (Settings closed
   during it) was reported as failed (fixed: `UpdaterTest`); the text reader's worker, if ever cancelled, would have
   answered "nothing" for its whole queue (it runs on the app's scope, so it wasn't happening). A second pass found 14
   more the first had missed (blocks opened on the same line as their `launch {`), now `attempt` too: among them the
   loading ahead of a highlighted title, which, cut short by the highlight moving on, counted the title as loaded and
   never loaded it ahead again (fixed: `PrefetchTest`). The other 22 wrap only calls that don't suspend (focus
   requests, a parse, an install, a `remember`): they can't swallow a cancellation, and stay. The data layer: none left.
4e. **"The show's current episode": one rule, not yet the same facts** (1.65's second stage). The rule is one now
   (`ProgressEntry.standsForShow`: under way, or up next unless already watched), used by a title page's Play
   (`nextUp`), Recently watched's and History's cards, the quick options and the page's "under way" check. What still
   differs is what each knows: the page has Cinemana's history (an up next it counts as watched is passed over), the
   cards don't. Giving them those facts changes their badges: phase 7 (Continue watching intelligence).

## Low

- **A title's page trusts TVmaze's search by name and year alone** (found 1 Jan, `EpisodeTitles.findShow`): a show without an IMDb id could get another show's
  backgrounds and episode names. Cards check its names too (`cardPictures`). No case seen. → If a page ever shows a wrong title's picture.
- **Renders 50/51 move a little on their own** (seen 24 Dec, runs 67–71): the lit windows of one made-up poster (Neon
  Tide's) differ between runs by a few hundred pixels, up to 27 of 255, with no change to the app. Not from the app;
  don't chase it unless it grows. → When the renders are next worked on.
- **The renders draw only when they take a picture** (found 24 Dec, render 77): a fade that counts from the first
  drawing (Coil's, on the big pictures: the slideshow's) starts as the picture is taken, so it's taken at nothing: a
  title's sharp picture never showed in a render (the made-up titles had none anyway). Render 77 draws once, lets every
  clock run, then takes it. If other renders need it, `settle()` could do the same for all (each would then be checked
  again). → When the renders are next worked on.

13. **The original signing key is public** (`app/cinematv.keystore`, its password in `build.gradle.kts`). Since 1.53
    it can't update a TV on Android 9+ that has 1.53 or later; on Android 8.1 and older it still could. Decision and
    reasons: IMPROVEMENT_LOG.md "Decision: the signing key". Revisit if the app is given to others.
14. **The TMDB key is inside every APK** (it has to be for the app to use it). Free key, can be regenerated on TMDB.
15. **One version counter for all branches** (`run + 100`): a development build can't be swapped for an older release
    without uninstalling. Accepted: the next release always installs over it.
16. **Leftover branches** `build-node24`, `check-room` (the owner can delete them).
17. **The text reader is 60 % of the APK** (1.65, measured): `libmlkit_google_ocr_pipeline.so` for 64-bit and 32-bit
   chips, 17.9 of 29.9 MB. One APK per chip type would about halve the download, but the updater would have to pick
   the right file and the release publish two: it touches how every fix reaches the TV, so it's the owner's decision.
18. **Plain-HTTP allowed for every host** (`network_security_config.xml`): some of Cinemana's media and subtitle hosts
   are plain HTTP. Narrow it to those hosts once they're known (they aren't from here).
19. **Tools' limits** (1.65): the mutation tool recompiles only the app's file, so a mistake planted in an `inline`
   function (as `attempt`) needs the test compiled against it by hand; tags can't be pushed from this session (403),
   so a recovery point is the release tag or a branch.
20. **An episode's picture TVmaze lacks isn't asked of TMDB** (found 25 Dec, the owner's I, Claudius): TMDB is asked
   for episode pictures and names only when TVmaze lacks most of them (`EpisodeLooks.episodeExtras`: "thin"), so a
   show with a few gaps keeps numbered tiles there even when TMDB has the pictures. Not changed during 1.65's
   restructuring, and not simply: TMDB's numbering can differ from TVmaze's, and filling by number would put another
   episode's picture on the tile (I, Claudius: TVmaze has 13 episodes, 12 with pictures, its 1x02 "Family Affairs" has
   "No image yet"; TMDB lists 12, the first night's double-length broadcast as one, so its episode 2 is "Waiting in the
   Wings"). A fill needs the two numberings to agree first (the names both give, compared). A later phase, or sooner
   if the owner asks (it changes what pages show).

21. **What the final review of 1.65 left, on purpose** (25 Dec). The app's words (`ui/Strings.kt`: `t()`,
    `Strings.arabic`) are used by the data layer too: they're every layer's, and moving them would touch every file.
    `Library`, `Catalog` and `EpisodeLooks` launch on the app's own scope (`CinemaApp.instance.appScope`) rather than
    one given to them: fine on the TV, a hook for tests later. A title's details note its cast for the languages, and
    the languages ask for a title's details, through a hook (`Backdrops.details`), by design. `Backdrops.languages`
    is open to the whole app (a screen could write to the small database through it), and three test hooks are
    writable (`Prefetch.load`/`scope`, `UpdateUi.checker`; `FocusMemory.ask`): nothing in the app writes them.
    → When those parts are next worked on.
22. **The app's Arabic is only the app's: Compose's focus reads the window's direction** (found 25 Dec). The app turns
    right-to-left on inside its own composition (`LocalLayoutDirection`); the window (Android's) stays left-to-right.
    Compose reads a focus rule's `start`/`end` by the window's direction (fixed in 1.66: `towardStart`/`towardEnd`), and so,
    expected from its source, is the "first" item a group gives when entered by a request (`requestFocus(Enter)`:
    the top-left, not the top-right). The app asks for exact items almost everywhere; where it asks a whole page (the
    side menu's `backToPage` fallback), Arabic may land on the page's left side. → Phase 8: setting the window's own
    direction instead (it would change how Android lays out its own dialogs too), or checking each such request.

- **A storage test can fail by the clock** (`DurabilityTest`, "many changes while writes fail"; seen once, build 243, 1 Jan): it has
  0.36 s to make 50 changes before the store's own tries run out; a slow machine takes longer, and nothing tries again after. The
  store does as meant (the next change or leaving the app tries again). To do: the test waits on the tries, not the clock.
