<p align="center">
  <img src="assets/butterfin-icon.svg" width="84" height="84" alt="Butterfin" />
</p>

<h1 align="center">Butterfin</h1>

<p align="center">
  A simple, fast Jellyfin client for Android TV and Android.
</p>

> Early development. Currently built from source with no prebuilt releases yet.

<p align="center">
  <img src="assets/screenshots/hero-showcase.webp" alt="Butterfin on Android TV and Android" width="100%" />
</p>

## Why Butterfin

Most Jellyfin clients feel sluggish on low-power Android TV sticks or get crowded with menus you rarely touch. Butterfin aims to stay simple and stay fast: smooth scrolling, predictable remote navigation, quick startup, and reliable playback on both TVs and phones.

## Screenshots

| TV Home | TV Player |
| :---: | :---: |
| ![Butterfin Android TV Home](assets/screenshots/tv-home.webp) | ![Butterfin Android TV Player](assets/screenshots/tv-player.webp) |

| Mobile Home | Mobile Library | Mobile Detail |
| :---: | :---: | :---: |
| ![Butterfin Mobile Home](assets/screenshots/mobile-home.webp) | ![Butterfin Mobile Library](assets/screenshots/mobile-library.webp) | ![Butterfin Mobile Detail](assets/screenshots/mobile-detail.webp) |

| Mobile Player |
| :---: |
| <img src="assets/screenshots/mobile-player.webp" alt="Butterfin Mobile Player" width="680" /> |

<sub>Sample artwork from <a href="https://studio.blender.org/films/">Blender Studio</a> (CC-BY).</sub>

## What Sets It Apart

- **One native app for TV and phone**, combining a dedicated 10-foot remote UI and a touch-first mobile UI built to stay smooth on low-power Android TV sticks.
- **Automatic local and remote failover** when both a LAN and remote URL are configured for the same server.
- **Dialogue Boost and Night Mode** audio leveling for clearer voices and quiet late-night viewing.
- **Per-series audio and subtitle track memory** across episodes, live sync offsets, customizable subtitle styling, and in-player subtitle search and download.
- **Opt-in Android TV frame-rate matching**, Trickplay scrubbing previews, configurable intro/recap/credits auto-skip, multi-version switching, Picture-in-Picture, and mobile touch gestures.
- **Multi-server profiles with optional PIN locks**, unified Continue Watching, customizable Home rows, 6 accent themes, and an ambient TV idle screen.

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
