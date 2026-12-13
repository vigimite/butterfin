<p align="center">
  <img src="assets/store/feature-graphic-1024x500.png" alt="Butterfin: Simple, fast Jellyfin for Android TV and Android" width="100%" />
  <br />
  <br />
  <a href="#install--closed-testing"><img src="https://img.shields.io/badge/Google%20Play-Beta-7C3AED?style=for-the-badge&logo=googleplay&logoColor=white&labelColor=191525" alt="Google Play Beta" /></a>
  <a href="https://github.com/vigimite/butterfin/releases/latest"><img src="https://img.shields.io/github/v/release/vigimite/butterfin?style=for-the-badge&logo=github&logoColor=white&label=release&color=E8C15A&labelColor=191525" alt="Latest release" /></a>
  <a href="https://github.com/vigimite/butterfin/actions/workflows/ci.yml"><img src="https://img.shields.io/github/actions/workflow/status/vigimite/butterfin/ci.yml?branch=main&style=for-the-badge&logo=githubactions&logoColor=white&label=CI&labelColor=191525" alt="CI status" /></a>
  <a href="https://butterfin.dev"><img src="https://img.shields.io/badge/butterfin.dev-272138?style=for-the-badge" alt="butterfin.dev" /></a>
  <a href="LICENSE"><img src="https://img.shields.io/github/license/vigimite/butterfin?style=for-the-badge&color=272138&labelColor=191525" alt="GPL-3.0 license" /></a>
  <br />
  <sub>Sample artwork from <a href="https://studio.blender.org/films/">Blender Studio</a> (<a href="https://creativecommons.org/licenses/by/4.0/">CC BY 4.0</a>).</sub>
</p>

## Why Butterfin

Most Jellyfin clients feel sluggish on low-power Android TV sticks or get crowded with menus you rarely touch. Butterfin aims to stay simple and stay fast: smooth scrolling, predictable remote navigation, quick startup, and reliable playback on both TVs and phones.

## Features

- **Android TV & mobile:** dedicated 10-foot remote UI and touch-first phone UI.
- **Browse:** customizable Home rows, unified Continue Watching / Next Up, per-library sort & filters, and A–Z jump.
- **Playback:** Direct Play & HDR with transcode fallback, bitrate caps, multi-version switching, and Stats for Nerds.
- **Player controls:** Trickplay previews, chapters, intro/recap/credits auto-skip, Up Next, TV frame-rate matching, and mobile PiP & gestures.
- **Remote control:** native Jellyfin WebSocket remote control, mobile Play On TV, and mobile lock-screen controls.
- **Offline downloads:** download movies and episodes on mobile (original or transcoded) with queue management, Wi-Fi-only mode, and offline playback progress sync.
- **Audio & subtitles:** Dialogue Boost, Night Mode, live audio/subtitle sync, per-series track memory, custom styling, and in-app subtitle downloads.
- **Accounts & failover:** multi-user profiles with PIN lock and automatic LAN / remote URL failover.
- **Customization:** 6 accent themes, ambient TV idle screen, configurable time/date formats, and admin library rescans.

## Comparison

<details>
<summary><strong>Feature comparison</strong></summary>

