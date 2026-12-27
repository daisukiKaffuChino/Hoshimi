# Architecture

Technical overview, security invariants, and build gates for **Hoshimi (星見)**.

## Hard Constraints

- **SDK Targets**: `minSdk = 29` (Android 10+), `targetSdk = 37`, Java 21.
- **APK Size & Native Libraries**: Release APK targets ~3.9 MB and is enforced at build time by `:app:verifyReleaseApkGate` (`<= 6.0 MB`, **zero `.so` native libraries**).
- **Dependency Guard**: `:app:verifyForbiddenDependencies` fails the build if prohibited libraries (such as Compose, CameraX, `androidx.preference`, `security-crypto`, or SQLCipher) enter `releaseRuntimeClasspath`.
- **UI Architecture**: Pure AndroidX View + ViewBinding + Material 3 + `RecyclerView` (`ListAdapter`/`DiffUtil`) + `ViewPager2`, using system fonts plus a minimal subsetted display font (`Hoshimi WenKai Light`).
- **Reproducible Builds**: `dependenciesInfo { includeInApk = false; includeInBundle = false }` is enabled in `app/build.gradle.kts`.

## Tech Stack

| Area | Choice |
| --- | --- |
| Language & Async | Kotlin, Coroutines, `StateFlow` / `SharedFlow` |
| DI & Build | Hilt (KSP), Gradle Kotlin DSL, Version Catalog, R8 full shrinking |
| Persistence | Room (KSP) + exported schemas in `app/schemas/`, Preferences DataStore |
| Networking | OkHttp3 |
| Web & Security | `androidx.webkit`, `androidx.browser`, `androidx.biometric`, `AndroidKeyStore` AES-GCM |
| Scanner & PDF | Camera2 + `ImageReader` + `com.google.zxing:core`, native `PdfRenderer` |

## Package Layout

All application code lives under `app/src/main/java/io/github/daisukikaffuchino/hoshimi/`:

| Package | Responsibility |
| --- | --- |
| `shell` | Main browser Activity, chrome modes, omnibox, page info, menus |
| `tabs` | `TabManager`, LRU freeze pool, state storage, incognito profile manager |
| `webview` | `HoshimiWebView`, client/chrome callbacks, `RenderCrashGuard` |
| `internal` | `WebViewAssetLoader` routes and CSP / frame-busting headers |
| `bridge` | 128-bit token JS bridge, lock-free memory mirror, Symbol callback dispatch |
| `routing` | Explicit `ShellIntents`, exported `TrampolineActivity` / `SearchActivity`, URL resolver |
| `site` | Per-site config overrides and priority resolver |
| `adblock` | Network rule engine, cosmetic CSS injection, interactive element marking |
| `userscript` | Header parser, URL matcher, `GM_*` sandbox bridge, script editor |
| `download` | Chunked resumable downloader, MediaStore/SAF targets, `blob:` stream, `DownloadService` |
| `read` | Reader mode extractor and foreground TTS `ReadAloudService` |
| `pass` | `AndroidKeyStore` AES-GCM `FieldCrypto`, password vault, fail-closed `DeviceAuthHelper` |
| `scanner` | Zero-`.so` Camera2 + ZXing live/gallery scanner |
| `pdf` | Bounded native `PdfRenderer` viewer |
| `ai` | Configurable OpenAI-compatible SSE streaming assistant |
| `backup` | Bounded ZIP backup/restore, HTML bookmarks, CSV passwords |
| `customtabs` | Lightweight Custom Tabs viewer and connection service |
| `widget` | Standard and translucent home-screen search widgets |
| `settings` | Hub-and-spoke settings UI, `色見本` color picker, OSS catalog |
| `ui` | Traditional color palette tokens, motion helpers, theming |

Debug-only spike harnesses reside in `app/src/debug/` and are excluded from release builds.

## Key Engineering & Security Invariants

