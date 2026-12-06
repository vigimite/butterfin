<p align="center">
  <img src="assets/butterfin-icon.svg" width="84" height="84" alt="Butterfin" />
</p>

<h1 align="center">Butterfin</h1>

<p align="center">
  A simple, fast Jellyfin client for Android TV and Android.
</p>

> Early development — currently built from source, no prebuilt releases yet.

## Why Butterfin

Most Jellyfin clients feel sluggish on low-power Android TV sticks or get crowded with menus you rarely touch. Butterfin aims to stay simple and stay fast: smooth scrolling, predictable remote navigation, quick startup, and reliable playback on both TVs and phones.

## Features

- **Android TV & Mobile in one app** — a dedicated 10-foot interface built for D-pad remotes alongside a touch-first mobile UI
- **Snappy browsing** — cached Home feed on launch, Continue Watching, Next Up, library sorting and A–Z jump bar, season/episode views, and search
- **Reliable playback** — Direct Play with automatic transcoding fallback, HDR-aware stream selection, external subtitles, and watch-progress sync with your server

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

GPL-3.0 — see [LICENSE](LICENSE).
