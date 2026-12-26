# PC Temp Monitor

Monitor real-time Windows PC CPU, GPU, hotspot, VRAM, power draw, fan RPMs, and RAM usage from your Android phone—over **local Wi-Fi** or **anywhere in the world** via optional one-click **Cloudflare Quick Tunnel**.

## Download Windows PC Agent
1. Go to [**Releases**](https://github.com/saieshdevidas/pc-temp-monitor/releases) and download **`PcTempAgent.exe`**.
2. Run `PcTempAgent.exe` as Administrator (required for hardware temperature sensors via `LibreHardwareMonitorLib`).
3. **Choose connection mode on first launch:**
   - **Local Wi-Fi (default, no extra download):** Keep phone & PC on the same Wi-Fi network.
   - **Temporary Remote Access (free, 4G/5G anywhere):** Click **Yes** when prompted to automatically download official Cloudflare Tunnel (`cloudflared.exe`, ~35 MB) into `%AppData%\PcTempAgent\cloudflared.exe`. Generates an encrypted temporary `wss://<random>.trycloudflare.com` link with zero account or router setup. *(Note: the temporary URL resets when your PC restarts—just re-scan the QR code.)*
4. Click **Pair QR** in the PC agent window and tap **Scan QR** in the Android app.

## Features
- **Windows Agent (`pc-agent/`):** Self-contained .NET 8 dual-dial cockpit tray app with `LibreHardwareMonitorLib`, WebSocket + REST server (port `8765`), one-click Cloudflare Quick Tunnel installer, QR code pairing, and optional elevated auto-start.
- **Android App (`android-app/`):** Anodized graphite/alabaster Jetpack Compose dashboard, portrait QR scanner, live 60-second thermal curve, full-screen Settings (theme toggle + customizable notification stats + thermal alerts), and silent ongoing foreground notification.

## Privacy & Security
- Token-authenticated WebSocket (`Authorization: Bearer <token>`) with rate limiting and TLS (`wss://`) when remote tunneling is enabled.
- Commercial builds only accept `*.trycloudflare.com` temporary tunnel URLs (no third-party account or personal relay required).
- Zero telemetry stored on any server.

## Changelog
- **v1.4.0:** One-click first-run **Cloudflare Quick Tunnel** installer (`cloudflared.exe` downloaded to `%AppData%\PcTempAgent\`) with clear setup instructions; commercial Android app now supports temporary `*.trycloudflare.com` worldwide remote links; portrait QR scanner; full-screen Settings with live theme toggle & customizable notification stats.
- **v1.3.0:** Dual-dial GPU/CPU cockpit PC agent UI, redesigned Android UI with 3-layer design tokens, tabular numerals, and direct-labeled thermal chart.
- **v1.2.2:** Added Fan RPM sensors, security hardening, and elevated auto-start.
