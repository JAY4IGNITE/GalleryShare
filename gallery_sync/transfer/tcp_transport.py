"""Asyncio TCP binary transport (GSYNC1) with optional AES-256-GCM frame encryption."""

from __future__ import annotations

import asyncio
from collections.abc import Callable
import hashlib
import os
import secrets
from typing import Any

from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from fastapi import HTTPException

from ..config import APP_VERSION, PROTOCOL_VERSION, AppConfig
from .manager import TransferManager
from .protocol import (
    MSG_AUTH,
    MSG_AUTH_OK,
    MSG_CANCEL,
    MSG_CHUNK_ACK,
    MSG_CHUNK_DATA,
    MSG_ERROR,
    MSG_FINALIZE,
    MSG_FINALIZE_ACK,
    MSG_HELLO,
    MSG_HELLO_ACK,
    MSG_MANIFEST_REQ,
    MSG_MANIFEST_RES,
    MSG_TRANSFER_ACCEPT,
    MSG_TRANSFER_OFFER,
    PROTOCOL_MAGIC,
    ProtocolError,
    decode_chunk_payload,
    decode_json_payload,
    encode_chunk_frame,
    encode_json_frame,
    read_frame,
)


def derive_session_key(shared_secret: str, client_nonce: bytes, server_nonce: bytes) -> bytes:
    """Derive a 32-byte AES-256 session key from the shared secret and handshake nonces."""
    material = shared_secret.encode("utf-8") + b"|GSYNC1|" + client_nonce + server_nonce
    return hashlib.sha256(material).digest()


