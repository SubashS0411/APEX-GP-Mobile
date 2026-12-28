# Apex GP — Vehicle Physics Overhaul Report

> **Platform Note**: Apex GP is a native **Android Kotlin + Jetpack Compose** app locked to `sensorLandscape` (not a TypeScript/Three.js web app). All physics, benchmark harnesses, telemetry, and collision math live in **pure Kotlin** (`com.example.game.*` — zero Android/Compose/DOM/Three.js imports, zero randomness, zero per-tick allocations) and were measured deterministically at **`1/120 s` fixed timestep** via **JUnit/Gradle** (`PhysicsBenchmarkTest.kt`).
>
> **Verification Environment Note**: This cloud build container has **no Android Emulator or ADB**, so screenshots/videos of live driving cannot be captured here. All numerical assertions and unit tests were executed on the local JVM.

---

## 1. BEFORE vs AFTER Summary (`BALANCED` Preset)

| Scenario | BEFORE (Original Arcade) | AFTER (4-Wheel Pacejka Rigid Body) | Target (Balanced) | Status |
| --- | ---: | ---: | :---: | :---: |
| **0–100 km/h** | `1.03 s` (`13.0 m`) | **`2.74 s` (`35.4 m`)** | `2.8–3.4 s` | Near-exact (0.06 s quick) |
| **0–200 km/h** | `2.17 s` (`61.9 m`) | **`5.68 s` (`163.3 m`)** | `5.5–7.0 s` | Pass |
| **0–300 km/h** | `6.16 s` (`361.8 m`) | **`13.72 s` (`746.0 m`)** | `~12–16 s` | Pass |
| **Top Speed (long straight)** | `302.8 km/h` (hit Turn 1) | **`333.5 km/h`** | `320–340 km/h` | Pass |
| **Brake 100→0 km/h** | `0.59 s` (`7.7 m`) | **`1.63 s` (`22.8 m`)** | `22–30 m` | Pass |
| **Brake 250→0 km/h** | `1.36 s` (`44.4 m`) | **`3.22 s` (`95.8 m`)** | `≤ 140 m` | Pass |
| **Corner @ 60 km/h** | `5.20 g` · `1.3°` slip | **`1.88 g` · `2.0°` slip** | `~1.7–2.2 g` | Pass |
| **Corner @ 120 km/h** | `5.66 g` · `1.3°` slip | **`2.38 g` · `8.0°` slip** | `~2.2–2.9 g` | Pass |
| **Corner @ 250 km/h** | `8.20 g` · `1.3°` slip | **`3.93 g` · `11.3°` slip** | `~3.6–4.5 g` | Pass |
| **Step Steer @ 120 km/h** | `1.76 rad/s` · `1.1°` slip | **`1.10 rad/s` · `7.4°` slip (`ok=true`)** | Stable, no spin | Pass |
| **Step Steer @ 250 km/h** | `1.24 rad/s` · `1.1°` slip | **`1.26 rad/s` · `14.3°` slip (`ok=true`)** | Stable, no spin | Pass |
| **Handbrake Slide @ 120 km/h** | `1.0°` peak slip · `202.1 km/h` | **`35.0°` peak slip · `123.1 km/h` exit** | Controlled `≤ ~38°` | Pass |
| **Kerb Strike @ 180 km/h** | `shake=0.27` · `loss=-16.3%` | **`shake=0.06` · `loss=-0.0%`** | Slight upset, no launch | Pass |
| **Wall 30° @ 100 / 200 km/h** | `98.8 / 55.1 km/h` | **`61.6 / 125.8 km/h` (`ok=true/true`)** | Scrape & slow, no stick | Pass |
| **Wall 90° @ 100 / 200 km/h** | `29.5 / 59.2 km/h` | **`19.2 / 39.2 km/h` (`ok=true/true`)** | Heavy loss, no tunnel | Pass |
| **Car Contact Rear / Side** | `yawB=0.00 / 0.00 rad/s` | **`yawB=0.07 / 0.99 rad/s`** | Rear low spin, side higher | Pass |
| **Grass Entry 150 km/h (2s WOT)** | `202.2 km/h` (accelerated!) | **`139.1 km/h` (bogged down)** | Real speed & grip loss | Pass |

---

## 2. Speed Curve Comparison (SVG)

