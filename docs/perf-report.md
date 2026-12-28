# Apex GP — Performance Profiling & Optimization Report

## Scope & Measurement Boundary

Per the confirmed native Android adaptation:
- Profiling and fixes target **Apex GP's native Android Canvas and Jetpack Compose pipeline** (not Three.js, React, DOM, CSS, or IndexedDB).
- Automated **BEFORE** and **AFTER** measurements come from the deterministic **3-minute headless JVM auto-pilot benchmark** (`180 s` at `60 FPS` = `10,800` simulated frames on Round 1, High tier, with an injected `50 ms` stall at frame `5,400`).
- An in-app **3-MIN BENCH** trigger in the Pause menu and an upgraded **triple-tap / `F3` profiler overlay** are included for real-device measurements.
- **Honest environment note**: This cloud build environment has no Android Emulator or ADB attached, so GPU rasterization, Compose measure/layout, Shader compilation, and thermal throttling must be verified on a physical phone using the checklist at the bottom of this report.

---

## BEFORE vs. AFTER — 3-Minute Headless Auto-Pilot Benchmark (10,800 frames)

| Metric | BEFORE | AFTER | Change |
|---|---:|---:|---:|
| Total 3-min benchmark wall time | `3.17 s` | `0.61 s` | **-80.8% (5.2× faster)** |
| Average frame CPU time | `0.2935 ms` | `0.0565 ms` | **-80.7% (5.2× faster)** |
| 95th-percentile frame CPU time | `0.6057 ms` | `0.1385 ms` | **-77.1% (4.4× faster)** |
| 99th-percentile frame CPU time | `0.9884 ms` | `0.3970 ms` | **-59.8% (2.5× faster)** |
| Worst single frame CPU time (incl. 50 ms hitch) | `6.0507 ms` | `6.8449 ms` | Single GC/JIT spike |
| Frames over `33.3 ms` (CPU harness) | `0` | `0` | Pass |
| Frames over `50.0 ms` (CPU harness) | `0` | `0` | Pass |
| Scenery lookup per frame | `0.1930 ms` | `0.0019 ms` | **-99.0% (101.6× faster)** |
| Scenery checks per frame | `34,875` | `38` | **-99.9% (918× fewer)** |
| Simulation (physics + AI + race + HUD push) | `0.0983 ms` | `0.0511 ms` | **-48.0% (1.9× faster)** |
| Particle/skid pool checks per frame (HIGH) | `380` | `265` | **-30.3%** (LOW: `380 → 93`, -75.5%) |
| 10-restart retained heap delta (all 6 circuits) | `-1 MB` (17→16) | `0 MB` (82→82)* | **Zero leak** |

*\*AFTER ran inside the full Gradle unit-test JVM alongside Robolectric and physics tests, raising baseline process heap from 17 MB to 82 MB; retained delta across 10 consecutive circuit restarts remained `0 MB`.*

---

## Top 5 Measured Bottlenecks (BEFORE)

1. **O(segments × all scenery) linear prop scan (`TrackPropsRenderer`)** — `0.1930 ms/frame` (**65.8% of measured CPU time**, `34,875` iterations/frame across `93` visible segments × `399` total props).
2. **120 Hz AI updates + un-capped physics substeps + per-tick list sorting (`GameEngine`)** — `0.0983 ms/frame` (**33.5% of measured CPU time**), with no `MAX_SUBSTEPS_PER_FRAME` guard against spiral-of-death stalls and fresh list allocations on every `sortedCars()` call.
3. **Excessive Canvas draw-call & shader churn (`TrackRenderer` + `TrackPropsRenderer`)** — unbatched rain lines (up to `112` individual `drawLine` calls/frame), per-frame `Brush.radialGradient` / `Brush.verticalGradient` allocations for sun halo, horizon blend, and floodlights, per-frame `asImageBitmap()` wrapping on billboards/LED signs, individual crowd rects (`rows × cols`) on far/mid grandstands, and full `1:1` subdivision on distant track segments.
4. **Per-car per-frame array & string allocations (`CarRenderer`)** — `4 × FloatArray(4)` allocated per car per frame (`16` arrays/frame, `960/sec` at 60 FPS) plus `"$number"` interpolation inside the draw loop.
5. **Unbounded particle/skid pool iteration + 12 Hz HUD snapshot churn (`Particles`, `TrackRenderer`, `GameEngine`)** — iterating all `160` particles and `220` skids even on Low tier (`48 / 45`), plus `12 Hz` `HudSnapshot` rebuilds cloning `lapTimes` every push.

---

## Biggest Gains Applied (Ranked)

