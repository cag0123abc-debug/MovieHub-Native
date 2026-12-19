# MovieHub Native

Android app (Kotlin) that **moves** videos into its own private storage, so they stay playable inside MovieHub even if the original file is gone. No streaming from the gallery, no account, no cloud.

- Import = verified copy (size + SHA-256) -> delete original (when Android permits; otherwise the app tells you the original was kept)
- Built-in Media3/ExoPlayer player, fullscreen, seek, resume position
- Posters auto-extracted from a video frame; title/genre/year/synopsis edited manually
- Search, watchlist, Continue Watching, storage usage + delete-to-reclaim
- Everything offline; files live in the app's private storage (`filesDir/movies`)

Package: `com.antigem.moviehub` - minSdk 24 (Android 7.0+), targetSdk 35.

## Library protection

- Full offline ZIP backups include movie files, posters, folder organization, ratings, watchlist state, and playback progress.
- Restore verifies each video's SHA-256 hash before merging it into the library. Existing video files are not overwritten.
- Legacy metadata-only JSON backups remain supported for files already present on the device.
- Removing a movie moves it to Recently Deleted first. Restore it there, or permanently delete only MovieHub's private copy; source files outside MovieHub are not deleted by these actions.
- Imports keep the source file until the copied video has a committed library record. Completed copies left behind by an interrupted import can be recovered from Cleanup Center.

## TV show library (Phase 2)

- TV shows have their own library and detail screens, separate from the movie grid.
- A show stores its title, year, and description.
- Episodes are imported from local video files into the selected show and assigned season/episode numbers.
- Episode playback uses the existing Media3 player, so playback progress and resume behavior remain shared with the rest of the library.
- Full ZIP backups use manifest version 2 to preserve show records and episode ordering; version 1 backups remain restorable.
- The database migration adds show/episode fields without changing existing movie file paths or IDs.

## Playback experience (Phase 3)

- Playback speed is remembered on the device and restored for the next video.
- Intro and outro start/end points can be marked while a video is playing.
- Optional automatic skipping uses only valid marker pairs and can be disabled at any time.
- Existing movie and episode records are preserved by database migration version 8.

## Final phase (combines former Phases 4 and 5)

This phase begins only after Phase 3 passes its build and regression checks.

### Personal features
- Viewing history, statistics, and yearly recap.
- Customizable home screen.
- Notes attached to movies and TV shows.

### Connectivity
- Local network transfer between devices.
- Optional online metadata lookup; the library remains usable offline.

### Branding
- Integrate the updated MovieHub logo across the Android launcher icon and in-app branding.

## Final phase — Personal Features & Connectivity

This phase combines the former Phase 4 and Phase 5.

### Personal features
- Viewing history records playback sessions and watched time locally.
- Viewing stats show all-time sessions, completed sessions, watched time, and a current-year recap.
- Movie and episode detail screens support private, device-local notes.
- Home customization lets the user show or hide the featured title, genre filters, folders, Continue Watching, and Recently Added sections.

### Connectivity
- Local network transfer starts only when the user opens the transfer screen and starts the receiver.
- A temporary eight-digit PIN protects uploads; five incorrect attempts stop the receiver.
- Another device on the same Wi-Fi network can open the displayed address and upload a video through its browser.
- Transfers are stored in MovieHub private storage and SHA-256 checked for duplicates.
- Optional OMDb lookup requires the user to provide an API key and confirm the lookup; only the title is sent, never the video.
- Online lookup is optional; the library and player continue to work offline.

### Data safety
- Database migration version 9 adds viewing history and notes tables without replacing existing movies, shows, episodes, or media files.
- Notes and history remain on the device and are not included in existing backup archives yet.

### Branding
- MovieHub branding is applied to the launcher icon and main app header using a native vector mark. The supplied 4608 × 2592 artwork remains the intended full-resolution banner asset and has not yet been embedded as a raster resource.
## Build
GitHub Actions builds `app-debug.apk` on push (Java 17, Gradle 8.9). Download the artifact from the workflow run and install it.

Or locally: `./gradlew assembleDebug` with Android SDK 35.
