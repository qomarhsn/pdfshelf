# F-Droid submission assets

Everything needed to submit PDFshelf to the main F-Droid repository:

- `com.qomarhsn.pdfshelf.yml` — the fdroiddata build-metadata file, kept in sync with the
  current state of the open merge request
  ([fdroid/fdroiddata!63819](https://gitlab.com/fdroid/fdroiddata/-/merge_requests/63819)).
- this guide.

Fields were verified against the official docs (as of 2026-12): [Build Metadata
Reference](https://f-droid.org/en/docs/Build_Metadata_Reference/), [Submitting to F-Droid
Quick Start Guide](https://f-droid.org/en/docs/Submitting_to_F-Droid_Quick_Start_Guide/),
[All About Descriptions, Graphics, and Screenshots](https://f-droid.org/en/docs/All_About_Descriptions_Graphics_and_Screenshots/),
and the [fdroidserver](https://gitlab.com/fdroid/fdroidserver) source (`checkupdates.py`).

## Prerequisites — check before opening the merge request

1. **The GitHub repo must be PUBLIC.** `Repo: https://github.com/qomarhsn/pdfshelf.git` is
   cloned by F-Droid's build server; a private repo cannot be submitted or built.
2. **Tags and GitHub releases must exist** (the release flow in
   `.github/workflows/release.yml` creates each release when the tag is pushed; each tag must
   equal the `pdfshelfVersionName` at that release). The open MR pins the current release,
   v1.1.1 (versionName/versionCode 1.1.1/111), and keeps a single Build entry as packagers asked
   for a new app.
3. **Fastlane tree valid** — already in place at `fastlane/metadata/android/en-US/`:
   `title.txt`, `short_description.txt`, `full_description.txt` (mandatory), 7
   `images/phoneScreenshots/*.png`, `images/featureGraphic.png`, `images/icon.png`, and
   `changelogs/100.txt`, `changelogs/110.txt` and `changelogs/111.txt` (named by versionCode,
   no padding, as F-Droid requires).

## The metadata file, field by field

| Field | Value | Why |
| --- | --- | --- |
| `Categories` | `Ebook Reader` | Exists in fdroiddata's `config/categories.yml` (also lists PDF). |
| `License` | `GPL-3.0-or-later` | SPDX id, matches `LICENSE`. |
| `AuthorName` | `qomarhsn` | Upstream handle. |
| `SourceCode` / `IssueTracker` / `Changelog` | github.com/qomarhsn/pdfshelf (+ `/issues`, `/releases`) | Changelog is the releases page, per plan. |
| `AutoName` | `PDFshelf` | F-Droid app name (the fastlane title is imported too). |
| `RepoType` / `Repo` | `git` / clone URL | Must be public + https. |
| `Binaries` | `https://github.com/qomarhsn/pdfshelf/releases/download/v%v/PDFshelf-v%v-universal.apk` | Reproducible-build check target: the GitHub release's universal APK for tag `v<version>`. |
| `Builds` | `1.1.1 / 111 / commit: <full commit hash of the v1.1.1 tag>` | Full commit hash is required (the Build Metadata Reference explicitly says not to use tag names). Single current build for a new app. |
| `subdir` | `app` | `settings.gradle.kts` lives in `app/`; `gradle: yes` runs `assembleRelease` there. |
| `prebuild` | `sed -i 's/isEnable = true/isEnable = false/' build.gradle.kts` | Disables the ABI splits for F-Droid so the build produces one universal APK (not 4 splits + universal), matching the GitHub release byte for byte and the `Binaries` URL. |
| `AllowedAPKSigningKeys` | release cert SHA-256 fingerprint | Lets F-Droid's reproducible-build verification accept the upstream release key; update only if the signing key rotates. |
| `CurrentVersion` / `CurrentVersionCode` | `1.1.1` / `111` | Names the current release in the recipe. |
| `AutoUpdateMode: Version` | bare `Version`, no pattern | Current docs/fdroidserver: with `UpdateCheckMode: Tags`, the checked tag is used directly as `commit:`. |
| `UpdateCheckMode: Tags v[0-9]*` | tags like `v1.0.1` | The ` v[0-9]*` suffix filters to release tags only. |
| `UpdateCheckData` | 4 regex fields against `version.properties` (repo root) | fdroidserver only regexes source files, never Gradle code, and its versionCode regex must capture a plain integer. The tracked `version.properties` exposes `versionName` + derived `versionCode` as plain literals; a unit test pins it to `pdfshelfVersionName` in `app/build.gradle.kts`. |
| — (absent) | `Name`, `Summary`, `Description`, `AntiFeatures`, `MaintainerNotes`, `output` | Descriptions are imported from the fastlane tree (documented best practice); no anti-feature applies; `MaintainerNotes` was removed at the packager's request; `output` is unnecessary because the prebuild step leaves one APK. |

**Auto-update, spelled out:** our versionCode is *computed in Kotlin*
(`versionCodeFrom(pdfshelfVersionName)`), and fdroidserver never runs Gradle code — it only
regexes files, and its versionCode regex must capture a plain integer. The tracked
`version.properties` at the repo root gives the scanner exactly that for the current release
(`versionCode=111` + `versionName=1.1.1` as plain literals), pinned to `pdfshelfVersionName`
by a unit test (`VersionReferenceTest`) and verified against the pushed tag by the release
workflow. With `AutoUpdateMode: Version`, the checkupdates bot opens the auto-update MR for
every `v*` tag. The manual Build-entry template below stays as a fallback.

## Step by step

1. Make sure the repo is public and tag `v1.1.1` and its GitHub release exist; the recipe
   currently keeps only the 1.1.1 (111) build entry.
2. Fork [fdroid/fdroiddata](https://gitlab.com/fdroid/fdroiddata) on GitLab, clone it, and use
   the branch named after the app id (the convention):
   `git checkout -b com.qomarhsn.pdfshelf`.
3. Copy the yml in: `cp fdroid/com.qomarhsn.pdfshelf.yml <fdroiddata>/metadata/`.
4. *Optional* — lint locally (packagers run it anyway):
   `pip install --user fdroidserver`, then inside the fdroiddata checkout:
   `fdroid readmeta`, `fdroid lint com.qomarhsn.pdfshelf`,
   `fdroid rewritemeta com.qomarhsn.pdfshelf` (normalises formatting).
   `fdroid checkupdates --allow-dirty com.qomarhsn.pdfshelf` is expected to succeed — the
   `version.properties` anchor is in place (see above).
5. Open a merge request against fdroiddata's `master` (already open as !63819). The MR
   template asks for the [Inclusion Policy](https://f-droid.org/en/docs/Inclusion_Policy/)
   checklist and an "author notified / does not oppose" box — you are the author, so tick it.
6. What happens next: a packager reviews (queue is realistically weeks), the fdroiddata CI
   pipeline test-builds your metadata, then the F-Droid build server builds the pinned commit
   on their infrastructure, verifies it against `Binaries`, and **signs with F-Droid's own
   key** (not yours — the F-Droid APK and your GitHub APK are different binaries of the same
   code). After merge, listing takes roughly 24–48 h; failures show on
   [monitor.f-droid.org](https://monitor.f-droid.org/).

## Future versions

Each release = bump `pdfshelfVersionName` **and** `version.properties` in the same commit
(pinned together by the unit test) + `fastlane/metadata/android/en-US/changelogs/<code>.txt`
+ tag `v<version>` (CI builds the GitHub release, including the `PDFshelf-v<version>-universal.apk`
asset that `Binaries` expects). With the pre-wired Tags + `AutoUpdateMode: Version` config,
the checkupdates bot generates the next Build entry and opens the MR. Until this app is merged,
the open MR must be updated to the newest release: set `versionName` / `versionCode` /
`commit` (the tagged release commit's full hash) / `CurrentVersion` / `CurrentVersionCode`,
keeping one Build entry as packagers requested. Manual example (next version):

```yaml
  - versionName: 1.1.2
    versionCode: 112
    commit: 0123456789abcdef0123456789abcdef01234567  # full commit hash of tag v1.1.2
    subdir: app
    gradle:
      - yes
    prebuild: sed -i 's/isEnable = true/isEnable = false/' build.gradle.kts
```

`fdroid/com.qomarhsn.pdfshelf.yml` in this repo mirrors the MR. Because the hash of a commit
cannot be known before that commit exists, update the recipe's `commit:` to the tagged
release commit's full hash in a follow-up commit after building the release commit.

## Why PDFshelf qualifies (concrete facts)

- **License:** GPL-3.0-or-later, `LICENSE` file in the repo.
- **No network, provably:** the merged manifest requests no permissions at all except the
  AndroidX-added `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`, and the Gradle gates
  `checkNoInternetPermission{,Release}` + `checkNoNetworkCode` fail the build on any
  networking API or permission regression. No ads, no analytics, no trackers.
- **FOSS dependencies only**, all from Google Maven / Maven Central (no JitPack; enforced in
  `settings.gradle.kts`): AndroidX/Compose/Kotlin (Apache-2.0), Room, Guava (Apache-2.0), and
  the PDF renderer `io.legere:pdfiumandroid:2.0.3` — **Apache-2.0, verified in its Maven
  Central POM**; it ships prebuilt pdfium `.so` files inside the Maven AAR (normal for
  F-Droid apps; pdfium itself is BSD-3-Clause — both licences are listed in the in-app
  licence registry, `feature/settings/LicenseRegistry.kt`).
- **SAF-only file access:** Storage Access Framework with persisted URI permissions; no
  storage permission, PDFs are linked never copied.
- Author not opposed to inclusion: the submitter is the author.

## Caveats / human checks

- `app/build.gradle.kts` uses very recent toolchain versions (AGP 9.5.3, Gradle 9.8.1,
  compileSdk 37.1, JDK 21). The F-Droid buildserver image can lag new Android toolchains by
  weeks; if the first build fails there, the fix is on their side (image update) or an
  `ndk:`/`sudo:` addition in the metadata — wait for packager guidance before patching.
- `short_description.txt` currently ends with a period; F-Droid's guidance says max 80 chars
  and **no trailing dot** (fdroidserver strips it, but trimming it upstream is cleaner).
- Screenshot PNGs: fdroidserver strips EXIF and may recompress; eyeball them once on an
  f-droid.org preview after listing.
- Reproducible builds are enabled: `Binaries` + `AllowedAPKSigningKeys` must keep matching
  every future GitHub release asset name (`PDFshelf-v<version>-universal.apk`), the release
  workflow's universal APK, and the signing key.
- `commit:` must be the tagged release commit's full commit hash, never a tag name. Update
  both this repo's copy and the fdroiddata MR after each tag is pushed.
