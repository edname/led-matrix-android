# Releases and F-Droid

LED Matrix is published as signed APKs on GitHub Releases and, later, in the official F-Droid repository, built by
F-Droid from this repository's git tags.

## Versioning

- `versionCode` (integer, +1 every release) and `versionName` (`MAJOR.MINOR.PATCH`) in `android/app/build.gradle.kts`.
- Every release has a git tag `v<versionName>` on the commit that sets those values.
- Every release has a store changelog `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` (≤ 500 chars).

## Release checklist

1. `cd android && ./gradlew testDebugUnitTest lintDebug assembleRelease` passes ([app.md](app.md)).
2. Bump `versionCode` / `versionName`; add `changelogs/<versionCode>.txt`; update [status.md](status.md).
3. Commit, then tag and push: `git tag -a vX.Y.Z -m "LED Matrix X.Y.Z" && git push origin main vX.Y.Z`.
4. `LEDMATRIX_SIGNING=<path to the signing properties file> scripts/release.sh` (needs a clean working tree) →
   `dist/led-matrix-X.Y.Z.apk` and `.sha256`.
5. On GitHub: **Releases → Draft a new release**, tag `vX.Y.Z`, title `LED Matrix X.Y.Z`, paste the changelog, attach
   both files, **Publish release**.

## Signing

Our own release key and a reproducible build, so the same signed APK can come from GitHub and from F-Droid and users
can switch between them without reinstalling.

- Key: RSA 4096, alias `ledmatrix`, certificate `CN=LED Matrix`. Certificate SHA-256:
  `4b8abc5ad77392d5a6d449e29a66fa1c0fe90e26361eda603be57074e69ef49a`
  (check with `apksigner verify --print-certs led-matrix-X.Y.Z.apk`).
- The keystore and its passwords live **outside the repository** in a properties file (format in
  `scripts/release.sh`). Keep an offline backup: if the key is lost, no update can be installed over existing copies.
  `.gitignore` blocks `*.jks`, `*.keystore`, `*-release.properties` and `dist/`.
- `scripts/release.sh` builds the unsigned release APK exactly as F-Droid does, checks alignment, signs a copy with
  `apksigner` (v2/v3) keeping the zip layout byte for byte, and verifies that.

## F-Droid

| Requirement | How LED Matrix meets it |
|---|---|
| FOSS with a clear license | GPL-3.0 (`LICENSE`) |
| Only FOSS dependencies | None at all (JUnit for tests only) |
| Built from source | `subdir: android/app`, `gradle: yes`; only `google()` + `mavenCentral()` |
| No dependency metadata blob | `dependenciesInfo { includeInApk = false; includeInBundle = false }` |
| Reproducible | `vcsInfo.include = false`; signature copied from the GitHub APK (`Binaries` + `AllowedAPKSigningKeys`) |
| Store listing | `fastlane/metadata/android/en-US/` |
| Anti-features | None expected. The protocol was reverse-engineered for interoperability; no vendor code or keys are included |

Not submitted yet. The F-Droid inclusion policy asks for about 6 months of public development (or proven users).
