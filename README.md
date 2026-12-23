<div align="center">
  <img src="Icon - banner.jpg" alt="Audio Cat logo" />
</div>

# Audio Cat

Audio Cat is a fully offline Android audio player whose purpose is to play the **audio track of local video files** without ever decoding or rendering the video. It indexes media through MediaStore, stores the library in Room, and plays through a Media3/ExoPlayer instance that is deliberately built with no video renderer and no surface. It is a Kotlin app built with the Gradle Kotlin DSL, a View-based UI (XML + ViewBinding, Material 3), minSdk 26, compileSdk/targetSdk 36. The original specification is in [app_plan.md](app_plan.md).

## Screenshots

<div align="center">

| Player | Lists |
|--------|-------|
| ![Player tab](screenshots/01-player.png) | ![Lists tab](screenshots/02-lists.png) |

| The songs of a list | Add to playlist |
|---------------------|-----------------|
| ![Songs of a list](screenshots/03-songs.png) | ![Add to playlist](screenshots/06-add-to-playlist.png) |

| Settings | Settings — appearance & advanced |
|----------|---------------------------------|
| ![Settings tab](screenshots/04-settings.png) | ![Settings scrolled](screenshots/05-settings-scrolled.png) |

</div>

*Screenshots taken on a Redmi Turbo 4 Pro (Android 17 / HyperOS), dark theme, release build
version 1.2.0rev2, with a real 293-track library.*

*Privacy: the system status bar is cropped, and the track titles and the cover artwork that
came from the test phone's own media are mosaicked. Nothing personal is shown.*

## Installing

