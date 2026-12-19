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

## Final phase — Personal Features & Connectivity

This phase builds on the Phase 3 viewing experience.

### Personal features
- Viewing history records playback sessions and watched time locally.
- Viewing stats show all-time sessions, completed sessions, watched time, and a current-year recap.
- Movie and episode detail screens support private, device-local notes.
- Home customization can show or hide the featured title, genre filters, folders, Continue Watching, and Recently Added. Empty sections remain hidden.

### Connectivity
- The local transfer receiver starts only after the user explicitly starts it from the transfer screen.
- The receiver binds to the Wi-Fi interface, displays a temporary eight-digit PIN, and stops after five incorrect PIN attempts or when the transfer screen leaves the foreground.
- Uploads check available storage and verify that the received file is a readable video before importing it.
- SHA-256 duplicate detection prevents the same video from being added twice.
- Optional OMDb lookup requires the user to provide an API key and confirm the lookup; only the title is sent, never the video.
- The library and player remain usable offline.

### Data safety
- Database migration version 9 adds viewing history and notes tables without replacing existing movies, shows, episodes, or media files.
- Backup manifest version 3 includes movie/episode notes and viewing history. Restore maps archive media IDs to the local IDs created or matched during merge.
- Version 1 and version 2 ZIP archives remain supported; those older formats simply do not contain the newer personal-data fields.
- Permanently deleting a movie or episode also removes its private note and viewing-history rows in the same database transaction.

### Branding
- A native vector mark is currently used for the launcher icon and main app header. The supplied 4608 × 2592 artwork has not yet been embedded as the full-resolution raster banner.

## Build
GitHub Actions builds `app-debug.apk` on push (Java 17, Gradle 8.9). Download the artifact from the workflow run and install it.

Or locally: `./gradlew assembleDebug` with Android SDK 35.
