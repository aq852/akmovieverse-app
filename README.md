# AkMovieVerse Android App

Lightweight native Android WebView wrapper (Kotlin + Gradle) for **AkMovieVerse**, built for fast streaming, zero-dead-app mirror failover, and native download/external-player integrations.

> Official Telegram Channel: [@AkMovieVerse](https://t.me/AkMovieVerse)

## Features

- **Material 3 Dark Theme & Custom Splash**: `#090d16` dark canvas, `#0ea5e9` sky-blue accent, adaptive launcher icon, and Android 12+ SplashScreen API.
- **Auto-Failover & Remote Domain Config**: Fetches `domains.json` from `aq852/aonestream` (if present), falls back to built-in mirrors (`akmovieverse.vercel.app` and `aonestream.netlify.app`), and pings `/api/health` (3s timeout) to load the fastest healthy server.
- **Fullscreen Video Player**: Hardware-accelerated WebView with `WebChromeClient.onShowCustomView`, automatic landscape orientation lock, and immersive system bars.
- **Native Ad & Popunder Blocker**: Blocks third-party popunder/redirect ads from embed iframes (`shouldOverrideUrlLoading`, `shouldInterceptRequest`, `onCreateWindow`) while keeping AkMovieVerse and legitimate video embeds working.
- **1DM, Magnet & Telegram Integration**: Routes direct media/download links to `1DM+` / `1DM` / `1DM Lite` (with `DownloadManager` fallback), `magnet:` links to installed torrent apps, and `t.me/` links to Telegram.
- **In-App Auto-Updater**: Checks GitHub Releases API on launch and downloads/installs newer `.apk` releases in-app via `FileProvider`.
- **Real-Time Offline Monitor**: Uses `ConnectivityManager.NetworkCallback` to show a clean dark offline screen and auto-resume when connectivity returns.
- **Cloud APK Builds**: GitHub Actions workflow (`.github/workflows/build-apk.yml`) automatically builds Debug & Release `.apk` artifacts on every push to `main`, and publishes a GitHub Release on `v*` tags.

## Building Locally

Requires **JDK 17**, **Gradle 8.10+**, and **Android SDK (API 35)**:

```bash
gradle assembleRelease
```

The built APK will be at `app/build/outputs/apk/release/app-release.apk`.

## Releasing a New Version

1. Bump `versionCode` and `versionName` in `app/build.gradle.kts`.
2. Commit and push a version tag:
   ```bash
   git tag v1.0.1
   git push origin v1.0.1
   ```
3. GitHub Actions will build the APK and attach it to the new GitHub Release, triggering the in-app updater for existing users.