Grab the signed release APK from the
[GitHub release](https://github.com/ProtonKicker/Audio-Cat/releases/tag/v1.2.0rev2) and
install it:

```bash
adb install -r AudioCat_v1.2.0rev2.apk
```

The earlier releases stay available; **1.2.0rev2 is the one to install**, because
it removes the last start-of-track burst: the one that came from the platform
equaliser the app used to attach, and that survived a restart of the app.

Or copy the APK to the phone and open it (allow "install unknown apps" for your file manager
if prompted).

The 1.2.0 asset was refreshed in place with the quiet-start fix and the split
Listed/Unlisted filter, 1.2.0rev1 added the cold-start fix, and 1.2.0rev2 takes
the audio effect chain out of the playback path. All of them are in-place
upgrades over an earlier build: the version code goes up and the signature is
the same.

The app asks for media access the first time you launch it — it needs
`READ_MEDIA_AUDIO` / `READ_MEDIA_VIDEO` to index your library. It declares **no
`android.permission.INTERNET`**, so it cannot phone home even if it wanted to.

## Features

The app is a single-activity shell ([MainActivity.kt](app/src/main/java/com/audiocat/MainActivity.kt)) with three fixed tabs backed by a `ViewPager2`: **Player**, **Lists** and **Settings**.

### What 1.2 changed

- **The player is the queue.** The cover that used to fill the player page is gone; in its place is the queue of the list that is playing, read from the bottom up, with a drag handle on every row. The song that plays is written in full ink, the ones that wait in the softer ink.
- **One Lists tab.** All music, most played and recent at the top, the lists the user made below them, and a button that makes a new one.
- **Honest numbers.** "Most played" and "Recent" only contain songs that were really played, and every row carries the number of times it was started.
- **A length threshold** with four choices: 10 s, 30 s, 60 s, 120 s.
- **The file manager button** in a list opens the device's own file manager on the folder the songs live in.
- **Motion that means something.** Nothing moves unless the user moved it: lists are diffed instead of redrawn, rows are repainted instead of cross-faded, the settings page is not torn down when a value changes, and a list fades in and out rather than sliding.
- **A selection you can see.** A long press starts the selection, the rows carry the tick and the bar counts them; unlisting or relisting a batch ends the selection with the rows that leave the list.
- **The hidden songs are reachable.** "All music" holds every track. "Listed" and "Unlisted" are **one control split in two**, so it is plain at a glance that exactly one of them is on: "Listed" is the default view, "Unlisted" shows the songs the user hid, and there is no third "All" to get in the way - "Listed" already is the whole visible library.
- **No audio effects.** The equaliser, the bass boost and the reverb are gone, and with them the platform effect chain they needed: it rendered the audio differently and dragged the phone's own equaliser curve into the app, which is what the last start-of-track burst turned out to be.
- **Nothing opens at full volume.** Every track ramps up from silence, the gain sits at zero while the phone is muted, and it comes back gently when the user unmutes. A file that starts on a bang - a video's first frame, most of all - no longer hits the speaker at full blast. The gain is also zero whenever nothing is playing, so the samples the decoder hands over before the app is told that playback began stay silent - after the app is killed and opened again, too.

### Playing

- **The queue is the player page.** It shows the play order of whatever is playing: tap a row to jump to it, drag its handle to reorder it (`ItemTouchHelper`), remove it with the cross. Reordering is committed through the service so the visible list and the player's item order cannot drift, and the list is held back while the finger is down so the row does not jump back under it. The queue reads from the bottom up, so the songs sit within reach of the thumb.
- Transport controls: play/pause, next/previous, shuffle, repeat off/all/one, and a seek bar. "Previous" restarts the current track when more than 3 seconds have elapsed, otherwise steps back.
- **Every start is quiet.** The player is built with a gain of zero, the gain returns to zero whenever nothing is playing, and every start - a new track, a resume, a seek - ramps up from silence over 400 ms (or half the crossfade length when crossfade is on). The app also asks `AudioManager` whether the media stream is muted or at zero and holds the gain at zero while it is, so a muted phone stays silent and the sound comes back gently when the user unmutes. Without this the decoder was handed full gain the moment a track became ready, which is exactly what makes a video that opens on a bang burst out of the phone.
- The song that plays can be put into a list without leaving the player, and its cover can be changed from the cover sheet.
- A library row's overflow dots and its long press both open: add to playlist, play next, unlist/relist, file info. Tapping a row starts playback and reveals the Player tab.
- Sorting by date added, title, artist, duration or file size, and two split filter controls above the rows: **Listed | Unlisted**, which always has exactly one side on, and **Audio | Video**, which is optional, so a list can hold every kind of file. The split line down the middle of each pair says before the user taps that the two sides are alternatives. Containers key off the file extension because MediaStore's mime column is unreliable - it reports an `.m4a` as `audio/mp4a-latm` while `.mp3` rows are `audio/mpeg`, which would split one format across two keys. The header title switches to a count whenever a filter is narrowing the list, so a filtered view never pretends to be the whole library.
- Background playback through a `MediaSessionService`, so lockscreen, notification, Bluetooth and headset controls work. The queue and position are persisted to JSON across process death ([PlaybackStateStore.kt](app/src/main/java/com/audiocat/playback/PlaybackStateStore.kt)). The snapshot is self-sufficient: it stores the path *and* the media URI of every entry, so a restored queue does not depend on the library database still holding those rows, and the position is matched by track rather than by index, so a file that has been renamed or deleted cannot slide the position onto a different track. The file is written to a temp file and renamed into place, so a process killed mid-write can never leave a half-written snapshot behind.
- Lyrics: `Track` has a `lyrics` column, populated during scan enrichment from embedded tags, but no screen currently displays them (see [Known limitations](#known-limitations)).
- Artwork: one `art_path` column names a small JPEG, and three things can fill it - a cover embedded in the file, a picture sitting next to it (`cover.jpg`, or a poster named after a downloaded video, found by [CoverFinder.kt](app/src/main/java/com/audiocat/scanner/CoverFinder.kt) through a directory listing or a media-store query), or the first frame of a video. Extraction runs during scan enrichment in [ArtworkStore.kt](app/src/main/java/com/audiocat/scanner/ArtworkStore.kt). A fourth kind is given, not found: a cover the user picks from the gallery is copied into `filesDir` (`user-…`), so deleting the original changes nothing, and no scan or cache sweep may overwrite it. Tracks with nothing to show get a designed empty plate (`@drawable/art_default`), never a blank box. Every artwork surface uses one 3dp corner, applied by [RoundArtImageView.kt](app/src/main/java/com/audiocat/ui/common/RoundArtImageView.kt) clipping its own canvas: Material's `ShapeableImageView` masks the drawable, which leaves a placeholder that carries its own colours peeking out of the rounded frame with square corners.

### No audio effects

Audio Cat attaches **no audio effect** to its playback session. The equaliser, the bass boost and the reverb that once lived here are gone, and the reason is worth keeping in the README.

- The platform shares **one equaliser state across every app on the phone**. An app that creates an `Equalizer` on its session therefore inherits the device's own curve unless it overwrites every band. On the test phone the inherited curve was `[3.0, 0.0, 0.0, 0.0, 3.0]` dB: +3 dB of bass and +3 dB of treble that the user never asked for in Audio Cat.
- An effect chain is not a transparent filter. Inserting one puts the audio through the vendor's DSP, and the change arrives as a **swell when the first track after a restart begins** - a burst the user could hear even on a quiet clip, and never heard from another player, because other players insert no chain at all.
- The effects screen was never reachable from the navigation (the bottom navigation is Player / Lists / Settings), so the engine was running for nothing while it was the one thing that could disturb playback.

What is left is the part that never touched an effect chain: **speed** (0.25x–2x) and **pitch** (0.5x–2x), applied through ExoPlayer's `PlaybackParameters` and driven from the player page's speed button ([SpeedPicker.kt](app/src/main/java/com/audiocat/ui/playing/SpeedPicker.kt)).

### The Lists tab

[SongsFragment.kt](app/src/main/java/com/audiocat/ui/songs/SongsFragment.kt) holds everything that can be played. At the top are the lists the app owns - **All music**, **Most played** and **Recent** - each with its real count and its own play button, so a list can be played without being opened first. Below them are the lists the user made, one wide row each, and a button that makes a new one. Opening a list fades it in over the grid and back out again on the way home.

- **A list of songs** ([SongDetailFragment.kt](app/src/main/java/com/audiocat/ui/songs/SongDetailFragment.kt)) shows the rows of one list: the whole library, the most played songs, what was played last, or one of the user's own playlists. The same rows are used everywhere, so every file action is available in every list.
- **Most played and recent** only contain songs that were really played, and their rows carry the number of times each song was started.
- Per file: file info (path, size, duration, MIME type, sample rate, bit rate, channels, folder), rename, unlist/relist, "delete from device" behind an explicit confirmation, and "open in the file manager".
- Multi-select: bulk unlist/relist, batch rename, bulk delete. The selection bar slides up from the bottom instead of appearing out of nowhere.
- **Single rename** and **batch rename** share the same planner and consent handling. The batch dialog ([BatchRenameDialog.kt](app/src/main/java/com/audiocat/ui/files/BatchRenameDialog.kt)) supports prefix, suffix, find/replace (case-sensitive option, first/all occurrences), sequential numbering (start + zero padding), and "use artist and title tags", with a live preview recomputed on every keystroke.
- **Add scan folder** through the system folder picker (`OpenDocumentTree`); the folder path is derived and added as an include entry, then a scan is triggered.

### Settings

[SettingsFragment.kt](app/src/main/java/com/audiocat/ui/settings/SettingsFragment.kt) renders from the single `AppSettings` snapshot.

- **Scanning**: auto-scan toggle, "Scan now", "Full rescan", last-scan time, add folder, and a per-folder list with an include/exclude toggle and remove. Excluded folders take precedence over included ones; an empty include list means every volume.
- **Library**: track art quality (Small/Medium/Large → 256/512/1024 px), behaviour for newly found files, default sort order, and the length threshold (10 s / 30 s / 60 s / 120 s) that decides which files count as songs. The threshold is applied by the scanner, so a scan drops the tracks that are shorter than it, and a dropped track takes its hidden (unlisted) state with it: the files stay on the phone, but they leave the library, so the threshold and the library have to agree - a library that holds half-minute clips needs the threshold at 10 s.
- **Playback**: shuffle by default, repeat mode, crossfade (off / 2 s / 4 s / 8 s / 12 s), resume on headphone connect, pause on headphone disconnect.
- **Appearance**: theme follow-system / light / dark, applied through `AppCompatDelegate`. The flip happens after the picker closes and costs exactly one activity recreation.
- **Advanced**: app version, clear artwork cache, reset all settings.
- **Privacy**: an in-app note that the app is offline.

The page is built once and afterwards only its values are rewritten: changing a setting does not tear the page down and put it back together in front of the user.

## Audio-only design

Video decoding is avoided by construction, not by convention:

1. **No video renderer.** [PlaybackService.kt](app/src/main/java/com/audiocat/playback/PlaybackService.kt) builds the player with `DefaultRenderersFactory` in its default configuration, which installs audio and text renderers only. `setExtensionRendererMode(EXTENSION_RENDERER_MODE_OFF)` keeps extension renderers out, and `setVideoEffects` is never called.
2. **No surface, ever.** The project contains no `SurfaceView`, no `TextureView` and no call to `setVideoSurface`; media items carry the track's URI (a MediaStore `content://` URI, or a `file://` URI after an in-app rename) plus metadata from the library DB, so a video container is played as an audio stream.
3. **Only the first audio track is inspected.** [TrackMetadataReader.kt](app/src/main/java/com/audiocat/scanner/TrackMetadataReader.kt) opens a `MediaExtractor`, walks the tracks and returns the format of the first track whose MIME type starts with `audio/`, releasing the extractor in a `finally` block. Video codecs are never instantiated. The scan pipeline calls it during enrichment for sample rate, bit rate and channel count.
4. **Audio-tuned buffering.** `DefaultLoadControl` uses 15 s / 60 s min/max buffers with a 500 ms start threshold, which is cheap because there is no video stream to feed. Notification metadata is supplied by the app rather than parsed by the player.

## Privacy and offline operation

The activity is locked to portrait, but the layouts must still survive a square window: the platform ignores the lock above 600dp smallest width (the foldable case) and `configChanges` means such a resize recreates nothing.

[AndroidManifest.xml](app/src/main/AndroidManifest.xml) deliberately declares **no `android.permission.INTERNET`**. Without it the platform cannot open a socket on the app's behalf, so offline operation is enforced by the OS rather than by convention. There are no analytics, ads, accounts, trials or in-app purchases. All state is local: the Room database (`audiocat.db`), SharedPreferences for settings, small JPEG artwork files in the app cache, and the queue snapshot in the app's private files directory. `android:allowBackup="false"` and `fullBackupContent="false"` keep that state off cloud backups.

The manifest declares only what playback needs: `READ_MEDIA_AUDIO` / `READ_MEDIA_VIDEO` / `READ_MEDIA_IMAGES` (Android 13+ per-type grants), legacy `READ_EXTERNAL_STORAGE` (maxSdk 32) and `WRITE_EXTERNAL_STORAGE` (maxSdk 29), `POST_NOTIFICATIONS`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `WAKE_LOCK` and `MODIFY_AUDIO_SETTINGS`. Images are included because cover art usually sits next to the audio rather than inside it, and a phone will not let an app list a folder it does not own. Media3 merges in `ACCESS_NETWORK_STATE`, which only reads connectivity state; it grants no socket, and `INTERNET` remains absent.

## Building

Prerequisites: JDK 17, an Android SDK with platform 36 and build-tools 36.0.0, and a `local.properties` that points at that SDK, for example:

```properties
sdk.dir=/path/to/Android/Sdk
```

Then, from the project root:

```bash
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk
export GRADLE_USER_HOME="$PWD/.gradle-home"
./scripts/make-keystore.sh      # once, creates keystore/audiocat.jks
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease
./gradlew :app:testDebugUnitTest
```

- `GRADLE_USER_HOME` is pointed at a project-local directory on purpose, so builds do not depend on a writable `~/.gradle` or `~/.android`.
- [make-keystore.sh](scripts/make-keystore.sh) generates `keystore/audiocat.jks` and `keystore/keystore.properties` inside the project. Both debug and release builds reuse that key, so a locally built release APK stays installable. If the keystore is absent, [app/build.gradle.kts](app/build.gradle.kts) simply configures no signing config.
- Release builds enable R8 minification and resource shrinking with `proguard-rules.pro`; debug builds get the `.debug` application-id suffix and no minification.
- [gradle.properties](gradle.properties) enables the configuration cache, parallel execution and caching, and runs the Kotlin compiler in-process.
- Room schemas are exported through KSP to `app/schemas` (`room.schemaLocation`), with `room.generateKotlin=true`.

## Architecture

```
app/src/main/java/com/audiocat/
├── AudioCatApp.kt      Manual dependency container (settings, DB, scanner, file ops)
├── MainActivity.kt     Three-page pager, bottom navigation, permissions
├── data/               SettingsStore + AppSettings; data/db holds Room entities and DAOs
├── scanner/            MediaStore query, ScanPlanner, ScanCoordinator, metadata, artwork cache
├── playback/           PlaybackService (MediaSessionService), queue model, controller bridge
├── files/              RenamePlanner (pure), FileOperations (disk + MediaStore), file manager
├── ui/common/          ArtworkLoader, Formatters, ThemeController, Motion, row diffing
├── ui/playing/         Player screen, queue and playlist adapters, cover sheet, picker
├── ui/files/           Library rows, batch-rename dialog, RenameRunner
├── ui/songs/           Lists screen, the songs of one list, filter controls, selection bar
└── ui/settings/        Settings screen and scan-folder adapter
```

The playback service is the single owner of the queue. The UI reaches transport controls and session state through a `MediaController` wrapped by [PlayerConnection.kt](app/src/main/java/com/audiocat/playback/PlayerConnection.kt); the parts the session protocol does not model - drag-to-reorder queue and the speed picker - go through the service's local binder ([PlaybackService.kt](app/src/main/java/com/audiocat/playback/PlaybackService.kt), `ACTION_LOCAL_BIND`). `ScanCoordinator` is the single owner of scanning, guarded by a mutex so auto-scan and manual scan cannot run concurrently.

## Testing and verification

The test sources live in [app/src/test](app/src/test):

- [QueueEngineTest.kt](app/src/test/java/com/audiocat/playback/QueueEngineTest.kt) — pure JVM tests for queue arithmetic: replace/start-index clamping, next/previous, repeat and shuffle behaviour, play-next insertion, removal cursor fix-ups, drag-move cursor tracking, and the shuffled permutation.
- [ScanPlannerTest.kt](app/src/test/java/com/audiocat/scanner/ScanPlannerTest.kt) — pure JVM tests for extension classification, path-segment containment (so `/Music/Live` never matches `/Music/LiveBootlegs`), include/exclude precedence, ignored system folders, and incremental planning by size and modification time.
- [RenamePlannerTest.kt](app/src/test/java/com/audiocat/files/RenamePlannerTest.kt) — pure JVM tests for filename sanitising, prefix/suffix, find/replace (case and first-only), sequential numbering, tag-based names, collision resolution, swapped names, and plan validation.
- [LibraryDatabaseTest.kt](app/src/test/java/com/audiocat/data/db/LibraryDatabaseTest.kt) — Robolectric tests against a real in-memory Room/SQLite database: upsert by path, unlisted filtering, search, playlist ordering/append/compaction/reorder, foreign-key cascades, track re-keying with membership preservation, scan folders, sort resolution, and the enrichment backlog (pending queue, non-clearing `applyEnrichment`, full-rescan re-queue).
- [PlaybackStateStoreTest.kt](app/src/test/java/com/audiocat/playback/PlaybackStateStoreTest.kt) — queue snapshot JSON round-trip, corrupt-file degradation, and clearing.

133 tests in total. Run them with `./gradlew :app:testDebugUnitTest`, or run the whole gate with `./scripts/verify.sh` (compile, tests, lint, APKs + size budget, offline-manifest assertion, detekt). The test task redirects Robolectric's `user.home` and Maven repo into `~/.audiocat-testhome` (see [app/build.gradle.kts](app/build.gradle.kts)): Robolectric URL-encodes spaces in the repo path and then cannot read its own cached `android-all` jar, so that directory must never be placed under a path containing spaces.

[Detekt](app/detekt-baseline.xml) runs over `src/main/java` and `src/test/java` with default rules on top of a committed baseline, so it gates *new* code smells rather than re-litigating the tree. Regenerate the baseline deliberately with `./gradlew :app:detektBaseline` when refactoring.

### Verification status

- The tree compiles; all 133 JVM/Robolectric tests pass; `lintDebug` reports zero error-severity findings; `detekt` reports no new smells; debug and release APKs assemble (release APK 2.7 MB, minified with R8) and the merged release manifest confirms no `android.permission.INTERNET`.
- **Verified on a real phone (Honor 9X, Android 10/EMUI):** first scan indexes MediaStore audio + video containers, enrichment extracts embedded artwork, tapping a row plays real audio through the notification/lockscreen session, pause and queue restore across process death work, and all four tabs render. This pass caught three device-only bugs the JVM suite could not: a missing `LayoutManager` on the library list, a bottom-nav mapping that never moved the pager, and millihertz EQ labels.
- **Release build 1.2.0-alpha installed and exercised on the Honor 9X (Android 10 / EMUI 13):** the alpha could not go over 1.1.7 in place - that build was signed with a different key - so the old copy was uninstalled first. The 1.2.0 release adds the batch-selection fix on top of it. The library indexes 6 tracks, all three tabs render, playback runs through the media session with a working "Now playing" notification, the queue can be dragged and the new order survives a force-stop and relaunch, "Most played" and "Recent" count the songs that were really played and every row carries its play count, and the theme flips to light and back to follow-system with exactly one activity recreation - the path that used to need an EMUI workaround. Scrolling the queue rendered 211 frames with 4 janky frames (1.9 %). The only refusal is the one the platform itself makes: Android 10 has no scoped-storage write prompt, so renaming media that another app owns is refused, and the app reports it instead of failing silently.
- **Verified on the release build (minified + resource-shrunk), on the same phone:** it installs, all four tabs render with real data, tap-to-play reaches `state=PLAYING` with the app owning the audio focus, artist and album come through from the audio collection, a gallery image can be attached as a cover and survives the gallery file being deleted, and removing that cover falls back cleanly. This pass caught a crash the debug build never showed: the scan-finished callback was delivered on the scan's worker thread, so the release build threw `IllegalStateException` (media controller off the main thread) the moment a custom cover was removed.
- **Verified on a real phone (Redmi Turbo 4 Pro, Android 16):** the queue restore was re-checked on the release build with a 520-track queue: the queue and the exact position come back across repeated quit/relaunch cycles, a queue entry that the library no longer has still restores on the *same* track instead of the next one, and a queue whose entries are entirely unknown to the library still comes back instead of showing "nothing playing". 137 JVM/Robolectric tests pass, `lintDebug` reports zero error-severity findings, and the release APK assembles at 2.6 MB with no `android.permission.INTERNET` in the merged manifest.
- **Release build 1.1.8 rebuilt, installed and exercised on the Redmi Turbo 4 Pro (Android 16 / HyperOS):** `:app:assembleRelease` and `:app:testDebugUnitTest` both succeed with JDK 21 (Gradle 8.14.3, AGP via the version catalogue); the signed release APK installs over the previous one, the library indexes 520 files (40.9 GB), all four tabs render, and the settings screen reports version 1.1.8. Playback was confirmed through the media session — `state=PlaybackState {state=PLAYING(3), … active}` with the on-screen position advancing to 1:16 — and the play queue sheet lists the restored queue.
- **Release build 1.2.0 installed and exercised on the same phone (Android 17 / HyperOS):** the 1.2.0 build could not go over 1.1.8 in place, because 1.1.8 was signed with a different key, so the old copy was uninstalled first — the upgrade path a user of an older build has to take as well. The library indexes 293 tracks (13.5 GB), all three tabs render, the queue can be dragged and the order survives, a list opens and closes with a fade, the selection bar slides up, the settings page keeps its scroll position when a value changes, and the theme was flipped to light and back to follow-system on the shipped binary. Skipping five tracks in a row rendered 1342 frames with 2 janky frames (0.15 %), and a drag reorder stayed at 3.4 %. No `FATAL EXCEPTION`, `ANR` or `VerifyError` in logcat, and the merged release manifest still declares no `android.permission.INTERNET`. The screenshots in this README were first taken from that build on that device; they were retaken from 1.2.0rev2 once the equaliser was gone.
- **The 1.2.0 batch selection fixed and re-checked on the shipped APK (Redmi Turbo 4 Pro, Android 17 / HyperOS):** the selection bar now shows how many rows are picked and the rows themselves carry the tick, a batch unlist drops the visible count from 266 to 263 and clears the bar, and a relist puts them back. The chip row in "All music" now covers the whole library: "Listed" (263) is the default view, "Unlisted" (30) finally lists the tracks the user hid, and the two add up to the 293 files on the phone. The list ends the selection with the rows that leave it, so the bar never counts rows that are no longer there. The remaining overlay on a long press is the phone's own text bubble (HyperOS shows one over any text), not the app's.
- **The split Listed/Unlisted filter checked on the shipped APK (Redmi Turbo 4 Pro, Android 17 / HyperOS):** the row of chips became two split controls - "Listed | Unlisted" as one button with a divider down the middle, exactly one side selectable, and "Audio | Video" as an optional pair beside it. The "All" chip is gone: "Listed" (213 tracks on the test phone) is already the whole visible library, and "Unlisted" (80) holds the tracks the user hid. The screenshot above is that row on the shipped build.
- **The start-of-track burst fixed and measured on the shipped APK (Redmi Turbo 4 Pro, Android 17 / HyperOS):** 1.2.0 gave the decoder full gain the instant a track became ready - `crossfadeMs` defaults to 0, so the fade-in was skipped and `player.volume` was set to 1f - and the pause path put the gain back to full for the next resume, which a resume never re-faded because it produces no new `STATE_READY`. The play button goes through the `MediaController`, so the service's own play path was bypassed entirely on a resume. Measured through `dumpsys media.audio_flinger`: the published 1.2.0 jumps from silent straight to the full `-54 dB` track gain the moment a track starts, while the fixed build ramps `-inf → -65 → -57 → -54 dB` over ~400 ms. With the media stream muted the fixed build holds the gain at `-inf` and the port muted, and the sound returns gently (`-inf → -74 → -56 → -54 dB`) once the user unmutes. The player is also created with a gain of zero now, so the samples that leave the decoder before the app is told playback began are silent.
- **1.2.0rev1: the burst fixed after a restart too (Redmi Turbo 4 Pro, Android 17 / HyperOS):** the cold start was the case the first fix missed. `applySettings()` runs in `onCreate()` and asks for the full gain, and `setLevel()` obeyed - so a service that had just been created (the app killed and opened again) left the player at full volume while nothing was playing. The decoder hands its first samples over before the app is told that playback began, and those samples went to the speaker at full strength. The rule now lives in one place: `setLevel()` holds the gain at zero while nothing is playing, whatever the caller asks for. The proof is in the audio track itself: through `dumpsys media.audio_flinger`, the 1.2.0 build creates its audio track at the full `0 dB` track volume - one sample, about 60 ms, before the app drops it to silence - while 1.2.0rev1 creates the track at `-inf` and keeps it there until the ramp. The app's own timeline says the same thing: 1.2.0 logs `setLevel asked=1.0 playing=false → vol=1.0` in `onCreate()`, 1.2.0rev1 logs the very same call and keeps `vol=0.0`. The gain is therefore zero from the moment the service is created, so the samples the decoder hands over before the app is told that playback began stay silent in every path: a cold start, a warm start, a resume and a seek.
- **The burst was never video-specific (Redmi Turbo 4 Pro):** the user's own guess was that only video files trigger it. The mechanism turned out to be the gain, not the format: the same full-gain window existed for every file, and a video's opening is simply louder, so the same defect is much easier to hear there. The clip used for the test peaks at `-5.6 dBFS` in its first second (already `-12.6 dBFS` in its first 200 ms), against `-5.7 dBFS` for the first 300 ms of an mp3 - the same kind of opening. With the fix, a cold start of that video ramps the track gain `-inf → -40 → -36 → -32 → -30 dB` over ~400 ms, and an mp3 ramps `-inf → -37 → -31 → -28 → -25 → -23 dB`; the absolute numbers differ only because the phone's own volume was at a different level during the two runs, the ramp is the same either way.
- **The burst was the equaliser after all (Redmi Turbo 4 Pro, Android 17 / HyperOS):** the last burst that survived 1.2.0rev1 had nothing to do with the gain. Audio Cat created a platform `Equalizer` on its audio session, and Android shares one equaliser state across every app on the phone, so the engine inherited the device's own curve - measured on the test phone as `[3.0, 0.0, 0.0, 0.0, 3.0]` dB, a +3 dB bass and treble boost nobody asked for. Inserting the chain also puts the audio through the vendor's DSP, and that arrived as a swell when the first track after a restart began: audible on a quiet clip, and never heard from another player, because other players insert no chain at all. The whole effects subsystem - the engine, the screen, the adapters, the preset storage and its two settings - has been removed, so the app's audio path is raw again. Confirmed on the phone: no `EqualizerBundle` in `dumpsys media.audio_policy` while a clip plays, and the burst is gone when the app is quit and restarted.
- **The documentation pass (Redmi Turbo 4 Pro, Android 17 / HyperOS):** every screenshot in this README was retaken from the shipped 1.2.0rev2 build - the player page is the queue, the Lists tab, the songs of one list with the split Listed/Unlisted and Audio|Video controls, the add-to-playlist sheet, and the settings page in two parts, whose second half reads "Version 1.2.0rev2". The shots are in the dark theme, the system status bar is cropped, and the track titles and the covers that came from the phone's own media are mosaicked, so nothing personal is shown.
- **Still unverified on-device:** the Android 11+ scoped-storage rename consent dialog has not been exercised on the Redmi Turbo 4 Pro (Android 17) - it only appears when the app renames media that another app owns - and the Bluetooth headset buttons are untested on both phones.
- [robolectric.properties](app/src/test/resources/robolectric.properties) pins `sdk=35` because Robolectric does not yet support API 36.

## Known limitations

- **Crossfade is a volume fade, not a true crossfade.** ExoPlayer cannot overlap two decoders, so the code cannot cross-fade two tracks. The service ramps the gain in over 10 steps on every start - 400 ms with crossfade off, half the crossfade length with it on - and ramps out before a manual pause (`pauseWithFade`). There is no overlap between consecutive tracks. The ramp is tied to the *playback* rather than to the crossfade setting: it exists because a decoder hands over its first samples before the app is told that playback began, and a file that opens loud used to reach the speaker at full gain.
- **Pitch and speed** are ExoPlayer `PlaybackParameters`, enabled with `setEnableAudioTrackPlaybackParams(true)` and `setEnableAudioOutputPlaybackParameters(true)`. They are driven from the player page's speed button and stored in the settings.
- **Data identity is the file path.** `Track` is keyed by `path` ([Track.kt](app/src/main/java/com/audiocat/data/db/Track.kt)). A rename re-keys the row inside one transaction: [FileOperations.kt](app/src/main/java/com/audiocat/files/FileOperations.kt) captures playlist memberships, deletes the old row (which cascades into `playlist_tracks`), inserts the row under the new path, and restores the memberships. Batch renames are applied in two phases (every file to a unique temporary name, then to its final name) to avoid ordering hazards, and are validated against the real directory listing first.
- **Scoped storage consent.** A rename of public media can be refused by the platform. On Android 11+ the operation throws `WriteConsentRequired` with a `MediaStore.createWriteRequest` `IntentSender`, and `RenameRunner` in [BatchRenameDialog.kt](app/src/main/java/com/audiocat/ui/files/BatchRenameDialog.kt) launches the one-time prompt and retries the plan on approval. On Android 10 there is no such prompt - the write-request API arrived with Android 11 - so renaming or deleting media that another app owns is refused outright, and the app says so rather than pretending it worked. Files the app owns itself are renamed normally on every version.
- **Scan enrichment is a budgeted backlog.** `LibraryScanner.scan()` indexes rows from MediaStore columns first, then drains an enrichment backlog capped at 300 files per run (`ScanResult.enriched`); "Full refresh" ignores the cap and re-reads every file, which is the only way a user gets a definitive answer. Each file gets `ArtworkStore.ensure` (embedded cover, a picture next to it, or a first video frame as a lazy fallback), `TrackMetadataReader` audio-stream fields and embedded lyrics, written through `TrackDao.applyEnrichment`, which never clears already-stored values and never overwrites a cover the user chose. The `enrichment_attempted` column makes it idempotent: files that genuinely have no cover art are not re-read on every scan, while rows whose cached thumbnail vanished with the cache are queued again. Note that lyrics are read into the `lyrics` column but no screen displays them yet.
- **Two stored settings have no consumer.** `watchFolders` and `dynamicColour` are persisted in [SettingsStore.kt](app/src/main/java/com/audiocat/data/SettingsStore.kt) and read by nothing; `dynamicColour` is also not exposed in the Settings UI. The others in that file do have live consumers: `newFileBehaviour` drives `NewFilePolicy` at index time, `resumeOnHeadphones` gates the reconnect-and-play path in [PlaybackService.kt](app/src/main/java/com/audiocat/playback/PlaybackService.kt), and `pauseOnHeadphonesDisconnect` gates the app's own `BECOMING_NOISY` receiver - though the player's `setHandleAudioBecomingNoisy(true)` also pauses on unplug independently of that toggle, so switching it off does not keep audio playing through a pull. The auto-scan interval (default 15 minutes) is consumed but has no UI. Playback state is restored paused, by design, to avoid surprising the user and to respect background-start limits.
- **Schema resets.** The Room database is at version 6 and registers explicit migrations from version 4 on (4→5 adds the play counter, 5→6 adds the moment a track was last played), so an upgrade from a shipped build carries the playlists and the unlisted flags over untouched. `fallbackToDestructiveMigration(dropAllTables = true)` is still configured as the safety net for a schema that was never shipped: coming from a 1.1.x build the local database is dropped and rebuilt, which loses the play counts and the playlists. The library itself is re-indexed from MediaStore, so no file is lost.

## Roadmap

The following are listed in the "Future Enhancements" section of [app_plan.md](app_plan.md) and are **not implemented**:

- Sleep timer.
- Export extracted audio as standalone files (opt-in).
- Lyrics import/sync UI.
- Home-screen widget.
- More theme options.
