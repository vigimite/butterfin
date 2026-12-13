set shell := ["bash", "-euo", "pipefail", "-c"]

# Format Rust and non-generated Kotlin/Gradle files
fmt:
    cargo fmt --all
    nix develop -c ktlint --format "android/**/*.kt" "android/**/*.kts" "!android/app/src/main/java/uniffi/**" "!android/**/build/**"

# Configure git to use versioned hooks in .githooks/
setup-hooks:
    git config core.hooksPath .githooks

# Run formatting, linting, Rust tests, and Android lint + unit tests
check:
    cargo fmt --all -- --check
    cargo test
    cargo clippy --all-targets -- -D warnings
    nix develop -c bash -euo pipefail -c 'ktlint --relative "android/**/*.kt" "android/**/*.kts" "!android/app/src/main/java/uniffi/**" "!android/**/build/**" && gradle -p android lintDebug testDebugUnitTest'

# Verify Compose compiler stability/skippability metrics and recomposition tests
perf-check:
    nix develop -c bash -euo pipefail -c 'gradle -p android :app:compileDebugKotlin --rerun :app:verifyComposeStability -PbutterfinComposeReports=true && gradle -p android :app:testDebugUnitTest --tests "*PerfTest"'

# Build Rust core, UniFFI Kotlin bindings, and Android APK (dev|release|debug)
build profile="dev":
    #!/usr/bin/env bash
    set -euo pipefail
    nix develop -c bash -euo pipefail -c '
        profile="$1"
        case "$profile" in
            dev) flag="--release"; dir="release"; task="assembleDev" ;;
            release) flag="--release"; dir="release"; task="assembleRelease" ;;
            debug) flag=""; dir="debug"; task="assembleDebug" ;;
            *) echo "Unknown profile: $profile (expected dev, release, or debug)" >&2; exit 1 ;;
        esac
        # Cross-compile Rust library for supported Android ABIs
        cargo ndk -t arm64-v8a -t armeabi-v7a -t x86_64 --platform 26 \
            -o android/app/src/main/jniLibs build --lib -p butterfin-core $flag
        # Generate Kotlin bindings from the compiled arm64 library
        cargo run --features uniffi/cli --bin uniffi-bindgen -- generate \
            --library "target/aarch64-linux-android/${dir}/libbutterfin_core.so" \
            --language kotlin --no-format --out-dir android/app/src/main/java
        gradle -p android "$task"
    ' _ "{{profile}}"

# Build Rust core, UniFFI Kotlin bindings, and release Android App Bundle (.aab)
bundle:
    #!/usr/bin/env bash
    set -euo pipefail
    nix develop -c bash -euo pipefail -c '
        cargo ndk -t arm64-v8a -t armeabi-v7a -t x86_64 --platform 26 \
            -o android/app/src/main/jniLibs build --lib -p butterfin-core --release
        cargo run --features uniffi/cli --bin uniffi-bindgen -- generate \
            --library "target/aarch64-linux-android/release/libbutterfin_core.so" \
            --language kotlin --no-format --out-dir android/app/src/main/java
        gradle -p android bundleRelease
    '

# Show or select the active ADB target for `just run` (saved in .adb-target)
target value="":
    #!/usr/bin/env bash
    set -euo pipefail
    file=".adb-target"
    value="{{value}}"
    if [ -n "$value" ]; then
        if [ "$value" = "emu" ]; then
            rm -f "$file"
            echo "Target set to: emu (auto-select running emulator)"
        else
            printf '%s\n' "$value" > "$file"
            echo "Target set to: $value"
        fi
        exit 0
    fi
    exec nix develop -c bash -euo pipefail -c '
        file=".adb-target"
        current="emu (auto-select running emulator)"
        if [ -f "$file" ]; then
            saved="$(tr -d "[:space:]" < "$file")"
            if [ -n "$saved" ] && [ "$saved" != "emu" ]; then
                current="$saved"
            fi
        fi
        echo "Current target: $current"
        echo ""
        devices_out="$(adb devices -l)"
        serials=("emu")
        labels=("emu (auto-select running emulator)")
        while IFS= read -r line; do
            [ -n "$line" ] || continue
            serials+=("${line%%|*}")
            labels+=("${line#*|}")
        done < <(printf "%s\n" "$devices_out" | awk '\''NR>1 && $2 == "device" {
            model = ""
            for (i = 3; i <= NF; i++) {
                if ($i ~ /^model:/) { model = substr($i, 7); break }
            }
            if (model != "") printf "%s|%s (%s)\n", $1, $1, model
            else printf "%s|%s\n", $1, $1
        }'\'')
        for i in "${!labels[@]}"; do
            printf "  %d) %s\n" "$((i + 1))" "${labels[$i]}"
        done
        echo ""
        read -rp "Select target [1-${#labels[@]}] (or Enter to keep current): " choice || exit 0
        [ -n "$choice" ] || exit 0
        if ! [[ "$choice" =~ ^[0-9]+$ ]] || [ "$choice" -lt 1 ] || [ "$choice" -gt "${#labels[@]}" ]; then
            echo "Invalid selection: $choice" >&2
            exit 1
        fi
        picked="${serials[$((choice - 1))]}"
        if [ "$picked" = "emu" ]; then
            rm -f "$file"
            echo "Target set to: emu (auto-select running emulator)"
        else
            printf "%s\n" "$picked" > "$file"
            echo "Target set to: $picked"
        fi
    '

