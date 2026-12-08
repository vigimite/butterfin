<p align="center">
  <img src="assets/store/feature-graphic-1024x500.png" alt="Butterfin: Simple, fast Jellyfin for Android TV and Android" width="100%" />
  <br />
  <a href="https://butterfin.dev">butterfin.dev</a> &middot; <a href="https://butterfin.dev/support/">Support</a> &middot; <a href="https://butterfin.dev/privacy/">Privacy</a>
  <br />
  <sub>Sample artwork from <a href="https://studio.blender.org/films/">Blender Studio</a> (<a href="https://creativecommons.org/licenses/by/4.0/">CC BY 4.0</a>).</sub>
</p>

> Early development. Currently built from source with no prebuilt releases yet.

## Why Butterfin

Most Jellyfin clients feel sluggish on low-power Android TV sticks or get crowded with menus you rarely touch. Butterfin aims to stay simple and stay fast: smooth scrolling, predictable remote navigation, quick startup, and reliable playback on both TVs and phones.

## Features

- **Native Android TV and mobile app** with a dedicated 10-foot remote UI and a touch-first phone UI, tuned to stay smooth on low-power Android TV sticks.
- **Customizable Home screen** with unified Continue Watching and Next Up, plus reordering or hiding Home rows.
- **Library filtering and A-Z jump** with persistent per-library sorting, filters (status, genres, years, ratings, tags), and an A-Z jump bar.
- **Direct Play and HDR** with automatic transcoding fallback, bitrate caps, and Stats for Nerds.
- **Multi-version selection** to switch between media versions (such as 4K HDR vs. 1080p) on the detail screen or during playback.
- **Picture-in-Picture and mobile controls**, including playback speed, aspect ratio modes, touch lock, and swipe/double-tap gestures for seek, brightness, volume, and 2× hold.
- **Trickplay, chapters, and auto-skip** with scrubbing thumbnail previews, chapter markers, configurable intro/recap/credits skipping, and Up Next auto-play.
- **Android TV frame-rate matching** with opt-in HDMI refresh-rate switching to match video frame rate.
- **Dialogue Boost and Night Mode** audio leveling for clearer voices and quiet late-night viewing.
- **Per-series track memory** that remembers your chosen audio and subtitle tracks across episodes of a show.
- **Live audio and subtitle sync** to adjust timing on the fly, with a saveable default audio offset.
- **Subtitles and downloads**, with customizable subtitle styling, live preview, and remote subtitle search and download from the detail screen or player.
- **Automatic local and remote failover** when both a LAN and remote URL are saved for the same server.
- **Personalization and admin tools**, including 6 accent themes, an ambient TV idle screen, configurable time/date formats, and library rescans for server admins.

## Development

Butterfin pairs a native Android / Android TV UI (Jetpack Compose + Media3) with a shared Rust core. The build toolchain is pinned via [Nix](flake.nix) and wrapped in [`just`](justfile).

**Prerequisites:** [Rust](https://rustup.rs/) (with Android targets), [Nix](https://nixos.org/) (flakes enabled), and [`just`](https://github.com/casey/just).

```bash
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android

just setup-hooks    # activate versioned .githooks/ (pre-commit & pre-push)
just fmt            # format Rust and Kotlin/Gradle files
just build          # build release APK (or: just build debug)
just emu            # start TV emulator (or: just emu phone)
just target         # select active ADB target (or: just target <serial|ip:port|emu>)
just run            # install & launch on selected target (or set ANDROID_SERIAL)
just check          # run formatting, tests, clippy, ktlint, and Android lint
```

## License

GPL-3.0. See [LICENSE](LICENSE).
