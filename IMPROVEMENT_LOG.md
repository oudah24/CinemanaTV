# Cinemana TV: improvement log

Kept so any session can pick up where the last one stopped. Facts here were checked; anything not checked says so.

## Current state (23 Dec 2026)

- **Published:** 1.51 (build 80, release v80, approved by the owner 23 Dec 09:33; tests passed on GitHub, version
  checked in the APK). Installed on the owner's TV: not yet confirmed.
- **Releases:** only `main` publishes now (since 1.51); other branches are built and tested without a release.
  Checked: the `dev` branch build (run 81) compiled with the real Android toolkit, ran the tests, and skipped the
  release step (latest release stayed v80).
- **In progress on `dev`, not published:** 1.52: the playback details panel, and times and speeds written with 0–9
  on every TV.
- **Toolkit:** Kotlin 2.3.21, Compose BOM 2026.03.01 (Compose 1.10.6), Media3 1.10.1, AGP 8.13.2, compileSdk 36,
  targetSdk 34, minSdk 23.
- **Tests:** 73 JVM unit tests on `dev` (71 in 1.51), run by every GitHub build before the app is made (since 1.48).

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
| 1.52 (dev) | Playback details panel: video, screen mode, dropped frames, loaded ahead, on the TV, download speed, time to picture, stops, the TV's Android version | Built on `dev` (runs 81–83): real compile, tests passed; not on the TV |
| 1.52 (dev) | Self-review of the panel: values kept left to right in Arabic; moves below the title while the controls show; no cache lookups of its own | Arabic order checked with Java's Unicode bidi (below); not seen on the TV |
| 1.52 (dev) | Times and speeds written with 0–9 on every TV (they followed the TV's language) | Shown with Java's language data (below); new test under ar-IQ, fa-IR, de-DE fails on the old code (both formats, mutation-checked) |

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

1. **Security: the signing key is public.** The repository is public and holds `app/cinematv.keystore` with its
   password in `app/build.gradle.kts`. Anyone can sign an APK that Android accepts as an update to the installed
   app. Fix needs the owner (see "Needs the owner").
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
- 1.52: Playback → Playback details: the panel shows and updates each second; with the controls up it sits below
  the title; in Arabic its values read left to right; the timeline's times show 0–9 (worth a look with the TV's own
  language set to Arabic, if it ever is).

## Decision: the signing key stays as it is (owner: "do what you think is better", 23 Dec 09:33)

The key can't be made secret again: it has been public in the repository's history. What it allows is signing an
APK that Android accepts as an update; to do harm, that APK would still have to reach this TV. The TV gets updates
only from the in-app updater, which reads releases from this repository only, and only the owner can publish those.
- A new key would cost a reinstall and every setting kept on the TV, to close a path no one can use today.
- A private repository would make the updater need a GitHub token inside the app: a new secret in the APK.
**Revisit if** the app is ever given to other people, installed from anywhere but the in-app updater, or the
repository gets other writers. Then: a new key in GitHub's secrets, with a one-time reinstall.

## Needs the owner

- The checks on the TV (above).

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

## Signing key: plan for a switch without a reinstall (needs the owner)

Android 9+ accepts an update signed with a new key when the APK carries a rotation record signed by the old key
(APK Signature Scheme v3). With the old key's "rollback" capability turned off in that record, an APK signed with
the old key alone can no longer update the app. Older Android keeps checking the old key (no change there).
- The owner adds one GitHub secret, `SIGNING_PASSWORD` (a long password they make up; never shared here: this
  session can't read or write GitHub's secrets, checked: HTTP 403).
- A manual workflow on `dev` makes the new key protected by that password, commits the encrypted key file (safe to
  keep in a public repository only because the password is long and secret), and makes the rotation record from
  the old and new keys (`apksigner rotate --set-rollback false`).
- Builds then sign with `apksigner --lineage`, checked in the workflow with `apksigner verify --print-certs -v`.
- On the TV: the next update installs as usual (Android 9+), and from then on only the new key can update it.
Not started: it changes how every future update is signed, so it waits for the owner's go-ahead. The TV's Android
version (Playback details → This TV) says whether the TV gets the benefit.

## Next highest-value improvements

1. The TV checks and the first baselines (above); anything they show outranks the rest.
2. The key switch (above), once the owner agrees.
3. Startup: judged once there's a baseline (Playback details doesn't time startup; `adb shell am start -W` would).
