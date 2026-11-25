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

The release build is signed with the debug key so it installs directly. Sideload with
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
