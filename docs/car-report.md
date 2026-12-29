# Apex GP Procedural 3D Car Realism Report

Visual-only rebuild and audit of Apex GP's procedural single-seater car inside the native Jetpack Compose `Canvas` 3D renderer. **Zero changes** were made to vehicle physics, AI racing lines, or player controls. All geometry, liveries, carbon weave, and verification renders are 100% procedural with zero real-world F1 team names or trademarks.

> **Environment & Platform Note:** Apex GP is a native Android Kotlin + Compose + `android.graphics.Canvas` app (no Three.js/`BufferGeometry`/URL `?garage=1`). The garage turntable is accessed in-app via **GARAGE SHOWROOM** on Intro and Career Hub (`GarageShowroomScreen.kt`). Because this Windows environment has no Android Emulator or ADB device attached, BEFORE and AFTER visual views from **Chase**, **Close-Up**, and **Side** angles (plus the Showroom wireframe mesh) are rendered deterministically via headless JVM SVG export in `docs/car-views/`.

---

## 1. Real-World Proportions (Before vs After)

Reference scale: **1 unit = 1 metre** (road width `14.00 m`, `ROAD_HALF_WIDTH = 7.0 m`).

| Dimension | Reference Target | BEFORE (Old Boxy Mesh) | AFTER (Sculpted Lofted Mesh) | Status |
| :--- | :---: | :---: | :---: | :---: |
| **Overall Length** | `~5.60 m` | `5.050 m` | **`5.590 m`** | Match |
| **Overall Width** | `2.00 m` | `2.160 m` | **`2.000 m`** | Exact |
| **Overall Height (Airbox/T-cam)** | `~0.95 m` | `1.003 m` | **`0.945 m`** | Match |
| **Wheelbase** | `~3.50 m` | `3.340 m` | **`3.500 m`** | Exact |
| **Front Tyre (Dia × Width)** | `0.72 m × 0.30 m` | `0.680 m × 0.360 m` | **`0.720 m × 0.300 m`** | Exact |
| **Rear Tyre (Dia × Width)** | `0.72 m × 0.40 m` | `0.720 m × 0.440 m` | **`0.720 m × 0.400 m`** | Exact |
| **Car / Road Width Ratio** | `~15%` | `15.4%` | **`14.3%`** (`2.00 m / 14.00 m`) | On target |
| **Chase Camera Framing** | Low & wide | Dist `10.8 m`, Height `3.95 m` (reset `11.2 / 4.1`) | **Dist `8.8 m`, Height `2.55 m` (incl. resets)** | Visual-only |

---

## 2. Geometry Architecture & Dual-Detail LOD Budget

Every body surface is built from **parametric smooth-normal super-ellipse lofts, swept cambered airfoils, lathed profiles, and tubular segments** with aspect-ratio-correct analytical outward normals and baked vertical/cavity ambient occlusion (`0.26–1.00`):

- **Nose & Monocoque**: Long low sculpted nose cone (`z = +2.88 m`), smoothstep-subdivided axial rings in Showroom, flush accent stripe and nose race-number deck.
- **Front Wing (`2.00 m` wide)**: 4 cascading swept cambered elements, twin nose pylons, tall curved endplates, and outer diveplanes inside `±1.00 m`.
- **Rear Wing (`1.00 m` wide)**: Stacked **twin-element lower beam wing**, central swan-neck pylon, cambered main plane, animated **DRS upper flap** (`dynGroup = 1`), and curved louvered endplates.
- **Floor & Diffuser**: Tapered ground-effect floor with raised outer edge lips, rear venturi kick-up ramp, vertical diffuser strakes, and rear tyre squirt flicks.
- **Sidepods & Coke-Bottle Tail**: Smoothly undercut sidepods with recessed dark cooling inlets, carbon eyebrow lips, proud side sponsor panels (`±0.812 m` → `±0.672 m`, zero skin clipping), proud shoulder accent slashes, and narrow tapering rear waist.
- **Engine Cover, Airbox & Shark Fin**: Teardrop spine tapering to rear crash structure, overhead roll-hoop airbox scoop, T-cam (`y = 0.945 m`), and thin dorsal shark fin.
- **Cockpit, Helmet & Halo**: Cockpit slightly ahead of the rear axle, recessed dark well, lathed ellipsoid driver helmet with reflective tinted visor, and curved tubular Halo arch with central vertical strut.
- **Suspension & Brakes**: Exposed front and rear double wishbones, pushrods, metallic brake discs, and painted calipers visible inside Showroom hubs.

