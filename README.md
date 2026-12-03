# AURA MUSIC

A native Android offline music player with a dark liquid-glass-inspired interface.

## Scope
- Plays audio files stored on the device; no streaming APIs, backend, or account required.
- Scans the Android MediaStore audio library after the user grants permission.
- Includes a custom Compose interface, search, library list, and basic playback controls.
- Later milestones: playlists, favourites, queue, lyrics, equalizer, sleep timer, and MediaSession background playback.

## Open in Android Studio
1. Open this repository as a project.
2. Use Android Studio's embedded JDK (17 or newer).
3. Allow Gradle sync to download dependencies.
4. Run the `app` configuration on an Android device or emulator (API 26+).

The app requests access to local audio files only. It does not upload or transmit music files.


## APK builds
Debug APKs are built automatically by GitHub Actions on pushes. See the Actions tab for the latest build artifact.
