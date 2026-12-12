"""Streaming SHA-256 integrity helpers (constant memory, zero buffering of full files)."""

from __future__ import annotations

import hashlib
import hmac
from pathlib import Path

HASH_READ_BLOCK_BYTES = 1024 * 1024


def compute_bytes_sha256(data: bytes) -> str:
    """Return lowercase hex SHA-256 digest for an in-memory chunk."""
    return hashlib.sha256(data).hexdigest()


def compute_file_sha256(path: Path, block_size: int = HASH_READ_BLOCK_BYTES) -> str:
    """Stream a file in blocks and return its lowercase hex SHA-256 digest."""
    hasher = hashlib.sha256()
    with path.open("rb") as handle:
        while True:
            block = handle.read(block_size)
            if not block:
                break
            hasher.update(block)
    return hasher.hexdigest()


def verify_sha256(expected: str, actual: str) -> bool:
    """Constant-time case-insensitive comparison of two SHA-256 hex strings."""
    if not expected or not actual:
        return False
    return hmac.compare_digest(expected.strip().lower(), actual.strip().lower())
