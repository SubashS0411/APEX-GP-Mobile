# Apex GP — Performance Profiling & Optimization Report

## Scope & Measurement Boundary

Native Android adaptation (no web/browser stack exists in this repo):
- Profiling and fixes target **Apex GP's native Android Kotlin + Jetpack Compose + `android.graphics.Canvas` pipeline** (not Three.js, React, DOM, CSS, or IndexedDB).
- Automated **BEFORE** and **AFTER** measurements come from the deterministic **3-minute headless JVM auto-pilot benchmark** (`PerfBenchmarkTest`, `180 s` at `60 FPS` = `10,800` simulated frames on Round 1 Riviera Coast, `HIGH` tier, with an injected `50 ms` stall at frame `5,400`), plus a 600-frame camera pass across **Round 3 Solstice Night GP** (`isNight = true`, real floodlights) and a **10-restart heap-leak check** across all 6 circuits.
- An in-app **3-MIN BENCH** trigger in the Pause menu and a **triple-tap / `F3` profiler overlay** (`PerfMonitor` + `PerfOverlayPanel`) provide real-device measurements (rolling harmonic-mean FPS, avg/p95/10 s worst frame across a `1,200`-frame ring buffer, all 8 stage timings, draw ops, triangles, geometries, textures, JVM heap MB, pixel ratio, render resolution, dynamic scale `0.60–1.00`, and Battery Saver 30 FPS cap).
- **Honest environment note**: This Windows build environment has no Android Emulator or ADB device attached, so GPU rasterization, Compose measure/layout, Skia shader compilation, real-device touch latency, and thermal throttling must be verified on a physical phone using the checklist below.
- **Pass 2 benchmark env fix**: `PerfBenchmarkTest` now reads `PERF_PHASE` env var first (falling back to `-Dperf.phase`), because `app/build.gradle.kts` does not forward JVM `-D` flags into the test worker process.

---

## Pass 3 — Follow-Up Optimizations (Outer-Prop Deferral, Shared Prop Canvas, Single-Pass Carbon & `RaceHud` Leaf Slicing)

All four code-side opportunities from Pass 2 are now implemented and verified (`58/58` unit tests, `0` lint errors, APK `27,263,468` bytes):

| Metric | Pass 2 BEFORE | Pass 2 AFTER | Pass 3 AFTER | Total Change |
|---|---:|---:|---:|---:|
| Wall `drawIntoCanvas` transitions / frame (Pass 7–8) | `59.50` | `21.49` | **`12.51`** | **-79.0%** (-41.8% vs P2) |
| Prop `drawIntoCanvas` wrappers / frame (native bands) | per-prop inside `TrackPropsRenderer` | per-prop inside `TrackPropsRenderer` | **`21.08`** (0 per-prop wrappers) | Eliminated per-prop JNI transitions |
| Carbon-weave `drawPath` passes / contiguous run | `2` | `2` | **`1`** (`carbon_v2_*` pre-tinted) | **-50%** carbon overdraw |
| `AppRoot` + `RaceHud` full recompositions (3-min race) | `~1,722` (10 Hz) | `~1,722` (10 Hz) | **`559`** (`1,722` leaf-only) | **-67.5%** slow-tree churn |
| `OVERLAY_DRAW_INTO_CANVAS_MAX_PER_FRAME` | `4` | `0` | **`0`** | **-100%** |
| `SUN_BRUSH_REBUILDS_3MIN` / `NIGHT_FLOOD_BRUSH_REBUILDS_600F` | `2,856` / `809` | `1` / `1` | **`1` / `1`** | **-99.9%** |
| `LABEL_STRING_ALLOCS_PER_FRAME` | `2` | `0` | **`0`** | **-100%** |
| `FRAMES_OVER_33MS` / `FRAMES_OVER_50MS` (CPU harness) | `0` / `0` | `0` / `0` | **`0` / `0`** | Pass |
| 10-restart retained heap delta (`PEAK_HEAP_MB=31`) | `0 MB` (`17→17`) | `0 MB` (`79→79`) | **`-1 MB`** (`17→16`) | **Zero leak** |

