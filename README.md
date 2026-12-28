# CoinCheckerAndroid

An Android app for building a local coin collection from photos and optional titles.

## Scope

- Take photos with the camera or choose existing photos.
- Store coin photos and optional titles locally; titles may be blank or duplicated.
- Browse saved coin photos and titles.

## Changelog

See [CHANGELOG.md](CHANGELOG.md) for release notes.

## Development

The implementation roadmap is tracked in GitHub issues. The app uses native Android development with Kotlin and Jetpack Compose.

### Building

Requirements:

- JDK 17 (Gradle 8.9 cannot run on newer JDKs; AGP 8.5 requires JDK 17)
- Android SDK with Platform 36

```sh
# macOS: point JAVA_HOME at a JDK 17 installation
export JAVA_HOME=$(/usr/libexec/java_home -v 17)

./gradlew assembleDebug   # build the universal debug APK to app/build/outputs/apk/debug/
make install              # install the universal debug APK on a connected device
```

Note: AGP 8.5.0 prints a warning about `compileSdk = 36`; it is expected and the build succeeds.

### Release Build

To build a release APK:

```sh
./gradlew assembleRelease   # build the universal release APK to app/build/outputs/apk/release/
./gradlew bundleRelease     # build the Play App Bundle to app/build/outputs/bundle/release/
```

`assembleRelease` produces one universal APK, `app-release.apk`, containing the native libraries for
`arm64-v8a`, `armeabi-v7a`, `x86`, and `x86_64`. Install the same APK on any supported ABI. The App
Bundle still has ABI splitting enabled so Play can deliver only the matching native libraries.
Language splitting remains disabled because the in-app language switcher requires every language.
See the [historical release app size investigation](docs/app-size.md) for the earlier per-ABI
measurements and the universal-APK size trade-off.

#### Signing Configuration

The release build uses a signing configuration that reads credentials from `local.properties` (gitignored) or environment variables.

**Option 1: Using local.properties**

Add the following to your `local.properties` file (which is gitignored):

```properties
RELEASE_STORE_FILE=/path/to/your/keystore.jks
RELEASE_KEY_ALIAS=your_key_alias
RELEASE_KEY_PASSWORD=your_key_password
RELEASE_STORE_PASSWORD=your_store_password
```

**Option 2: Using environment variables**

```sh
export RELEASE_STORE_FILE=/path/to/your/keystore.jks
export RELEASE_KEY_ALIAS=your_key_alias
export RELEASE_KEY_PASSWORD=your_key_password
export RELEASE_STORE_PASSWORD=your_store_password
```

**Important Security Notes:**
- Never commit keystore files, passwords, or signing credentials to version control
- The `local.properties` file is already in `.gitignore`
- Keep your keystore file secure and backed up
- If you lose your keystore, you will not be able to update your app on the Play Store

#### Release Build Features

- **Minification**: Code shrinking and obfuscation enabled
- **Resource shrinking**: Unused resources are removed
- **Universal APK**: The APK contains all supported ABIs; the AAB supports optimized Play delivery
- **ProGuard rules**: Custom rules in `app/proguard-rules.pro` protect critical classes
- **Backup rules**: Collection data is excluded from automatic Android backups; use **Settings → Data & backup** for an explicit export/restore

### Testing

Test dependencies and the instrumentation runner are configured in `app/build.gradle.kts`; test cases are added per issue.

- Unit tests: `./gradlew testDebugUnitTest`
- Instrumentation tests: `./gradlew connectedDebugAndroidTest` (requires a running device/emulator)

The suite covers repository CRUD and pagination (including a 250-entry collection), coin identity/grouping,
matching thresholds and duplicate-review decisions, navigation, Room reopen/migration paths, real image
storage, corrupt images, resized images, interrupted temporary writes, corrupt cached features, and
backup/restore round trips with conflict and damaged-archive handling.
The image fixtures and their CC0 attribution are in `app/src/androidTest/assets/coin_samples/`.

### Remaining test and matching limitations

- Camera permission denial is tested at the ViewModel boundary; the suite does not revoke the system
  permission programmatically. Process-death interruption is not simulated; cancellation and stale
  temporary-write cleanup are tested separately.
- The ALL view uses pagination. Search and grouped views intentionally load a complete snapshot, so very
  large collections can use more memory and take longer to refresh. Startup cache validation is
  asynchronous; only missing, old, or corrupt entries require image decoding.
- Matching is limited to the same visible coin design and side. It compares one representative per visual
  group and does not infer physical-coin identity, country, denomination, or opposite-side identity.
  Thresholds still need validation with real captures, especially occlusion and heavy perspective changes.

### Privacy & Data