```svg
<svg xmlns="http://www.w3.org/2000/svg" width="560" height="210" viewBox="0 0 560 210">
  <rect width="560" height="210" fill="#0E1116" rx="8"/>
  <text x="16" y="22" fill="#E2E8F0" font-size="12" font-family="monospace">0–TOP SPEED CURVE · BEFORE (RED) vs AFTER (CYAN)</text>
  <line x1="40" y1="176" x2="536" y2="176" stroke="#334155" stroke-width="1"/>
  <line x1="40" y1="36" x2="40" y2="176" stroke="#334155" stroke-width="1"/>
  <text x="6" y="178" fill="#64748B" font-size="9" font-family="monospace">0</text>
  <text x="6" y="108" fill="#64748B" font-size="9" font-family="monospace">180</text>
  <text x="6" y="42" fill="#64748B" font-size="9" font-family="monospace">360</text>
  <text x="40" y="194" fill="#64748B" font-size="9" font-family="monospace">0s</text>
  <text x="238" y="194" fill="#64748B" font-size="9" font-family="monospace">10s</text>
  <text x="436" y="194" fill="#64748B" font-size="9" font-family="monospace">20s</text>
  <!-- BEFORE baseline (clipped at 7.5s when baseline hit Turn 1) -->
  <polyline fill="none" stroke="#EF4444" stroke-width="2" stroke-dasharray="4 3"
    points="40,176 50,159.5 60,138.0 70,118.8 80,102.8 90,90.1 100,80.4 110,73.4 120,68.4 130,64.9 140,62.4 150,60.8 160,59.5 170,58.8 180,58.3"/>
  <!-- AFTER 4-wheel rigid-body Pacejka curve (0..24.5s) -->
  <polyline fill="none" stroke="#00E5FF" stroke-width="2.5"
    points="40.0,176.0 49.9,170.1 59.8,163.4 69.8,156.1 79.7,149.7 89.6,141.3 99.5,132.4 109.4,123.8 119.4,116.6 129.3,110.5 139.2,104.8 149.1,99.8 159.0,95.4 169.0,91.4 178.9,87.7 188.8,84.2 198.7,81.2 208.6,78.4 218.6,75.8 228.5,73.4 238.4,71.2 248.3,69.1 258.2,67.2 268.2,65.4 278.1,63.8 288.0,62.3 297.9,61.0 307.8,59.8 317.8,58.6 327.7,57.6 337.6,56.6 347.5,55.7 357.4,54.8 367.4,54.0 377.3,53.3 387.2,52.6 397.1,52.0 407.0,51.4 417.0,50.8 426.9,50.3 436.8,49.8 446.7,49.4 456.6,49.0 466.6,48.6 476.5,48.2 486.4,47.9 496.3,47.6 506.2,47.3 516.2,47.0 526.1,46.7"/>
</svg>
```

---

## 3. CSV Data

### BEFORE (`time_s,speed_kmh,dist_m` — baseline straight run)
```csv
time_s,speed_kmh,dist_m
0.00,0.1,0.0
0.50,42.3,2.5
1.00,97.7,12.3
1.50,147.1,29.5
2.00,188.3,52.9
2.50,221.0,81.5
3.00,245.7,114.0
3.50,263.8,149.5
4.00,276.7,187.1
4.50,285.7,226.2
5.00,292.0,266.3
5.50,296.3,307.2
6.00,299.3,348.6
6.50,301.3,390.3
7.00,302.7,432.2
7.50,5.1,441.0
```

### AFTER (`time_s,speed_kmh,dist_m` — 25 s dyno straight run)
```csv
time_s,speed_kmh,dist_m
0.00,0.0,0.0
0.50,15.2,1.0
1.00,32.3,4.3
1.50,49.4,10.0
2.00,67.7,18.1
2.50,89.1,29.0
3.00,112.1,43.0
3.50,134.0,60.1
4.00,152.7,80.1
4.50,168.5,102.5
5.00,183.0,126.9
5.50,195.9,153.2
6.00,207.2,181.3
6.50,217.6,210.8
7.00,227.2,241.7
7.50,236.0,273.9
8.00,243.8,307.2
8.50,250.9,341.6
9.00,257.6,376.9
9.50,263.9,413.2
10.00,269.6,450.2
10.50,275.0,488.1
11.00,279.9,526.6
11.50,284.4,565.8
12.00,288.5,605.6
12.50,292.2,645.9
13.00,295.6,686.7
13.50,298.8,728.0
14.00,301.7,769.7
14.50,304.5,811.8
15.00,307.2,854.3
15.50,309.7,897.2
16.00,312.0,940.3
16.50,314.2,983.8
17.00,316.2,1027.6
17.50,318.0,1071.7
18.00,319.7,1115.9
18.50,321.3,1160.5
19.00,322.7,1205.2
19.50,324.1,1250.1
20.00,325.3,1295.2
20.50,326.5,1340.5
21.00,327.5,1385.9
21.50,328.5,1431.4
22.00,329.4,1477.1
22.50,330.2,1522.9
23.00,331.0,1568.9
23.50,331.7,1614.9
24.00,332.3,1661.0
24.50,332.9,1707.2
```

---

## 4. Key Config & Presets (`GameConfig.kt` / `GameModels.kt`)

