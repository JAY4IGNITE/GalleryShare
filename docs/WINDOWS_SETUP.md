# Windows Desktop & Tray Setup Guide

GallerySync runs either directly from the Python virtual environment or as a standalone PyInstaller executable (`dist/GalleryMobile.exe`) with system-tray integration (`desktop_app.py`).

## Quick Start (Scripts)

- Double-click `start.bat` or run `.\start.ps1` in PowerShell.
- This creates `.venv` if missing, installs `requirements.txt`, launches `server.py`, opens `http://127.0.0.1:8765`, and prints the CLI QR code.

## System Tray Application (`desktop_app.py`)

Features built into the tray menu:
- **Open Dashboard**: Launches `http://127.0.0.1:8765`.
- **Open Saved Folder**: Opens the active `save_dir` in Windows Explorer.
- **Pending Approvals**: Live count of transfers awaiting receiver acceptance.
- **Connection Mode**: Switch directly between `offline_direct`, `local_network`, and `remote_tunnel`.
- **Launch at Windows Sign-in**: Toggles `HKCU\Software\Microsoft\Windows\CurrentVersion\Run\GallerySync`.

## Building Standalone `.exe`

```powershell
.\build-exe.ps1
```

Outputs `dist\GalleryMobile.exe`. Note that PyInstaller hidden imports for `zeroconf`, `ifaddr`, `cryptography`, and `websockets` are included automatically in `build-exe.ps1`.

## Firewall Configuration

Run PowerShell as **Administrator** and execute:

```powershell
.\allow-firewall.ps1
```

This adds inbound Private-network allow rules for:
- TCP `8765` (HTTP API, Web Dashboard, WebSockets)
- TCP `8766` (Binary `GSYNC1` AES-GCM TCP Transfer)
- UDP `5353` (mDNS/DNS-SD discovery)
