# Architecture

Technical overview, security invariants, and build gates for **Hoshimi (星見)**.

## Hard Constraints

- **SDK Targets**: `minSdk = 29` (Android 10+), `targetSdk = 37`, Java 21.
- **Native Libraries**: Release APK is enforced at build time by `:app:verifyReleaseApkGate` (**zero `.so` native libraries**).
- **Dependency Guard**: `:app:verifyForbiddenDependencies` fails the build if prohibited libraries (such as Compose, CameraX, `androidx.preference`, `security-crypto`, or SQLCipher) enter `releaseRuntimeClasspath`.
- **UI Architecture**: Pure AndroidX View + ViewBinding + Material 3 + `RecyclerView` (`ListAdapter`/`DiffUtil`) + `ViewPager2`, using system fonts plus a minimal subsetted display font (`Hoshimi WenKai Light`).
- **Activity Footprint**: Consolidated to 12 Activity entry points (10 `AppCompatActivity` UI screens: `ShellActivity`, `WelcomeActivity`, `CustomTabActivity`, `LibraryActivity`, `DownloadsActivity`, `SettingsActivity`, `UserScriptsActivity`, `ScannerActivity`, `PdfViewerActivity`, `AiAssistantActivity`, plus 2 lightweight `ComponentActivity` trampolines: `TrampolineActivity`, `SearchActivity`), with secondary management screens hosted as `@AndroidEntryPoint` Fragments inside `SettingsActivity`.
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
| `shell` | `ShellActivity` and focused collaborators (omnibox, dialogs, ad marking, `GM_*` & internal bridges, web prompt pill, incognito chrome) |
| `tabs` | `TabManager`, RAM-adaptive `TabFreezePool` (50-tab cap), `TabStateStorage`, `IncognitoProfileManager` |
| `webview` | `HoshimiWebView`, client/chrome callbacks, `WebPageInjectedScripts`, `RenderCrashGuard`, `SslErrorSessionStore` |
| `internal` | `WebViewAssetLoader` routes (`home.html`, `error.html`) and CSP / frame-busting headers |
| `bridge` | 128-bit token JS bridge, lock-free `BridgeMemoryStore`, per-session `Symbol` callback dispatch |
| `routing` | Explicit `ShellIntents`, zero-blocking `TrampolineActivity` / `SearchActivity`, `RoutingFastPrefsCache`, URL resolver |
| `site` | Per-site config overrides, `SiteSettingsFragment`, and priority resolver |
| `adblock` | Network rule engine, cosmetic CSS injection, interactive element marking, `AdBlockFragment` |
| `userscript` | Header parser, URL matcher, `GM_*` sandbox bridge, single-Activity `UserScriptsActivity` |
| `download` | Chunked resumable downloader, MediaStore/SAF targets, `blob:` stream, `DownloadService`, `DownloadsActivity` |
| `library` | Native bookmarks and browsing history (`LibraryActivity`, `BookmarksFragment`, `HistoryFragment`) |
| `read` | Reader mode extractor and foreground TTS `ReadAloudService` (with transient audio-focus resume) |
| `pass` | `AndroidKeyStore` AES-GCM `FieldCrypto`, `PasswordVaultFragment` (dynamic `FLAG_SECURE`), fail-closed `DeviceAuthHelper` |
| `scanner` | Zero-`.so` Camera2 + ZXing live/gallery QR & barcode scanner (`ScannerActivity`) |
| `pdf` | Bounded native `PdfRenderer` viewer (`PdfViewerActivity`) with canonical/FD URI path confinement |
| `ai` | Streaming assistant supporting OpenAI-compatible and Anthropic Messages SSE protocols (`AiAssistantActivity`) |
| `backup` | Mandatory WinZip AE-2 (AES-256) password-protected ZIP backup/restore (`EncryptedZipArchive`), HTML bookmarks, CSV passwords (`BackupRestoreFragment`) |
| `customtabs` | Lightweight Custom Tabs viewer (`CustomTabActivity`) sharing main ad-block, site-config, and privacy enforcement |
| `network` | Synchronized WebView/OkHttp `ProxyManager`, per-tab `NetworkLogStore`, and `NetworkLogFragment` |
| `onboarding` | First-run `WelcomeActivity` (theme palette selection, notification permission, terms & privacy consent) |
| `settings` | Lazily-built hub-and-spoke `SettingsActivity` + standalone Fragment host, `ThemeColorPickerFragment`, OSS catalog |
| `search` | Omnibox & home search suggestion service, parser, and local search history store |
| `cache` / `tools` | Two-tier `FaviconCache`, progressive `WebPageTranslator` (Microsoft / Caiyun / Google), MHT/PDF/image helpers |
| `video` / `gesture` | Fullscreen HTML5 video gesture overlay, PiP bridge, bottom-bar tab swipe gestures |
| `shortcut` / `widget` | Pinned launcher web shortcuts and standard/translucent home-screen search widgets |
| `data` / `di` / `events` / `legal` / `security` / `ui` / `util` | Room entities/DAOs, DataStore preferences, Hilt modules, transient event bus, legal dialogs, Nippon palette & motion tokens, shared bounded IO/atomic file/SHA-256 helpers |

Debug-only browser test playground (`DebugLabServer`) resides in `app/src/debug/` and is excluded from release builds.

## Key Engineering & Security Invariants

