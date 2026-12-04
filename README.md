# Cinemana TV (unofficial)

A native Android TV client for [cinemana.shabakaty.cc](https://cinemana.shabakaty.cc) — Kotlin, Jetpack Compose, Media3/ExoPlayer.

## Features
- **Shabakaty sign-in** (same login as the website / phone app), tokens refresh automatically.
- **Synced lists**: Watch history, My List (watch later) and Favourites use the same server lists as the official app.
- **Continue watching** with resume points (stored on the TV — Cinemana's API has no server-side resume endpoint).
- **Home**: large hero that follows your focus, Featured banner + all Cinemana home rows, "See all" pages.
- **Browse** Movies / Series with category filters, **Search**, **Details** with seasons & episodes and Netflix-style "next up" logic.
- **Player**: auto-hiding overlay, seek bar with accelerated hold-to-seek, ±10 s, quality picker (auto fallback on errors),
  subtitles picker (Arabic picked by default, Windows-1256 files fixed automatically), adjustable subtitle size,
  **Skip intro** (uses Cinemana's own intro timings), **Next episode** countdown + autoplay, media-remote keys.
- Content filter (Default / All / Family / Kids), Arabic/English titles.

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
