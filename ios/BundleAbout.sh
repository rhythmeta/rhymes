#!/bin/sh
set -eu

dest="$TARGET_BUILD_DIR/$UNLOCALIZED_RESOURCES_FOLDER_PATH"
mkdir -p "$dest"
cp "$SRCROOT/../LICENSE" "$dest/ProjectLicense.txt"
cp "$SRCROOT/../LICENSE.zh-CN" "$dest/ProjectLicense-zh.txt"
sed -n '/^This software is available under 2 licenses/,$p' "$SRCROOT/rhymes/Preview/Chuni/Audio/stb_vorbis.c" \
    | sed '/^\*\//d' > "$dest/VorbisLicense.txt"
