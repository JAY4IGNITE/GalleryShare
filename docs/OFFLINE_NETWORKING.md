# Offline Networking & Device Discovery

GallerySync supports three explicit connection modes controlled from both the desktop tray/web UI and `/api/connection/mode`:

## Operating Modes

1. **Mode A — `offline_direct` (No Internet / No Router Required)**
   - **Priority 1: Wi-Fi Hotspot**: Enable Mobile Hotspot on Windows (`Settings -> Network & internet -> Mobile hotspot`, typically subnet `192.168.137.x`) or Portable Hotspot on Android, connect the peer device, and scan the QR code or tap the discovered mDNS peer.
   - **Priority 2: Wi-Fi Direct (`WifiP2pManager` on Android)**: Android discovers compatible Wi-Fi P2P peers (`NetworkDiscoveryManager`). Interoperability between Android Wi-Fi Direct and Windows adapter/driver stacks varies by Wi-Fi chipset and driver; when direct P2P group formation is unavailable or unstable across OS stacks, use Hotspot mode as the primary fallback.
   - **Isolation Guarantee**: While `connection_mode == "offline_direct"`, any active Cloudflare Tunnel is stopped and `POST /api/tunnel/start` returns HTTP `400`. Local transfers never silently fall back to internet relays.

2. **Mode B — `local_network` (Same Wi-Fi LAN, Internet Optional)**
   - Both devices sit on the same private Wi-Fi subnet (`192.168.x.x`, `10.x.x.x`, `172.16-31.x.x`).
   - Discovery runs via mDNS/DNS-SD (`_gallerysync._tcp.local.` on UDP port `5353`) advertising device ID, display name, platform, protocol version, HTTP port (`8765`), TCP port (`8766`), and capability flags (`http,tcp,chunks,sha256`). Authentication secrets are never broadcast.
   - Transfers run directly over encrypted `GSYNC1` TCP (`8766`) or chunked HTTP (`8765`).

3. **Mode C — `remote_tunnel` (Cross-Network Cloudflare Tunnel)**
   - Launches `cloudflared tunnel --url http://127.0.0.1:8765` on explicit user request (`Go Live`), requiring a non-empty Access PIN first.

## USB & Bluetooth Notes

- **Bluetooth**: Intended only for future low-bandwidth pairing/discovery assistance where supported; never used as a bulk transfer transport because throughput is far below Wi-Fi/TCP.
- **USB**: `gallery_sync/network.py` detects connected ADB interfaces when `adb.exe` is present for diagnostics (`detect_connectivity_capabilities`). Automated USB tethering/reverse-tunneling is not claimed automatically; users with USB cables can use USB tethering (creating a local `192.168.x.x` link) or `adb reverse tcp:8765 tcp:8765` + `adb reverse tcp:8766 tcp:8766`.

## Windows Firewall Ports

Run `.\allow-firewall.ps1` as Administrator to permit Private-network inbound traffic on:
- **TCP `8765`**: HTTP / Web Dashboard / WebSocket `/ws/transfers` / Chunked HTTP API
- **TCP `8766`**: Binary `GSYNC1` AES-256-GCM TCP Transfer Server
- **UDP `5353`**: mDNS/DNS-SD peer advertisement & discovery
