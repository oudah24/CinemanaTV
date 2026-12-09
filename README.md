# Cinemana TV (unofficial)

A native Android TV client for [cinemana.shabakaty.cc](https://cinemana.shabakaty.cc) — Kotlin, Jetpack Compose, Media3/ExoPlayer.

## Features
- **Shabakaty sign-in** (same login as the website / phone app), tokens refresh automatically.
- **Synced lists**: Watch history, My List (watch later) and Favourites use the same server lists as the official app.
- **Continue watching** with resume points (stored on the TV — Cinemana's API has no server-side resume endpoint).
- **Home**: large hero that follows your focus, Featured banner + all Cinemana home rows. Rows keep the highlight in one
  spot while the posters slide into it, go round, and load the rest of their category as you scroll along them.
- **Browse** Movies / Series with category filters, **Search**, **Details** with seasons & episodes and Netflix-style "next up" logic.
- **Player**: auto-hiding overlay, seek bar with accelerated hold-to-seek, ±10 s, quality picker (auto fallback on errors),
  subtitles picker (Arabic picked by default, Windows-1256 files fixed automatically), adjustable subtitle size,
  **Skip intro** (uses Cinemana's own intro timings), **Next episode** countdown + autoplay, media-remote keys,
  optional **Skip inappropriate scenes** (Cinemana's own family markings).
- **Collections** and **Recently added** on Home, **Subscribe** to a series (Cinemana's new-episode announcements).
- **Trailers** on a title's page, played inside the app with the player's own controls (Cinemana's own trailer, else YouTube's, found through TMDB).
- **Sleep timer**, subtitle timing, and **typing on your phone** (search and sign-in, with a QR code).
- **Continue watching on the TV's home screen** (Android TV / Google TV "Play Next").
- Content filter (Default / All / Family / Kids), Arabic/English titles.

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
