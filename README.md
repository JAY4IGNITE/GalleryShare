# Mobile Gallery Sync (GalleryShare)

A local Wi-Fi and live-tunnel photo/video sync app that sends full-quality media from your phone directly into a chosen fixed folder on your Windows laptop.

## Quick Start

1. Double-click `start.bat` (or run `.\start.ps1` in PowerShell), or run the built Windows tray app `dist\GalleryMobile.exe`.
2. Your browser will open `http://127.0.0.1:8765` showing the **Laptop Setup** dashboard.
3. Set your **Fixed Laptop Path** (defaults to `SavedPhotos` inside this folder, or any path you choose) and click **Save Folder Path**.
4. Make sure your Android phone and laptop are on the **same Wi-Fi network** (or use **Go Live** with `cloudflared` + an Upload PIN), then scan the QR code on your phone.
5. On your phone, tap **Select Photos & Videos** (or **Browse Original Files (No OS Conversion)** for RAW/HEIC/HDR media), pick items from your gallery, and they stream directly into your fixed laptop folder.

## Features

- **100% lossless transfers**: Raw binary streaming with zero compression/resizing and `X-File-Size` byte-count verification.
- **Fixed destination path**: Files go straight to your configured folder (`config.json`, UI, or `--dir`), with optional `YYYY-MM` date subfolders.
- **Duplicate protection**: Re-selecting photos you already transferred skips exact SHA-256 duplicates automatically.
- **No overwrites**: Different photos with the same filename are safely renamed (`IMG_001 (1).jpg`).
- **Preserves original timestamps**: Keeps the photo's modified date from your phone.
- **Live HTTPS Tunnel & Security**: Built-in **Go Live** Cloudflare Quick Tunnel support (`winget install Cloudflare.cloudflared`) requiring an Upload PIN and proxy-aware localhost checks (`is_local_request`).
- **Installable PWA + Android Share Target**: When served over HTTPS, install **GallerySync** from Chrome and share photos/videos straight from your phone's Gallery (`Share -> GallerySync`).
- **Windows Tray App (`.exe`)**: Run `desktop_app.py` or build a standalone `dist\GalleryMobile.exe` via `.\build-exe.ps1`.

## Build Windows `.exe` App

```powershell
.\build-exe.ps1
```

## Run Tests

```powershell
.\.venv\Scripts\python.exe -m pytest tests\test_server.py -v
```

## Custom Folder via Command Line

```powershell
.\.venv\Scripts\python.exe server.py --dir "D:\Photos\PhoneBackup"
```

## If Your Phone Cannot Connect on Wi-Fi

Windows Defender Firewall sometimes blocks incoming LAN connections on a new port. Run PowerShell as Administrator and execute:

```powershell
.\allow-firewall.ps1
```
