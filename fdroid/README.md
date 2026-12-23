# F-Droid submission assets

Everything needed to submit PDFshelf to the main F-Droid repository:

- `com.qomarhsn.pdfshelf.yml` — the fdroiddata build-metadata file, ready to paste as
  `metadata/com.qomarhsn.pdfshelf.yml` in a checkout of
  [fdroid/fdroiddata](https://gitlab.com/fdroid/fdroiddata).
- this guide.

Fields were verified against the official docs (as of 2026-12): [Build Metadata
Reference](https://f-droid.org/en/docs/Build_Metadata_Reference/), [Submitting to F-Droid
Quick Start Guide](https://f-droid.org/en/docs/Submitting_to_F-Droid_Quick_Start_Guide/),
[All About Descriptions, Graphics, and Screenshots](https://f-droid.org/en/docs/All_About_Descriptions_Graphics_and_Screenshots/),
and the [fdroidserver](https://gitlab.com/fdroid/fdroidserver) source (`checkupdates.py`).

## Prerequisites — check before opening the merge request

1. **The GitHub repo must be PUBLIC.** `Repo: https://github.com/qomarhsn/pdfshelf.git` is
   cloned by F-Droid's build server; a private repo cannot be submitted or built. This is the
   hard blocker — flip visibility first.
2. **Tags `v1.0.0` and `v1.1.0` and their GitHub releases must exist** (the release flow in
   `.github/workflows/release.yml` creates each release when the tag is pushed; each tag must
   equal the `pdfshelfVersionName` at that release). The current release is v1.1.0
   (versionName/versionCode 1.1.0/110), and the recipe keeps the earlier 1.0.0/100 build too.
3. **Fastlane tree valid** — already in place at `fastlane/metadata/android/en-US/`:
   `title.txt`, `short_description.txt`, `full_description.txt` (mandatory), 7
   `images/phoneScreenshots/*.png`, `changelogs/100.txt` and `changelogs/110.txt` (named by
   versionCode, no padding, as F-Droid requires). The app icon comes from the APK
   automatically; `images/icon.png` is optional and intentionally absent.

## The metadata file, field by field

| Field | Value | Why |
| --- | --- | --- |
| `Categories` | `Reading` | Exists in fdroiddata's `config/categories.yml` ("Ebook Reader" also lists PDF and could be added later). |
| `License` | `GPL-3.0-or-later` | SPDX id, matches `LICENSE`. |
| `AuthorName` | `qomarhsn` | Upstream handle. |
| `SourceCode` / `IssueTracker` / `Changelog` | github.com/qomarhsn/pdfshelf (+ `/issues`, `/releases`) | Changelog is the releases page, per plan. |
| `RepoType` / `Repo` | `git` / clone URL | Must be public + https. |
| `Builds` | `1.0.0 / 100 / commit: v1.0.0` and `1.1.0 / 110 / commit: v1.1.0` | Keeps the full release history; the latest entry matches `pdfshelfVersionName` and the `major*100+minor*10+patch` derivation in `app/build.gradle.kts`. |
| `CurrentVersion` / `CurrentVersionCode` | `1.1.0` / `110` | Names the latest version in the kept build history. |
| `gradle: yes` | — | No product flavours; fdroidserver runs `assembleRelease`. |
| `output` | `app/build/outputs/apk/release/app-universal-release.apk` | The Gradle build emits 4 ABI-split APKs + universal, all sharing one versionCode per release (100 for 1.0.0, 110 for 1.1.0) by design. fdroidserver has no ABI-split versionCode support (their Quick Start), so F-Droid ships the universal APK only; the output glob pins it and the splits are ignored. |
| `AutoUpdateMode: Version` | bare `Version`, no pattern | Current docs/fdroidserver: with `UpdateCheckMode: Tags`, the checked tag is used directly as `commit:` (a `v%v` pattern is only for HTTP mode). |
| `UpdateCheckMode: Tags v[0-9]*` | tags like `v1.0.1` | The ` v[0-9]*` suffix filters to release tags only. |
| `UpdateCheckData` | 4 regex fields against `version.properties` (repo root) | fdroidserver only regexes source files, never Gradle code, and its versionCode regex must capture a plain integer. The tracked `version.properties` exposes `versionName` + derived `versionCode` as plain literals; a unit test pins it to `pdfshelfVersionName` in `app/build.gradle.kts`. |
| — (absent) | `Name`, `Summary`, `Description`, `AntiFeatures`, `Binaries` | Descriptions are imported from the fastlane tree (documented best practice); no anti-feature applies; reproducible builds not attempted yet, so no `Binaries` verification. |

**Auto-update, spelled out in `MaintainerNotes` too:** our versionCode is *computed in Kotlin*
(`versionCodeFrom(pdfshelfVersionName)`), and fdroidserver never runs Gradle code — it only
regexes files, and its versionCode regex must capture a plain integer. The tracked
`version.properties` at the repo root gives the scanner exactly that for the current release
(`versionCode=110` + `versionName=1.1.0` as plain literals; the earlier 1.0.0/100 build entry
stays in the recipe history), pinned to `pdfshelfVersionName` by a unit test
(`VersionReferenceTest`) and verified against the pushed tag by the release workflow. With
`AutoUpdateMode: Version`, the checkupdates bot opens the auto-update MR for every `v*` tag —
no manual fdroiddata edits needed. The manual Build-entry template below stays as a fallback.

## Step by step

1. Make the repo public; push tag `v1.1.0`; confirm the GitHub release exists. The recipe
   keeps the earlier `v1.0.0` / 1.0.0 (100) build entry alongside the new 1.1.0 (110) entry.
2. Fork [fdroid/fdroiddata](https://gitlab.com/fdroid/fdroiddata) on GitLab, clone it, create
   a branch named after the app id (the convention):
   `git checkout -b com.qomarhsn.pdfshelf`.
3. Copy the yml in: `cp fdroid/com.qomarhsn.pdfshelf.yml <fdroiddata>/metadata/`.
4. *Optional* — lint locally (packagers run it anyway):
   `pip install --user fdroidserver`, then inside the fdroiddata checkout:
   `fdroid readmeta`, `fdroid lint com.qomarhsn.pdfshelf`,
   `fdroid rewritemeta com.qomarhsn.pdfshelf` (normalises formatting).
   `fdroid checkupdates --allow-dirty com.qomarhsn.pdfshelf` is expected to succeed — the
   `version.properties` anchor is in place (see above).
5. Open a merge request against fdroiddata's `master`. The MR template asks for the
   [Inclusion Policy](https://f-droid.org/en/docs/Inclusion_Policy/) checklist and an
   "author notified / does not oppose" box — you are the author, so tick it; note the
   just-made-public repo there.
6. What happens next: a packager reviews (queue is realistically weeks), the fdroiddata CI
   pipeline test-builds your metadata, then the F-Droid build server builds from the
   `v1.1.0` tag on their infrastructure and **signs with F-Droid's own key** (not yours — the
   F-Droid APK and your GitHub APK are different binaries). After merge, listing takes
   roughly 24–48 h; failures show on [monitor.f-droid.org](https://monitor.f-droid.org/).

## Future versions

Each release = bump `pdfshelfVersionName` **and** `version.properties` in the same commit
(pinned together by the unit test) + `fastlane/metadata/android/en-US/changelogs/<code>.txt`
+ tag `v<version>` (CI builds the GitHub release). The committed recipe currently keeps both
`1.0.0`/100 and `1.1.0`/110 entries; never replace old Build entries — only append. The
pre-wired Tags + `AutoUpdateMode: Version` config then does the rest: the checkupdates bot
generates the new Build entry (tag as `commit:`, versionName/versionCode from
`version.properties`) and opens the MR. Manual fallback — append the next Build entry by hand
(MR to fdroiddata):

```yaml
  - versionName: 1.1.1
    versionCode: 111
    commit: v1.1.1
    gradle:
      - yes
    output: app/build/outputs/apk/release/app-universal-release.apk
```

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

- **Repo is PRIVATE today** — flip to public before anything else (also true for the
  GitHub-release-based install path in the README).
- `app/build.gradle.kts` uses very recent toolchain versions (AGP 9.5.3, Gradle 9.8.1,
  compileSdk 37.1, JDK 21). The F-Droid buildserver image can lag new Android toolchains by
  weeks; if the first build fails there, the fix is on their side (image update) or an
  `ndk:`/`sudo:` addition in the metadata — wait for packager guidance before patching.
- `short_description.txt` currently ends with a period; F-Droid's guidance says max 80 chars
  and **no trailing dot** (fdroidserver strips it, but trimming it upstream is cleaner).
- Screenshot PNGs: fdroidserver strips EXIF and may recompress; eyeball them once on an
  f-droid.org preview after listing.
- `commit:` uses the tag name (accepted widely); docs prefer full commit hashes — a packager
  may rewrite it to the tag's hash.
- Not attempted: reproducible builds (would let `Binaries:` verify GitHub APKs against
  F-Droid's); R8/Compose builds are rarely bit-reproducible without dedicated effort.