# Install and launch the APK on the selected target (dev|release|debug)
run profile="dev":
    #!/usr/bin/env bash
    set -euo pipefail
    nix develop -c bash -euo pipefail -c '
        profile="$1"
        case "$profile" in
            dev) app_id="dev.butterfin.app.dev"; aot_compile=1 ;;
            release) app_id="dev.butterfin.app"; aot_compile=1 ;;
            debug) app_id="dev.butterfin.app.debug"; aot_compile=0 ;;
            *) echo "Unknown profile: $profile (expected dev, release, or debug)" >&2; exit 1 ;;
        esac
        apk="android/app/build/outputs/apk/${profile}/app-${profile}.apk"
        if [ ! -f "$apk" ]; then
            echo "APK not found at $apk. Build it first with: just build $profile" >&2
            exit 1
        fi
        target="${ANDROID_SERIAL:-}"
        if [ -z "$target" ] && [ -f .adb-target ]; then
            target="$(tr -d "[:space:]" < .adb-target)"
        fi
        # Default to a running emulator unless a specific target is set
        if [ -z "$target" ] || [ "$target" = "emu" ]; then
            target="$(adb devices | awk '\''NR>1 && $1 ~ /^emulator-/ && $2 == "device" {print $1; exit}'\'')"
            if [ -z "$target" ]; then
                echo "No running emulator found. Start one with '\''just emu'\'' or pick a device with '\''just target'\''." >&2
                exit 1
            fi
        elif [[ "$target" == *:* ]]; then
            # Auto-connect TCP/IP ADB targets (e.g. <tv-ip>:5555) if not already online
            if ! adb devices | awk -v t="$target" '\''NR>1 && $1 == t && $2 == "device" {found=1} END {exit !found}'\''; then
                adb connect "$target"
            fi
        fi
        export ANDROID_SERIAL="$target"
        echo "Deploying (${profile} -> ${app_id}) to ${ANDROID_SERIAL}..."
        adb install -r "$apk"
        # Force ART AOT compilation for realistic release performance
        if [ "$aot_compile" = "1" ]; then
            adb shell cmd package compile -m speed -f "$app_id" >/dev/null
        fi
        adb shell am start -n "${app_id}/dev.butterfin.app.MainActivity"
    ' _ "{{profile}}"

# Create (if needed) and boot the Android TV or phone emulator (tv|phone)
[positional-arguments]
emu target="tv" *args:
    #!/usr/bin/env bash
    set -euo pipefail
    exec nix develop .#emulator -c bash -euo pipefail -c '
        target="$1"
        shift
        case "$target" in
            tv)
                name="butterfin-tv"
                image="system-images;android-36;android-tv;x86_64"
                device="tv_1080p"
                ;;
            phone)
                name="butterfin-phone"
                image="system-images;android-36;google_apis_ps16k;x86_64"
                device="pixel_8"
                ;;
            *)
                echo "Unknown emulator target: $target (expected tv or phone)" >&2
                exit 1
                ;;
        esac
        export ANDROID_AVD_HOME="${ANDROID_AVD_HOME:-$HOME/.android/avd}"
        mkdir -p "$ANDROID_AVD_HOME"
        if [ ! -d "$ANDROID_AVD_HOME/${name}.avd" ]; then
            avdmanager create avd -n "$name" -k "$image" -d "$device" --force <<< "no"
            printf "\nhw.keyboard=yes\n" >> "$ANDROID_AVD_HOME/${name}.avd/config.ini"
        fi
        # Use Nix Mesa/Vulkan on non-NixOS Linux so the Nix-linked emulator finds GPU drivers
        if [ ! -d /run/opengl-driver ] && [ -n "${BUTTERFIN_EMU_MESA:-}" ]; then
            icds=""
            for f in "$BUTTERFIN_EMU_MESA"/share/vulkan/icd.d/*.json; do
                [ -f "$f" ] || continue
                case "$(basename "$f")" in lvp_icd*) continue ;; esac
                icds="${icds:+${icds}:}$f"
            done
            export VK_DRIVER_FILES="$icds"
            export VK_ICD_FILENAMES="$icds"
            export VK_LOADER_LAYERS_DISABLE="~implicit~"
            export LIBGL_DRIVERS_PATH="$BUTTERFIN_EMU_MESA/lib/dri"
            export __EGL_VENDOR_LIBRARY_DIRS="$BUTTERFIN_EMU_MESA/share/glvnd/egl_vendor.d"
            export LD_LIBRARY_PATH="${BUTTERFIN_EMU_GPU_LD_PATH}${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}"
        fi
        # Disable Quick Boot snapshots to avoid Vulkan snapshot corruption on boot
        QT_QPA_PLATFORM=xcb exec emulator -avd "$name" -gpu host -no-snapshot "$@"
    ' _ "$@"
