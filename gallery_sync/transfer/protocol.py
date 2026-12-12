"""Shared versioned binary protocol (GSYNC1) for cross-platform TCP transfers."""

from __future__ import annotations

import asyncio
import json
import struct
from typing import Any

PROTOCOL_MAGIC = b"GSYNC1"
PROTOCOL_VERSION = 1

# Frame format: 6-byte magic | uint8 version | uint8 msg_type | uint32 payload_len | payload
HEADER_STRUCT = struct.Struct(">6sBBI")
# Binary chunk prefix inside MSG_CHUNK_DATA: 36-byte utf8 transfer_id (padded) | uint32 chunk_index | 64-byte hex sha256 | raw bytes
CHUNK_META_STRUCT = struct.Struct(">36sI64s")

MSG_HELLO = 0x01
MSG_HELLO_ACK = 0x02
MSG_AUTH = 0x03
MSG_AUTH_OK = 0x04
MSG_TRANSFER_OFFER = 0x10
MSG_TRANSFER_ACCEPT = 0x11
MSG_MANIFEST_REQ = 0x12
MSG_MANIFEST_RES = 0x13
MSG_CHUNK_DATA = 0x20
MSG_CHUNK_ACK = 0x21
MSG_FINALIZE = 0x30
MSG_FINALIZE_ACK = 0x31
MSG_CANCEL = 0x40
MSG_CLIPBOARD = 0x50
MSG_ERROR = 0x7F

MAX_FRAME_PAYLOAD = 16 * 1024 * 1024  # 16 MiB safety cap (supports up to 4 MB chunks + overhead)


class ProtocolError(Exception):
    """Raised on malformed or unsupported wire frames."""

    def __init__(self, code: str, message: str) -> None:
        super().__init__(message)
        self.code = code
        self.message = message


def encode_json_frame(msg_type: int, payload: dict[str, Any]) -> bytes:
    """Encode a control JSON message into a GSYNC1 wire frame."""
    body = json.dumps(payload, separators=(",", ":")).encode("utf-8")
    return HEADER_STRUCT.pack(PROTOCOL_MAGIC, PROTOCOL_VERSION, msg_type, len(body)) + body


def encode_chunk_frame(transfer_id: str, chunk_index: int, chunk_sha256: str, data: bytes) -> bytes:
    """Encode a raw binary file chunk into a GSYNC1 wire frame without Base64 overhead."""
    tid_bytes = transfer_id.encode("ascii")[:36].ljust(36, b"\x00")
    sha_bytes = chunk_sha256.lower().encode("ascii")[:64].ljust(64, b"0")
    meta = CHUNK_META_STRUCT.pack(tid_bytes, chunk_index, sha_bytes)
    total_len = len(meta) + len(data)
    return HEADER_STRUCT.pack(PROTOCOL_MAGIC, PROTOCOL_VERSION, MSG_CHUNK_DATA, total_len) + meta + data


def decode_chunk_payload(payload: bytes) -> tuple[str, int, str, bytes]:
    """Decode a MSG_CHUNK_DATA payload into (transfer_id, chunk_index, chunk_sha256, raw_bytes)."""
    if len(payload) < CHUNK_META_STRUCT.size:
        raise ProtocolError("BAD_CHUNK_FRAME", "Chunk payload shorter than chunk metadata header")
    tid_bytes, chunk_index, sha_bytes = CHUNK_META_STRUCT.unpack_from(payload, 0)
    transfer_id = tid_bytes.rstrip(b"\x00").decode("ascii", errors="replace")
    chunk_sha256 = sha_bytes.decode("ascii", errors="replace")
    return transfer_id, chunk_index, chunk_sha256, payload[CHUNK_META_STRUCT.size :]


async def read_frame(reader: asyncio.StreamReader) -> tuple[int, bytes]:
    """Read one complete GSYNC1 frame from an asyncio StreamReader."""
    header = await reader.readexactly(HEADER_STRUCT.size)
    magic, version, msg_type, payload_len = HEADER_STRUCT.unpack(header)
    if magic != PROTOCOL_MAGIC:
        raise ProtocolError("BAD_MAGIC", "Invalid protocol header magic")
    if version != PROTOCOL_VERSION:
        raise ProtocolError("UNSUPPORTED_VERSION", f"Unsupported protocol version {version}")
    if payload_len > MAX_FRAME_PAYLOAD:
        raise ProtocolError("FRAME_TOO_LARGE", f"Frame payload {payload_len} exceeds limit")
    payload = await reader.readexactly(payload_len) if payload_len > 0 else b""
    return msg_type, payload


def decode_json_payload(payload: bytes) -> dict[str, Any]:
    """Parse JSON control payload."""
    try:
        parsed = json.loads(payload.decode("utf-8"))
        if not isinstance(parsed, dict):
            raise ProtocolError("BAD_JSON", "Control frame payload must be a JSON object")
        return parsed
    except (UnicodeDecodeError, json.JSONDecodeError) as exc:
        raise ProtocolError("BAD_JSON", f"Malformed control payload: {exc}") from exc
