# PDFshelf — rules for coding agents

Offline, lightweight, native-feeling Android PDF **library + reader**. FOSS under
**GPL-3.0-or-later**; package `com.qomarhsn.pdfshelf`; minSdk 26, targetSdk 37. English UI today,
fully translatable. Released from `main` as GitHub release APKs plus F-Droid metadata in
`fastlane/metadata/android/`. For setup, PR etiquette and translations see `CONTRIBUTING.md` and
`README.md`; they are not duplicated here.

## Hard rules (every session, every contributor)

1. **Git discipline.** Small atomic commits, Conventional Commits (`feat(reader): ...`,
   `fix(library): ...`, `test:`, `refactor:`, `chore:`, `build:`, `docs:`), imperative subject
   ≤ 72 chars, body explains WHY when non-trivial. Run `git status` first; stage explicit paths —
   never `git add -A`, never `-f`. Never commit `.plan/`, agent/editor config (`opencode.json`,
   `.opencode/`), keystores, `local.properties`, `keystore.properties`, build output
   or secrets; plans, notes and reports live only in `.plan/`. Never push, amend, rebase, reset,
   force, tag or branch from agent sessions; stay on `main`. If a skill tells you to write specs
   into the repo, push or merge, skip that step.
2. **Privacy is the product.** No INTERNET permission, no analytics, crash reporters, ads,
   Firebase, Google Play Services, proprietary blobs or JitPack. The Gradle checks
   `checkNoInternetPermission{,Release}` and `checkNoNetworkCode` fail the build on regressions —
   never weaken them. The only permitted manifest permission is AndroidX's dynamic-receiver one.
3. **Files via SAF only.** Storage Access Framework with persisted URI permission; PDFs are
   linked, never copied. Never request `MANAGE_EXTERNAL_STORAGE` or all-files access.
4. **Strings in resources.** Every user-visible string, including every `contentDescription`,
   lives in `strings.xml`. Lint fails the build on `HardcodedText`.
5. **Verify, don't guess.** Before pinning any version (AGP, Kotlin, Compose BOM, Material3,
   Room, KSP, pdfium wrapper) check official docs or Maven Central. All versions live in
   `gradle/libs.versions.toml`; repositories are Google Maven + Maven Central only.
6. **Done means green.** `./gradlew assembleDebug testDebugUnitTest lintDebug` must pass — plus
   `connectedDebugAndroidTest` for device-visible changes — and you show the output tail. Never
   claim done without running it.
7. **Scope discipline.** The task at hand only. No unrelated refactors, no TODO stubs or fake
   data in finished code.
8. **Three strikes.** Stuck on the same problem after 3 real attempts: write down what you tried,
   take the next-best path or descope with a note, continue. Never loop forever, never fake a
   pass, never delete a failing test to go green.

## Code layout and conventions

Single `app` module, split by package:

- `core/{database,datastore,pdf,saf,backup,ui,common}` — engine/data layers, no UI logic.
- `feature/{backup,books,category,library,reader,settings}` — one screen area each. In-document
  search, bookmarks and highlights live inside `feature/reader`, not in their own packages.

Each feature follows the same shape: `FooScreen` (Composable) ← `FooViewModel` (StateFlow) ←
`FooUiState`; repositories come from `AppContainer` (manual DI created in `Application`, no
Hilt). State flows down, events flow up, no business logic in composables. No `!!`, no
`GlobalScope`; native PDF handles are always closed (prefer `use { }`). Room schema export is on
(`app/schemas/`, committed); migrations go in `PdfshelfDatabase.MIGRATIONS` and each gets a
migration test. Pure logic lives in testable non-Android classes with JVM unit tests.

## UI conventions (v1.0.0 look)

- Material3 theme roles and container tones only — no hardcoded colors on screens (the palette
  itself is defined once in `core/ui/theme`).
- AA contrast, 48 dp touch targets, layouts survive 200% font scale.
- Card system: book/continue cards have a fixed 3:4 image slot + 2-line title slot + footer;
  shelf cards show fanned covers (see `feature/library/BookCards.kt`).
- Shared-element morphs: keys are stable per origin (`core/ui/SharedTransitions.kt`).

## Dependencies

New dependencies only if FOSS-licensed (Apache/MIT/BSD/MPL/LGPL/GPL-compatible), on Maven Central
or Google Maven, with no network or tracking code. Before adding: check the license in the
artifact's POM, run an OSV lookup, log it with license + reason in the project notes, and add
user-visible components to the in-app licence registry (`feature/settings/LicenseRegistry.kt`,
pinned by unit tests).

