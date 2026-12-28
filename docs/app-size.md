# Release app size investigation (#30)

> Historical note: this document records the per-ABI configuration from #30. The build now produces
> a universal APK; see `README.md` for current outputs. The measurements below are retained for comparison.

## Baseline findings

Measurements were made with JDK 17 and the release build before the ABI-split change:

| Artifact | Size |
| --- | ---: |
| Previous release APK in the workspace | 146,843,892 bytes (146.84 MB) |
| Pre-change rebuild on the current branch | 150,002,508 bytes (150.00 MB) |

The pre-change universal APK contained all four OpenCV ABIs. Its largest contributors were:

- `libopencv_java4.so`: **136,645,436 bytes uncompressed** across `arm64-v8a`, `armeabi-v7a`, `x86`, and `x86_64`.
- Other native libraries (`libc++_shared`, EXIF image processing, and graphics path): approximately **4.84 MB**.
- Dependency DEX files: **22,412,204 bytes uncompressed** before APK compression.
- `resources.arsc`: **608,268 bytes**. Release assets contained only baseline-profile files; the coin sample photos are instrumentation-test assets and are not packaged in the release APK.
- The OpenCV native libraries were already stripped, so further native debug-symbol stripping would not provide a useful reduction.

## Changes

- At the time of this investigation, `app/build.gradle.kts` created per-ABI release and debug APKs for `arm64-v8a`, `armeabi-v7a`, `x86`, and `x86_64`. No ABI support was removed, and no universal APK was produced.
- App Bundle ABI splitting is enabled for Play delivery. Language splitting remains disabled because the in-app language switcher requires every language.
- At the time of this investigation, the Makefile's `ABI` variable selected the debug APK to install and defaulted to `arm64-v8a`.
- Each split retained its ABI's OpenCV, C++ runtime, and EXIF image-processing libraries; camera, storage, and matching code was unchanged.

## Result

| Artifact | Size |
| --- | ---: |
| `app-armeabi-v7a-release.apk` | 24,956,469 bytes (24.96 MB) |
| `app-arm64-v8a-release.apk` | 33,208,957 bytes (33.21 MB) |
| `app-x86-release.apk` | 51,454,697 bytes (51.45 MB) |
| `app-x86_64-release.apk` | 65,558,393 bytes (65.56 MB) |
| `app-release.aab` | 79,845,174 bytes (79.85 MB) |

The largest APK is **55.4% smaller** than the previous 146.84 MB artifact and **56.3% smaller** than the 150.00 MB pre-change rebuild. Every split is below the previous artifact size.

## Verification

- `assembleRelease`, `assembleDebug`, and `bundleRelease` completed successfully.
- 93 JVM unit tests passed.
- Android lint passed.
- The arm64 debug split installed successfully with `make ABI=arm64-v8a install`.
- All 27 existing instrumentation tests passed on the `test_device` arm64 emulator, including image storage and OpenCV matching tests.
- Camera hardware capture was not manually exercised; no camera source code was changed.

## Universal APK update

The APK split configuration was removed after this investigation. A clean v1.2.1 build on 2026-12-28 produced:

| Artifact | Size |
| --- | ---: |
| `app-release.apk` | 150,066,124 bytes (150.07 MB) |
| `app-debug.apk` | 162,073,548 bytes (162.07 MB) |
| `app-release.aab` | 79,931,757 bytes (79.93 MB) |

The universal APK contains `lib/` entries for all four ABIs. The release APK retains the release signing
certificate, and its output metadata contains one `SINGLE` artifact. The AAB retains ABI-specific
native-library entries for Play delivery.

The universal release APK is larger than the largest per-ABI APK in the table above, but it eliminates
the need to select a different APK for each device. The AAB remains the optimized Play distribution
artifact.

Verification for this change: clean `assembleDebug`, `assembleRelease`, and `bundleRelease` succeeded;
`make validate` succeeded (unit tests and lint). The universal debug APK was installed with `make install`
on the `test_device` arm64 emulator, and all 37 instrumentation tests passed.
