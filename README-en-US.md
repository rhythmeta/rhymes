<p align="center">
  <img src="ios/rhymes/Assets.xcassets/AppIcon.appiconset/AppIcon.png" width="96" alt="rhymes">
</p>

<h1 align="center">rhymes</h1>

<p align="center">
  <strong>A pocket scorebook for maimai DX, CHUNITHM, and ONGEKI</strong><br>
  Browse charts, log scores, review your Best scores and pick your next practice target.
</p>

<p align="center"><a href="README.md">简体中文</a> · <b>English</b></p>

Each player profile in rhymes belongs to one game and one server. Switch profiles to see the corresponding song library, scores, and Rating. Profiles, scores, and play history stay on your device. The core features work without signing in.

rhymes is available for Android and iOS in Simplified Chinese, Traditional Chinese, English, and Japanese. The Android app requires **Android 10 or later**. This guide uses the Android app.

## Android downloads and updates

[Open GitHub Actions](https://github.com/rhythmeta/rhymes/actions/workflows/build-apk.yml), sign in and download the matching `rhymes-<ABI>.apk` from the latest successful run’s artifacts. Most recent Android phones use `rhymes-arm64-v8a.apk`. Users of the original universal build need to install the first per-ABI update manually. Use **Settings → About → Check for updates** for subsequent builds. Updates require matching signatures, so a local debug build usually cannot be updated in place with a release APK.

Enable **Automatically check for updates** in About to check once at startup. The panel opens only when an update is available. This option is off by default. Debug builds also offer release builds with the same version code.

During manual and automatic checks, rhymes queries ip.sb and, if necessary, ipwho.is for the location of your public IP. The updater uses only the country or region code and does not store the IP. It tries GH-Proxy first for mainland Chinese IPs and nightly.link first elsewhere or if the lookup fails. If the manifest lookup fails, it tries the other service. APK downloads use GH-Proxy.

## Getting started

1. Create a profile in **Settings → Profiles**. For maimai DX and CHUNITHM, choose Japan, International, or China. ONGEKI currently supports Japan. You can create multiple profiles for the same game. A profile’s game is fixed once you create it.
2. Open **Settings → Game data → Song library** and download the library for your game. By default, you’ll see only songs playable on your server. Enable **Show unplayable songs** in the filters to browse other charts.
3. In **Songs**, search by title, artist, or alias. Open a chart to enter a score manually. For maimai DX and CHUNITHM, you can also scan a photo or [import scores in bulk](#importing-scores).
4. Return to **Home** to see your Rating and Best scores. Open **Rating targets** to compare your scores with suggested targets and potential gains.

Already have a cloud backup from either previous app? Once you have the song library, you can [transfer your profiles and scores](#migrating-from-the-previous-apps).

## Scores and practice

| Feature | maimai DX | CHUNITHM | ONGEKI |
| --- | --- | --- | --- |
| Default Best table | Best 50 (B35 older + B15 new) | Best 50 (B30 older + N20 new) | Best 110 (B50 older + N10 new + P50 platinum) |
| Score details | Achievement, DX score, FC, FS | Score, CLEAR, COMBO, CHAIN | Technical score, platinum score, FC, AB, FB |
| Rating targets | Target rank | Target score and gap | Target score and gap, FC/AB/FB, platinum stars |
| Special charts | UTAGE | WORLD’S END | LUNATIC |
| Highlights | Dan exam songs by version | Courses and OVER POWER progress | Customize card artwork and export it for printing |

For CHUNITHM and ONGEKI, **Rating targets** shows how far you are from the next displayed Rating. Build up smaller gains across several charts or choose **Instant gain** to see targets that raise your displayed Rating in one play.

- **Review your scores.** Check play history, rank distributions and changes to chart constants. For maimai DX and CHUNITHM, adjust how many older and newer songs count toward your Best. Save or share your Best and chart constant tables as images.
- **Plan a session.** Preview charts, change playback speed or mirror the chart. Organize practice charts into collections, share them by link or code, or pick a random song within your filters.
- **Scan a result in maimai DX or CHUNITHM.** Under **Settings → Game data → Scan**, download the runtime, shared OCR files and recognition model for your game. You can then scan offline with the camera or a saved photo. Check the chart and score before saving.
- **Keep your Rating on the home screen.** Preview the 2×2 rhymes widget under **Settings → Widgets**. It uses your theme fonts and can follow the active profile or stay pinned to one profile. All widget instances share this setting.
- **Explore aliases and collectibles.** Browse, submit, and vote on song aliases. Search by name or ID for titles, nameplates, maimai DX partners, CHUNITHM characters, and ONGEKI cards.

## Importing scores

For ONGEKI, enter scores manually on the chart details page. For maimai DX and CHUNITHM, **Settings → Score Sync** shows the sources available for your game and server. If you switch profiles during an import, the scores still go to the profile you selected when you started.

| Profile | Import source |
| --- | --- |
| maimai DX, CHUNITHM | Diving Fish and LXNS |
| maimai DX and CHUNITHM, Japan | Recent play history from Otogame |
| maimai DX | Local AstroDX v3 or v4 saves, selected manually or read through Shizuku |
| maimai DX, China | SGWCMAID |
| maimai DX, International | SDGA |
| CHUNITHM | JSON saves containing play history or high scores |
| CHUNITHM, China | CHUNITHM NET with WeChat authorization |

Third-party sources may require an account, authorization or a save file. SGWCMAID and SDGA also depend on build-time configuration. If some charts don’t match, check the game and server on the target profile, then update the song library.

## Migrating from the previous apps

1. Back up your data to Rhythmeta in [maimaid](https://github.com/rhythmeta/maimaid) or [chunithmd](https://github.com/rhythmeta/chunithmd).
2. Download the corresponding song library in rhymes. Open **Settings → Cloud account**, sign in to the same Rhythmeta account and refresh the backup list.
3. Select a backup from the previous app and confirm the transfer. You can transfer the two legacy backups in either order, now or separately.
4. Check your profiles, scores and collections, then create a rhymes backup manually.

> **Transfers merge data. Restores replace it.** Transferring a legacy backup keeps existing records and the active profile. Restoring a rhymes backup replaces local profiles, scores and collections. Older rhymes backups without an ONGEKI section preserve local ONGEKI data. Back up your current data before restoring and keep backup download links private.

## Building for Android

Open [android/](android/) in Android Studio or use the included Gradle Wrapper. Install a JDK and Android SDK Platform 37.2. Configure the SDK path in Android Studio or in `android/local.properties`. The project has been built with JDK 25.

Local and CI builds use the commit count from `git rev-list --count HEAD` as the Android `versionCode`. Use a full Git checkout. For shallow clones or source archives, set `RHYMES_BUILD_NUMBER` to the corresponding full commit count.

From the repository root, run the following commands.

```sh
cd android
./gradlew :app:assembleDebug
```

The APK is written to `android/app/build/outputs/apk/debug/app-debug.apk`. To install it on a connected device with USB debugging authorized, run `./gradlew :app:installDebug` from `android/`.

A standard build needs no private deployment files. [app/build.gradle.kts](android/app/build.gradle.kts) reads optional configuration. These values are packaged into the APK. Keep private files out of version control and sensitive values out of public builds.

The [release workflow](.github/workflows/build-apk.yml) builds separate APKs for `arm64-v8a`, `armeabi-v7a`, `x86_64` and `x86` on `main`. Run `./gradlew :app:assembleRelease -PRHYMES_SPLIT_APKS=true` in `android/` to build unsigned per-ABI APKs locally. Set the GitHub Actions secrets `ANDROID_KEYSTORE_BASE64` (Base64-encoded PKCS#12 keystore), `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` and `ANDROID_KEY_PASSWORD`. The updater reads the `rhymes-update` manifest and selects the first available APK in the device’s ABI preference order.

## Repository layout

| Path | Contents |
| --- | --- |
| [android/app](android/app/) | Kotlin UI built with Jetpack Compose and Mochi Compose, scanning, image export and home screen widgets |
| [android/shared](android/shared/) | Kotlin Multiplatform code for song data, scores, Rating, backups and platform integrations |
| [ios](ios/) | SwiftUI client using the shared module for song data, scores, and Rating |
| [scripts/profile_versions.py](scripts/profile_versions.py) | Refreshes offline version metadata from the maimaid and chunithmd static bundles |

## Credits and license

Thanks to the maintainers of song catalogs, score services and chart resources, and to the players who contributed annotations, feedback and code. See **Settings → About** for credits and third-party licenses.

rhymes is an unofficial player tool. Game names, trademarks and related assets belong to their respective owners.

The project is licensed under `GPL-3.0-only AND LicenseRef-GPLNC-1.0`, including the additional No-Claude Clause. The [English license](LICENSE) governs. A [Chinese translation](LICENSE.zh-CN) is available for reference.