| LOD Tier | Usage | BEFORE Faces (Tris) | AFTER Faces (Tris) | Notes |
| :--- | :--- | :---: | :---: | :--- |
| **`LOD0_SHOWROOM`** | Garage Showroom turntable | *(reused `LOD0_HERO`)* | **`8,586` (`17,172` tris)** | Inside `15k–20k` budget; lazy `10.5k` buffer + O(n log n) QuickSort |
| **`LOD0_HERO`** | On-track player & near AI | `403` (`806` tris) | **`574` (`1,148` tris)** | Lean smooth-normal track mesh preserving exact `5.59 m` silhouette* |
| **`LOD1_MID`** | Mid-distance AI cars | `197` (`394` tris) | **`243` (`486` tris)** | Reduced-ring same-silhouette AI mesh* |
| **`LOD2_FAR`** | Far-distance AI cars | `24` (`48` tris) | **`77` (`154` tris)** | Ultra-lean wing/fin/sidepod silhouette* |

*\*Honest Canvas budget note: On-track cars are rendered via CPU `android.graphics.Canvas` `drawPath` (not GPU-instanced WebGL triangles). Keeping track `LOD0_HERO`/`LOD1_MID`/`LOD2_FAR` lean (`1,148 / 486 / 154` tris) preserves identical proportions while staying inside the mobile frame budget; running `6k`/`2k` quads per AI car on CPU `Canvas` would blow frame time.*

---

## 3. Fixes Applied in This Audit

1. **`CarModel3D.kt`**:
   - Fixed `addSuperLoft` analytical outward normals to divide by `(rxMid, ryMid)` (including `flatBot` flattening) so flat nose decks, sidepods, and shoulders receive accurate clearcoat reflection instead of cylindrical normals.
   - Fixed sidepod `SPONSOR_PANEL` front X (`±0.785 → ±0.812`, rear `±0.69 → ±0.672`) and rear shoulder `ACCENT` slash (`0.432/0.468 → 0.456/0.486`) so neither clips inside the sculpted sidepod skin.
   - Added a second stacked lower **beam wing** element (`y = 0.445 m`) on `isHero` / `LOD0_SHOWROOM`.
2. **`CarRenderer.kt`**:
   - Enabled the procedural `512×512` twill **carbon-weave `BitmapShader`** on `LOD0_SHOWROOM` as well as `LOD0_HERO` on `HIGH`/`ULTRA` (previously skipped in the Garage Showroom).
   - Updated on-track contact shadow scale width from `1.98f` to exact `2.00f`.
   - Grounded `drawTurntableCar` contact shadow ovals to `shadowY = centerY + pxPerMeter * (0.34f * cos(orbitPitch))` so the tyres sit planted on the turntable surface (`y = 0`).
3. **`GameEngine.kt`**:
   - Aligned initial/preview/reset chase camera positions (3 call sites) from old `11.2 m` / `4.1 m` to the calibrated `8.8 m` / `2.55 m` chase camera so frame 0 matches live gameplay framing.
4. **`docs/car-views/*` & `docs/car-report.md`**:
   - Regenerated `after_chase.svg`, `after_closeup.svg`, `after_side.svg`, `after_showroom_wire.svg`, and `after_metrics.txt` via `CarVisualReportTest` and replaced stale triangle counts in this report.

---

## 4. Materials, Liveries, Animations & Showroom Tools

