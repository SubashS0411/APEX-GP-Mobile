# Apex GP Procedural 3D Car Realism Report

Visual-only rebuild of Apex GP's procedural single-seater car inside the native Jetpack Compose `Canvas` 3D renderer. **Zero changes** were made to vehicle physics, AI racing lines, or player controls. All geometry, liveries, carbon weave, and verification renders are 100% procedural with zero real-world F1 team names or trademarks.

> **Environment Note:** This build container has no Android Emulator or ADB attached. BEFORE and AFTER visual views from **Chase**, **Close-Up**, and **Side** angles (plus the Showroom wireframe mesh) are rendered deterministically via headless JVM SVG export in `docs/car-views/`.

---

## 1. Real-World Proportions (Before vs After)

Reference scale: **1 unit = 1 metre** (road width `14.00 m`, `ROAD_HALF_WIDTH = 7.0 m`).

| Dimension | Reference Target | BEFORE (Old Boxy Mesh) | AFTER (Sculpted Lofted Mesh) | Status |
| :--- | :---: | :---: | :---: | :---: |
| **Overall Length** | `~5.60 m` | `5.050 m` (`-2.450..+2.600`) | **`5.593 m`** (`-2.713..+2.880`) | Exact match |
| **Overall Width** | `2.00 m` | `2.160 m` (`-1.080..+1.080`) | **`2.000 m`** (`-1.000..+1.000`) | Exact match |
| **Overall Height (Airbox/T-cam)** | `~0.95 m` | `1.003 m` | **`0.945 m`** | Exact match |
| **Wheelbase** | `~3.50 m` | `3.340 m` (`+1.66..-1.68`) | **`3.500 m`** (`+1.75..-1.75`) | Exact match |
| **Front Tyre (Dia × Width)** | `0.72 m × 0.30 m` | `0.680 m × 0.360 m` | **`0.720 m × 0.300 m`** | Exact match |
| **Rear Tyre (Dia × Width)** | `0.72 m × 0.40 m` | `0.720 m × 0.440 m` | **`0.720 m × 0.400 m`** | Exact match |
| **Car / Road Width Ratio** | `~15%` | `15.4%` (too wide) | **`14.3%`** (`2.00 m / 14.00 m`) | On target |
| **Chase Camera Framing** | Low & wide | Dist `10.8 m`, Height `3.95 m` | **Dist `8.8 m`, Height `2.55 m`** | Visual-only |

---

## 2. Geometry Architecture & Dual-Detail LOD Budget

Every body surface was rebuilt from flat-sided `addBox` / `addTrapBox` bricks into **parametric smooth-normal super-ellipse lofts, swept cambered airfoils, lathed profiles, and tubular segments** with averaged outward normals and baked vertical/cavity ambient occlusion (`0.26–1.00`):

- **Nose & Monocoque**: Long low sculpted nose cone (`z = +2.88 m`), smoothstep-subdivided axial rings in Showroom, flush accent stripe and nose race-number deck.
- **Front Wing (`2.00 m` wide)**: 4 cascading swept cambered elements, twin nose pylons, tall curved endplates, and outer diveplanes tucked flush inside `±1.00 m`.
- **Rear Wing (`1.00 m` wide)**: Lower beam wing, central swan-neck pylon, cambered main plane, animated **DRS upper flap** (`dynGroup = 1`), and curved louvered endplates.
- **Floor & Diffuser**: Tapered ground-effect floor with raised outer edge lips, rear venturi kick-up ramp, vertical diffuser strakes, and rear tyre squirt flicks.
- **Sidepods & Coke-Bottle Tail**: Smoothly undercut sidepods with recessed dark cooling inlets, carbon eyebrow lips, sponsor panels, and narrow tapering rear waist.
- **Engine Cover, Airbox & Shark Fin**: Teardrop spine tapering cleanly to rear crash structure, overhead roll-hoop airbox scoop, T-cam (`y = 0.945 m`), and thin dorsal shark fin.
- **Cockpit, Helmet & Halo**: Cockpit placed slightly ahead of the rear axle, recessed dark well, lathed ellipsoid driver helmet with reflective tinted visor, and curved tubular Halo arch with central vertical strut.
- **Suspension & Brakes**: Exposed front and rear double wishbones, pushrods, metallic brake discs, and painted calipers visible inside the hubs.

| LOD Tier | Usage | BEFORE Faces (Tris) | AFTER Faces (Tris) | Notes |
| :--- | :--- | :---: | :---: | :--- |
| **`LOD0_SHOWROOM`** | Garage Showroom turntable | *(none — reused `LOD0_HERO`)* | **`8,514` (`17,028` tris)** | Dead center of `15k–20k` budget; lazy-allocated `10.5k` buffer with O(n log n) QuickSort |
| **`LOD0_HERO`** | On-track player & near AI | `403` (`806` tris) | **`728` (`1,456` tris)** | Lean smooth-normal track mesh preserving identical `5.60 m` silhouette |
| **`LOD1_MID`** | Mid-distance AI cars | `197` (`394` tris) | **`282` (`564` tris)** | Reduced-ring same-silhouette AI mesh |
| **`LOD2_FAR`** | Far-distance AI cars | `24` (`48` tris) | **`77` (`154` tris)** | Ultra-lean wing/fin/sidepod silhouette |

