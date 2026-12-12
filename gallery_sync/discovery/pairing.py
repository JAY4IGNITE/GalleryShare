"""Short-lived QR pairing workflow with 6-digit confirmation codes."""

from __future__ import annotations

from dataclasses import asdict, dataclass, field
import hmac
import json
import secrets
import time
from typing import Any
import urllib.parse


@dataclass
class PairingSession:
    """Represents a pending QR pairing session."""

    pair_id: str
    pair_secret: str
    confirm_code: str
    created_at: float = field(default_factory=time.time)
    expires_at: float = field(default_factory=lambda: time.time() + 300.0)
    status: str = "awaiting_peer"  # awaiting_peer | awaiting_approval | approved | rejected | expired
    peer_device_id: str = ""
    peer_display_name: str = ""
    peer_platform: str = ""
    peer_app_version: str = ""
    peer_capabilities: list[str] = field(default_factory=list)
    peer_ip: str = ""
    issued_token: str = ""

    def is_expired(self) -> bool:
        return time.time() > self.expires_at

    def to_public_dict(self, include_secret: bool = False) -> dict[str, Any]:
        data = {
            "pair_id": self.pair_id,
            "confirm_code": self.confirm_code,
            "status": "expired" if (self.status in {"awaiting_peer", "awaiting_approval"} and self.is_expired()) else self.status,
            "expires_at": self.expires_at,
            "peer_device_id": self.peer_device_id,
            "peer_display_name": self.peer_display_name,
            "peer_platform": self.peer_platform,
            "peer_capabilities": self.peer_capabilities,
        }
        if include_secret:
            data["pair_secret"] = self.pair_secret
        return data


class PairingManager:
    """Creates and validates short-lived QR pairing challenges."""

    def __init__(self) -> None:
        self._sessions: dict[str, PairingSession] = {}

    def cleanup_expired(self) -> None:
        now = time.time()
        for pid in list(self._sessions.keys()):
            sess = self._sessions[pid]
            if now - sess.created_at > 900:
                del self._sessions[pid]

    def create_session(
        self,
        *,
        host_urls: list[str],
        tcp_port: int,
        device_id: str,
        device_name: str,
        ttl_sec: int = 300,
    ) -> dict[str, Any]:
        self.cleanup_expired()
        pair_id = secrets.token_hex(8)
        pair_secret = secrets.token_urlsafe(18)
        confirm_code = f"{secrets.randbelow(1000000):06d}"
        now = time.time()
        sess = PairingSession(
            pair_id=pair_id,
            pair_secret=pair_secret,
            confirm_code=confirm_code,
            created_at=now,
            expires_at=now + ttl_sec,
        )
        self._sessions[pair_id] = sess

        qr_payload = json.dumps(
            {
                "v": 1,
                "device_id": device_id,
                "device_name": device_name,
                "pair_id": pair_id,
                "secret": pair_secret,
                "code": confirm_code,
                "urls": host_urls,
                "tcp_port": tcp_port,
            },
            separators=(",", ":"),
        )
        qr_uri = f"gallerysync://pair?data={urllib.parse.quote(qr_payload)}"
        out = sess.to_public_dict(include_secret=True)
        out["qr_uri"] = qr_uri
        out["qr_payload"] = qr_payload
        return out

    def get_session(self, pair_id: str) -> PairingSession | None:
        return self._sessions.get(pair_id)

    def submit_peer_claim(
        self,
        *,
        pair_id: str,
        pair_secret: str,
        device_id: str,
        display_name: str,
        platform: str,
        app_version: str,
        capabilities: list[str],
        peer_ip: str,
    ) -> PairingSession:
        sess = self._sessions.get(pair_id)
        if not sess or sess.is_expired():
            raise ValueError("Pairing session missing or expired")
        if sess.status != "awaiting_peer":
            raise ValueError(f"Pairing session is already {sess.status}")
        if not hmac.compare_digest(sess.pair_secret, pair_secret):
            raise ValueError("Invalid pairing secret")

        sess.peer_device_id = device_id
        sess.peer_display_name = display_name
        sess.peer_platform = platform
        sess.peer_app_version = app_version
        sess.peer_capabilities = list(capabilities)
        sess.peer_ip = peer_ip
        sess.status = "awaiting_approval"
        return sess

    def claim_by_code(
        self,
        *,
        confirm_code: str,
        device_id: str,
        display_name: str,
        platform: str,
        app_version: str,
        capabilities: list[str],
        peer_ip: str,
    ) -> PairingSession:
        clean_code = "".join(ch for ch in (confirm_code or "") if ch.isdigit())
        if len(clean_code) != 6:
            raise ValueError("Enter a valid 6-digit pairing code")
        self.cleanup_expired()
        for sess in self._sessions.values():
            if not sess.is_expired() and sess.status == "awaiting_peer" and hmac.compare_digest(sess.confirm_code, clean_code):
                sess.peer_device_id = device_id
                sess.peer_display_name = display_name
                sess.peer_platform = platform
                sess.peer_app_version = app_version
                sess.peer_capabilities = list(capabilities)
                sess.peer_ip = peer_ip
                sess.status = "awaiting_approval"
                return sess
        raise ValueError("Pairing code not found or expired")

    def create_peer_initiated_session(
        self,
        *,
        device_id: str,
        display_name: str,
        platform: str,
        app_version: str,
        capabilities: list[str],
        peer_ip: str,
        ttl_sec: int = 180,
    ) -> PairingSession:
        self.cleanup_expired()
        pair_id = secrets.token_hex(8)
        pair_secret = secrets.token_urlsafe(18)
        confirm_code = f"{secrets.randbelow(1000000):06d}"
        now = time.time()
        sess = PairingSession(
            pair_id=pair_id,
            pair_secret=pair_secret,
            confirm_code=confirm_code,
            created_at=now,
            expires_at=now + ttl_sec,
            status="awaiting_approval",
            peer_device_id=device_id,
            peer_display_name=display_name,
            peer_platform=platform,
            peer_app_version=app_version,
            peer_capabilities=list(capabilities),
            peer_ip=peer_ip,
        )
        self._sessions[pair_id] = sess
        return sess

    def resolve_session(self, pair_id: str, approved: bool, token: str = "") -> PairingSession:
        sess = self._sessions.get(pair_id)
        if not sess or sess.is_expired():
            raise ValueError("Pairing session missing or expired")
        if sess.status != "awaiting_approval":
            raise ValueError("No peer is awaiting confirmation in this pairing session")
        sess.status = "approved" if approved else "rejected"
        if approved:
            sess.issued_token = token
        return sess

    def list_pending(self) -> list[dict[str, Any]]:
        self.cleanup_expired()
        return [
            s.to_public_dict()
            for s in self._sessions.values()
            if not s.is_expired() and s.status in {"awaiting_peer", "awaiting_approval"}
        ]
