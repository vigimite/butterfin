# AGENTS.md

Butterfin (`butterfin.dev`, `dev.butterfin.app`) — native Jellyfin client with a shared Rust core (`crates/butterfin-core`, UniFFI) and a thin Android / Android TV UI (Jetpack Compose + Media3).

## Commands

- Verify at the end of a task: `just check` (`cargo fmt --check`, `cargo test`, `cargo clippy --all-targets -- -D warnings`, `ktlint`, Android lint + JVM unit tests)
- Format Rust and Kotlin/Gradle files: `just fmt`
- Activate versioned git hooks: `just setup-hooks`
- Fast Rust check during work: `cargo test`
- Build APK (only when asked): `just build [dev|release|debug]`
- Install & launch on target emulator (only when asked): `just run [dev|release|debug]`
- Boot local emulator: `just emu [tv|phone]`
- Update `CHANGELOG.md` for a release: `git-cliff --unreleased --tag vX.Y.Z --prepend CHANGELOG.md`

Lint once at the end of a change (`just check`), not between intermediate edits.

## Architecture

- Settle domain types, service interfaces, and FFI/UI state contracts before writing implementation code.
- Structure the Rust core into `domain/`, `application/`, `jellyfin/`, `sqlite/`, and `ffi/`. Use domain-aligned names (`MediaServer`, `LocalStore`, `JellyfinServer`, `SqliteStore`) — never `ports` or `adapters`.
- Model workflows as structs with dependency injection (`AuthService<M, S>`, `CatalogService<M, S>`, `PlaybackService<M, S>`, `SettingsService<S>`) wired in `ButterfinClient`, not loose free functions.
- Keep internal Rust modules and items `pub(crate)` or private; only UniFFI exports are `pub`.
- **Rust ↔ Kotlin boundary:** Rust owns all off-main-thread domain logic, Jellyfin DTO parsing, codec/language normalization, validation, caching, and pre-classified typed models so Kotlin never parses raw server fields or re-derives domain classifications in Compose. Keep synchronous Main-thread hot-path work (scrub physics, Trickplay frame-index math, 500ms playback poll lookups on already-mapped `PlaybackPlan` lists, Media3 `Tracks`/`Format` binding against Rust's normalized fields, instant optimistic UI-state copies, and `strings.xml` formatting) in Kotlin with zero Main-thread UniFFI/JNA calls.
- **Localization & UI text:** Never return user-facing UI text from Rust (only server-provided metadata and unexpected/error diagnostics). Return typed enums and structured values from Rust and render all UI copy via standard Android string resources (`android/app/src/main/res/values/strings.xml`, `stringResource` / `pluralStringResource`).

## Code Style

- **Cohesive, low-indirection code:** Keep modules readable and avoid oversplitting into tiny files or single-use helper functions. Few well-designed APIs beat many small ones.
- **Idiomatic naming:** Name methods after the operation (`list`, `get`, `save`, `delete`, `resolve`), never `fetch_this_specific_thing`. Let the owning struct and parameter types provide context.
- **Typed over stringly-typed:** Avoid raw strings and magic string literals; use enums, newtypes, constants, and structured builders.
- **Exhaustive matching:** Never use `_ =>` catch-alls on domain enums.
- **No panics in library code:** Propagate errors with `?` instead of `.unwrap()` / `panic!`, and never silently discard fallible results with `let _ =`.
- **No code comments:** Code must be self-explanatory through its types, naming, and boundaries; needing a comment is an architecture smell — refactor instead.
- **High-signal tests only:** Test public API behavior with one or two representative cases plus meaningful invariants (contracts, focus/navigation invariants, boundary guarantees). Avoid throwaway implementation-coupled tests that lose value after implementation. Place Rust unit tests inline in `#[cfg(test)] mod tests`, never in separate test files.
- **Refactor every iteration (no internal compat shims):** Rewrite or remove stale paths rather than bolting on new code or compatibility shims; leave nothing dangling. When ephemeral cached shapes or semantics change (e.g. `home_cache`), bump `HOME_CACHE_VERSION` in `crates/butterfin-core/src/sqlite/mod.rs` (checked via `meta` on open) instead of adding runtime normalizers, `#[serde(default)]` legacy field shims, UI fallback branches, or schema-less `DELETE FROM home_cache;` SQLite migrations. Trust normalized domain fields produced at the Rust boundary rather than re-normalizing or duplicating lookup tables downstream, and only maintain SQLite upgrade paths for actually shipped schema versions (`v12`+).

## Performance

Treat frame pacing, memory footprint, and startup latency as first-class constraints on every change without compromising visual design.

- **Compose phases & state scoping:** Isolate fast-changing state (`focusedCard`, playback `positionMs`/telemetry, scrub state, animations) in `@Stable` holders or leaf composables so shells, `Lazy*` containers, and `ContentFrame` never recompose on focus moves, ticks, or animations. Prefer `Modifier.graphicsLayer { }` (Draw phase) and `Modifier.offset { }` / `Modifier.layout { }` (Layout phase) over composition-phase animations; never animate layout dimensions (`width`, `height`, `animateContentSize`) on containers wrapping main content — isolate unavoidable layout animations (e.g. expanding rail) in an overlay leaf. Threshold high-frequency scroll/layout reads with `derivedStateOf` or `snapshotFlow(...).distinctUntilChanged()`.
- **State stability & narrow slices:** Pass narrow, immutable state slices (`HomeState`, `LibraryState`, `PlaybackPlan`) to screens — never pass monolithic `ReadyState` into leaf screens — and never mutate collections backing `@Immutable` UI state. Keep `android/app/compose_stability.conf` and `android/app/proguard-rules.pro` aligned with generated `uniffi.*` classes.
- **GPU, overdraw & allocations:** Disable default TV glow FBOs (`CardDefaults.glow()`, `ButtonDefaults.glow()`, `SelectableSurfaceDefaults.glow()`, `ClickableSurfaceDefaults.glow()`). Cache all `Brush`, `Path`, and `Shader` allocations in `drawWithCache` (never allocate inside `drawBehind` / `drawWithContent`). Avoid `CompositingStrategy.Offscreen`, `Modifier.blur`, stacked translucent layers, and redundant full-screen `.background(...)` overdraw on nested containers. Hoist constant shapes/borders to `private val` and `remember` theme `ColorScheme`s, borders, and shared `focusProperties` modifiers outside `Lazy*` item loops.
- **Lazy layouts & TV focus:** Supply stable domain `key`s (never indices) and `contentType` on every `Lazy*` list/grid so composition slots recycle cleanly across D-pad flings. Keep item trees flat; restrict bounded `LazyLayoutCacheWindow` / `LazyListPrefetchStrategy(nestedPrefetchItemCount = ...)` to 1D `LazyRow`/`LazyColumn` rails and avoid `LazyLayoutCacheWindow` on multi-column `LazyVerticalGrid`s where extra off-screen rows multiply concurrent `AsyncImage` decodes. Prefer `onPlaced` over `onGloballyPositioned` inside lazy items (the latter fires every scroll frame across all visible cards), never use `LaunchedEffect`/`DisposableEffect` inside lazy items as visibility signals (prefetching runs off-screen), debounce hero/backdrop reactions to rapid D-pad holds, and never run network/FFI work per focus step.
- **Images (Coil 3 + Jellyfin):** Always request server-scaled Jellyfin URLs (`maxWidth`, `quality`, `format=webp`) sized to the target slot (`DisplayProfile::image_widths()` — e.g. `poster_px` vs `card_px`) and constrain `AsyncImage` bounds so Coil downsamples at decode time (avoid unbounded `rememberAsyncImagePainter` defaulting to `Size.ORIGINAL`). Keep hardware bitmaps (`allowHardware(true)`) and apply rounding/borders in Compose on the GPU, never via CPU bitmap transformations. Avoid speculative off-screen Coil image prefetching alongside lazy grids (`allocateHardwareBitmap`/gralloc dominates decode time and contends with visible cards). Disable crossfades (`crossfadeMs = 0`) on fast-scrolling cards; reserve crossfades for debounced Hero/Detail backdrops. Explicitly bound Coil's `MemoryCache` (RAM-class aware, lower on `isLowRamDevice`) and `DiskCache` for TV.
- **Media3 playback:** Render video on `SURFACE_TYPE_SURFACE_VIEW` (never `TextureView` on TV), keep `ExoPlayer` stable outside Compose recomposition scopes, and bound `LoadControl` buffers for low-RAM TV devices. Prefer Direct Play or audio-only remux (`video_codec: "h264,hevc"`) over video transcoding via real HDR + device audio codec negotiation.
- **Rust core, UniFFI & SQLite:** Never invoke UniFFI on Android's Main thread — including `suspend` UniFFI calls returning large structs/lists, because generated `FfiConverter.lift` deserializes the `RustBuffer` synchronously on the caller's dispatcher; dispatch FFI calls through `Dispatchers.IO`/`Dispatchers.Default`. Paginate and project payloads (omit unused `Fields`, request only needed `EnableImageTypes`, `ImageTypeLimit=1`, and pass `EnableTotalRecordCount=false` on `start_index > 0` while preserving page-0 `totalCount`); never pass unbounded `Vec<T>` across JNA. Reuse one `reqwest::Client`, parallelize independent requests (`tokio::try_join!`), keep SQLite in `WAL` mode (`synchronous = NORMAL`) with batched writes, and never hold the SQLite `Mutex` across network I/O.
- **Build & measurement:** Never judge or benchmark TV smoothness on debug builds or desktop emulators. Verify on R8 release (`isMinifyEnabled = true`, `isShrinkResources = true`) with Baseline Profiles / ART `speed` AOT on target TV hardware, measuring with `dumpsys gfxinfo <pkg> framestats`, Compose compiler stability reports, and GPU overdraw inspection. Visually and interactively spot-check focus highlights and scrolled D-pad traversal after card or focus modifier changes (Perfetto traces and Robolectric semantics tests do not catch missing GPU border redraws or subtle `BringIntoView` jumps).

## Platform Gotchas

- **UniFFI & release stripping:** Keep `[profile.release] strip = "debuginfo"` (stripping symbols breaks `uniffi-bindgen`), `generate_immutable_records = true` in `uniffi.toml`, and 16 KB ELF alignment in `.cargo/config.toml`.
- **Android build:** AGP has built-in Kotlin — never apply `kotlin-android`. Keep dependency versions in `android/gradle/libs.versions.toml`. Never use deprecated `androidx.tv:tv-foundation`.
- **TV navigation & playback:** Overlay Left Rail uses `focusRestorer(selectedRailFocus)` so Left returns to the active destination. Vertical TV lists/grids use `LocalBringIntoViewSpec` pivot scrolling (`ProvideTvPivotScroll`) with generous bottom `contentPadding`. Short-click opens Details for Movies/Episodes (except Continue Watching, Downloads, Detail Extras, and Series episode rows, which play/resume directly) and opens Series episode overview; long-press opens a context menu (Play/Resume, Start Over, Details, Mark Watched, Favorites, Go to Series) guarded against long-press confirm-key repeats/`KeyUp` auto-activating the first option; Hero appears on Home only. Media3 uses decoder fallback via `DefaultRenderersFactory`. Never attach `Modifier.clickable` to TV parent containers wrapping focusable children (Compose maps `Key.Back` to `FocusDirection.Exit`, so each focusable parent eats a Back press before `BackHandler`). Keep TV cards on `tv.material3.Card` (with `BasicText` + cached `TextStyle`s and omitting unused `onFocusChanged`) rather than hand-rolling custom `Modifier.Node` cards: never combine `LayoutModifierNode` (`placeWithLayer`) and `DrawModifierNode` on one node (`invalidateDraw()` invalidates the outer coordinator instead of the inner `GraphicsLayer`), and never wrap a `FocusTargetNode` inside an animated `scale` layer (keep focus on an unscaled outer container so `BringIntoView`/focus rects stay stable).

## Boundaries

- **Do not commit** unless explicitly asked. When asked, use Conventional Commits (`feat:`, `fix:`, `refactor:`, `perf:`, `style:`, `chore:`).
- **Do not rebuild or install APKs** unless explicitly asked.
- **Do not touch physical ADB devices** (including wireless mDNS `._adb-tls-connect._tcp` TVs/phones) unless explicitly asked; target local emulators explicitly (`-s emulator-5554` or `ANDROID_SERIAL`).
- **Do not edit generated outputs** under `android/app/src/main/jniLibs/`, `android/app/src/main/java/uniffi/`, `target/`, or `build/`.
- **Do not edit `CHANGELOG.md` manually** — always generate release entries with `git-cliff` (`cliff.toml`).
- **Ask before adding** new external crates or Android dependencies.