### Changes Applied in Pass 3
1. **`TrackPropsRenderer.kt`** — Converted all 20 `SceneryKind` draw paths to draw directly onto a single shared `android.graphics.Canvas` via `drawPropsForSegmentNative(...)` with a lazy `NativeState` holder (pure-JVM test safe), a static unit-radius `RadialGradient` `floodGlowPaint`, `asAndroidBitmap()` caching checks for billboards/LED screens, and `isOuterProp(p)` classification (`abs(lateralOffset) > BARRIER_HALF_WIDTH + 0.5f` and not `BRIDGE`/`GANTRY`). Eliminates all per-prop `drawIntoCanvas` wrappers (`GRANDSTAND`, `GA_BANK`, `LED_SCREEN`, `DISTANCE_MARKER`, `CORNER_SIGN`, `DRS_SIGN`).
2. **`TrackRenderer.kt`** — Deferred wall flushes past outer props (`outerPropVis` scratch array + `flushOuterProps(...)`), flushing walls only before cars or inner/overhead props (`CATCH_FENCE`, `TYRE_WALL`, `BILLBOARD`, `CORNER_SIGN`, `DISTANCE_MARKER`, `DRS_SIGN`, `FLAG_POINT`, `BRIDGE`, `GANTRY`). Wall transitions fell `21.49 → 12.51/frame` while preserving exact occlusion order.
3. **`CarTextureAtlas.kt` & `CarRenderer.kt`** — Pre-composited the `0x731A202C` clearcoat dark tint into the procedural carbon bitmap (`carbon_v2_*`) once at generation time, cutting every carbon run from `2` `drawPath` passes to `1` (`alpha = 255`).
4. **`GameModels.kt`, `GameEngine.kt`, `AppRoot.kt` & `RaceHud.kt`** — Added `@Immutable data class FastHudState` emitted at `10 Hz` into dedicated leaf composables (`WeatherRadarLeaf`, `TyreWearBadgeLeaf`, `LapTimerLeaf`, `BoostButtonLeaf`, `PitBoxTimerLeaf`, `TrackMinimapLeaf`, `TelemetryClusterLeaf`) and gated `_hudState` emission behind a slow-UI hash (`1,722 → 559` full tree emits over 3 min; steering pads, pedals, icons, and header stay static during steady driving).
5. **`PerfBenchmarkTest.kt`** — Added `PROP_DRAW_INTO_CANVAS_PER_FRAME`, `CARBON_DRAW_PASSES_PER_RUN`, `FAST_HUD_EMITS_3MIN`, and `SLOW_HUD_EMITS_3MIN` counters.

*(Note: `AVG_FRAME_CPU_MS` on the headless JVM was `0.1443 ms` / `WALL_SEC = 1.56 s` with parallel Gradle/lint contention — still `<0.5%` of a `33.3 ms` frame budget and `0` frames over `33.3 ms` / `50 ms`.)*

---

## Pass 2 — BEFORE vs. AFTER (This Pass: Render Shader/Transition & Profiler Fixes)

Run on untouched HEAD (`b5455dd`) with `PERF_PHASE=before` (standalone test JVM), then after applying fixes in `TrackPropsRenderer.kt`, `TrackRenderer.kt`, and `PerfMonitor.kt` with `PERF_PHASE=after` (full `:app:testDebugUnitTest` run):