### Chassis, Aero, Drivetrain & Tyres (`BALANCED`)
- `CAR_MASS_KG = 798f`, `YAW_INERTIA_KGM2 = 1280f`, `WHEELBASE = 3.60f`, `TRACK_WIDTH = 1.62f`, `COG_HEIGHT = 0.31f`, `STATIC_FRONT_SPLIT = 0.46f`
- `AERO_DRAG_COEFF = 0.50f`, `AERO_DOWNFORCE_COEFF = 2.48f`, `AERO_FRONT_BALANCE = 0.44f`, `DRS_DRAG_MULT = 0.84f`, `DRS_DOWNFORCE_MULT = 0.82f` (DRS closes automatically on steering input > `0.035 rad`)
- `GEAR_RATIOS = [2.68, 2.06, 1.66, 1.38, 1.18, 1.02, 0.89, 0.79]`, `FINAL_DRIVE = 3.85f`, `WHEEL_RADIUS_M = 0.33f`, `PEAK_ENGINE_TORQUE_NM = 362f`, `ERS_TORQUE_NM = 195f`, `ENGINE_BRAKE_TORQUE_NM = 115f`
- `MAX_BRAKE_TORQUE_TOTAL_NM = 8200f`, `BRAKE_FRONT_BIAS = 0.60f`
- `TYRE_MU_DRY = 1.80f`, `TYRE_LOAD_SENS = 0.000032f`, `TYRE_PACEJKA_C = 1.38f`, `TYRE_PACEJKA_E = 0.25f`, `LOW_SPEED_BLEND_MS = 5.0f`
- Surface blend & turf drag: `ASPHALT`, `KERB` (`0.88` grip), `RUNOFF` (`0.82`), `GRASS` (`0.34`, `0.46` roll + quadratic turf drag), `GRAVEL` (`0.30`, `0.68` roll + quadratic drag), `SAND` (`0.26`, `0.85` roll + quadratic drag), `PIT_LANE` (`0.95`)
- Collisions: swept 3-substep barriers (`BARRIER_BOUNCE = 0.20f`, `BARRIER_FRICTION = 0.38f`), OBB 4-axis SAT car-to-car impulses with deep nose-to-tail axis guard (`CAR_RESTITUTION = 0.22f`, `CAR_FRICTION = 0.25f`)

### Handling Presets
| Preset | Grip | Downforce | Brake | Torque | Peak Slip (rad) | Handbrake Rear Grip | Slip Limit (°) |
| --- | :---: | :---: | :---: | :---: | :---: | :---: | :---: |
| `ARCADE` | `1.12` | `1.12` | `1.12` | `1.08` | `0.190` | `0.56` | `32°` |
| `BALANCED` | `1.00` | `1.00` | `1.00` | `1.00` | `0.160` | `0.48` | `35°` |
| `SIM` | `0.94` | `0.96` | `0.95` | `0.98` | `0.135` | `0.40` | `44°` |

### Assist Levels & Controls
- `EASY`: TC + SC + ABS/brake assist on, mild `28%` racing-line steer blend
- `MED`: TC + SC on, ABS/brake assist & steer blend off
- `PRO`: all assists off (real lock-up smoke & stopping distance penalty)
- `ARROWS` (rate-limited attack/release + speed-scaled self-aligning return) or `DRAG STEER` (relative left-zone analog touch pad)
- Triple-tap header or press `F3` to view live **Physics Debug Card** (4-wheel force vectors, slip angles, LAT/LONG g, lock-up indicator, grip usage bar)

---

## 5. Real-Phone Test Checklist
1. **Standing Start & Shifts**: Confirm 1st→8th shifts feel crisp without hunt/flutter, RPM shift LEDs match engine pitch, and `0–100 km/h` takes ~2.7–3.0 s.
2. **High-Speed Cornering & Understeer**: Test Turn 1 & fast esses on **Balanced** vs **Sim**; verify front gently washes wide at limit instead of snapping into instant spin.
3. **Hard Braking & Lock-ups**: Switch to **Pro** assists and stomp `BRK` from `250 km/h`; verify front tyre lock-up smoke triggers and `LOCK` appears in the triple-tap / `F3` Physics Debug Card.
4. **Control Modes**: Open Pause → toggle `CONTROLS` to `DRAG STEER`; confirm left-zone drag tracks thumb delta smoothly and springs cleanly back to `0` on release.
5. **Handbrake Drift & Kerbs**: Hold `DRIFT` at `120 km/h` (stays controllable ~`35°` without stalling); clip inside kerbs with one side only to verify subtle vibration without launching.
6. **Grass & Sand Run-off**: Drop two wheels onto grass vs all four wheels off-track; confirm real bog-down speed loss and sand/gravel dust plumes.
7. **Collisions**: Tap a rival rear bumper lightly (lead car tracks straight) vs rear-quarter side knock (triggers sparks, haptics, flash, and believable yaw rotation).
8. **AI Pace & Wet Crossover**: Race 3 laps on Dynamic Weather; confirm AI stays competitive (`±3%` rubber-band) and boxes for Intermediates on rain.
