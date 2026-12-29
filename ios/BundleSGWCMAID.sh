set -eu
local_dir="$SRCROOT/../android/local-secrets"
resources="$TARGET_BUILD_DIR/$UNLOCALIZED_RESOURCES_FOLDER_PATH"
mkdir -p "$resources"
bundle_config() {
    if [ -n "$2" ]; then
        printf '%s' "$2" > "$resources/$1"
    elif [ -f "$3" ]; then
        cp "$3" "$resources/$1"
    else
        rm -f "$resources/$1"
        return
    fi
    chmod 644 "$resources/$1"
}
bundle_config sgwcmaid.json "${MAIMAID_SGWCMAID:-}" "$local_dir/sgwcmaid.json"
bundle_config keychips.json "${MAIMAID_KEYCHIPS:-}" "${MAIMAID_KEYCHIPS_FILE:-$local_dir/keychips.json}"
