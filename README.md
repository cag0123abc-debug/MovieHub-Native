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

## Build
GitHub Actions builds `app-debug.apk` on push (Java 17, Gradle 8.9). Download the artifact from the workflow run and install it.

Or locally: `./gradlew assembleDebug` with Android SDK 35.
