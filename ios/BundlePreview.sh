#!/bin/sh
set -eu

# Both clients consume the same chart art, SFX samples and slide templates.
main="$SRCROOT/../android/app/src/main"
assets="$main/assets"
dest="$TARGET_BUILD_DIR/$UNLOCALIZED_RESOURCES_FOLDER_PATH"
mkdir -p "$dest"
cp -f "$assets/maimai/chart/"* "$assets/chart/"*.cha "$assets/chart/1001.jpg" "$assets/collectibles/114514.png" "$assets/ongeki/cards.pack" \
    "$assets/chart/sfx/"*.flac "$assets/chart/uiframe/"*.webp "$main/resources/slide-bars.json" "$dest/"

# The ONGEKI bank uses its own numbering, overlapping the CHUNITHM cues.
mkdir -p "$dest/ongeki/sfx" "$dest/ongeki/play"
/usr/bin/unzip -oq "$assets/ongeki/play.zip" -d "$dest/ongeki/play"
cp -f "$assets/ongeki/stage400101.webp" "$dest/ongeki/"
cp -f "$assets/ongeki/sfx/"*.flac "$dest/ongeki/sfx/"
