"""Request authentication helpers preserving PIN compatibility and adding device tokens."""

from __future__ import annotations

import hashlib
import hmac

from fastapi import Request

from ..network import PROXY_HEADERS

AUTH_COOKIE_NAME = "gallery_auth"


def sign_pin(pin: str, secret: bytes) -> str:
    return hmac.new(secret, pin.encode("utf-8"), hashlib.sha256).hexdigest()


def verify_auth_cookie(cookie_val: str | None, pin: str, secret: bytes) -> bool:
    if not cookie_val or not pin:
        return False
    expected = sign_pin(pin, secret)
    return hmac.compare_digest(cookie_val, expected)


def is_local_request_with_proxies(request: Request, trusted_proxies: list[str] | None = None) -> bool:
    """Return True only for direct localhost requests without proxy forwarding headers."""
    host = request.client.host if request.client else ""
    if host not in {"127.0.0.1", "::1", "localhost"}:
        return False
    if any(request.headers.get(header) for header in PROXY_HEADERS):
        return False
    if trusted_proxies and host in trusted_proxies:
        return False
    return True


def extract_bearer_token(request: Request) -> str:
    auth_header = request.headers.get("Authorization", "")
    if auth_header.lower().startswith("bearer "):
        return auth_header[7:].strip()
    return request.headers.get("X-Device-Token", "").strip()
