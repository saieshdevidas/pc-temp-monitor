# PC Temp Monitor

Monitor real-time Windows PC CPU, GPU, hotspot, VRAM, power draw, and RAM usage from your Android phone over local Wi-Fi.

## Download Windows PC Agent
1. Go to [**Releases**](https://github.com/saieshdevidas/pc-temp-monitor/releases) and download **`PcTempAgent.exe`**.
2. Run `PcTempAgent.exe` as Administrator (required for hardware temperature sensors via `LibreHardwareMonitorLib`).
3. Ensure your Windows PC and Android phone are on the **same Wi-Fi network**.
4. Open the Android app and tap **Scan QR** to pair.

## Features
- **Windows Agent (`pc-agent/`):** Self-contained .NET 8 tray app with `LibreHardwareMonitorLib`, WebSocket + REST server (port `8765`), QR code pairing, and optional elevated auto-start.
- **Android App (`android-app/`):** Material 3 Expressive Jetpack Compose dashboard, 60-second thermal curve chart, and silent ongoing foreground notification with **Disconnect** action and thermal alerts.

## Privacy & Security
- Strictly local Wi-Fi pairing in the commercial build (no cloud relay or account required).
- Token-authenticated WebSocket with rate limiting.
