# Cross-Platform Transfer Protocol (`GSYNC1` & HTTP Chunked API)

GallerySync uses a shared versioned transfer model across its binary TCP transport (`GSYNC1`, default port `8766`) and HTTP chunked REST API (`DEFAULT_PORT = 8765`). Both transports share the exact same `TransferManager` state machine, chunk verification, and atomic finalization pipeline.

## 1. Binary TCP Framing (`GSYNC1`)

Every TCP message uses a fixed 9-byte header followed by the payload:

| Offset | Size | Field | Encoding |
|---|---|---|---|
| `0` | 6 bytes | Magic | ASCII `"GSYNC1"` |
| `6` | 1 byte | `msg_type` | Unsigned uint8 |
| `7` | 4 bytes | `payload_len` | Big-endian uint32 |
| `11` | `payload_len` | Payload | UTF-8 JSON or binary chunk |

### Message Types

| Code | Constant | Direction | Payload |
|---|---|---|---|
| `1` | `MSG_HELLO` | Client -> Server | `{ device_id, device_name, protocol_version, nonce, encrypt }` |
| `2` | `MSG_HELLO_ACK` | Server -> Client | `{ device_id, device_name, protocol_version, nonce, encrypt }` |
| `3` | `MSG_AUTH` | Client -> Server | `{ token, pin }` |
| `4` | `MSG_AUTH_OK` | Server -> Client | `{ authenticated: true, device_id }` |
| `5` | `MSG_TRANSFER_OFFER` | Client -> Server | `{ filename, original_size, expected_sha256, chunk_size, ... }` |
| `6` | `MSG_TRANSFER_ACCEPT` | Server -> Client | `{ transfer_id, status, chunk_size, total_chunks, missing_chunks, ... }` |
| `7` | `MSG_CHUNK_DATA` | Client -> Server | Compact binary frame: `[2B tid_len][tid UTF-8][4B chunk_index BE][64B chunk_sha256 ASCII][raw chunk bytes]` |
| `8` | `MSG_CHUNK_ACK` | Server -> Client | `{ transfer_id, chunk_index, bytes_received, completed_count, total_chunks }` |
| `9` | `MSG_FINALIZE` | Client -> Server | `{ transfer_id }` |
| `10` | `MSG_COMPLETE` | Server -> Client | `{ transfer_id, status: "completed", verified_sha256, bytes, saved_path }` |
| `11` | `MSG_CANCEL` | Client -> Server | `{ transfer_id }` |
| `12` | `MSG_RESUME_QUERY` | Client -> Server | `{ transfer_id }` |
| `255` | `MSG_ERROR` | Server -> Client | `{ code, message }` |

### Session Encryption

After `HELLO` / `HELLO_ACK` exchange (16-byte random client & server nonces) and `AUTH` verification against the paired device token or configured PIN:
1. Both sides derive a 256-bit key via `PBKDF2-HMAC-SHA256` (`10,000` iterations, salt `client_nonce + server_nonce`).
2. Subsequent frames are wrapped as: `[4B outer_len BE][12B AES-GCM nonce][ciphertext + 16B GCM tag]`.

## 2. HTTP Chunked Transfer Endpoints

Used by the Web PWA (with `static/sha256.js`), Android fallback, and remote Cloudflare Tunnel sessions:

1. **Initialize / Resume**: `POST /api/transfers`
   - Body: `{ filename, original_size, expected_sha256, chunk_size?, mime_type?, relative_subdir?, mtime_ms?, transfer_id?, source_device_id?, source_device_name? }`
   - Returns manifest with `transfer_id`, `status` (`pending_approval` or `active`), `chunk_size` (`1 MB`, `2 MB`, or `4 MB`), `total_chunks`, `completed_chunks`, and `missing_chunks`.
2. **Upload Chunk**: `PUT /api/transfers/{transfer_id}/chunks/{chunk_index}`
   - Optional Header: `X-Chunk-SHA256: <64-char hex>` (verified byte-for-byte before saving chunk `.part` file).
   - Rejects with HTTP `409` if transfer is `pending_approval` or not active, or HTTP `400`/`422` on chunk length or hash mismatch.
3. **Inspect / Resume Manifest**: `GET /api/transfers/{transfer_id}`
   - Returns current `completed_chunks`, `missing_chunks`, and status across app restarts.
4. **Finalize & Atomic Verify**: `POST /api/transfers/{transfer_id}/finalize`
   - Verifies all chunks exist, streams them sequentially into a temporary destination file, computes the full destination SHA-256 and byte count, verifies exact equality against `expected_sha256` and `original_size`, renames atomically into the target category folder, and returns `{ status: "completed", verified_sha256, filename, saved_path, bytes }`.
5. **Controls**: `POST /api/transfers/{transfer_id}/{pause|resume|cancel|approve|reject}`.
6. **Live Events**: `WS /ws/transfers` emits `{"event": "snapshot", "transfers": [...]}` on connect and real-time transfer progress/status updates.