class TcpTransferServer:
    """Direct local TCP binary transfer server sharing TransferManager with HTTP."""

    def __init__(
        self,
        get_config: Callable[[], AppConfig],
        transfer_manager: TransferManager,
        verify_credentials: Callable[[str, str, str], tuple[bool, str | None, bool]],
    ) -> None:
        self._get_config = get_config
        self._transfers = transfer_manager
        self._verify_credentials = verify_credentials
        self._server: asyncio.Server | None = None
        self.bound_port: int | None = None

    async def start(self, host: str = "0.0.0.0", port: int | None = None) -> int:
        cfg = self._get_config()
        target_port = port if port is not None else cfg.tcp_port
        try:
            self._server = await asyncio.start_server(self._handle_client, host, target_port)
        except OSError:
            self._server = await asyncio.start_server(self._handle_client, host, 0)
        sock = self._server.sockets[0]
        self.bound_port = int(sock.getsockname()[1])
        return self.bound_port

    async def stop(self) -> None:
        if self._server is not None:
            self._server.close()
            await self._server.wait_closed()
            self._server = None
            self.bound_port = None

    async def _send_json(
        self,
        writer: asyncio.StreamWriter,
        msg_type: int,
        payload: dict[str, Any],
        aes: AESGCM | None = None,
    ) -> None:
        raw = encode_json_frame(msg_type, payload)
        if aes is not None:
            nonce = os.urandom(12)
            ct = aes.encrypt(nonce, raw, None)
            wrapped = len(ct).to_bytes(4, "big") + nonce + ct
            writer.write(wrapped)
        else:
            writer.write(raw)
        await writer.drain()

    async def _read_next_frame(
        self,
        reader: asyncio.StreamReader,
        aes: AESGCM | None = None,
    ) -> tuple[int, bytes]:
        if aes is None:
            return await read_frame(reader)
        length_bytes = await reader.readexactly(4)
        ct_len = int.from_bytes(length_bytes, "big")
        if ct_len > 16 * 1024 * 1024:
            raise ProtocolError("FRAME_TOO_LARGE", "Encrypted frame exceeds max length")
        nonce = await reader.readexactly(12)
        ct = await reader.readexactly(ct_len)
        plain = aes.decrypt(nonce, ct, None)
        # Parse inner GSYNC1 frame
        if len(plain) < 12 or plain[:6] != PROTOCOL_MAGIC:
            raise ProtocolError("BAD_DECRYPTED_FRAME", "Decrypted frame invalid")
        msg_type = plain[7]
        payload_len = int.from_bytes(plain[8:12], "big")
        return msg_type, plain[12 : 12 + payload_len]

    async def _handle_client(
        self, reader: asyncio.StreamReader, writer: asyncio.StreamWriter
    ) -> None:
        cfg = self._get_config()
        aes: AESGCM | None = None
        authenticated = False
        peer_device_id = "unknown"
        peer_device_name = "TCP Peer"
        peer_auto_accept = False

        try:
            msg_type, payload = await self._read_next_frame(reader)
            if msg_type != MSG_HELLO:
                await self._send_json(writer, MSG_ERROR, {"code": "EXPECTED_HELLO", "message": "Expected HELLO"})
                return
            hello = decode_json_payload(payload)
            client_nonce = bytes.fromhex(str(hello.get("nonce") or secrets.token_hex(16)))
            server_nonce = os.urandom(16)
            peer_device_id = str(hello.get("device_id") or peer_device_id)
            peer_device_name = str(hello.get("device_name") or peer_device_name)
            wants_encrypt = bool(hello.get("encrypt", True))

            await self._send_json(
                writer,
                MSG_HELLO_ACK,
                {
                    "device_id": cfg.device_id,
                    "device_name": cfg.device_name,
                    "platform": "windows",
                    "app_version": APP_VERSION,
                    "protocol_version": PROTOCOL_VERSION,
                    "nonce": server_nonce.hex(),
                    "encrypt": wants_encrypt,
                },
            )

            msg_type, payload = await self._read_next_frame(reader)
            if msg_type != MSG_AUTH:
                await self._send_json(writer, MSG_ERROR, {"code": "EXPECTED_AUTH", "message": "Expected AUTH"})
                return
            auth = decode_json_payload(payload)
            token = str(auth.get("token") or "")
            pin = str(auth.get("pin") or "")
            ok, session_secret, auto_accept = self._verify_credentials(peer_device_id, token, pin)
            if not ok:
                await self._send_json(writer, MSG_ERROR, {"code": "UNAUTHORIZED", "message": "Authentication failed"})
                return

            authenticated = True
            peer_auto_accept = auto_accept
            await self._send_json(writer, MSG_AUTH_OK, {"status": "authenticated", "device_id": cfg.device_id})

            if wants_encrypt and session_secret:
                aes = AESGCM(derive_session_key(session_secret, client_nonce, server_nonce))

            while True:
                try:
                    msg_type, payload = await self._read_next_frame(reader, aes)
                except asyncio.IncompleteReadError:
                    break

                if msg_type == MSG_TRANSFER_OFFER:
                    offer = decode_json_payload(payload)
                    requires_approval = bool(offer.get("require_approval", not peer_auto_accept))
                    try:
                        manifest = await self._transfers.init_transfer(
                            filename=str(offer["filename"]),
                            original_size=int(offer["original_size"]),
                            expected_sha256=str(offer["expected_sha256"]),
                            chunk_size=int(offer["chunk_size"]) if offer.get("chunk_size") else None,
                            mime_type=str(offer.get("mime_type") or "application/octet-stream"),
                            relative_subdir=str(offer.get("relative_subdir") or ""),
                            mtime_ms=offer.get("mtime_ms"),
                            source_device_id=peer_device_id,
                            source_device_name=peer_device_name,
                            transfer_id=offer.get("transfer_id"),
                            requires_approval=requires_approval,
                            chunk_hashes=offer.get("chunk_hashes"),
                        )
                        await self._send_json(writer, MSG_TRANSFER_ACCEPT, manifest, aes)
                    except (KeyError, ValueError, HTTPException) as exc:
                        detail = exc.detail if isinstance(exc, HTTPException) else str(exc)
                        await self._send_json(writer, MSG_ERROR, {"code": "OFFER_REJECTED", "message": str(detail)}, aes)

                elif msg_type == MSG_MANIFEST_REQ:
                    req = decode_json_payload(payload)
                    try:
                        manifest = self._transfers.get_transfer(str(req["transfer_id"]))
                        await self._send_json(writer, MSG_MANIFEST_RES, manifest, aes)
                    except (KeyError, HTTPException) as exc:
                        detail = exc.detail if isinstance(exc, HTTPException) else str(exc)
                        await self._send_json(writer, MSG_ERROR, {"code": "NOT_FOUND", "message": str(detail)}, aes)

                elif msg_type == MSG_CHUNK_DATA:
                    tid, idx, sha_hex, chunk_bytes = decode_chunk_payload(payload)
                    try:
                        ack = await self._transfers.receive_chunk(tid, idx, chunk_bytes, sha_hex)
                        await self._send_json(writer, MSG_CHUNK_ACK, ack, aes)
                    except HTTPException as exc:
                        await self._send_json(
                            writer,
                            MSG_ERROR,
                            {"code": "CHUNK_FAILED", "chunk_index": idx, "message": str(exc.detail)},
                            aes,
                        )

                elif msg_type == MSG_FINALIZE:
                    req = decode_json_payload(payload)
                    try:
                        result = await self._transfers.finalize_transfer(str(req["transfer_id"]))
                        await self._send_json(writer, MSG_FINALIZE_ACK, result, aes)
                    except (KeyError, HTTPException) as exc:
                        detail = exc.detail if isinstance(exc, HTTPException) else str(exc)
                        await self._send_json(writer, MSG_ERROR, {"code": "FINALIZE_FAILED", "message": str(detail)}, aes)

                elif msg_type == MSG_CANCEL:
                    req = decode_json_payload(payload)
                    try:
                        result = await self._transfers.set_status(str(req["transfer_id"]), "cancel")
                        await self._send_json(writer, MSG_FINALIZE_ACK, result, aes)
                    except (KeyError, HTTPException) as exc:
                        detail = exc.detail if isinstance(exc, HTTPException) else str(exc)
                        await self._send_json(writer, MSG_ERROR, {"code": "CANCEL_FAILED", "message": str(detail)}, aes)

                else:
                    await self._send_json(
                        writer, MSG_ERROR, {"code": "UNKNOWN_MESSAGE", "message": f"Unknown type {msg_type}"}, aes
                    )
        except (asyncio.IncompleteReadError, ConnectionResetError, ProtocolError):
            if not authenticated:
                pass
        finally:
            writer.close()
            try:
                await writer.wait_closed()
            except OSError:
                pass


