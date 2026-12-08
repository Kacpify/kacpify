# Kacpify

Native Android music client built in Jetpack Compose + Material 3 — synced two-way with your real Spotify account, powered by YouTube Music studio audio, and tuned to stay smooth even on budget 2020 hardware.

**Website & Latest Download:** [https://kacpify.github.io/kacpify/](https://kacpify.github.io/kacpify/)

## Key Features

- **Real Two-Way Spotify ↔ Kacpify Sync**:
  - Liking or unliking any song in Kacpify (including tracks discovered via YouTube Music Search, Explore, or Radio) immediately resolves its Spotify ID and syncs to your real Spotify Liked Songs via a 4-tier Pathfinder + Web API cascade.
  - Durable Room outbox queue (`pending_spotify_likes`) ensures likes/unlikes made offline or during token refresh are never lost.
  - Automatic Spotify → Kacpify reconciliation on startup, foreground resume, and lightweight periodic checks mirrors both additions and removals without overwriting unsynced local actions.
- **Zero-Lag 2020-Hardware Optimization**:
  - Automatic hardware tier detection (`Lite`, `Balanced`, `Ultra`) with manual override in Settings (`Performance Mode`).
  - Completely skips offscreen full-screen `GraphicsLayer` recording on Android 8–12 and low-RAM devices.
  - One-shot 48×48 pre-blurred album-art backdrops, explicit RGB_565 Coil decode sizing, and low-RAM cache caps.
- **Autofocus Time-Synced Lyrics**:
  - Live LRCLIB lyrics automatically focus and glide to the active line in both full-screen Lyrics and Now Playing without 4Hz list recompositions.
- **In-App Auto-Updater**:
  - Automatically checks [GitHub Releases](https://github.com/Kacpify/kacpify/releases/latest), streams the latest APK with progress, and installs via Android `FileProvider`.
- **Background Playback & Offline Downloads**:
  - Media3 ExoPlayer + `MediaSessionService`, studio audio matching (ATV/ISRC), offline downloads, local playlists, sleep timer, and playback speed.

## Building Locally

```bash
./gradlew testDebugUnitTest assembleDebug assembleRelease --no-configuration-cache
```

APKs are output to:
- `app/build/outputs/apk/debug/app-debug.apk`
- `app/build/outputs/apk/release/app-release.apk`

## Consistent Release Signing (Recommended for In-App Updates)

Android allows in-place APK upgrades when releases share the same signing key. Set these optional GitHub repository secrets in **Settings → Secrets and variables → Actions** for persistent release signing:

- `KACPIFY_KEYSTORE_BASE64`
- `KACPIFY_KEYSTORE_PASSWORD`
- `KACPIFY_KEY_ALIAS`
- `KACPIFY_KEY_PASSWORD`
