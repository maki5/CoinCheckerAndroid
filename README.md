# CoinCheckerAndroid

An Android app for building a local coin collection from photos and preventing the same coin from being added twice.

## Scope

- Take photos with the camera or choose existing photos.
- Store coin photos and metadata locally.
- Distinguish coin identities by denomination, country/national design, and coin side.
- Review possible duplicate coins before adding another photo.
- Browse all coins, unique coins, and coins with similar or duplicate photos.

## Development

The implementation roadmap is tracked in GitHub issues. The app uses native Android development with Kotlin and Jetpack Compose.

### Building

Requirements:

- JDK 17 (Gradle 8.9 cannot run on newer JDKs; AGP 8.5 requires JDK 17)
- Android SDK with Platform 36

```sh
# macOS: point JAVA_HOME at a JDK 17 installation
export JAVA_HOME=$(/usr/libexec/java_home -v 17)

./gradlew assembleDebug   # build debug APK to app/build/outputs/apk/debug/
./gradlew installDebug    # install on a connected device or emulator
```

Note: AGP 8.5.0 prints a warning about `compileSdk = 36`; it is expected and the build succeeds.

### Testing

Test dependencies and the instrumentation runner are configured in `app/build.gradle.kts`; test cases are added per issue.

- Unit tests: `./gradlew testDebugUnitTest`
- Instrumentation tests: `./gradlew connectedDebugAndroidTest` (requires a running device/emulator)

### Makefile

Run `make help` for the complete target list. The Makefile uses JDK 17 and defaults to the existing `test_device` AVD. Override `AVD_NAME`, `DEVICE_SERIAL`, `ANDROID_HOME`, or `JAVA_HOME` on the command line when needed.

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
├── domain/                # coin identity, side, and collection models
└── data/
    ├── local/             # Room entities, DAO, repository, and migrations
    └── storage/           # app-private image processing and storage
```
