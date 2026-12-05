set shell := ["bash", "-euo", "pipefail", "-c"]

check:
    python3 scripts/check-style.py
    cargo test
    cargo clippy --all-targets -- -D warnings
    nix develop -c gradle -p android lintDebug

build profile="release":
    #!/usr/bin/env bash
    set -euo pipefail
    nix develop -c bash -euo pipefail -c '
        profile="$1"
        flag=""; dir="debug"; task="assembleDebug"
        if [ "$profile" = "release" ]; then
            flag="--release"; dir="release"; task="assembleRelease"
        fi
        cargo ndk -t arm64-v8a -t armeabi-v7a -t x86_64 --platform 26 \
            -o android/app/src/main/jniLibs build --lib -p butterfin-core $flag
        cargo run --features uniffi/cli --bin uniffi-bindgen -- generate \
            --library "target/aarch64-linux-android/${dir}/libbutterfin_core.so" \
            --language kotlin --no-format --out-dir android/app/src/main/java
        gradle -p android "$task"
    ' _ "{{profile}}"

run profile="release":
    #!/usr/bin/env bash
    set -euo pipefail
    nix develop -c bash -euo pipefail -c '
        profile="$1"
        if [ -z "${ANDROID_SERIAL:-}" ]; then
            serial="$(adb devices | awk '\''NR>1 && $1 ~ /^emulator-/ && $2 == "device" {print $1; exit}'\'')"
            if [ -n "$serial" ]; then
                export ANDROID_SERIAL="$serial"
            fi
        fi
        apk="android/app/build/outputs/apk/${profile}/app-${profile}.apk"
        adb install -r "$apk"
        if [ "$profile" = "release" ]; then
            adb shell cmd package compile -m speed -f dev.butterfin.app >/dev/null
        fi
        adb shell am start -n dev.butterfin.app/.MainActivity
    ' _ "{{profile}}"

emu target="tv":
    #!/usr/bin/env bash
    set -euo pipefail
    exec nix develop .#emulator -c bash -euo pipefail -c '
        target="$1"
        if [ "$target" = "phone" ]; then
            name="butterfin-phone"
            image="system-images;android-36;google_apis_ps16k;x86_64"
            device="pixel_8"
        else
            name="butterfin-tv"
            image="system-images;android-36;android-tv;x86_64"
            device="tv_1080p"
        fi
        export ANDROID_AVD_HOME="${ANDROID_AVD_HOME:-$HOME/.android/avd}"
        mkdir -p "$ANDROID_AVD_HOME"
        if [ ! -d "$ANDROID_AVD_HOME/${name}.avd" ]; then
            avdmanager create avd -n "$name" -k "$image" -d "$device" --force <<< "no"
            printf "\nhw.keyboard=yes\n" >> "$ANDROID_AVD_HOME/${name}.avd/config.ini"
        fi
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
        QT_QPA_PLATFORM=xcb exec emulator -avd "$name" -gpu host
    ' _ "{{target}}"
