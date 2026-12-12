# Troubleshooting Guide

## Phone Cannot Reach Laptop URL

1. **Check Wi-Fi Network**: Phone and PC must share the same LAN or PC Hotspot unless Remote Tunnel mode is intentionally enabled. Ensure guest/AP isolation is disabled on your router.
2. **Windows Firewall**: Run PowerShell as Administrator and execute `.\allow-firewall.ps1` to open TCP `8765`, TCP `8766`, and UDP `5353`.
3. **Select Right Network Interface**: If VPNs, WSL, Hyper-V, or VirtualBox adapters exist, use the **Network interface** dropdown on the Connect card to pick your Wi-Fi or Hotspot (`192.168.137.1`) IP.
4. **Port Already in Use (`WinError 10048`)**: An existing `GalleryMobile.exe` or Python server is already running on port `8765`. Check the system tray icon or stop the prior process.

## mDNS Discovery Does Not Show Peer

- Some corporate Wi-Fi routers drop UDP `5353` multicast. Fallback: scan the QR code or enter the laptop `http://<IP>:8765` URL directly in the Android app or browser.

## Wi-Fi Direct Issues Between Android and Windows

- Windows and Android Wi-Fi Direct group negotiation depends heavily on adapter driver support. Use **Windows Mobile Hotspot** (`Settings -> Network & internet -> Mobile hotspot`) or an Android portable hotspot as your reliable offline direct link.

## Go Live Tunnel Blocked or Fails

- **Disabled in Offline Direct mode**: Switch from `Offline Direct` to `Local Wi-Fi` or `Remote Tunnel` first.
- **PIN required**: Set an Upload PIN before starting a public tunnel.
- **Missing `cloudflared`**: Install with `winget install Cloudflare.cloudflared`.

## Transfer Paused or Interrupted

- Partial verified chunks remain stored inside `<save_dir>/.transfers/<transfer_id>/`. Re-open the connection and tap **Resume** (or re-send from Web/Android using the transfer ID) to upload only missing chunks.
