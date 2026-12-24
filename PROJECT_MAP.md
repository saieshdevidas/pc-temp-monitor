# PROJECT_MAP — PC Temp Monitor App

Root: `c:\Users\devid\Desktop\PC Temp monitor app`

## Folders
- `pc-agent/` — Public Windows tray app (C# .NET 8, `LibreHardwareMonitorLib` 0.9.4, `QRCoder` 1.6.0, WebSocket + REST server, Task Scheduler auto-start).
- `android-app/` — Public + Personal Android app (Kotlin 2.0.21 + Jetpack Compose, flavors: `commercial` Play Store core, `personal` smart-home edition).
- `private-smart-home/` — Local-only gitignored module (hysteresis engine, dry-run unit tests, Atomberg Public API PC adapter, device config).
- `output/` — Gitignored build artifacts (`PcTempAgent.exe`, versioned + latest `*.apk`).

## Ports & Endpoints (`pc-agent`)
- Bound: `http://+:8765/` (requires Administrator elevation; fallback `http://127.0.0.1:8765/`)
  - `GET /health` — liveness check (no auth)
  - `GET /api/metrics?token=<t>` — latest JSON telemetry snapshot
  - `GET /api/qr` — pairing JSON payload (loopback-only)
  - `WS /ws?token=<t>` — pushes JSON telemetry every 2s

## Key Files
- `.gitignore`, `.antigravityignore`, `PROJECT_MAP.md`
- `pc-agent/`: `PcTempAgent.csproj`, `app.manifest`, `Program.cs`, `TelemetrySnapshot.cs`, `PairingConfig.cs`, `HardwareMonitorService.cs`, `TelemetryServer.cs`, `StartupHelper.cs`, `TrayForm.cs`
- `android-app/`: `settings.gradle.kts`, `build.gradle.kts`, `version.properties`, `scripts/bump-version.ps1`, `app/build.gradle.kts`, `app/src/main/...`, `app/src/commercial/...`, `app/src/personal/...`, `app/src/testPersonal/...`
- `private-smart-home/`: `smart_home_config.json`, `.env.example`, `hysteresis_engine.py`, `atomberg_adapter.py`, `test_hysteresis.py`
- `output/`: `PcTempAgent.exe`, `pc-monitor-commercial-v1.0.0.apk`, `pc-monitor-commercial-latest.apk`, `pc-monitor-personal-v1.0.0.apk`, `pc-monitor-personal-latest.apk`