- All coin data (photos, titles, database) is stored locally on the device
- Coin images are stored in app-private storage (`filesDir/coin_images/`)
- Automatic Android cloud/device backups exclude coin images, the database, and app settings
- **Settings → Data & backup** exports a user-selected, unencrypted ZIP through Android's Storage Access Framework; it includes coin rows, photo files/metadata, visual-match data, and language/matching settings
- Import requires confirmation, verifies archive contents and photo checksums, and replaces existing data only after an explicit conflict warning; failed validation leaves the current collection untouched
- No analytics, tracking, or network communication
- Camera permission is required only for taking photos

### Makefile

Run `make help` for the complete target list. The Makefile uses JDK 17 and defaults to the existing `test_device` AVD. Override `AVD_NAME`, `DEVICE_SERIAL`, `ANDROID_HOME`, `JAVA_HOME`, or `APK` on the command line when needed. The default debug install uses the universal `app-debug.apk`, which works with every supported ABI.

```sh
make validate        # Assemble debug, run unit tests, and run lint
make test            # Run JVM unit tests
make androidTest     # Run instrumentation tests on a connected device
make emulator-list   # List available AVDs
make emulator-run    # Start test_device, wait for boot, install, and launch
make run             # Install and launch on an already running device
make emulator-stop   # Stop the connected emulator
```

For a different AVD or device, for example:

```sh
make AVD_NAME=my_avd DEVICE_SERIAL=emulator-5554 emulator-run
```

`make emulator-system-image` and `make emulator-create` are optional setup targets. They require Android SDK Command-line Tools (`sdkmanager` and `avdmanager`) and the configured system image.

### Project structure

Dependencies are managed via the version catalog in `gradle/libs.versions.toml`.

```
app/src/main/java/com/coinchecker/android/
├── MainActivity.kt        # launcher activity hosting Compose content
├── ui/
│   ├── add/               # camera/photo-picker flow and add-coin form
│   ├── main/              # saved-coin summaries + MainViewModel
│   ├── navigation/        # Compose NavHost
│   └── theme/             # Material 3 color/typography theme
├── domain/                # coin and photo models
└── data/
    ├── backup/            # versioned backup archives and restore coordination
    ├── local/             # Room entities, DAO, repository, and migrations
    └── storage/           # app-private image processing and storage
```

### Image matching

Issue #7 uses image content only; it does not use denomination, currency, country, variant, or other coin metadata. The matcher compares the same visible coin design and side using OpenCV 4.12 ORB features, BFMatcher ratio matching, and RANSAC homography verification. Images are CLAHE-normalized for matching to improve low-light captures. A conservative detector masks one complete coin when its circular boundary is reliable; partial, ambiguous, or noisy images fall back to full-frame ORB matching. A 64-bit average-hash fast path is available but disabled by default so it cannot reject a different-angle candidate. Feature extraction is versioned, so matcher upgrades re-extract cached photo features without changing collection rows.

### Matching settings

The **Settings** destination persists one preference across app restarts: **Similarity threshold** (default 40%, valid range 0–100%). It is the minimum combined confidence for a photo pair to become a review candidate and is used by feature indexing, stored-match lookup, pre-save similarity checks, and duplicate review. Invalid input is rejected before saving; an invalid stored value falls back to the default.

All other matcher and OpenCV parameters remain fixed at their existing defaults, including the 90% exact-match confirmation threshold. Threshold changes reuse extracted features but re-evaluate matches. Review results are cached by the settings and collection snapshot, so unchanged refreshes do not repeat the OpenCV scan. Existing visual-group and same-entry hints remain review-only; fresh ORB candidates are recalculated. Review remains read-only: changing the threshold does not automatically merge coins, delete photos, or rewrite collection relationships.

Room schema v4 stores cached ORB features, pairwise visual-match edges, and an optional visual group on each image. Adding a photo first processes it as a draft without creating a coin row and compares it with one representative per existing visual group. The review screen requires an explicit choice to attach, save separately, or discard; near matches require a second confirmation. A confirmed attach writes the image, visual group, and match edge in one transaction. Draft saves do not automatically assign groups, and discarding or leaving the review cleans up the temporary photo without changing collection entries. Stored edges and group membership can then be used to find related images without running the matcher again. Deleting a representative promotes a surviving group member; the backfill also repairs any leftover ghost group references.

The matcher identifies a visible design, not a unique physical coin. Opposite sides are intentionally not linked automatically. Thresholds in `MatchThresholds` need validation with real captures, especially for occlusion, heavy perspective changes, and images containing multiple coins.

OpenCV is resolved from Maven Central as `org.opencv:opencv:4.12.0`; its native libraries are bundled in the AAR. Instrumentation fixtures and their attribution are in `app/src/androidTest/assets/coin_samples/`.

Run the focused on-device matching tests with:

```sh
./gradlew :app:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=com.coinchecker.android.data.CoinMatchingEngineTest
```
