# AGENTS.md

Butterfin (`butterfin.dev`, `dev.butterfin.app`) — native Jellyfin client with a shared Rust core (`crates/butterfin-core`, UniFFI) and a thin Android / Android TV UI (Jetpack Compose + Media3).

## Commands

- Verify at the end of a task: `just check` (`cargo test`, `cargo clippy --all-targets -- -D warnings`, Android lint)
- Fast Rust check during work: `cargo test`
- Build APK (only when asked): `just build [release|debug]`
- Install & launch on target emulator (only when asked): `just run [release|debug]`
- Boot local emulator: `just emu [tv|phone]`

Lint once at the end of a change (`just check`), not between intermediate edits.

## Architecture

- Settle domain types, service interfaces, and FFI/UI state contracts before writing implementation code.
- Structure the Rust core into `domain/`, `application/`, `jellyfin/`, `sqlite/`, and `ffi/`. Use domain-aligned names (`MediaServer`, `LocalStore`, `JellyfinServer`, `SqliteStore`) — never `ports` or `adapters`.
- Model workflows as structs with dependency injection (`AuthService<M, S>`, `CatalogService<M, S>`, `PlaybackService<M, S>`, `SettingsService<S>`) wired in `ButterfinClient`, not loose free functions.
- Keep internal Rust modules and items `pub(crate)` or private; only UniFFI exports are `pub`.
- Keep business logic, sorting, validation, and typed domain models in Rust; keep Kotlin UI thin and reactive.
- **Localization & UI text:** Never return user-facing UI text from Rust (only server-provided metadata and unexpected/error diagnostics). Return typed enums and structured values from Rust and render all UI copy via standard Android string resources (`android/app/src/main/res/values/strings.xml`, `stringResource` / `pluralStringResource`).

## Code Style

- **Cohesive, low-indirection code:** Keep modules readable and avoid oversplitting into tiny files or single-use helper functions. Few well-designed APIs beat many small ones.
- **Idiomatic naming:** Name methods after the operation (`list`, `get`, `save`, `delete`, `resolve`), never `fetch_this_specific_thing`. Let the owning struct and parameter types provide context.
- **Typed over stringly-typed:** Avoid raw strings and magic string literals; use enums, newtypes, constants, and structured builders.
- **Exhaustive matching:** Never use `_ =>` catch-alls on domain enums.
- **No panics in library code:** Propagate errors with `?` instead of `.unwrap()` / `panic!`, and never silently discard fallible results with `let _ =`.
- **No code comments:** Code must be self-explanatory through its types, naming, and boundaries; needing a comment is an architecture smell — refactor instead.
- **Inline Rust tests:** Place unit tests in `#[cfg(test)] mod tests` inside the module they test, never in separate test files.
- **Refactor every iteration:** Rewrite or remove stale paths rather than bolting on new code or compatibility shims; leave nothing dangling.

## Platform Gotchas

- **UniFFI & release stripping:** Keep `[profile.release] strip = "debuginfo"` (stripping symbols breaks `uniffi-bindgen`), `generate_immutable_records = true` in `uniffi.toml`, and 16 KB ELF alignment in `.cargo/config.toml`.
- **Android build:** AGP has built-in Kotlin — never apply `kotlin-android`. Keep dependency versions in `android/gradle/libs.versions.toml`.
- **Compose & TV performance:** Keep `android/app/compose_stability.conf` and `android/app/proguard-rules.pro` aligned with generated `uniffi.*` classes. Disable default TV glow FBOs (`CardDefaults.glow()`, `ButtonDefaults.glow()`, `SelectableSurfaceDefaults.glow()`). Never use deprecated `androidx.tv:tv-foundation`. Benchmark TV smoothness on R8 release + ART `speed` AOT, never debug builds.
- **TV navigation & playback:** Overlay Left Rail uses `focusRestorer(selectedRailFocus)` so Left returns to the active destination. Vertical TV lists/grids use `LocalBringIntoViewSpec` pivot scrolling (`ProvideTvPivotScroll`) with generous bottom `contentPadding`. Short-click plays Movies/Episodes and opens Series episode overview; long-press opens Detail; Hero appears on Home only. Media3 uses `SURFACE_TYPE_SURFACE_VIEW`, TV tunneling via `DefaultTrackSelector`, and display HDR negotiation in the Jellyfin `DeviceProfile`.

## Boundaries

- **Do not commit** unless explicitly asked. When asked, use Conventional Commits (`feat:`, `fix:`, `refactor:`, `perf:`, `style:`, `chore:`).
- **Do not rebuild or install APKs** unless explicitly asked.
- **Do not touch physical ADB devices** (including wireless mDNS `._adb-tls-connect._tcp` TVs/phones) unless explicitly asked; target local emulators explicitly (`-s emulator-5554` or `ANDROID_SERIAL`).
- **Do not edit generated outputs** under `android/app/src/main/jniLibs/`, `android/app/src/main/java/uniffi/`, `target/`, or `build/`.
- **Ask before adding** new external crates or Android dependencies.
