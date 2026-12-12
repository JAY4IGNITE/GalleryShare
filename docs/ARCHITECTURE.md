# GallerySync / GalleryShare Architecture

GallerySync is an offline-first, lossless cross-device file-sharing ecosystem across Windows desktops, native Android devices, and modern browsers.

## Design Principles

1. **Byte-for-byte original preservation**: Files are processed strictly as raw binary streams. No image resizing, JPEG/PNG recompression, HEIC conversion, video transcoding, or PDF/office reconstruction is ever performed.
2. **End-to-end SHA-256 verification**: Both chunk payloads and reassembled destination files are verified against sender-computed SHA-256 hashes before atomic promotion from temporary chunk storage.
3. **Offline-first mode isolation**: Three explicit operating modes (`offline_direct`, `local_network`, `remote_tunnel`). Selecting `offline_direct` disables Cloudflare Tunnel startup at the backend and never silently relays over the internet.
4. **Backward compatibility**: All legacy browser upload endpoints (`/api/upload`, `/api/outbox`, `/api/info`, `/api/config`, `/api/qr.svg`, `/api/tunnel/*`) remain operational alongside the v2 chunked transfer, TCP, mDNS, and device-trust APIs.

## High-Level System Layout

```
+-----------------------------+        LAN / Hotspot / Wi-Fi Direct        +-----------------------------+
|   Native Android App        | <========================================> |   Windows Desktop & Server  |
|   (Kotlin / Compose M3)     |   TCP GSYNC1 Binary + AES-256-GCM (8766)   |   FastAPI + Uvicorn (8765)  |
|                             |   HTTP Chunked API + WebSocket (8765)      |   PyInstaller Tray App      |
|   - ChunkTransferEngine     |   mDNS _gallerysync._tcp.local. (UDP 5353) |   mDNS + Pairing + Outbox   |
|   - NetworkDiscoveryManager |                                            |   Optional Cloudflare Tunnel|
+-----------------------------+                                            +-----------------------------+
                                                   ^
                                                   | HTTPS (Optional Tunnel) / HTTP LAN
                                                   v
                                    +-----------------------------+
                                    |   Browser / PWA Client      |
                                    |   static/index.html +       |
                                    |   sha256.js + sw.js         |
                                    +-----------------------------+
```

## Backend Module Structure (`gallery_sync/`)

- `config.py`: Persistent `config.json` settings (`save_dir`, `port`, `tcp_port`, `device_id`, `device_name`, `connection_mode`, `chunk_size_mb`, `auto_accept_trusted`, `max_batch_files`, `max_file_size_mb`, `trusted_proxies`).
- `storage.py`: Filename & relative-path sanitization, category folder mapping (`Images/`, `Videos/`, `PDFs/`, `Documents/`, `Audio/`, `Archives/`, `Other/`), disk-space validation, atomic file naming, `.sync_index.json` deduplication, `Outbox/` bidirectional queue, and orphaned temp-file cleanup.
- `network.py`: Network interface enumeration (`get_lan_ipv4_addresses`), `TunnelManager` (`cloudflared` quick tunnels), interface capability inspection (`detect_connectivity_capabilities` for Windows Mobile Hotspot `192.168.137.*`, Wi-Fi adapters, ADB/USB), and `ConnectionManager`.
- `transfer/`:
  - `integrity.py`: Streaming file and chunk SHA-256 calculation/verification.
  - `manifest.py`: Persistent JSON manifests under `<save_dir>/.transfers/<transfer_id>/manifest.json`.
  - `chunks.py`: Chunk bitmap/set tracking and streamed atomic assembly into temporary files prior to finalization.
  - `protocol.py`: `GSYNC1` binary wire frame codec and PBKDF2-HMAC-SHA256 / AES-256-GCM transport helpers.
  - `manager.py`: Resumable lifecycle state machine (`pending_approval`, `active`, `paused`, `verifying`, `completed`, `cancelled`, `rejected`) and WebSocket event broadcast.
  - `tcp_transport.py`: Asyncio TCP server (`DEFAULT_TCP_PORT = 8766`) and client for binary chunk streaming.
- `discovery/`:
  - `registry.py`: Trusted device persistence (`.devices.json`) and instant `token_version` revocation.
  - `pairing.py`: Short-lived QR pairing challenges (`gallerysync://pair?data=...`) with 6-digit visual confirmation codes.
  - `mdns.py`: `zeroconf` `_gallerysync._tcp.local.` advertisement and peer browsing with stale cleanup.
- `security/`:
  - `tokens.py`: HMAC-SHA256 signed expiring device session tokens.
  - `rate_limit.py`: Sliding-window authentication throttling (`429` after 15 failed attempts in 60s).
  - `authentication.py`: Trusted-proxy-aware locality checks and PIN session validation.
- `services/clipboard_service.py`: Explicit manual text/URL snippet sharing backed by `.clipboard.json`.
- `api/`: Modular FastAPI routers for transfers (`transfers.py`), devices (`devices.py`), and health/connection/clipboard (`ecosystem.py`), mounted in `app.py`.

## Android Modules (`android/app/src/main/java/com/galleryshare/app/`)

- `model/Models.kt`: Transfer states, device records, connection modes, and settings models.
- `core/transfer/`: `Protocol.kt` (`GSYNC1` framing, streaming SHA-256, AES-256-GCM) and `ChunkTransferEngine.kt` (TCP primary + HTTP chunked fallback).
- `core/network/HttpSyncClient.kt`: REST client for pairing, chunked transfers, outbox, and clipboard.
- `core/discovery/NetworkDiscoveryManager.kt`: Android `NsdManager` `_gallerysync._tcp.` discovery, `WifiP2pManager` Wi-Fi Direct peer checks, and hotspot detection.
- `core/storage/LocalFileStore.kt`: ContentResolver metadata inspection and `MediaStore`/`Documents/GallerySync` Downloads saving without recompression.
- `core/security/SecurityStore.kt`: Persistent paired-host tokens, device identity, and settings.
- `service/TransferForegroundService.kt`: Android 14+ `dataSync` foreground service notification for active transfers.
- `ui/`: Jetpack Compose Material 3 dashboard, send/receive sheets, nearby/paired devices, transfer manager, file browser, and settings screens backed by `MainViewModel.kt`.