### Multi-Tab Pool & Renderer Crash Recovery
- Active WebViews are hosted inside a single `FrameLayout` (never `ViewPager2`), capped at 50 open tabs (`TabManager.MAX_TAB_COUNT`).
- `TabFreezePool` sizes the live WebView cap (6–20) and thumbnail cache budget dynamically from device RAM (`ActivityManager.MemoryInfo`), trimming down under `onTrimMemory`.
- Excess normal tabs are frozen using `saveState()` on the UI thread and serialized asynchronously off the main thread (`NonCancellable` on `HoshimiApplication.appScope`) into `files/tabs/<id>.state`.
- `onRenderProcessGone()` always returns `true` and delegates to `RenderCrashGuard` (auto-reload once, then crash placeholder banner on repeated failures).

### Incognito Isolation
- Uses `androidx.webkit` Multi-Profile (`ProfileStore` + `WebViewCompat.setProfile()`) when supported — including transient `onCreateWindow` popup transport WebViews — falling back to non-persistent mode on legacy WebViews.
- Incognito tab freeze bundles reside strictly in RAM inside `TabManager` (`TabStateStorage` has no incognito disk directory) and transfer across configuration changes through `IncognitoSessionTransfer`.
- `HoshimiApplication.onCreate()` deletes any stale `"incognito"` profile on the UI thread using `IncognitoProfileManager.deleteStaleProfileIfNeeded()` (gated by a dirty flag to avoid pre-warming Chromium unnecessarily), and `TabManager.destroy(preserveIncognitoProfile = !isFinishing)` preserves the profile across `recreate()`.
- Incognito tabs skip history writes, `FaviconCache` memory/disk reads, writes, and network fetches, `onSaveInstanceState` URL persistence, remote search suggestions, password capture prompts, and download `Cookie` persistence.

### Internal Pages, JS Bridge & Intent Boundaries
- Internal HTML assets (`home.html` and `error.html`; bookmarks use native `LibraryActivity`) are served over `https://appassets.androidplatform.net/hoshimi/` using `WebViewAssetLoader` with `X-Frame-Options: DENY`, `X-Content-Type-Options: nosniff`, and a strict `Content-Security-Policy`.
- External pages are blocked from navigating to `appassets.androidplatform.net`.
- `HoshimiJsBridge` and `HoshimiGmBridge` validate a native-issued 128-bit random token, permission mask, and invoking tab origin on every call. Synchronous `call()` reads only lock-free in-memory snapshots; async callbacks and page-helper policy updates authenticate through per-session random tokens/Symbols inside private closures.
- `AdBlockRuleEngine.buildValidatedMarkedCosmeticRule` binds interactive ad-marking rules strictly to the authoritative tab origin and rejects CSS/rule-injection metacharacters (`{}`, newlines, `</style`, rule separators).
- `ShellIntents` attaches a process-scoped 128-bit token so `ShellActivity` distinguishes internal actions from untrusted external callers. `TrampolineActivity` and `SearchActivity` read `RoutingFastPrefsCache` with zero main-thread blocking and reject `javascript:`, `file://`, `data:`, `inline:`, and internal `FileProvider` URIs.
- `PdfViewerActivity` enforces `PdfUriSecurityPolicy` on both resolved paths and opened `/proc/self/fd/<fd>` targets to prevent symlink/TOCTOU reads of private app directories.
- `file_paths.xml` exposes only dedicated `downloads/` and `shared_images/` subdirectories.

### Credentials & Backups
- Sensitive database fields (`pass.password_enc`, `backends.token_enc`) are encrypted with `AndroidKeyStore` AES-GCM (`FieldCrypto`).
- Local full backups require a user-supplied archive password and are written/verified as standard WinZip AE-2 (AES-256 + HMAC-SHA1) archives (`EncryptedZipArchive`), pre-validating payloads and staging script files before committing atomically inside `database.withTransaction`.
- `DeviceAuthHelper` fails closed whenever a device lockscreen is configured (including API 29 using `setDeviceCredentialAllowed(true)`).
- `SettingsActivity` dynamically applies `WindowManager.LayoutParams.FLAG_SECURE` before committing `PasswordVaultFragment` (both standalone and in-settings) and tags copied password clips with `ClipDescription.EXTRA_IS_SENSITIVE`.
- `android:allowBackup="false"` is paired with explicit excludes in `data_extraction_rules.xml` under both `<cloud-backup>` and `<device-transfer>`.

### Downloads & Foreground Services
- Range probes and chunk requests explicitly send `Accept-Encoding: identity` and enforce `HTTP 206` on multi-chunk ranges (gracefully restarting single-chunk `HTTP 200` servers from offset 0).
- Disk writes invoke `FileChannel.force(false)` before Room progress updates.
- `blob:` downloads serialize chunk/finish/abort calls onto a single-threaded IO dispatcher and abort active sessions when tabs close.
- `DownloadService` guards `stopSelfIfIdle()` against in-flight `ACTION_RESUME_ALL` commands and implements Android 15+ `onTimeout()` without blocking the main thread.
- `ReadAloudService` passes long article text through an in-memory reference instead of Binder `Intent` extras to avoid `TransactionTooLargeException`, preserves audio focus across `AUDIOFOCUS_LOSS_TRANSIENT` interruptions, and auto-resumes on `AUDIOFOCUS_GAIN`.

## Build & Verification

Requires JDK 21 and Android SDK.

```bash
# Run JVM unit tests
./gradlew :app:testDebugUnitTest

# Build debug APK
./gradlew :app:assembleDebug

# Compile instrumented test sources
./gradlew :app:compileDebugAndroidTestKotlin

# Run release zero-.so and dependency gates
./gradlew :app:verifyReleaseApkGate
```

## Third-Party Notices

Full runtime library and font notices are maintained in-app under **Settings → About Hoshimi → Open Source Licenses** (`OssLicensesCatalog.kt`) and bundled at `app/src/main/assets/licenses/OFL.txt`.