| Feature | **Butterfin** | [Jellyfin Android](https://github.com/jellyfin/jellyfin-android) | [Jellyfin TV](https://github.com/jellyfin/jellyfin-androidtv) | [Wholphin](https://github.com/damontecres/Wholphin) | [Streamyfin](https://github.com/streamyfin/streamyfin) |
| :--- | :---: | :---: | :---: | :---: | :---: |
| **Form factor** | Phone & TV | Phone | TV | TV | Phone & TV |
| **Stack** | **Compose + Rust** | WebView + ExoPlayer | Kotlin + Media3 | Compose + Media3/MPV | React Native |
| **Trickplay & Skip Intro** | ✅ | ✅ | ✅ | ✅ | ✅ |
| **Multi-user & PIN lock** | ✅ | No PIN | ✅ | ✅ | Plugin |
| **LAN / remote failover** | ✅ | — | — | — | ✅ |
| **Live audio / sub offset** | ✅ | Subs | — | — | Subs |
| **Dialogue Boost / Night Mode** | **Both** | — | Night Mode | — | Dialogue Boost |
| **TV frame-rate matching** | ✅ | — | ✅ | ✅ | ✅ *(TV)* |
| **Picture-in-Picture** | ✅ | ✅ | — | — | ✅ |
| **In-app subtitle download** | ✅ | Web UI | — | ✅ | ✅ |
| **Remote control (Play On)** | ✅ | ✅ | Target | Partial | — |
| **Offline downloads** | ✅ *(mobile)* | ✅ | — | — | ✅ |
| **Chromecast** | — | ✅ | — | — | ✅ |
| **Live TV & DVR** | — | ✅ | ✅ | ✅ | ✅ |
| **Music** | — | ✅ | ✅ | ✅ | ✅ |
| **Seerr integration** | — | — | — | ✅ | ✅ |

</details>

<details>
<summary><strong>Benchmarks (Chromecast with Google TV &amp; Pixel 7)</strong></summary>

<p>
  <img src="assets/benchmarks/tv-chromecast.svg" alt="Android TV Chromecast benchmarks" width="100%" />
</p>
<p>
  <img src="assets/benchmarks/phone-pixel7.svg" alt="Android Phone Pixel 7 benchmarks" width="100%" />
</p>

<details>
<summary>Raw numbers</summary>

#### Android TV — Chromecast with Google TV
<sub>Android 14 · `armeabi-v7a` · 1.9 GB RAM · 1080p @ 60 Hz · all packages ART `speed`-compiled</sub>

| Metric | **Butterfin** `0.1.0` | **Jellyfin TV** `0.20.1` | **Wholphin** `1.1.2` |
| :--- | ---: | ---: | ---: |
| **APK size** | 28.3 MiB<sup>1</sup> | **15.0 MiB** | 46.1 MiB |
| **Cold startup** | **531 ms** | 876 ms | 704 ms |
| **RAM (Idle / Scroll / Playback)** | **77 / 88 / 164 MiB** | 91 / 168 / 270 MiB | 186 / 263 / 289 MiB |
| **CPU (Idle / Scroll / Playback)** | 1.0% / **106%** / **44%** | 2.2% / 161% / 47% | **0.6%** / 144% / 45% |
| **Scroll cadence** | ~57 fps | ~13 fps | **~59 fps** |
| **HWUI jank (p50 / p95 / p99)** | 16.6% (36 / **69** / **97 ms**) | 89.4% (150 / 350 / 650 ms) | **12.5%** (**31** / 85 / 109 ms) |
| **SurfaceFlinger (p50 / p95 / p99)** | 41 / 60 / **84 ms** | 102 / 225 / 329 ms | **38 / 55** / 92 ms |

#### Android Phone — Pixel 7
<sub>Android 17 · `arm64-v8a` · 7.5 GB RAM · 90 Hz · all packages ART `speed`-compiled</sub>

| Metric | **Butterfin** `0.1.0` | **Jellyfin Android** `2.7.3` | **Streamyfin** `0.55.1` |
| :--- | ---: | ---: | ---: |
| **APK size** | 28.3 MiB<sup>1</sup> | **12.8 MiB** | 159.8 MiB |
| **Cold startup** | **207 ms** | 231 ms | 849 ms |
| **RAM (Idle / Scroll / Playback)** | **128 / 222 / 244 MiB** | 270 / 317 / 424 MiB<sup>2</sup> | 570 / 609 / 1,007 MiB |
| **CPU (Idle / Scroll / Playback)** | **0.0%** / 110% / 52% | 0.8% / 82%<sup>2</sup> / **44%** | 13.8% / 129% / 97% |
| **HWUI jank (p50 / p95 / p99)** | **0.1% (6 / 12 / 13 ms)** | 0.3% (16 / 17 / 20 ms) | 0.4% (12 / 13 / 15 ms) |
| **SurfaceFlinger (p50 / p95 / p99)** | **5.7 / 11.1 / 12.8 ms** | 16.1 / 17.1 / 20.4 ms | 11.9 / 13.2 / 15.1 ms |

</details>

- Same Jellyfin server, library, and Direct Play file across all clients (RAM is Total PSS; CPU % is normalized to 1 core).
- <sup>1</sup> Universal 3-ABI APK (~12 MiB `arm64-v8a`, ~9.5 MiB `armeabi-v7a`).
- <sup>2</sup> Excludes Jellyfin Android's separate WebView renderer process.

</details>

## Install & Closed Testing

Butterfin is in closed testing on Google Play for Android and Android TV. To join:

1. Join the [Butterfin Testers Google Group](https://groups.google.com/g/butterfin-testers) with your Google Play account.
2. Opt in on the [Google Play testing page](https://play.google.com/apps/testing/dev.butterfin.app).
3. Install from [Google Play](https://play.google.com/store/apps/details?id=dev.butterfin.app) (or push to Android TV from the Play Store web page) and keep it installed for 14 days.

You can also sideload the universal APK directly from [GitHub Releases](https://github.com/vigimite/butterfin/releases).

## Roadmap

- **Seerr integration:** browse and request media directly through Seerr (Jellyseerr / Overseerr).

## Development

Butterfin pairs a native Android / Android TV UI (Jetpack Compose + Media3) with a shared Rust core. The build toolchain is pinned via [Nix](flake.nix) and wrapped in [`just`](justfile).

**Prerequisites:** [Rust](https://rustup.rs/) (with Android targets), [Nix](https://nixos.org/) (flakes enabled), and [`just`](https://github.com/casey/just).

```bash
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android

just setup-hooks    # activate versioned .githooks/ (pre-commit & pre-push)
just fmt            # format Rust and Kotlin/Gradle files
just build          # build dev APK (side-by-side with Play Store; or: release|debug)
just emu            # start TV emulator (or: just emu phone)
just target         # select active ADB target (or: just target <serial|ip:port|emu>)
just run            # install & launch on selected target (or set ANDROID_SERIAL)
just check          # run formatting, tests, clippy, ktlint, and Android lint
```

## License

GPL-3.0. See [LICENSE](LICENSE).

[butterfin.dev](https://butterfin.dev) &middot; [Support](https://butterfin.dev/support/) &middot; [Privacy](https://butterfin.dev/privacy/)