class TcpTransferClient:
    """Asyncio TCP client speaking GSYNC1 (used for cross-device tests and Windows->Android sync)."""

    def __init__(self, host: str, port: int, device_id: str, device_name: str) -> None:
        self.host = host
        self.port = port
        self.device_id = device_id
        self.device_name = device_name
        self._reader: asyncio.StreamReader | None = None
        self._writer: asyncio.StreamWriter | None = None
        self._aes: AESGCM | None = None
        self.peer_info: dict[str, Any] = {}

    async def connect_and_auth(
        self, token: str = "", pin: str = "", encrypt: bool = True
    ) -> dict[str, Any]:
        self._reader, self._writer = await asyncio.open_connection(self.host, self.port)
        client_nonce = os.urandom(16)
        await self._send_raw(
            encode_json_frame(
                MSG_HELLO,
                {
                    "device_id": self.device_id,
                    "device_name": self.device_name,
                    "protocol_version": PROTOCOL_VERSION,
                    "nonce": client_nonce.hex(),
                    "encrypt": encrypt,
                },
            )
        )
        msg_type, payload = await read_frame(self._reader)
        if msg_type != MSG_HELLO_ACK:
            raise ProtocolError("BAD_HANDSHAKE", "Expected HELLO_ACK")
        self.peer_info = decode_json_payload(payload)
        server_nonce = bytes.fromhex(self.peer_info["nonce"])

        await self._send_raw(encode_json_frame(MSG_AUTH, {"token": token, "pin": pin}))
        msg_type, payload = await read_frame(self._reader)
        if msg_type == MSG_ERROR:
            err = decode_json_payload(payload)
            raise ProtocolError(str(err.get("code", "AUTH_ERROR")), str(err.get("message", "Auth failed")))
        if msg_type != MSG_AUTH_OK:
            raise ProtocolError("BAD_AUTH", "Expected AUTH_OK")

        secret = token or pin
        if encrypt and self.peer_info.get("encrypt") and secret:
            self._aes = AESGCM(derive_session_key(secret, client_nonce, server_nonce))
        return self.peer_info

    async def _send_raw(self, raw: bytes) -> None:
        assert self._writer is not None
        if self._aes is not None:
            nonce = os.urandom(12)
            ct = self._aes.encrypt(nonce, raw, None)
            self._writer.write(len(ct).to_bytes(4, "big") + nonce + ct)
        else:
            self._writer.write(raw)
        await self._writer.drain()

    async def _read_response(self) -> tuple[int, dict[str, Any]]:
        assert self._reader is not None
        if self._aes is None:
            msg_type, payload = await read_frame(self._reader)
        else:
            ct_len = int.from_bytes(await self._reader.readexactly(4), "big")
            nonce = await self._reader.readexactly(12)
            ct = await self._reader.readexactly(ct_len)
            plain = self._aes.decrypt(nonce, ct, None)
            msg_type = plain[7]
            payload_len = int.from_bytes(plain[8:12], "big")
            payload = plain[12 : 12 + payload_len]
        data = decode_json_payload(payload)
        if msg_type == MSG_ERROR:
            raise ProtocolError(str(data.get("code", "ERROR")), str(data.get("message", "Transfer error")))
        return msg_type, data

    async def offer_transfer(self, offer: dict[str, Any]) -> dict[str, Any]:
        await self._send_raw(encode_json_frame(MSG_TRANSFER_OFFER, offer))
        _, data = await self._read_response()
        return data

    async def send_chunk(self, transfer_id: str, chunk_index: int, chunk_sha256: str, data: bytes) -> dict[str, Any]:
        await self._send_raw(encode_chunk_frame(transfer_id, chunk_index, chunk_sha256, data))
        _, ack = await self._read_response()
        return ack

    async def finalize(self, transfer_id: str) -> dict[str, Any]:
        await self._send_raw(encode_json_frame(MSG_FINALIZE, {"transfer_id": transfer_id}))
        _, res = await self._read_response()
        return res

    async def close(self) -> None:
        if self._writer is not None:
            self._writer.close()
            try:
                await self._writer.wait_closed()
            except OSError:
                pass
            self._writer = None