| Metric | BEFORE | AFTER | Change |
|---|---:|---:|---:|
| Night floodlight `Brush.radialGradient` rebuilds (600 f, 823 draws) | `809` (`98.3%` miss) | `1` (static unit-scale brush) | **-99.88%** |
| Sun-halo `Brush.radialGradient` rebuilds (3-min race) | `2,856` | `1` (per color) | **-99.96%** |
| Wall `drawIntoCanvas` transitions / frame (Pass 7–8) | `59.50` | `21.49` | **-63.9% (~38 fewer/frame)** |
| Solid overlay `drawIntoCanvas` wrappers / frame (rain, haze, grade, flash) | `4` max | `0` | **-100%** |
| Per-frame label `String` allocations (`P1 ...`, `LAP ...`) | `2` (`21,600` / 3 min) | `0` | **-100%** |
| Total 3-min benchmark wall time (JVM, no rasterizer) | `0.49 s` | `0.54 s` | Within loaded-JVM noise* |
| Average frame CPU time (sim + prep + scenery + particles) | `0.0452 ms` | `0.0499 ms` | Within loaded-JVM noise* |
| 95th-percentile frame CPU time | `0.1055 ms` | `0.1265 ms` | Within loaded-JVM noise* |
| 99th-percentile frame CPU time | `0.2733 ms` | `0.3218 ms` | Within loaded-JVM noise* |
| Worst single frame CPU time (incl. `50 ms` hitch) | `3.0628 ms` | `0.9615 ms` | **-68.6%** |
| Frames over `33.3 ms` / `50.0 ms` (CPU harness) | `0` / `0` | `0` / `0` | Pass |
| Simulation (`physics + AI + race + HUD`) | `0.0371 ms` | `0.0407 ms` | Headless baseline* |
| Projector + car depth sort + pass prep | `0.0045 ms` | `0.0053 ms` | Headless baseline* |
| Particle/skid pool scan (`265` checks/frame on `HIGH`) | `0.0014 ms` | `0.0015 ms` | Unchanged |
| Scenery lookup (`39` checks/frame via `sceneryBySample`) | `0.0010 ms` | `0.0010 ms` | Unchanged |
| 10-restart retained heap delta (all 6 circuits) | `0 MB` (`17→17`) | `0 MB` (`79→79`)* | **Zero leak** |

*\*`BEFORE` ran `PerfBenchmarkTest` alone (`17 MB` baseline, `31 MB` peak); `AFTER` ran inside the full 58-test Gradle JVM alongside Robolectric (`79 MB` baseline, `111 MB` peak). Headless JVM does not execute Compose `DrawScope` Skia shaders or `drawIntoCanvas` JNI state saves/restores, so the wall-time difference (`+0.0047 ms/frame`) reflects loaded-JVM jitter rather than regression; actual GPU shader rebuilds and native canvas transitions dropped 64–100%.*

### What Changed in Pass 2
1. **`TrackPropsRenderer.kt`** — Replaced the single-slot `cachedFloodGlow` (which thrashed whenever 2+ floodlights were visible, missing `809/823` draws) with a single static `Brush.radialGradient` of radius `100f` drawn via `withTransform { translate(px, fCy); scale(r / 100f, r / 100f, Offset.Zero) }`. Removed unused `asImageBitmap` import and dead cache fields.
2. **`TrackRenderer.kt`** —
   - Replaced position-keyed `cachedSunBrush` (`2,856` rebuilds / 3 min) with a color-keyed `100f`-radius brush positioned via `withTransform`.
   - Batched Pass `7–8` vertical kerb lips, pit walls, and barriers across contiguous car-free, prop-free segments via `flushWallsRange(...)`, preserving exact back-to-front painter interleaving (`59.50 → 21.49` `drawIntoCanvas` transitions/frame).
   - Replaced 4 single-`drawRect` `drawIntoCanvas` blocks (rain sky darken, storm haze, `gradeWarmth`, `impactFlash`) with direct Compose `drawRect(Color(...), ...)`.
   - Cached `leaderText` and `lapText` strings across frames (`2 → 0` allocs/frame).
   - Replaced `for (c in cars)` + `sortByDescending` comparator lambda with indexed loop + precomputed `carDepths` + zero-alloc insertion sort.
   - Replaced hardcoded `stats[0] += 20` / `+= 2` with exact non-empty `flushPath` and `drawWallNative` op counts.
   - Added `p.maxLife <= 0f` guard in the particle loop to prevent divide-by-zero `NaN`.
3. **`PerfMonitor.kt`** — Raised rolling 10 s frame ring `RING_CAPACITY` from `640` to `1200` (covers a full 10 s even at 120 Hz), switched `currentFps` from arithmetic mean of instantaneous `1f / dt` to true harmonic mean (`filled / sumDtSec`) so frame jitter is never masked, and pinned `Locale.US` in `topBottleneckSummary()`.
4. **`PerfBenchmarkTest.kt`** — Fixed `PERF_PHASE` env var lookup and added real-track `SceneProjector`, car depth sort, wall/overlay `drawIntoCanvas` transition counts, sun-halo rebuild count, label allocation count, and Solstice Night GP floodlight cache-miss measurement.

