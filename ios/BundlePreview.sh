#!/bin/sh
set -eu

# Both clients consume the same chart art, SFX samples and slide templates.
main="$SRCROOT/../android/app/src/main"
assets="$main/assets"
dest="$TARGET_BUILD_DIR/$UNLOCALIZED_RESOURCES_FOLDER_PATH"
mkdir -p "$dest"
cp -f "$assets/maimai/chart/"* "$assets/chart/"*.cha "$assets/chart/1001.jpg" "$assets/collectibles/114514.png" "$assets/ongeki/cards.pack" \
    "$assets/chart/sfx/"*.flac "$assets/chart/uiframe/"*.webp "$main/resources/slide-bars.json" "$dest/"
