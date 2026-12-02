# Contributing to PDFshelf

Thank you for helping build an offline-first, FOSS PDF library for Android. This document covers
the development environment, project conventions, and how releases are made.

## Development environment

1. **JDK 21** (Temurin or any OpenJDK 21). Verify with `java -version`. Gradle runs on this JDK;
   app bytecode targets Java 17.
2. **Android SDK**: platform `android-37.1`, build-tools 36.0.0, platform-tools. The easiest
   route is current stable Android Studio: open the project and it provisions the SDK and
   writes `local.properties` itself — no maintainer environment or extra setup is needed. For
   command-line builds, install the SDK via Android Studio or the cmdline-tools and point
   `ANDROID_HOME` (or `local.properties`) at it.
3. **Clone and build**:
   ```bash
   git clone <your fork>
   cd pdfshelf
   ./gradlew assembleDebug
   ```
   The first build downloads dependencies from Maven Central / Google Maven only — no other
   repositories are used, and the app itself never touches the network.
4. **Device**: any Android 8.0+ device/emulator, or [Waydroid](https://waydro.id/) on Linux
   (x86_64). For Waydroid: `adb connect <ip>:5555` after `waydroid session start`; debug builds
   include the x86_64 ABI.

If you are an AI coding agent, read `AGENTS.md` first — it collects the project's hard rules
(git discipline, offline guarantees, SAF-only file access, commit style).

## Building and testing

| Command | What it does |
|---|---|
| `./gradlew assembleDebug` | Debug APK in `app/build/outputs/apk/debug/` |
| `./gradlew testDebugUnitTest` | JVM unit tests |
| `./gradlew connectedDebugAndroidTest` | Instrumented tests on device (Room DAOs, PDF engine, reader gestures) — **uninstalls the app afterwards** |
| `./gradlew lintDebug` | Lint; hardcoded user-visible strings fail the build |
| `./gradlew assembleRelease` | Minified release APKs (per-ABI + universal; see signing below) |

Three offline guarantees are enforced by Gradle tasks and must stay green:
`checkNoInternetPermission` / `checkNoInternetPermissionRelease` (merged manifest permission
allowlist) and `checkNoNetworkCode` (no networking APIs in main sources). A change that needs a
network is a change to the project's purpose — don't.

## Project layout

Single `app` module, split by package:

- `core/database`, `core/datastore`, `core/pdf`, `core/saf`, `core/backup`, `core/ui`, `core/common`
  — data and engine layers, no Android UI
- `feature/backup`, `feature/books`, `feature/category`, `feature/library`, `feature/reader`,
  `feature/settings` — one screen area each. In-document search, bookmarks and highlights live
  inside `feature/reader`, not in their own packages.

Every feature follows the same shape: `FooScreen` (Composable) ← `FooViewModel` (StateFlow) ←
repositories from the `AppContainer` (manual dependency injection, created in `Application` — no
Hilt). State flows down, events flow up, no business logic in composables.

## Code conventions

- **Every user-visible string** — labels, errors, `contentDescription` — lives in
  `app/src/main/res/values/strings.xml`. Lint fails on `HardcodedText`.
- No `!!`, no `GlobalScope`, no business logic in composables; native PDF handles are always
  closed (prefer `use { }`).
- Room: schema export is on (`app/schemas/`, committed); new migrations go into
  `PdfshelfDatabase.MIGRATIONS` with a migration test.
- Pure logic (geometry, filtering, backup planning) lives in testable non-Android classes with JVM
  unit tests; device tests cover what JVM tests can't (SAF, PDFium, gestures).
- Fakes must not be more forgiving than the real thing (e.g. in-memory DAO fakes enforce Room's
  constraint semantics) — that gap has bitten before.

## Commit messages

Conventional Commits, imperative subject ≤ 72 characters, body explains WHY when non-trivial:

```
fix(reader): report the last page at the end of the document
feat(library): scan a folder tree into mirrored shelves
test: pin backup JSON depth guard
```

Small, atomic commits; each one builds and passes its tests. Never commit `local.properties`,
keystores, secrets, or build output.

## Pull requests and issues

- Issues: what you did, what you expected, device/Android version, and a logcat snippet for
  crashes. Attach the problematic PDF when licence-compatible, or describe its structure.
- PRs: keep them focused (one feature or fix), include tests for behaviour changes, and make sure
  the full gate (`assembleDebug testDebugUnitTest lintDebug`) passes. Screenshots before/after for
  UI changes are appreciated.
- No code is copied from non-FOSS sources; contributions are licensed under the project licence
  (GPL-3.0-or-later).

## Translations

The UI is fully translatable: copy `app/src/main/res/values/strings.xml` to
`values-<language code>/` (plus `values.b+<locale>` variants) and translate. Also update
`res/xml/locales_config.xml` so the per-app language picker lists the locale. Keep placeholders
(`%1$d`, `%1$s`) intact and keep strings literal — no concatenated sentences. Machine translations
are welcome if reviewed by a human speaker.

## Release notes for maintainers

**Signing** — release builds read four Gradle properties from `~/.gradle/gradle.properties` (or CI
secrets mapped to the same names): `pdfshelf.keystore`, `pdfshelf.keystore.password`,
`pdfshelf.keyAlias`, `pdfshelf.keyPassword`. They point at the maintainer's keystore outside the
repo. Without them, release builds fall back to the debug key with a loud log line — fine for a
local device check, never for distribution. Release APKs sign under schemes v2 + v3.

**Versioning** — bump `pdfshelfVersionName` in `app/build.gradle.kts`; `versionCode` is derived as
`major*100 + minor*10 + patch` (1.0.0 → 100). Minor/patch must stay single-digit or the build
fails. All ABI APKs share the version code.

**Release checklist**
1. Bump the version; write `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`.
2. `./gradlew assembleDebug testDebugUnitTest lintDebug` green; device suite for reader/library
   changes.
3. `./gradlew assembleRelease`; then for every APK: `apksigner verify --verbose --print-certs`
   (not the debug cert), `zipalign -c -P 16 4`, `aapt2 dump badging` and `aapt2 dump permissions`.
4. Create and push the `v<version>` tag (maintainers only): CI
   (`.github/workflows/release.yml`) then builds the APKs, verifies them and publishes the
   GitHub release with the per-ABI + universal APKs attached automatically. The fastlane
   metadata doubles as the F-Droid metadata source.

## Adding a dependency

New dependencies must be FOSS-licensed (Apache/MIT/BSD/MPL/LGPL/GPL-compatible), available from
Maven Central or Google Maven, and contain no network or tracking code. Check the licence in the
artifact's POM, look the artifact up on OSV, and record the dependency + licence in the project
notes. User-visible components also go into the in-app licence registry
(`core/ui` `LicenseRegistry`, pinned by unit tests).

## License

By contributing you agree that your contributions are licensed under the project licence,
[GPL-3.0-or-later](LICENSE).
