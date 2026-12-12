# Testing Strategy & Verification

## Backend & Protocol Tests (`pytest`)

Run the full automated suite:

```powershell
.\.venv\Scripts\python.exe -m pytest tests\ -v
```

Coverage spans two test files:
- `tests/test_server.py`: Legacy single-request binary upload/deduplication, filename collision renaming, localhost-only config protection, QR SVG XML output, exact size-mismatch rejection, spoofed proxy header blocking, tunnel PIN enforcement, PWA asset serving (`manifest.webmanifest`, `sw.js`), batch/file limit enforcement, bidirectional `Outbox` staging/downloading, and category subfolder sorting (`Images/`, `Videos/`, `PDFs/`, `Documents/`).
- `tests/test_ecosystem.py`:
  - `test_chunked_transfer_integrity_and_out_of_order_chunks`: Binary files containing null bytes uploaded out-of-order and finalized with full SHA-256 verification.
  - `test_corrupted_chunk_and_full_hash_mismatch_rejected`: Bit-flipped chunk SHA-256 rejection and finalized full-file SHA-256 mismatch protection (ensuring corrupt files never finalize).
  - `test_zero_byte_file_and_resume_across_restart`: 0-byte lossless upload and interrupted multi-chunk upload resuming cleanly across fresh `create_app()` instantiation.
  - `test_qr_pairing_approval_and_device_revocation`: End-to-end QR pairing claim, 6-digit approval, pending transfer approval gate, and instant device token revocation.
  - `test_offline_direct_mode_rate_limit_clipboard_and_ws`: Offline mode isolation blocking tunnel startup, manual clipboard CRUD, `/ws/transfers` WebSocket snapshot, and 15-attempt brute-force auth rate limiter (`429`).
  - `test_tcp_gsync1_encrypted_transfer`: Live `GSYNC1` TCP socket connection with AES-256-GCM encryption uploading binary PDF payloads to `PDFs/`.
  - `test_health_connection_capabilities_and_frontend_assets`: Health, connection capabilities, device self identity, and pure-JS `static/sha256.js` serving.
  - `test_mdns_lifecycle_and_desktop_helpers`: `MdnsDiscoveryService` start/stop, stale peer cleanup, and `desktop_app` tray helpers.

## Android Unit Tests & Build Verification

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
Push-Location android
gradle testDebugUnitTest assembleDebug --no-daemon
Pop-Location
```

`ProtocolAndIntegrityTest` validates `GSYNC1` frame encoding/decoding, compact binary `MSG_CHUNK_DATA` layout, streaming SHA-256 hashing, and AES-256-GCM round-trip encryption/decryption on JVM.

## Real-Device Hardware Matrix (Manual)

Because physical hardware radios differ across chipsets/routers, verify on physical devices before distribution:
1. Windows Hotspot (`192.168.137.1`) <-> Android App (no internet) with multi-MB MP4/PDF SHA-256 verification.
2. Same Wi-Fi LAN with mDNS auto-discovery + Chrome Web Share Target.
3. Interrupted transfer recovery (toggle airplane mode mid-transfer, reconnect, resume).
4. Optional Cloudflare Tunnel remote upload & Outbox download with PIN enabled.