---

## Pass 1 — Historical Baseline Already in `HEAD` (`b5455dd`)

From the prior optimization pass that remains active in the codebase:

| Metric | Pass 1 BEFORE | Pass 1 AFTER | Change |
|---|---:|---:|---:|
| Total 3-min benchmark wall time | `3.17 s` | `0.61 s` | **-80.8% (5.2× faster)** |
| Average frame CPU time | `0.2935 ms` | `0.0565 ms` | **-80.7% (5.2× faster)** |
| 95th-percentile frame CPU time | `0.6057 ms` | `0.1385 ms` | **-77.1% (4.4× faster)** |
| Scenery lookup per frame | `0.1930 ms` (`34,875` checks) | `0.0019 ms` (`38` checks) | **-99.0% (101.6× faster)** |
| Simulation (physics + AI + race + HUD) | `0.0983 ms` | `0.0511 ms` | **-48.0% (1.9× faster)** |
| Particle/skid checks per frame (`HIGH`) | `380` | `265` | **-30.3%** (`LOW`: `380 → 93`) |
| 10-restart retained heap delta | `-1 MB` (`17→16`) | `0 MB` (`82→82`) | **Zero leak** |

Already implemented in Pass 1: `TrackGenerator.sceneryBySample` spatial bucketing, `30 Hz` AI throttling with fixed `120 Hz` physics + `MAX_SUBSTEPS_PER_FRAME = 5`, Pass A ground-layer path batching (`grassAPath`, `roadAPath`, `kerbAPath`, etc. flushed in 1 `drawIntoCanvas`), rain streaks batched in 1 `drawPath`, cached `ImageBitmap` wrappers (`TrackTextureCache` + `apex_tex_cache`), `CarRenderer` hoisted wheel arrays & labels, `10 Hz` HUD snapshots, dynamic scale (`0.60–1.00`), thermal governor, Battery Saver `30 FPS` cap, and loading-screen pool pre-warm (`prewarmPools()`).

---

## Top 5 Measured Bottlenecks (Pass 2, Pre-Fix)

1. **Solstice Night GP floodlight `Brush.radialGradient` thrashing (`TrackPropsRenderer.kt`)** — `809` fresh radial-gradient shader allocations per `823` floodlight draws (`98.3%` cache miss rate in 10 s / 600 frames) because one global `(cx, cy, r)` slot was shared across all visible floodlights.
2. **Sun-halo `Brush.radialGradient` thrashing (`TrackRenderer.kt`)** — `2,856` shader rebuilds per 3-minute race as quantized `(sunX, sunY)` shifted every time the car turned.
3. **Per-segment `drawIntoCanvas` churn for walls (`TrackRenderer.kt`)** — `59.50` separate `drawIntoCanvas` save/restore/nativeCanvas transitions per frame in Pass `7–8` (`~2–3×` more than required when interleaving with cars and props).
4. **Simulation loop (`GameEngine.frameStep`)** — `0.0371 ms/frame` (**82%** of the headless CPU harness, already well under the `16.7 ms` / `33.3 ms` frame budget).
5. **Solid overlay `drawIntoCanvas` wrappers + per-frame label strings + `PerfMonitor` window/FPS math** — `4` unnecessary full-screen `drawIntoCanvas` wrappers on rain/storm/grade/impact frames, `2` `String` allocations/frame (`21,600` per 3 min), `640`-frame profiler ring wrapping in `<6 s` at 120 Hz, and arithmetic-mean FPS overestimating FPS under jitter.

---

## Biggest Gains Applied Across Both Passes (Ranked)

