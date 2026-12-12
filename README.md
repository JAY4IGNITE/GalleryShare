# GallerySync / GalleryShare

An offline-first, lossless, cross-device file-sharing ecosystem for **Windows desktops**, **native Android (Kotlin / Jetpack Compose)**, and **Web PWA browsers**, with optional Cloudflare Tunnel remote access.

## Key Capabilities

- **100% Lossless Byte-for-Byte Transfers**: Every photo, video, PDF, Office document, archive, or binary file transfers unmodified without resizing, JPEG recompression, or transcoding.
- **End-to-End SHA-256 Verification & Resume**: Configurable `1 MB` / `2 MB` / `4 MB` chunks verified per-chunk and on full reassembly before atomic promotion into category folders (`Images/`, `Videos/`, `PDFs/`, `Documents/`, `Audio/`, `Archives/`, `Other/`). Web browsers on plain HTTP LAN automatically use `static/sha256.js` when `crypto.subtle` is restricted.
- **Three Independent Operating Modes**:
  - **Mode A (`offline_direct`)**: Hotspot / Wi-Fi Direct local sharing with zero internet dependency. Cloudflare Tunnel is disabled and blocked at the API level while offline mode is active.
  - **Mode B (`local_network`)**: Same-Wi-Fi transfers with mDNS/DNS-SD discovery (`_gallerysync._tcp.local.` on UDP `5353`), `GSYNC1` AES-256-GCM TCP (`8766`), and chunked HTTP/WebSocket (`8765`).
  - **Mode C (`remote_tunnel`)**: Optional encrypted Cloudflare Quick Tunnel (`cloudflared`) requiring a PIN or paired device token.
- **Device Ecosystem & Security**: QR device pairing with 6-digit visual confirmation, instant device revocation, default-safe incoming approval (`pending_approval`), sliding-window auth rate limiting (`429`), trusted-proxy validation, and manual clipboard sync.
- **Native Android App (`android/`)**: Material 3 Jetpack Compose client with Share Sheet intake, foreground transfer service, NSD discovery, TCP/HTTP dual transport, and Downloads saving.
- **Windows Tray App (`desktop_app.py`)**: System tray menu for dashboard access, saved folder launch, connection-mode switching, pending approval counter, and Windows startup toggle, packageable into `dist\GalleryMobile.exe`.

## Quick Start

1. Double-click `start.bat` (or run `.\start.ps1` in PowerShell), or launch `dist\GalleryMobile.exe`.
2. Open `http://127.0.0.1:8765` on your laptop to choose your **Connection Mode**, **Save Folder**, and optional **Upload PIN**.
3. Connect from Android via the **Native App** (scan **Pair Native App QR**) or open the browser QR URL directly on your phone.

## Build & Test Commands

- **Backend & Protocol Tests**:
  ```powershell
  .\.venv\Scripts\python.exe -m pytest tests\ -v
  ```
- **Windows Executable (`dist\GalleryMobile.exe`)**:
  ```powershell
  .\build-exe.ps1
  ```
- **Windows Firewall Rules (Admin PowerShell)**:
  ```powershell
  .\allow-firewall.ps1
  ```
- **Native Android Unit Tests & Debug APK**:
  ```powershell
  $env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
  Push-Location android
  gradle testDebugUnitTest assembleDebug --no-daemon
  Pop-Location
  ```

## Documentation

- [Architecture Overview](docs/ARCHITECTURE.md)
- [Transfer Protocol (`GSYNC1` & HTTP)](docs/TRANSFER_PROTOCOL.md)
- [Offline Networking & Discovery](docs/OFFLINE_NETWORKING.md)
- [Android Setup & Build](docs/ANDROID_SETUP.md)
- [Windows Setup & Build](docs/WINDOWS_SETUP.md)
- [Security & Privacy Model](docs/SECURITY.md)
- [Testing Guide](docs/TESTING.md)
- [Deployment Guide](docs/DEPLOYMENT.md)
- [Troubleshooting](docs/TROUBLESHOOTING.md)
