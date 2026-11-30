# Publishing signed Android releases

> **Branding permission:** Michael Herger [approved Lyrion branding for this app](https://github.com/chrober/lyrion-display/issues/15#issuecomment-6979289683) on the condition that it remains **free and open source**. The distribution hold has been lifted. The release workflow builds and publishes automatically when triggered.

A release is published when a tag beginning with `v` is pushed (for example `v0.1.0`). For GitHub-only publication without a local tag push, a push to `publish/vX.Y.Z` also builds the signed APK and creates the matching tag and GitHub Release. Both routes require the tag to match `versionName` in `app/build.gradle`.

Published release tags and APKs are immutable: never rebuild or retag an existing release. The current release candidate, **v0.5.1** (versionCode **16**), retains the application ID, minSdk 22, Java 25 build toolchain and existing production signing certificate.

Before publishing a runtime change, require green Android CI and device smoke tests on API 22, 25, 29 and 35, an independently reproducible source build, and physical-device acceptance on Fire TV and a tablet. For track transitions, include the [compatibility and rendering checks](TRACK_TRANSITIONS.md). Standard background switching is not proven crash-free; test it as the default and verify that opting out restores native rendering.

The [signed RC workflow](../.github/workflows/release-candidate.yml) runs on a version-matched branch such as `rc/v0.5.1`. It independently verifies source reproducibility before signing and stores the APK as an Actions QA artifact only. It does not publish a release or submit to F-Droid. Use the same reviewed source for the final candidate and release; repeat acceptance if runtime code changes.

GitHub releases are stable releases, not pre-releases. The [F-Droid submission workflow](../.github/workflows/fdroid-submit.yml) is separate, manually triggered only, defaults to dry run and never starts from a tag push or GitHub release. Do not submit to F-Droid without an explicit decision.

## 1. Create and safeguard your release keystore

An Android signing key is needed for users to install future updates over an existing release APK. **Back it up securely**. Losing the key prevents normal updates with the same application ID.

Example with the JDK's `keytool`:

```sh
keytool -genkeypair -v -keystore now-playing-release.jks \
  -alias now-playing -keyalg RSA -keysize 3072 -validity 10000
```

Never commit your `.jks` file or passwords. The project's `.gitignore` excludes keystore files.

## 2. Configure GitHub Actions secrets

Open repository **Settings → Secrets and variables → Actions** and create these four repository secrets:

| Secret | Meaning |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | Base64 encoding of the complete keystore file |
| `ANDROID_KEYSTORE_PASSWORD` | Keystore password |
| `ANDROID_KEY_ALIAS` | Alias chosen when creating the keystore |
| `ANDROID_KEY_PASSWORD` | Private key password |

Encode the file on Windows using PowerShell:

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("now-playing-release.jks"))
```

Copy the entire output into the `ANDROID_KEYSTORE_BASE64` secret, without extra whitespace. On Linux, use `base64 -w0 now-playing-release.jks`.

Secrets are made available only to the release job; pull request CI does not use them.

## 3. Cut a release

1. Update both `versionCode` (integer, must increase for updates) and `versionName` in `app/build.gradle`.
2. Verify the release candidate as described above; merge the accepted source to `main`.
3. Confirm Android CI on `main` is green and the release source matches the accepted candidate.
4. Tag the desired commit: `git tag v0.1.0` and `git push origin v0.1.0`. Alternatively, push a dedicated branch named `publish/v0.1.0` at the chosen source commit to build and publish directly via GitHub Actions; the workflow creates the release tag at that commit.
5. Watch the **Publish Android release** workflow. It checks the tag/version match, lints/tests, builds an **unsigned** release APK, signs it with the existing production key using Android build-tools **34.0.0**, verifies the certificate fingerprint and `apksigcopier` signature-copy compatibility, and uploads `lyrion-display-vX.Y.Z.apk` plus its `.sha256` to a stable GitHub **Release**. The title is `Lyrion Display vX.Y.Z`.

The `apksigcopier` check compares the signed APK to its original unsigned input. It **does not** replace an independent F-Droid source-build verification of the exact tagged release. Follow the [F-Droid packaging checklist](FDROID_PACKAGING.md) before submitting a F-Droid metadata change. **No F-Droid submission is triggered by this release workflow.**

**Do not tag a release until the four signing secrets have been configured.** If a job fails, inspect the workflow log; the publish step runs only after successful verification.

## Debug builds

Every successful pull request or `main` CI run publishes an installable **debug APK** named `lyrion-display-debug.apk` inside the `lyrion-display-debug` workflow artifact. Debug builds use Android's debug signing certificate and cannot be updated in-place with the production release APK (uninstall first).

Cover transition, Background transition and Track text transition independently select from the same eight effects on the shared timeline. Foreground cover and Track Text default to Crossfade; background defaults to Standard. The playback progress bar always uses its original full-duration crossfade. Same-cover changes animate no artwork. Foreground Standard still uses a bounded snapshot to hold the outgoing cover until the midpoint.