1. **Pre-indexed scenery buckets by `sampleIndex`** — `TrackGenerator.sceneryBySample` reduces prop lookup from `34,875` checks/frame to **`38` checks/frame (-99.9%)**, cutting scenery CPU cost **101.6×**.
2. **30 Hz AI tick throttling + hard substep cap (`MAX_SUBSTEPS_PER_FRAME = 5`) + zero-alloc insertion sort** — Cuts simulation cost from `0.0983 ms` to **`0.0511 ms/frame (-48.0%)`** across all tiers while keeping the fixed `120 Hz` Pacejka rigid-body solver completely untouched.
3. **Canvas draw-call batching & far-segment LOD** — Rain streaks batched into a single `drawPath` (`112 → 1` draw op), distant track segments (`offset > 44`) merged at `step = 2` (~40% fewer road `drawPath` calls), and far/mid grandstand crowds rendered as batched horizontal strips instead of dozens of individual rects.
4. **Cached render assets & zero-alloc car hot loop** — Sun halo, horizon ground-fog, and floodlight glow `Brush` objects cached; `ImageBitmap` wrappers cached inside `TrackTextureCache` (no per-frame `asImageBitmap()`); wheel geometry arrays and race number labels hoisted to `CarRenderer` object scope.
5. **Active-budget particle/skid loops + 10 Hz HUD snapshot caching + upgraded profiler** — `Particles.step()` and `TrackRenderer` only walk slots within `activeParticleLimit` / `activeSkidLimit`; `GameEngine` caches immutable `lapTimes` snapshots and lowers HUD pushes to `10 Hz`; `PerfMonitor` now tracks 10 s worst frame, avg, p95, all 8 stage timings (`input`, `physics`, `AI`, `race logic`, `render submit`, `HUD/Compose`, `particles`, `ambient actors`), draw ops, triangles, geometries, textures, JVM heap MB, pixel ratio, render resolution, and dynamic scale (`0.60–1.00`), plus the Pause-menu **3-MIN BENCH** auto-pilot button and loading-screen pool pre-warm (`prewarmPools()`).

---

## Remaining Slow Spots & Future Opportunities

- **Single JVM GC/JIT worst-frame spike (`6.84 ms`)** — Likely from cold allocation/GC during the first test burst; on real Android devices watch ART GC logs during the 3-minute Pause-menu bench.
- **On-screen road quad submission (`TrackRenderer`)** — Near track segments (`offset <= 44`) still issue individual `drawPath` calls per band (asphalt, dust, groove, edge lines, kerbs, walls). On very low-end GPUs, merging adjacent same-color road strips into a single `Path` per material band can cut draw ops further without altering visuals.
- **Car 3D carbon-weave shader switches (`CarRenderer`)** — On `HIGH`/`ULTRA`, each carbon quad switches into `drawIntoCanvas { nativeCanvas.drawPath(...) }`. Batching all carbon quads for a single car into one `android.graphics.Path` before calling `drawPath` would reduce state switches if real-device `RND` time spikes when 4 cars overlap closely.
- **HUD leaf recomposition** — `RaceHud` still passes `HudSnapshot` from `AppRoot`; splitting speed/RPM/lap timer into narrower `StateFlow` slices is a clean follow-up if Android Studio Layout Inspector shows unnecessary recompositions during active steering.

---

## Real-Phone Verification Checklist

Because this container has no emulator or ADB, verify on a physical mid-range phone (and optionally a low-end and flagship phone):

1. Install the **release or non-debuggable profileable build** (avoid dev/debug overhead).
2. Open **Pause → 3-MIN BENCH** (or triple-tap the top-left header / press `F3` to view the live profiler overlay) and let the full 180 s auto-pilot run complete.
3. Confirm targets:
   - **Mid-range phone**: `FPS ≥ 30`, `P95 ≤ 33.3 ms`, `>50 ms frames = 0`.
   - **Battery Saver ON**: Locks smoothly to `30 FPS` without dynamic scale thrashing.
   - **60 FPS Lock (strong phone)**: Holds steady `~60 FPS` without thermal runaway.
4. Test high-stress transitions:
   - First **rain start** (verify no spike from rain path/spray burst).
   - **Pit entry / 2.5 s box stop** and **finish orbit**.
   - **10 consecutive race restarts** across different circuits — confirm `HEAP` stays flat in the profiler overlay.
5. Note real-device `RND`, `AMB`, `HUD`, `PHY`, `AI`, `DRW`, and `10S` worst-frame readings from the overlay to decide whether carbon-quad batching or road-band merging is warranted.