---

## 3. Materials, Lighting & Live Animations

- **Clearcoat & Environment Reflection**: High/Ultra tiers apply tight sky-env specular highlights across `PAINT`, `HELMET`, `SPONSOR_PANEL`, and reflective tinted `VISOR`; Low/Medium tiers use clean hemisphere + directional Lambert shading.
- **Carbon Weave**: Procedural `512×512` diagonal twill `BitmapShader` applied on `CARBON` and `SUSPENSION` aero surfaces (wings, floor, diffuser, halo, wishbones) on High/Ultra track hero cars.
- **Fictional Liveries (`1024×512` Atlas)**: 4 original fictional teams (**Scuderia Velo #16**, **Aero Cyan #27**, **Solaris GP #4**, **Nord Silver #63**) with racing stripes, sponsor wordmarks, and race numbers.
- **Tyres & Brakes**: Colored compound rings (Red Slick / Green Inter), 5 spinning alloy spokes transitioning to motion-blur discs above high speed, `"APEX ZERO"` sidewall lettering ticks, metallic brake discs glowing steel → orange → incandescent amber under braking, plus subtle heat shimmer halo at high brake heat on High/Ultra.
- **Dynamic Controls**: Visible front-wheel steering, chassis pitch/roll/heave suspension travel, smooth animated DRS upper flap opening, rear rain/brake light pulse, and soft grounded contact shadow across every tier.

---

## 4. Garage Showroom Tools

Upgraded `GarageShowroomScreen.kt` (all controls `≥ 48.dp` touch targets, safe-area aware, unique `snake_case` `testTag`s):

- Full **`LOD0_SHOWROOM` (`17,028` logical tris)** turntable mesh.
- **Camera Presets**: `CHASE`, `CLOSE-UP`, and `SIDE` chips with smooth spring-damped transitions (drag anywhere to return to manual orbit).
- **Wireframe Toggle (`WIRE`)**: Renders low-alpha cyan mesh edges over every quad for topology inspection.
- **Triangle-Count Toggle (`TRI`)**: Shows/hides the top-right tabular telemetry badge (`DRW`, `TRI`, quality tier, `5.60×2.00×0.95m · WB 3.50m · LOD0 SR`).
- **4 Fictional Liveries + Live Dynamics**: Team chips plus existing `DRS`, `BRAKE`, `SPIN`, `STEER`, `RAIN LT`, `SLK/INT`, zoom, auto-spin, and quality-tier cycle controls.

---

## 5. Before / After SVG Visual Views

| Angle | BEFORE | AFTER |
| :--- | :---: | :---: |
| **Chase (14 m Road Framing)** | ![Before Chase](car-views/before_chase.svg) | ![After Chase](car-views/after_chase.svg) |
| **Front 3/4 Close-Up** | ![Before Close-Up](car-views/before_closeup.svg) | ![After Close-Up](car-views/after_closeup.svg) |
| **Side Profile (5.6 m / 3.5 m WB)** | ![Before Side](car-views/before_side.svg) | ![After Side](car-views/after_side.svg) |
| **Showroom 17k-Tri Wireframe** | *(N/A)* | ![After Showroom Wireframe](car-views/after_showroom_wire.svg) |

---

## 6. Verification & Regression Checks

- **Compilation**: `compile_applet` **succeeded** cleanly.
- **Full JVM Test Suite** (`./gradlew :app:testDebugUnitTest`): **41 / 41 tests passed (`BUILD SUCCESSFUL in 20s`)**:
  - `CarVisualReportTest`: Verified exact dimensions (`5.593 × 2.000 × 0.945 m`, `3.500 m` wheelbase, `14.3%` road occupancy) and `LOD0_SHOWROOM = 17,028` logical tris.
  - `ApexGpCareerAndRulesTest`: All 36 tests passed (all car LOD materials present, every face AO in `[0.26..1.00]`, valid unit normals, zero NaN).
  - `PerfBenchmarkTest`: **10-restart leak check passed with `0 MB` heap delta (`83 MB -> 83 MB`)**; peak heap `119 MB`.
  - `PhysicsBenchmarkTest`: Zero physics regressions (physics untouched).
- **Showroom Runtime Performance Note**: Because this environment has no attached Android device, real on-device GPU/Canvas frame time inside the `17k`-tri Showroom turntable should be spot-checked on a mid-range phone (especially with `WIRE` enabled). On-track play stays on the lean `LOD0_HERO` / `LOD1_MID` / `LOD2_FAR` buffers inside existing frame-time budgets.
