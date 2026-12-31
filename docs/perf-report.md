# Apex GP frame performance report

## Measurement boundary

This is a native Android Kotlin + Jetpack Compose + OpenGL ES game. The checked-in automated benchmark runs 10,800 deterministic game-loop frames on the host JVM and audits frame-pacer requests. It does not rasterize the live Android surface or measure GPU completion. The release build was also benchmarked on a 2-vCPU, 2-GiB x86_64 Android Virtual Device using SwiftShader software graphics. That profile is useful as a constrained stress run, but it is not a mid-range phone or a hardware GPU measurement. No physical phone was used.

The in-app 3-minute race profiler is available in a release build through the pause menu or `apexgp://race?bench=1`. `apexgp://race?perf=1` opens the profiler. Triple-tap the top-left 64 dp corner or press F3 to toggle it. Its FPS and frame-time window come from renderer callbacks; GL render-submit, particles/effects, ambient scene, Compose window frame work, draw calls, triangles, geometry and texture counts are shown separately.

## Host benchmark before and after

| Metric | Before | After |
|---|---:|---:|
| Simulated frames | 10800 | 10800 |
| Average game-loop CPU time / frame | 0.0452 ms | 0.0332 ms |
| P95 game-loop CPU time | 0.1055 ms | 0.0725 ms |
| P99 game-loop CPU time | 0.2733 ms | 0.1207 ms |
| Worst host CPU sample | 3.0628 ms | 3.0218 ms |
| Host CPU samples over 33 ms / 50 ms | 0 / 0 | 0 / 0 |
| Simulation CPU time / frame | 0.0371 ms | 0.0250 ms |
| Scenery lookup / frame | 0.0010 ms (39 checks) | 0.0008 ms (39 checks) |
| Particle/skid scan / frame | 0.0014 ms (265 slots) | 0.0013 ms (265 slots) |
| Retained heap delta after 10 restarts | 0 MB | 0 MB |

The host CPU timings are not device frame timings. With the emulator stopped, average game-loop CPU time fell 26% and host P95 fell 31%; the render-pacer count is deterministic: at 120 Hz, continuous rendering requested 21,600 callbacks per 3 minutes; the 60 FPS schedule requests 10,800 (50% fewer) and the 30 FPS Battery Saver schedule requests 5,400 (75% fewer). This directly cuts unnecessary GL submissions on high-refresh phones.

## Top measured game-loop stages after the change

These are summed per display-frame stage samples from the headless race. OpenGL rendering is not part of this host benchmark, so the measured on-device render stages require the in-app run.

1. Race Logic: 5.81 us/frame
2. Physics: 2.02 us/frame
3. HUD/Compose: 0.76 us/frame
4. Particles/FX: 0.71 us/frame
5. Input: 0.41 us/frame

Other headless race costs: simulation 0.0250 ms/frame; projector, depth sort and pass preparation 0.0052 ms/frame; scenery lookup 0.0008 ms/frame; particle/skid scan 0.0013 ms/frame.

## Production emulator race benchmark

Both runs used a Low quality three-lap race with auto-pilot and dynamic weather. The baseline was a signed production APK using the old continuous GL renderer. The after run was a signed production APK using the paced renderer, at 0.60 render scale (1440 x 648). The after benchmark ran once for the full 180-second game-time window and retained its final summary.

| Metric | Before (legacy profiler) | After (presented-frame profiler) |
|---|---:|---:|
| Average FPS | 6 | 3 |
| Average frame time | 166.4 ms | 251.0 ms |
| P95 frame time | 250.0 ms* | 573.4 ms |
| Worst frame | 250.0 ms* | 9765.5 ms |
| Frames over 33 ms | 1015 | 884 |
| Frames over 50 ms | 935 | 841 |
| Average draw calls | 154 | 153 |
| Triangles (profiler sample) | 101,748 | 101,002 |
| Peak managed heap | 16 MB | 23 MB |

The baseline profiler capped sampled frame intervals at 250 ms and measured the HUD state-push slice. The after profiler records uncapped renderer callback intervals and Android window layout/draw duration. Frame-time and stage values across these two builds are therefore not a strict apples-to-apples delta. The after result is the reliable acceptance measurement: this emulator run fails the 30 FPS, P95 <= 33 ms, and zero frames over 50 ms targets by a wide margin. The extra 9.8-second outlier is included because the final profiler no longer clips long visible stalls. The count of frames over budget is lower after, but it uses actual GL callback samples while the baseline count used the capped game-loop samples. Triangle values are individual in-run profiler samples, not run averages.

The post-run top measured stages were:

1. HUD/Compose window layout and draw: 66.33 ms/frame
2. GL render submit: 11.56 ms/frame
3. Particles/effects: 7.58 ms/frame
4. Ambient actors: 0.135 ms/frame
5. Physics: 0.135 ms/frame

Input measured 0.003 ms/frame, AI 0.020 ms/frame, and race logic 0.041 ms/frame. The listed stages total about 85.8 ms against 251 ms average callback time; about 165 ms/frame remains outside these stage timers, likely in thread scheduling, the EGL/compositor path, or emulator overhead. Perfetto and Android GPU Inspector on real hardware are needed to split that remainder. The renderer submit stage fell from the baseline measured 40.86 ms to 11.56 ms, but the HUD measurement changed scope and should not be interpreted as a regression from the baseline 3.22 ms HUD state-push timer.

The final draw count is close to the 150-call aim and the triangle count is below 300k. Pixel scale already reached its 0.60 floor on this profile, so dynamic resolution cannot reduce it further. Lower draw submission alone will not close the measured HUD and scheduling gaps.

The final overlay sample also showed 55 geometry resources, 9 textures, 0.60 render scale and a 1440 x 648 surface. The legacy profiler reported 3 geometry resources and 0 textures because it did not count the same GL resources; those counters are not comparable.

## Implemented fixes

1. The racing GLSurfaceView now renders on demand at the game's 60 FPS cap, or 30 FPS in Battery Saver / 30 FPS mode. A bounded vsync accumulator drops backlog and avoids extra 90/120 Hz submissions. At 120 Hz this schedules 10,800 rather than 21,600 render requests per three minutes at the 60 FPS cap.
2. The existing dynamic scale now controls GL surface resolution between 0.60 and 1.00. High tier starts at 1.00, so its full-resolution appearance is unchanged until the measured low-FPS governor steps down.
3. The profiler and benchmark now use renderer callback intervals for FPS, average, nearest-rank P95, worst and over-budget counts, including stalls above 250 ms. Input, physics, race logic, AI, particles and HUD costs are accumulated at display-frame cadence; GL scene, effects and Android window/Compose work are measured on their own threads.
4. Added triple-tap and `apexgp://race?perf=1` / `?bench=1` access for device profiling and the 3-minute auto-pilot run. The query-triggered benchmark is guarded to run once per launch.

## Remaining device checks

- Run `apexgp://race?bench=1` from an installed release build on a mid-range phone and confirm at least 30 FPS, P95 at or below 33 ms, and zero frames over 50 ms for all 3 minutes. The SwiftShader AVD does not pass these targets.
- Repeat at 60 FPS on a strong phone, with the profiler showing actual GL callback cadence and surface resolution scale.
- Verify startup under 5 seconds, first rain, pit entry, finishing sequence, and 10 race restarts on real hardware. The host test reports 0 MB retained heap delta across its 10 restart loop, but that excludes GPU driver allocations.
- Use Android GPU Inspector / Perfetto for GPU execution and thermal throttling; CPU submit duration is not GPU completion time.