### Multi-Tab Pool & Renderer Crash Recovery
- Active WebViews are hosted inside a single `FrameLayout` (never `ViewPager2`).
- At most 4 live WebViews are retained; excess normal tabs are frozen with `saveState()` into `files/tabs/<id>.state` off the main thread.
- `onRenderProcessGone()` always returns `true` and delegates to `RenderCrashGuard` (auto-reload once, then crash placeholder banner on repeated failures).

### Incognito Isolation
- Uses `androidx.webkit` Multi-Profile (`ProfileStore` + `WebViewCompat.setProfile()`) when supported, falling back to non-persistent mode on legacy WebViews.
- Incognito tab freeze bundles stay strictly in RAM (never written to disk).
- `HoshimiApplication.onCreate()` purges any leftover temporary incognito state directory and stale `"incognito"` profile after an abnormal exit.
- Incognito tabs skip history writes, `FaviconCache` reads/writes/fetches, `onSaveInstanceState` URL persistence, remote search suggestions, and download `Cookie` persistence. Site cookies dialogs read and clear through the incognito profile's `CookieManager`.

### Internal Pages, JS Bridge & Intent Boundaries
- Internal HTML assets (`home.html`, `error.html`, `bookmarks.html`) are served over `https://appassets.androidplatform.net/hoshimi/` using `WebViewAssetLoader` with `X-Frame-Options: DENY`, `X-Content-Type-Options: nosniff`, and a strict `Content-Security-Policy`.
- External pages are blocked from navigating to `appassets.androidplatform.net`.
- The native JS bridge validates a native-issued 128-bit random token and permission mask on every call. Synchronous `call()` reads only the lock-free `BridgeMemoryStore`; async callbacks are scoped behind per-session `Symbol` keys.
- `ShellIntents` attaches a process-scoped 128-bit token so `ShellActivity` distinguishes internal actions from untrusted external callers. `TrampolineActivity` and `SearchActivity` reject `javascript:`, `file://`, `data:`, `inline:`, and internal `FileProvider` URIs.
- `file_paths.xml` exposes only dedicated `downloads/` subdirectories.

### Credentials & Backups
- Sensitive fields (`pass.password_enc`, `backends.token_enc`) are encrypted with `AndroidKeyStore` AES-GCM (`FieldCrypto`).
- `DeviceAuthHelper` fails closed whenever a device lockscreen is configured (including API 29 using `setDeviceCredentialAllowed(true)`).
- `PasswordVaultActivity` enables `FLAG_SECURE` and tags copied password clips with `ClipDescription.EXTRA_IS_SENSITIVE`.
- `android:allowBackup="false"` is paired with explicit excludes in `data_extraction_rules.xml` under both `<cloud-backup>` and `<device-transfer>`.

### Downloads & Foreground Services
- Range probes and chunk requests explicitly send `Accept-Encoding: identity` and enforce `HTTP 206` with chunk-length bounds before writing.
- Disk writes invoke `FileChannel.force(false)` before Room progress updates.
- `blob:` downloads serialize chunk/finish/abort calls onto a single-threaded IO dispatcher and abort active sessions when tabs close.
- `DownloadService` implements Android 15+ `onTimeout()` for the `dataSync` quota, pausing active workers and flushing Room state before stopping.
- `ReadAloudService` passes long article text through an in-memory reference instead of Binder `Intent` extras to avoid `TransactionTooLargeException`, and abandons prior `AudioFocusRequest` instances before requesting focus.

## Build & Verification

Requires JDK 21 and Android SDK.

```bash
# Run JVM unit tests
./gradlew :app:testDebugUnitTest

# Build debug APK
./gradlew :app:assembleDebug

# Compile instrumented test sources
./gradlew :app:compileDebugAndroidTestKotlin

# Run release APK size (<= 6.0 MB), zero-.so, and dependency gates
./gradlew :app:verifyReleaseApkGate
```

## Third-Party Notices

Full runtime library and font notices are maintained in-app under **Settings → About Hoshimi → Open Source Licenses** (`OssLicensesCatalog.kt`) and bundled at `app/src/main/assets/licenses/OFL.txt`.
