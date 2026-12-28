# Apex GP — Visual & Performance Report (Phases 1–7)

> **Platform Note:** Apex GP is a **native Android Kotlin + Jetpack Compose** app locked to **`sensorLandscape`**, as explicitly confirmed during planning. All rendering is pure procedural Kotlin/Canvas 3D projection with zero external 3D/image assets and zero paid APIs.

## 1. Phase-by-Phase Upgrade Summary

| Phase | Highlights | Verification Status |
| --- | --- | --- |
| **Phase 1 — Rendering Foundation** | Auto-detected device tier (`LOW` / `MEDIUM` / `HIGH`), dynamic resolution scale (`0.60x–1.00x`), ACES filmic tone curve with per-time-of-day exposure, once-cached prefiltered sky environment strip (`128` / `256` / `512`), exponential horizon fog, Photo Mode freeze + orbit camera, triple-tap header / `F3` debug overlay | Compiled & unit-tested |
| **Phase 2 — Car Detail & Materials** | Detailed procedural F1 car geometry (`LOD0` hero, `LOD1`/`LOD2` AI), baked AO, carbon-weave `512x512` shader, `1024x512` livery atlas with 4 fictional teams (`VELO`, `AERO`, `SOL`, `NORD`), speed-blurred discs, steering, brake glow, DRS animation, Garage Showroom turntable | Compiled & unit-tested |
| **Phase 4 — World & Lighting** | 4-stop ACES sky, shaded clouds, rolling fogged hills, trussed grandstands with near-only crowd animation, pit wall with cyan rail, fictional sponsor billboards (`KINETIX`, `AEROX`, `VELOCE OIL`, `PULSE 5G`, `STRATA`, `VOLTIX`) & LED banners, wind-swaying trees/bushes/rocks, night additive floodlight & headlight cones, High/Ultra light shafts/glare/heat haze | Compiled & unit-tested |
| **Custom Livery Editor** | Pre-career primary, secondary, and helmet color swatches with live drag-to-orbit 3D preview, persisted in DataStore (`0L` = team default) without altering the Room DB schema | Compiled & unit-tested |
| **Phase 5 — Effects, Speed & Impact** | Pre-warmed 7-kind particle pool (`SMOKE`, `SPARK`, `FLAME`, `HEAT`, `SPRAY`, `DUST`, `DEBRIS`), stretched additive sparks, kerb debris, grass/gravel dust, dual-core boost flame, exhaust shimmer, fading skid marks, FOV kick + boost camera drop + shake, ground detail streaking, tiered post-FX, impact flash + haptics | Compiled & unit-tested |
| **Phase 6 — Cinematics & UI** | Drone-style intro flyover, pre-race countdown sequence (front-wing sweep, helmet/halo close-up, blend to start lights), lights-out camera punch, 4 smooth race cameras (`CHASE`, `HIGH`, `TV POD`, `BONNET`), slow-mo finish cooldown, podium confetti/fireworks + count-up results, zero-allocation TV replay recorder (`1.0x`/`0.5x`/`0.25x`, scrubbing, director cams), Photo Mode zero-permission `MediaStore` Save button, live 3D menu turntable, animated HUD position pop & purple best-lap pill, loading screen tips | Compiled & unit-tested |
| **Phase 7 — Optimize & Release Prep** | Tier-scaled procedural textures (`0.5x` LOW, `0.75x` MED, `1.0x` HIGH/ULTRA), persistent disk texture cache (`cacheDir/apex_tex_cache`), async background texture pre-warm with progress bar (<5 s startup target), thermal governor auto step-down with cooldown, Battery Saver automatic 30 FPS cap (`PowerManager.isPowerSaveMode`), player-selectable `AUTO` / `30 FPS` / `60 FPS` cap, `ComponentCallbacks2` trim/context-loss recovery, 10x restart & 10x track/setting leak test, 3-profile simulation test, procedural Play Store feature graphic | Compiled & unit-tested |

## 2. Final Tier Budgets & Resource Profile

