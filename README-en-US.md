<p align="center">
  <img src="ios/rhymes/Assets.xcassets/AppIcon.appiconset/AppIcon.png" width="96" alt="rhymes">
</p>

<h1 align="center">rhymes</h1>

<p align="center">
  <strong>A pocket scorebook for maimai DX and CHUNITHM</strong><br>
  Browse charts, log scores, review your Best 50 and pick your next practice target.
</p>

<p align="center"><a href="README.md">简体中文</a> · <b>English</b></p>

rhymes brings features from [maimaid](https://github.com/rhythmeta/maimaid) and [chunithmd](https://github.com/rhythmeta/chunithmd) into one app. Each player profile belongs to one game and one server. Switch profiles to switch games. Profiles, scores and play history stay on your device, and the core features work without signing in.

The app runs on **Android 10 or later** and supports Simplified Chinese, Traditional Chinese, English and Japanese. Development is ongoing. The iOS project is currently a SwiftUI scaffold. This guide covers Android.

## Android downloads and updates

[Open GitHub Actions](https://github.com/rhythmeta/rhymes/actions/workflows/build-apk.yml), sign in and download the matching `rhymes-<ABI>.apk` from the latest successful run’s artifacts. Most recent Android phones use `rhymes-arm64-v8a.apk`. Users of the original universal build need to install the first per-ABI update manually. Use **Settings → About → Check for updates** for subsequent builds. Updates require matching signatures, so a local debug build usually cannot be updated in place with a release APK.

Enable **Automatically check for updates** in About to check once at startup. The panel opens only when an update is available. This option is off by default. Debug builds also offer release builds with the same version code.

During manual and automatic checks, rhymes queries ip.sb and, if necessary, ipwho.is for the location of your public IP. The updater uses only the country or region code and does not store the IP. It tries GH-Proxy first for mainland Chinese IPs and nightly.link first elsewhere or if the lookup fails. If the manifest lookup fails, it tries the other service. APK downloads use GH-Proxy.

## Getting started

1. Go to **Settings → Profiles** and choose a game and server (Japan, International or China). You can create multiple profiles for the same game. A profile’s game is fixed once you create it.
2. Open **Settings → Game data → Song library** and download the library for your game. By default, you’ll see only songs playable on your server. Enable **Show unplayable songs** in the filters to browse charts from other regions.
3. In **Songs**, search by title, artist or alias. Open a chart to enter a score manually, use **Scan** to read a photo, or go to **Settings → Score Sync** to import scores in bulk.
4. Return to **Home** to see your Rating and Best 50. Open **Rating targets** to compare current scores and potential gains. Targets appear as ranks in maimai and scores in CHUNITHM.

Already have a cloud backup from either previous app? Once you have the song library, you can [transfer your profiles and scores](#migrating-from-the-previous-apps).

## Two games, one scorebook

| Feature | maimai DX | CHUNITHM |
| --- | --- | --- |
| Default Best 50 | B35 older songs + B15 new songs | B30 older songs + N20 new songs |
| Score details | Achievement, DX score, FC, FS | Score, CLEAR, COMBO, CHAIN |
| Special charts | UTAGE | WORLD’S END |
| Courses | Dan exam songs by version | Courses and songs across versions |

- **Review your scores.** Check play history, rank distributions and changes to chart constants. Adjust how many older and newer songs count toward your Best. Save or share your Best and chart constant tables as images.
- **Plan a session.** Preview charts, change playback speed or mirror the chart. Organize practice charts into collections, share them by link or code, or pick a random song within your filters.
- **Scan a result.** Under **Settings → Game data → Scan**, download the runtime, shared OCR files and recognition model for your game. You can then scan offline with the camera or a saved photo. Check the chart and score before saving.
- **Keep your Rating on the home screen.** Preview the 2×2 rhymes widget under **Settings → Widgets**. It uses your theme fonts and can follow the active profile or stay pinned to one profile. All widget instances share this setting.
- **Explore aliases and collectibles.** Browse, submit and vote on song aliases for both games. For maimai DX, look up titles, icons, nameplates, partners and other collectibles by name or ID.

## Importing scores

**Settings → Score Sync** shows the sources available for the current game and server. If you switch profiles during an import, the scores still go to the profile you selected when you started.

| Profile | Import source |
| --- | --- |
| Both games | Diving Fish and LXNS |
| Japan, both games | Recent play history from Otogame |
| maimai DX | Local AstroDX v3 or v4 saves, selected manually or read through Shizuku |
| maimai DX, China | SGWCMAID |
| maimai DX, International | SDGA |
| CHUNITHM | JSON saves containing play history or high scores |
| CHUNITHM, China | CHUNITHM NET with WeChat authorization |

Third-party sources may require an account, authorization or a save file. SGWCMAID and SDGA also depend on build-time configuration. If some charts don’t match, check the game and server on the target profile, then update the song library.

## Migrating from the previous apps

1. Back up your data to Rhythmeta in maimaid or chunithmd.
2. Download the corresponding song library in rhymes. Open **Settings → Cloud account**, sign in to the same Rhythmeta account and refresh the backup list.
3. Select a backup from the previous app and confirm the transfer. You can transfer both games in either order, or transfer one now and the other later.
4. Check your profiles, scores and collections, then create a rhymes backup manually.

> **Transfers merge data. Restores replace it.** Transferring a legacy backup keeps existing records and the active profile. Restoring a rhymes backup replaces local profiles, scores and collections for both games. Back up your current data before restoring and keep backup download links private.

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
| [ios](ios/) | SwiftUI project scaffold |
| [scripts/profile_versions.py](scripts/profile_versions.py) | Refreshes offline version metadata from the two games’ static bundles |

## Credits and license

Thanks to the maintainers of song catalogs, score services and chart resources, and to the players who contributed annotations, feedback and code. See **Settings → About** for credits and third-party licenses.

rhymes is an unofficial player tool. Game names, trademarks and related assets belong to their respective owners.

The project is licensed under `GPL-3.0-only AND LicenseRef-GPLNC-1.0`, including the additional No-Claude Clause. The [English license](LICENSE) governs. A [Chinese translation](LICENSE.zh-CN) is available for reference.
