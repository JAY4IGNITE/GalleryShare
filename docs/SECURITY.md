# Security & Privacy Model

## Device Trust & Authentication

- **QR Pairing**: Host calls `POST /api/devices/pair/start` to create a short-lived challenge (`pair_id`, `pair_secret`, 6-digit visual `confirm_code`). Scanning device submits `POST /api/devices/pair/claim` with its unique `device_id`, then waits until the host explicitly approves (`POST /api/devices/pair/{id}/confirm`) before receiving an HMAC-SHA256 signed expiring `device_token`.
- **Same-Wi-Fi != Trusted**: Devices merely sharing a Wi-Fi subnet do not receive automatic approval. Newly paired devices default to `auto_accept = False`; incoming transfers pause at `pending_approval` until accepted by the receiver (`Accept`/`Reject`). Auto-accept can be toggled per trusted device on localhost.
- **Instant Revocation**: Revoking a device (`POST /api/devices/{device_id}/revoke`) marks `revoked = True` and increments `token_version` in `.devices.json`, invalidating previously issued bearer tokens immediately.
- **PIN & Cookie Sessions**: Legacy browser authentication (`X-Auth-Pin` / HttpOnly `gallery_auth` cookie) remains supported and required for remote tunnels and remote non-trusted requests.

## Abuse Prevention & Input Safety

- **Authentication Rate Limiting**: `SlidingWindowRateLimiter` blocks IPs exceeding 15 failed authentication/pairing attempts per 60 seconds with HTTP `429`.
- **Proxy Spoofing Protection**: `X-Forwarded-For` / `Forwarded` headers do not grant localhost privileges (`is_local_request_with_proxies`) unless the remote socket IP matches explicitly configured `trusted_proxies`. Administrative endpoints (`POST /api/config`, `/api/open-folder`, `/api/tunnel/*`, device confirm/revoke, transfer approve/reject) are strictly restricted to localhost.
- **Path Traversal & Sanitization**: Filenames and optional relative subdirectories pass through `sanitize_filename` and `sanitize_relative_subdir`, stripping directory components (`..`), reserved characters, and path escape attempts.
- **Quota & Disk Checks**: Batch size (`max_batch_files`), per-file size (`max_file_size_mb`), and available disk space are verified before committing files.
- **No Plaintext Secret Logging**: Access PINs, pairing secrets, and device tokens are excluded from response logs and mDNS TXT advertisements.
