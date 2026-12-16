# Changelog

All notable changes to Butterfin are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [0.3.1](https://github.com/vigimite/butterfin/compare/v0.3.0...v0.3.1) - 2026-12-16

### Features

- Show unwatched episode count badge on series posters

### Bug Fixes

- Keep Up Next playback running on cancel and avoid early fallback cuts

## [0.3.0](https://github.com/vigimite/butterfin/compare/v0.2.0...v0.3.0) - 2026-12-13

### Features

- Open details on card click, align detail screens, and remove internal shims
- Add mobile offline downloads

### Bug Fixes

- Prevent TV long-press from swallowing next short click and support Menu key

### Performance

- Add Compose stability checks and tighten Android rendering and memory paths

## [0.2.0](https://github.com/vigimite/butterfin/compare/v0.1.2...v0.2.0) - 2026-12-12

### Features

- Native Jellyfin WebSocket remote control on Android TV and mobile, plus mobile Play On TV with live queue, track, and playback controls
- Mobile lock-screen and media notification remote controls while controlling a remote Jellyfin device
- Trust Android platform and user-installed CA certificates for private HTTPS servers

### Performance

- Ship a release ART baseline profile with ProfileInstaller for faster cold starts and smoother initial scrolling

## [0.1.2](https://github.com/vigimite/butterfin/compare/v0.1.1...v0.1.2) - 2026-12-09

### Features

- Dedicated Servers settings category with saved server editing and deletion on mobile and Android TV

### Bug Fixes

- Request Android 17 Local Network permission (`ACCESS_LOCAL_NETWORK`) for LAN discovery and local connections
- Harden Jellyfin UDP LAN discovery (retry probes, tolerant parsing, unroutable host rewriting)
- Auto-resolve HTTP/HTTPS and default ports for bare hosts/IPs, remove `https://` prefill, disable URL autocorrect, and show full network errors

## [0.1.1](https://github.com/vigimite/butterfin/releases/tag/v0.1.1) - 2026-12-08

### Features

- Initial closed testing release for Android TV (D-pad) and Android (touch) backed by a shared Rust core
- Direct Play, HDR negotiation, transcode fallback, bitrate caps, and multi-version media source selection
- Trickplay scrubbing previews, chapter timeline markers, intro/credits skip, and Up Next auto-play
- Dialogue boost and night mode audio leveling, live audio/subtitle sync offsets, per-series track memory, and remote subtitle search and download
- Multi-user and multi-server accounts with optional local PIN lock, Quick Connect sign-in, and automatic LAN/remote URL failover
- Customizable home screen rows, library sorting and filtering, Favorites, Collections, smart search, MediaSession/PiP, and ambient TV idle screen
- 12 interface languages with in-app language switching
