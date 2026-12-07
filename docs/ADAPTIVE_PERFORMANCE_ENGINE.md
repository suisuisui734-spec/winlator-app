# Stage 7 — Adaptive Performance Engine

## Safety model

The engine is read-only with respect to hardware controls. It never requests CPU/GPU frequency changes, voltage changes, root access, thermal bypass, or persistent CPU affinity. Android thermal management remains authoritative.

The engine creates a launch-time performance plan. A plan created while a game session is active is marked deferred. Runtime environment variables and Box64 presets must only be applied before guest launch or after a complete session shutdown/restart boundary.

## Hardware snapshot

- Android API and supported ABIs: `Build.VERSION.SDK_INT`, `Build.SUPPORTED_ABIS`.
- Logical CPU count: `Runtime.availableProcessors()`.
- Online CPU count: read-only `/sys/devices/system/cpu/online`, falling back to logical count.
- Heterogeneous core hints: read-only `cpu_capacity` where exposed. Missing/inaccessible sysfs data is reported as unknown/fallback; do not infer frequency or force affinity.
- RAM: `ActivityManager.MemoryInfo`.
- GPU: cached EGL vendor/renderer/version metadata. No GL context is created by the adaptive engine. Unknown GPU remains UNKNOWN.
- Thermal: `PowerManager.getCurrentThermalStatus()` on API 29+. Older APIs report unavailable/NONE. This is a thermal severity signal, not a die temperature reading.

## Profiles

| User profile | Box64 preset | Policy |
|---|---|---|
| PERFORMANCE | PERFORMANCE | Prefer responsiveness while thermal and RAM headroom permit |
| BALANCED | CONSERVATIVE | Conservative general-purpose settings |
| STABILITY | STABILITY | Compatibility-oriented settings |

Automatic safety downgrade:
- Thermal MODERATE: PERFORMANCE becomes BALANCED.
- Thermal SEVERE or higher: use STABILITY.
- Android low-memory or available RAM below 10%: use STABILITY.
- Available RAM below 20%: PERFORMANCE becomes BALANCED.

These are initial policy thresholds, not claims of optimality. Tune only from repeatable device measurements.

## Per-game configuration

Profiles are stored per container and game identity in SharedPreferences. The game key is hashed before being used as a preference key; the original executable path is not exposed in preference names. Existing container settings remain the fallback.

## Frame pacing

`FramePacingMonitor` uses a fixed ring buffer (default 240 intervals) and reports average FPS, average frame time, p95/p99 frame time and intervals longer than 33.33 ms. Hook it at the actual present/frame-completion point, not at input polling or arbitrary UI callbacks. The monitor does not itself change swap interval or present mode.

## Memory and resource telemetry

Use the existing `MemoryPressureManager.snapshot()` for PSS, available RAM, total RAM and low-memory state. Record snapshots at session start, periodic sampling, and session end. Avoid frequent PSS calls on the render thread.

## Temperature limitations

Android public APIs expose thermal severity on API 29+, not a universally reliable SoC temperature. Battery temperature is not equivalent to CPU/GPU temperature and must not be labeled as such. Log thermal status and report exact temperature only when a trustworthy supported sensor source exists.

## Benchmark protocol

Compare each profile with the same device, game, scene/replay, resolution, graphics backend, Wine/Box64 version, container configuration and cache state. Run cold-cache and warm-cache trials separately. Record:
- average FPS, frame-time median/p95/p99 and late-frame count;
- app PSS and system available RAM;
- thermal status at fixed intervals (and sensor temperature only if genuinely available);
- process CPU time / wall time where collected;
- startup-to-process and game-first-frame times separately;
- crash, hang, rendering correctness and run duration.

Use at least three repeated runs per condition and compare medians. Do not claim gains from CI-only tests; physical-device tests are required.
