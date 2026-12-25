# Cinemana TV (unofficial)

A native Android TV client for [cinemana.shabakaty.cc](https://cinemana.shabakaty.cc) — Kotlin, Jetpack Compose, Media3/ExoPlayer.

## Features
- **Shabakaty sign-in** (same login as the website / phone app), tokens refresh automatically.
- **Synced lists**: Watch history, My List (watch later) and Favourites use the same server lists as the official app.
- **Continue watching** with resume points (stored on the TV — Cinemana's API has no server-side resume endpoint).
- **Accounts kept apart**: each account signed in on the TV, and the guest, has its own places to resume, Continue
  watching, new-episode alerts and searches; signing in with another account never shows or changes them.
- **Home**: the top follows the highlighted card (the title's logo, details and story over its big picture), then all
  of Cinemana's home rows. Every title is a wide card with its name on its picture (Prime Video-like), on every page.
  Rows keep the highlight in one spot while the cards slide into it, go round, and load the rest of their category
  as you scroll along them.
- **Browse** Movies / Series with category filters, **Search**, **Details** with seasons & episodes, an **About** panel (the whole story, details, cast & crew) and Netflix-style "next up" logic.
- **Player**: auto-hiding overlay, seek bar with accelerated hold-to-seek, ±10 s, the highest quality the screen shows (one lower by itself on slow internet), quality picker (auto fallback on errors),
  subtitles picker (Arabic picked by default, Windows-1256 files fixed automatically), adjustable subtitle size,
  **Skip intro** (uses Cinemana's own intro timings), **Next episode** countdown + autoplay, media-remote keys,
  optional **Skip inappropriate scenes** (Cinemana's own family markings), the TV's refresh rate matched to the video
  (Settings → Playback).
- **Collections** and **Recently added** on Home, **Subscribe** to a series (Cinemana's new-episode announcements).
- **Trailers** on a title's page, played inside the app with the player's own controls (Cinemana's own trailer, else YouTube's, found through TMDB).
- **Sleep timer** and subtitle timing in the player.
- **Videos kept on the TV** while they're watched: the rest of the file downloads in the background whenever the
  player rests (paused too), so playback carries on through internet drops; then the next episodes (up to 3), so the
  next one starts at once from the TV's copy. The room used follows the free storage.
- **Nothing lost offline**: history and My List / Favourites changes made without internet are kept on the TV and
  sent, in order, when the connection is back. On a weak connection, lists and pages try again by themselves
  (a small "Reconnecting…" note says so) and never stop at their first titles.
- **Continue watching on the TV's home screen** (Android TV / Google TV "Play Next").
- Content filter (Default / All / Family / Kids), Arabic/English titles.
- **Subtitles your way**: five fonts (the TV's own, Google Sans, Lateef, Alyamama, Cascadia Code), size, colour, line
  spacing, position, an edge (soft shadow, outline and shadow, outline, sharp shadow, none) and a background behind
  each line; Arabic lines never touch at any setting.
- **One look in English and Arabic**: Google Sans for both scripts, right-to-left layouts, Arabic lines given room.

## Updates

The app updates itself from this repository's releases (Settings → About → Check for updates, and a check at each
start). Releases are published only from `main`, with the owner's go-ahead. Development builds of `dev` are a
separate pre-release, "dev-build" (version "1.NN-dev.N", named "Cinemana TV dev"); a TV gets them only with
Settings → About → Test builds turned on.

## For development

How the work is done: [CLAUDE.md](CLAUDE.md). Where things stand and what's next: [ROADMAP.md](ROADMAP.md). What was
done and why, and every version's notes: [IMPROVEMENT_LOG.md](IMPROVEMENT_LOG.md). Known weak spots:
[TECHNICAL_DEBT.md](TECHNICAL_DEBT.md). Measurements: [PERFORMANCE.md](PERFORMANCE.md). The next release's list for
the owner: [WHATS_NEW.md](WHATS_NEW.md).
