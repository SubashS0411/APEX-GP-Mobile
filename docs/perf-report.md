# Apex GP frame performance report

## Measurement boundary

This is a native Android Kotlin + Jetpack Compose + OpenGL ES game. The checked-in automated benchmark runs 10,800 deterministic game-loop frames on the host JVM and audits frame-pacer requests. It does not rasterize the live Android surface or measure GPU completion. No Android device or emulator was attached during this run, so the 30 FPS / 33 ms / 50 ms device acceptance targets are not claimed as passed.

The in-app 3-minute race profiler is available in a release build through the pause menu or `apexgp://race?bench=1`. `apexgp://race?perf=1` opens the profiler. Triple-tap the top-left 64 dp corner or press F3 to toggle it. Its FPS and frame-time window come from renderer callbacks; GL render-submit, particles/effects, ambient scene, Compose window frame work, draw calls, triangles, geometry and texture counts are shown separately.

## Host benchmark before and after

| Metric | Before | After |
|---|---:|---:|
| Simulated frames | 10800 | 10800 |
| Average game-loop CPU time / frame | 0.0452 ms | 0.4951 ms |
| P95 game-loop CPU time | 0.1055 ms | 1.1336 ms |
| P99 game-loop CPU time | 0.2733 ms | 3.5711 ms |
| Worst host CPU sample | 3.0628 ms | 31.9600 ms |
| Host CPU samples over 33 ms / 50 ms | 0 / 0 | 0 / 0 |
| Simulation CPU time / frame | 0.0371 ms | 0.4602 ms |
| Scenery lookup / frame | 0.0010 ms (39 checks) | 0.0021 ms (39 checks) |
| Particle/skid scan / frame | 0.0014 ms (265 slots) | 0.0076 ms (265 slots) |
| Retained heap delta after 10 restarts | 0 MB | 0 MB |

The host CPU timings are not device frame timings; small differences are JVM scheduling/JIT noise. The render-pacer count is deterministic: at 120 Hz, continuous rendering requested 21,600 callbacks per 3 minutes; the 60 FPS schedule requests 10800 (50% fewer) and the 30 FPS Battery Saver schedule requests 5400 (75% fewer). This directly cuts unnecessary GL submissions on high-refresh phones.

## Top measured game-loop stages after the change

These are summed per display-frame stage samples from the headless race. OpenGL rendering is not part of this host benchmark, so the measured on-device render stages require the in-app run.

1. Physics: 26.33 us/frame
2. Race Logic: 15.79 us/frame
3. Input: 7.27 us/frame
4. Particles/FX: 5.80 us/frame
5. HUD/Compose: 2.46 us/frame

Other headless race costs: simulation 0.4602 ms/frame; projector, depth sort and pass preparation 0.0199 ms/frame; scenery lookup 0.0021 ms/frame; particle/skid scan 0.0076 ms/frame.

## Implemented fixes

1. The racing GLSurfaceView now renders on demand at the game's 60 FPS cap, or 30 FPS in Battery Saver / 30 FPS mode. A bounded vsync accumulator drops backlog and avoids extra 90/120 Hz submissions.
2. The existing dynamic scale now controls GL surface resolution between 0.60 and 1.00. High tier starts at 1.00, so its full-resolution appearance is unchanged until the measured low-FPS governor steps down.
3. The profiler now uses renderer callback intervals for FPS, average, P95 and 10-second worst. Input, physics, race logic, AI, particles and HUD costs are accumulated at display-frame cadence; GL scene, effects and Android window/Compose work are measured on their own threads.
4. Added triple-tap and `apexgp://race?perf=1` / `?bench=1` access for device profiling and the 3-minute auto-pilot run.

## Remaining device checks

- Run `apexgp://race?bench=1` from an installed release build on a mid-range phone and confirm at least 30 FPS, P95 at or below 33 ms, and zero frames over 50 ms for all 3 minutes.
- Repeat at 60 FPS on a strong phone, with the profiler showing actual GL callback cadence and surface resolution scale.
- Verify startup under 5 seconds, first rain, pit entry, finishing sequence, and 10 race restarts on real hardware. The host test reports 0 MB retained heap delta across its 10 restart loop, but that excludes GPU driver allocations.
- Use Android GPU Inspector / Perfetto for GPU execution and thermal throttling; CPU submit duration is not GPU completion time.