| Metric | LOW | MEDIUM (Mid Profile) | HIGH / ULTRA |
| --- | --- | --- | --- |
| **Pixel Ratio Cap** | `1.00x` | `1.25x` | `1.50x` |
| **Sky Env Reflection Strip** | `128` samples (~17 KB) | `256` samples (~18 KB) | `512` samples (~20 KB) |
| **Car / Track Texture Scale** | `0.50x` (`256px` carbon, `512x256` livery) | `0.75x` (`384px` carbon, `768x384` livery) | `1.00x` (`512px` carbon, `1024x512` livery) |
| **Dynamic Scale Governor** | `0.60x–1.00x` | `0.60x–1.00x` | `0.60x–1.00x` |
| **FPS Governor & Battery Saver** | `30–60 FPS` (auto `30` on Battery Saver) | `30–60 FPS` (auto `30` on Battery Saver) | `30–60 FPS` (`60` lock option; `30` on Battery Saver) |
| **Thermal Step-Down** | Floor tier | Steps to `LOW` after sustained `<26 FPS` (7 s, 15 s cooldown) | Steps to `MEDIUM` after sustained `<26 FPS` (7 s, 15 s cooldown) |
| **Post-FX Pass** | Disabled | Minimal | Full (sun shafts, glare, vignette, speed streaks, heat haze) |
| **Startup Texture Pre-warm** | Async + disk cache (`apex_tex_cache`) | Async + disk cache (`apex_tex_cache`) | Async + disk cache (`apex_tex_cache`) |

## 3. Store Assets

- **Feature Graphic (`1024x500` PNG):** `docs/assets/feature_graphic.png` — generated procedurally in code via `tools/generate_feature_graphic.sh`.
- **In-Game Screenshots:** Export directly from any physical Android device using **Photo Mode → SAVE** (zero-permission `MediaStore` save to `Pictures/ApexGP`).
- **Adaptive Launcher Icon:** Already configured in `app/src/main/res/mipmap-anydpi-v26/`.

## 4. Before / After Screenshots & Known Limitations

- **Cloud Build Environment Limitation:** This execution environment has **no Android Emulator and no ADB**, so automated before/after device screenshots and live GPU frame-time captures cannot be recorded here.
- **Landscape vs Portrait Note:** The app remains **landscape (`sensorLandscape`)** per prior confirmation. Store screenshots exported from Photo Mode reflect the device's landscape aspect ratio; portrait (`1080x1920`) store graphics are not generated automatically without changing the locked orientation.
- **Known Runtime Notes:**
  - `Capture Snapshot` (`PixelCopy` + `MediaStore`) requires Android 10 (API 29) or newer; older APIs display a clean `"API 29+ REQUIRED"` status message without crashing.
  - Persistent texture caching is opportunistic — if device storage is full or read-only, the app transparently falls back to in-memory procedural generation.

## 5. Real-Phone Verification Checklist

1. **Cold vs Warm Startup:** Launch once (generates & caches textures to `apex_tex_cache`), force-stop, and relaunch — confirm startup feels instant and under 5 s on a mid-range device.
2. **Three Scenes & FPS Overlay:** Triple-tap the top-left `P1/4` badge (or press `F3`) on **Menu**, **Grid**, **Race (wet & night)**, and **Finish/Podium** — confirm stable 30+ FPS on mid-range and bounded `MEM` readout.
3. **Thermal / Battery Saver / FPS Cap:** Enable Android Battery Saver and confirm Pause Menu displays `BAT SAVER · 30 CAP` and the perf chip shows `30 BAT`. Disable Battery Saver and cycle `AUTO` → `30 FPS` → `60 FPS`.
4. **Pause / Resume & Leak Hygiene:** Restart a race 10 times and switch circuits/quality presets 10 times, backgrounding and resuming mid-race — confirm smooth recovery and no growing memory footprint.
5. **Cinematics, Replay & Photo Save:** Verify intro flyover, pre-race wing/helmet/lights shots, lights-out punch, all 4 camera angles, podium confetti + count-up numbers, replay slow-mo/scrubbing, and saving a Photo Mode snapshot to `Pictures/ApexGP`.