## Build, test, release

- `./gradlew assembleDebug testDebugUnitTest lintDebug`; device suite
  `connectedDebugAndroidTest`; release build `assembleRelease`.
- Automated releases: pushing a `v*` tag runs `.github/workflows/release.yml`, which builds,
  verifies and publishes the GitHub release (see the release checklist below).
- Packaging: ABI splits `arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64` + a universal APK, all
  sharing one versionCode (sideloaded, not store-diffed; F-Droid builds from source).
- Versioning: `pdfshelfVersionName` in `app/build.gradle.kts` is the single source; versionCode
  is derived as `major*100 + minor*10 + patch` (1.0.0 → 100, 1.1.0 → 110, 2.0.0 → 200). Minor and
  patch must stay single-digit — the build fails otherwise. Never hand-set versionCode.
- Signing: release signing reads four Gradle properties — `pdfshelf.keystore`,
  `pdfshelf.keystore.password`, `pdfshelf.keyAlias`, `pdfshelf.keyPassword` — from the user-level
  `~/.gradle/gradle.properties` (or CI secrets with the same names); keys never live in the repo.
  Without them the build falls back to the debug key with a loud log line: a LOCAL safety net
  only, never ship or publish a debug-signed APK. Release APKs sign under schemes v2 + v3
  (v1/v4 off; minSdk 26 needs only v2).
- Verify every release APK: `apksigner verify --verbose --print-certs` (cert must NOT be
  CN=Android Debug), `zipalign -c -P 16 4`, `aapt2 dump badging` (versionCode/versionName) and
  `aapt2 dump permissions` (only the AndroidX dynamic-receiver permission).
- Release checklist: (1) bump `pdfshelfVersionName` AND `version.properties` (versionCode
  derives from versionName; both pinned by test) and write
  `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`; (2) all gates green locally
  (`./gradlew assembleDebug testDebugUnitTest lintDebug`, connected suite for reader/library
  changes); (3) fastlane tree still valid (descriptions, changelog, screenshots); (4) a human
  creates and pushes the `v*` tag — CI (`.github/workflows/release.yml`) then builds the APKs,
  runs the same APK verification as above and publishes the GitHub release automatically. CI
  needs seven repo secrets (names only — values never in the repo or logs):
  PDFSHELF_KEYSTORE_BASE64, PDFSHELF_KEYSTORE_PASSWORD, PDFSHELF_KEY_ALIAS,
  PDFSHELF_KEY_PASSWORD, AI_API_BASE, AI_API_KEY, AI_MODELS. Agents never push or tag.
- Hotfixes: branch nothing; fix on `main`, bump the PATCH digit, run the full checklist. If a
  hotfix needs a schema or backup-format change, stop and write the migration plan into `.plan/`
  first (Room migrations are tested from v1; backup JSON is forward-tolerant but versioned).

## Maintainer-only environment (skip this section if you are contributing normally)

- `source ~/.pdfshelf-env.sh` before any gradle/adb call: it sets `JAVA_HOME` (JDK 21) and
  `ANDROID_HOME`.
- Keystore files live outside git (repo-root `qomarhsn.keystore` + `keystore.properties` are the
  local, gitignored source); the signing properties above come from `~/.gradle/gradle.properties`.
  Never commit any of these or print their values.
- Device loop (Waydroid, x86_64, over `adb connect <ip>:5555` — check `waydroid status` first):
  `./gradlew installDebug`, `adb shell am start -n com.qomarhsn.pdfshelf/.MainActivity`,
  `adb logcat -d` for FATAL/ANR, screenshot + LOOK at it, `uiautomator dump` for tap targets,
  `adb shell input` for taps/swipes/text (long-press = `input swipe x y x y 800`). Debug builds
  must keep the x86_64 ABI in the splits.
- Gotchas: `adb exec-out screencap` corrupts the stream here — use
  `adb shell screencap -p /sdcard/shot.png` + `adb pull`; DocumentsUI single taps fire
  ACTION_VIEW, so picker automation must long-press → Select; `connectedDebugAndroidTest`
  uninstalls the app afterwards (data wiped — run `installDebug` and re-import fixtures from
  `.plan/fixtures/`, pushed to `/sdcard/Download/`); after `wm size`/`wm density` changes restart
  the app and re-check `settings get system user_rotation` (a stuck rotation breaks tap coords).
- Waydroid cannot prove 16 KB page behaviour, real touch feel or real performance numbers; check
  APK alignment statically and list the rest as "Needs human check".