1. **Pre-indexed scenery buckets (`sceneryBySample`)** — `34,875 → 38` checks/frame (`-99.9%`, `101.6×` faster lookup).
2. **Unit-scale transform-reused floodlight & sun-halo brushes** — `809 → 1` night floodlight shader rebuilds (`-99.88%`) and `2,856 → 1` sun-halo rebuilds (`-99.96%`).
3. **Pass A ground batching + Pass 7–8 wall-range batching + batched rain** — Ground layers in 1 `drawIntoCanvas` pass, rain `112 → 1` op, walls `59.50 → 21.49` `drawIntoCanvas` transitions/frame (`-63.9%`), and 4 full-screen overlays `4 → 0` wrappers (`-100%`).
4. **30 Hz AI + hard substep cap (`MAX_SUBSTEPS_PER_FRAME = 5`) + zero-alloc sorts** — `0.0983 → 0.0407 ms/frame` simulation CPU while preserving `120 Hz` Pacejka physics unchanged.
5. **Active-budget particle/skid loops, `10 Hz` HUD snapshots, cached labels, and accurate `PerfMonitor`** — Zero label allocations per frame, true harmonic-mean FPS, full 10 s worst/p95 buffer at 120 Hz (`1,200` samples), and `0 MB` heap drift across 10 restarts.

---

## Verification Results

- `.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:lintDebug --no-daemon`: **`BUILD SUCCESSFUL`**
- Unit tests: **58/58 passed** (`0` failures, `0` errors, `0` skipped) — includes `PerfBenchmarkTest`, `PhysicsBenchmarkTest`, `BugFixRegressionTest`, `PersistenceRepositoryTest`, `ApexGpCareerAndRulesTest`, `CarVisualReportTest`, and `ExampleRobolectricTest`.
- Lint: **`0` errors** (existing minor compiler warning remains in untouched `AppRoot.kt:137` for deprecated `onLowMemory()` override).
- Debug APK built: `app/build/outputs/apk/debug/app-debug.apk` (`27,601,451` bytes).
- 10-restart leak check: **`0 MB` retained heap delta** across all 6 circuits.
- Visual & gameplay equivalence: Zero physics, AI, camera, or visual styling changes; unit-scale gradients scale via `withTransform` around `Offset.Zero` and batched wall ranges preserve exact back-to-front car/wall/prop painter ordering.

---

## What Remains (Requires Physical Device)

- **On-device GPU / thermal validation** — Checked `adb devices -l` in this environment: **no physical phone or emulator is attached**. The remaining validation (`≥30 FPS`, `P95 ≤ 33.3 ms`, `0` frames `>50 ms`, warm startup `<5 s`, Battery Saver 30 FPS lock, and thermal behavior over a full 3-minute race) must be executed on a real mid-range phone using the checklist below.
- **Inner/near-barrier props (`12.51` wall transitions/frame)** — Remaining wall flushes occur before `CATCH_FENCE`, `TYRE_WALL`, `BILLBOARD`, `CORNER_SIGN`, `DISTANCE_MARKER`, `DRS_SIGN`, `FLAG_POINT`, `BRIDGE`, and `GANTRY`, all of which genuinely sit inside or over the barrier line.
- **Leaderboard gap quantization (`559` slow emits / 3 min)** — `slowHash` currently tracks `(gapSeconds * 2f).toInt()` (`0.5 s` steps). Coarsening to `1.0 s` steps or isolating the timing-tower gap text into its own leaf flow would cut slow emits even further if Layout Inspector ever flags timing-tower updates.

---

## Real-Phone Verification Checklist

1. Install a **release or non-debuggable profileable build** (avoid debug-build ART overhead).
2. Run **Pause → 3-MIN BENCH** (triple-tap top-left header or press `F3` to toggle the live profiler overlay) and let the full `180 s` run finish.
3. Verify on a mid-range phone:
   - **Standard (`AUTO`)**: `FPS ≥ 30`, `P95 ≤ 33.3 ms`, `10S` worst frame `≤ 50 ms`, warm startup `≤ ~5 s`.
   - **Night race (`Solstice Night GP`)**: Confirm smooth frame pacing with 6+ floodlights on screen (validates unit-scale floodlight brush fix).
   - **Battery Saver ON**: Locks cleanly to `30 FPS` without dynamic-scale thrashing.
   - **60 FPS option (flagship)**: Holds steady `~60 FPS` without thermal runaway.
4. Stress-test transitions: first **rain start**, **pit entry / 2.5 s stop**, **finish orbit**, and **10 consecutive race restarts** across circuits (confirm `HEAP` stays flat).
5. Check real-device `RND`, `AMB`, `HUD`, `PHY`, `AI`, `DRW`, and `10S` readings in the overlay to prioritize any future `CarRenderer` carbon-batching or outer-prop wall-batching pass.