- **Clearcoat & Standard Tiers**: `HIGH`/`ULTRA` apply tight sky-env specular highlights across `PAINT`, `HELMET`, `SPONSOR_PANEL`, and `VISOR`; `LOW`/`MEDIUM` use clean hemisphere + directional Lambert shading.
- **Carbon Weave (`512×512`)**: Batched twill `BitmapShader` on `CARBON` and `SUSPENSION` parts on `HIGH`/`ULTRA` (both on-track `LOD0_HERO` and `LOD0_SHOWROOM`).
- **Fictional Liveries (`1024×512` Atlas)**: `CarTextureAtlas` generates 4 fictional liveries (**Scuderia Velo #16**, **Aero Cyan #27**, **Solaris GP #4**, **Nord Silver #63**) with racing stripes, sponsor wordmarks, and numbers (disk-cached, preview swatch shown in Showroom; car mesh carries matching painted stripes, decals, and numbers).
- **Tyres, Brakes & Dynamics**: Colored compound ring (Red Slick / Green Inter), 5 spinning alloy spokes transitioning to motion-blur disc at speed, `"APEX ZERO"` sidewall ticks, front steering, body pitch/roll/heave suspension travel, smooth animated DRS upper flap, glowing brake discs + high-heat shimmer halo, rear rain/brake light, and soft contact shadow on every tier.
- **Garage Showroom (`GarageShowroomScreen.kt`)**: 4 fictional liveries, `WIRE` wireframe toggle, `TRI` triangle-count/dimension toggle, `CHASE` / `CLOSE-UP` / `SIDE` presets, `DRS`, `BRAKE`, `SPIN`, `STEER`, `RAIN LT`, `SLK`/`INT`, zoom, auto-spin, and quality-tier cycle.

---

## 5. Before / After SVG Visual Views

| Angle | BEFORE | AFTER |
| :--- | :---: | :---: |
| **Chase (14 m Road Framing)** | ![Before Chase](car-views/before_chase.svg) | ![After Chase](car-views/after_chase.svg) |
| **Front 3/4 Close-Up** | ![Before Close-Up](car-views/before_closeup.svg) | ![After Close-Up](car-views/after_closeup.svg) |
| **Side Profile (5.6 m / 3.5 m WB)** | ![Before Side](car-views/before_side.svg) | ![After Side](car-views/after_side.svg) |
| **Showroom 17.2k-Tri Wireframe** | *(N/A)* | ![After Showroom Wireframe](car-views/after_showroom_wire.svg) |

---

## 6. Verification Results

- `.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:lintDebug --no-daemon`: **`BUILD SUCCESSFUL`** (1m 54s)
- **Unit tests**: **58/58 passed** (`0` failures, `0` errors, `0` skipped), including:
  - `CarVisualReportTest`: `5.590 × 2.000 × 0.945 m`, `3.500 m` wheelbase, `14.3%` road width, `LOD0_SHOWROOM = 17,172` tris.
  - `ApexGpCareerAndRulesTest`: LOD hierarchy, material slots, AO `[0.26..1.00]`, unit normals, DRS `dynGroup = 1`.
  - `PerfBenchmarkTest`: `FRAMES_OVER_33MS=0`, `FRAMES_OVER_50MS=0`, **10-restart heap delta `0 MB` (`79 → 79 MB`)**, `WALL_DRAW_INTO_CANVAS_PER_FRAME=21.49`, `SUN_BRUSH_REBUILDS_3MIN=1`, `NIGHT_FLOOD_BRUSH_REBUILDS_600F=1`.
  - `PhysicsBenchmarkTest`: Zero physics/AI/control changes.
- **Lint**: **`0` errors** (existing minor deprecation warning remains on untouched `AppRoot.kt:137` `onLowMemory()`).
- **APK**: `app/build/outputs/apk/debug/app-debug.apk` (`27,601,763` bytes).
- **On-device check**: Spot-check Showroom carbon weave clarity, turntable contact-shadow alignment across orbit angles, and Showroom frame rate with `WIRE` enabled on a physical phone.
