# PDFshelf

An offline PDF library and reader for Android. PDFshelf keeps your documents where they are —
files are linked, never copied or uploaded — and wraps them in a calm, bookish reading app.

| | | |
|---|---|---|
| ![Library](fastlane/metadata/android/en-US/images/phoneScreenshots/01-library.png) | ![Reader](fastlane/metadata/android/en-US/images/phoneScreenshots/03-reader.png) | ![Search](fastlane/metadata/android/en-US/images/phoneScreenshots/04-search.png) |
| ![Highlight](fastlane/metadata/android/en-US/images/phoneScreenshots/05-highlight.png) | ![Night reading](fastlane/metadata/android/en-US/images/phoneScreenshots/06-night-reading.png) | ![Settings](fastlane/metadata/android/en-US/images/phoneScreenshots/07-settings.png) |

## Features

**Library**
- Nested shelves, tags and favourites; six sort orders; grid or list layouts
- Add PDFs through the system file picker, or import a whole folder tree at once
- Full-text search over titles, tags and shelves; duplicate detection by file fingerprint
- Moved or deleted files are flagged instead of vanishing, and can be relinked to their new
  location without losing position, notes or highlights

**Reader**
- Continuous or page-by-page reading; pinch and double-tap zoom with sharp tile rendering
- In-document search with highlighted matches and a match counter
- Text selection with highlight colours and notes, bookmarks, table of contents
- Reading position survives restarts; night mode with true-black (AMOLED) option
- Encrypted PDFs open with a password; the password is never stored

**Your data**
- Backup and restore the whole library (shelves, tags, positions, bookmarks, highlights, settings)
  as a single JSON file — merge or replace
- Works entirely through Android's Storage Access Framework: **no storage permission, no internet
  permission, no tracking, no ads**

## Download & install

- **GitHub Releases** — signed APKs are attached to each release: one per ABI
  (`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`; check your device with e.g. `adb shell getprop
  ro.product.cpu.abi`) plus a `universal` APK that works everywhere. Requires Android 8.0+.
- **F-Droid** — the fastlane metadata tree in this repository is F-Droid-ready; once listed,
  PDFshelf installs and updates from the F-Droid client.

Never install a PDFshelf APK that is not signed by the project's release key.

## Build from source

Prerequisites: JDK 21, Android SDK (platform 37.1, build-tools 36.0.0) with `ANDROID_HOME` set,
and a connected device or emulator for instrumented tests.

```bash
./gradlew assembleDebug          # debug APK
./gradlew testDebugUnitTest      # JVM unit tests
./gradlew connectedDebugAndroidTest  # device/emulator tests
```

### Release signing

Release builds are signed with a keystore that never lives in this repository. The build reads
four Gradle properties (put them in `~/.gradle/gradle.properties`, or CI secrets with the same
names):

```properties
pdfshelf.keystore=<absolute path to your keystore file>
pdfshelf.keystore.password=<keystore password>
pdfshelf.keyAlias=<key alias>
pdfshelf.keyPassword=<key password>
```

Without them the release build falls back to the debug key (with a warning in the build log) so a
local build can still be installed for testing — never distribute that build. Release APKs are
signed under APK Signature Schemes v2 + v3. Verify any release APK:

```bash
apksigner verify --verbose --print-certs app-release.apk
```

## Versioning

Semantic versioning with a derived version code: `versionCode = major*100 + minor*10 + patch`
(1.0.0 → 100, 1.0.1 → 101, 1.1.0 → 110, 2.0.0 → 200). The minor and patch components must stay
single-digit (0–9) or the code would be ambiguous — the build fails on such a version. Per-ABI
APKs share the same version code; they are for direct installation, not store delivery.

## Tech stack

Kotlin · Jetpack Compose (Material 3) · Room · DataStore · Coroutines/Flow · Navigation Compose ·
kotlinx.serialization · PDF rendering by [PDFium](https://pdfium.googlesource.com/pdfium/) via
[PdfiumAndroidKt](https://github.com/legere/pdfiumandroid). Single `app` module, no network stack.

## Contributing

Bug reports and pull requests are welcome — see [CONTRIBUTING.md](CONTRIBUTING.md) for the
development setup, code conventions and how translations work.

## License

PDFshelf is free software: [GPL-3.0-or-later](LICENSE). Bundled components carry their own
licenses, listed inside the app under Settings → About → Open-source licences (PDFium is
BSD-3-Clause, Literata is licensed under the SIL Open Font License, AndroidX and Kotlin libraries
are Apache-2.0).
