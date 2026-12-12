"""Expiring HMAC-SHA256 device session tokens bound to DeviceRegistry token_version."""

from __future__ import annotations

import base64
from dataclasses import dataclass
import hashlib
import hmac
import json
import secrets
import time

from ..discovery.registry import DeviceRegistry


def _b64e(raw: bytes) -> str:
    return base64.urlsafe_b64encode(raw).rstrip(b"=").decode("ascii")


def _b64d(encoded: str) -> bytes:
    pad = "=" * (-len(encoded) % 4)
    return base64.urlsafe_b64decode(encoded + pad)


@dataclass
class VerifiedToken:
    device_id: str
    scope: str
    expires_at: float
    token_version: int


class TokenManager:
    """Issues and verifies scoped, expiring HMAC tokens tied to device revocation state."""

    def __init__(self, secret: bytes | None = None) -> None:
        self._secret = secret or secrets.token_bytes(32)

    def issue_token(
        self,
        *,
        device_id: str,
        token_version: int,
        scope: str = "transfer",
        ttl_sec: int = 86400 * 30,
    ) -> str:
        payload = json.dumps(
            {
                "did": device_id,
                "ver": token_version,
                "scp": scope,
                "exp": int(time.time()) + ttl_sec,
                "jti": secrets.token_hex(8),
            },
            separators=(",", ":"),
        ).encode("utf-8")
        p_b64 = _b64e(payload)
        sig = hmac.new(self._secret, p_b64.encode("ascii"), hashlib.sha256).digest()
        return f"{p_b64}.{_b64e(sig)}"

    def verify_token(self, token: str, registry: DeviceRegistry) -> VerifiedToken | None:
        if not token or "." not in token:
            return None
        try:
            p_b64, s_b64 = token.split(".", 1)
            expected_sig = hmac.new(self._secret, p_b64.encode("ascii"), hashlib.sha256).digest()
            actual_sig = _b64d(s_b64)
            if not hmac.compare_digest(expected_sig, actual_sig):
                return None
            data = json.loads(_b64d(p_b64).decode("utf-8"))
            device_id = str(data["did"])
            ver = int(data["ver"])
            exp = float(data["exp"])
            scope = str(data.get("scp") or "transfer")
        except (ValueError, KeyError, TypeError):
            return None

        if time.time() > exp:
            return None

        rec = registry.get(device_id)
        if not rec or not rec.trusted or rec.revoked or rec.token_version != ver:
            return None

        return VerifiedToken(device_id=device_id, scope=scope, expires_at=exp, token_version=ver)
