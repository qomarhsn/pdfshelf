# PDFshelf

An offline PDF library and reader for Android. PDFshelf keeps your documents where they are —
files are linked, never copied or uploaded — and wraps them in a calm, bookish reading app.

| | | |
|---|---|---|
| ![Library](fastlane/metadata/android/en-US/images/phoneScreenshots/01-library.png) | ![Books](fastlane/metadata/android/en-US/images/phoneScreenshots/02-books.png) | ![Reader](fastlane/metadata/android/en-US/images/phoneScreenshots/03-reader.png) |
| ![Search](fastlane/metadata/android/en-US/images/phoneScreenshots/04-search.png) | ![Highlight](fastlane/metadata/android/en-US/images/phoneScreenshots/05-highlight.png) | ![Night reading](fastlane/metadata/android/en-US/images/phoneScreenshots/06-night-reading.png) |
| ![Settings](fastlane/metadata/android/en-US/images/phoneScreenshots/07-settings.png) | | |

## Features

**Library**
- Nested shelves with fanned covers, tags and favourites; six sort orders; grid or list layouts
- Continue-reading cards draw your reading progress right into the card border
- An all-books grid with remembered filters: favourites, unread, in progress, missing, and one
  shelf or tag at a time
- Add PDFs through the system file picker, or import a whole folder tree at once
- Full-text search over titles, tags and shelves; duplicate detection by file fingerprint
- Moved or deleted files are flagged instead of vanishing, and can be relinked to their new
  location without losing position, notes or highlights

**Reader**
- Continuous or page-by-page reading; pinch and double-tap zoom with sharp tile rendering
- Automatic crop margins for scanned books: bigger text page by page, with a helpful first-open
  hint, a “Crop margins by default” setting, and safe edge padding
- Two-row toolbar: page scrubber plus bookmarks, and previous/next book in the shelf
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

Requires Android 8.0 or newer (minSdk 26). Pushing a `v*` tag makes CI build, verify and
publish the release automatically; each release ships five APKs that all carry the same
version code:

| Asset | Pick it for |
|---|---|
| `PDFshelf-v<version>-universal.apk` | Not sure? Use this one — works everywhere |
| `PDFshelf-v<version>-arm64-v8a.apk` | Most phones since ~2017 |
| `PDFshelf-v<version>-armeabi-v7a.apk` | Older 32-bit ARM phones |
| `PDFshelf-v<version>-x86_64.apk` | x86_64 devices and emulators |
| `PDFshelf-v<version>-x86.apk` | Old 32-bit x86 devices |

Your device's ABI shows up under e.g. `adb shell getprop ro.product.cpu.abi`.

- **GitHub Releases** — the APKs above are attached to each release on GitHub.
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
[PdfiumAndroidKt](https://github.com/johngray1965/PdfiumAndroidKt). Single `app` module, no network stack.

## Contributing

Bug reports and pull requests are welcome — see [CONTRIBUTING.md](CONTRIBUTING.md) for the
development setup, code conventions and how translations work.

## License

PDFshelf is free software: [GPL-3.0-or-later](LICENSE). Bundled components carry their own
licenses, listed inside the app under Settings → About → Open-source licences (PDFium is
BSD-3-Clause, Literata is licensed under the SIL Open Font License, AndroidX and Kotlin libraries
are Apache-2.0).
