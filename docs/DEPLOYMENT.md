# Deployment & Distribution

## 1. Local Python Deployment

```powershell
python -m venv .venv
.\.venv\Scripts\pip install -r requirements.txt
.\.venv\Scripts\python.exe server.py
```

Optional flags:
- `--dir "D:\GalleryBackup"` sets initial destination folder.
- `--port 8765` overrides the HTTP/Web port.

## 2. Windows Standalone Executable

```powershell
.\build-exe.ps1
```

Distribute `dist\GalleryMobile.exe`. No Python installation is required on target Windows machines. Open firewall ports with `.\allow-firewall.ps1` if peer devices cannot connect.

## 3. Android APK Packaging

- Debug APK: `android/app/build/outputs/apk/debug/app-debug.apk` (`gradle assembleDebug`).
- Release APK: Configure external release keystore outside Git and run `gradle assembleRelease`.

## 4. Remote HTTPS Tunnel (Optional Mode C)

1. Install `cloudflared`: `winget install Cloudflare.cloudflared`.
2. Switch connection mode to `local_network` or `remote_tunnel` (tunnels remain locked in `offline_direct`).
3. Configure a strong Upload PIN in **Destination & security**.
4. Click **Go Live** on the laptop dashboard (`POST /api/tunnel/start`) to expose an encrypted HTTPS `*.trycloudflare.com` URL protected by rate-limited PIN and/or paired device tokens.
