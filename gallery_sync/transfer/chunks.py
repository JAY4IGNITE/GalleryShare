"""Binary chunk storage, offset writing, per-chunk SHA-256 validation, and atomic assembly."""

from __future__ import annotations

import os
from pathlib import Path
import time

from ..storage import atomic_replace
from .integrity import compute_bytes_sha256, compute_file_sha256, verify_sha256
from .manifest import TransferManifest


class ChunkValidationError(Exception):
    """Raised when a chunk fails bounds, length, or SHA-256 integrity checks."""

    def __init__(self, message: str, chunk_index: int | None = None, status_code: int = 400) -> None:
        super().__init__(message)
        self.chunk_index = chunk_index
        self.status_code = status_code


def write_verified_chunk(
    part_path: Path,
    manifest: TransferManifest,
    chunk_index: int,
    data: bytes,
    chunk_sha256: str | None = None,
) -> tuple[bool, str]:
    """Verify length and SHA-256 of a chunk and write it at its exact byte offset.

    Returns (was_newly_added, computed_sha256).
    """
    if chunk_index < 0 or chunk_index >= manifest.total_chunks:
        raise ChunkValidationError(f"Chunk index {chunk_index} out of bounds", chunk_index, 400)

    expected_len = manifest.expected_chunk_size(chunk_index)
    if len(data) != expected_len:
        raise ChunkValidationError(
            f"Chunk {chunk_index} length mismatch: expected {expected_len} bytes, got {len(data)}",
            chunk_index,
            400,
        )

    actual_hash = compute_bytes_sha256(data)
    expected_hash = chunk_sha256 or manifest.chunk_hashes.get(str(chunk_index))
    if expected_hash and not verify_sha256(expected_hash, actual_hash):
        raise ChunkValidationError(
            f"Chunk {chunk_index} SHA-256 mismatch (corrupted chunk)",
            chunk_index,
            422,
        )

    part_path.parent.mkdir(parents=True, exist_ok=True)
    offset = chunk_index * manifest.chunk_size
    for attempt in range(8):
        mode = "r+b" if part_path.exists() else "w+b"
        try:
            with part_path.open(mode) as handle:
                handle.seek(offset)
                handle.write(data)
                handle.flush()
            break
        except PermissionError:
            if attempt == 7:
                raise
            time.sleep(0.05 * (attempt + 1))

    done_set = set(manifest.completed_chunks)
    newly_added = chunk_index not in done_set
    if newly_added:
        done_set.add(chunk_index)
        manifest.completed_chunks = sorted(done_set)
    manifest.chunk_hashes[str(chunk_index)] = actual_hash
    manifest.bytes_received = sum(manifest.expected_chunk_size(i) for i in manifest.completed_chunks)
    return newly_added, actual_hash


def verify_and_finalize_part_file(
    part_path: Path,
    manifest: TransferManifest,
    dest_path: Path,
) -> str:
    """Verify total size and full-file SHA-256, then atomically move to dest_path."""
    missing = manifest.missing_chunks()
    if missing:
        raise ChunkValidationError(
            f"Cannot finalize: missing {len(missing)} chunk(s), first missing={missing[0]}",
            missing[0],
            409,
        )

    if manifest.original_size == 0:
        part_path.parent.mkdir(parents=True, exist_ok=True)
        part_path.write_bytes(b"")

    if not part_path.exists():
        raise ChunkValidationError("Staging file missing on disk", None, 404)

    actual_size = part_path.stat().st_size
    if actual_size != manifest.original_size:
        raise ChunkValidationError(
            f"Final size mismatch: expected {manifest.original_size} bytes, got {actual_size}",
            None,
            422,
        )

    actual_sha256 = compute_file_sha256(part_path)
    if not verify_sha256(manifest.expected_sha256, actual_sha256):
        raise ChunkValidationError(
            "End-to-end SHA-256 verification failed. Re-verify corrupted chunks and retry.",
            None,
            422,
        )

    dest_path.parent.mkdir(parents=True, exist_ok=True)
    atomic_replace(part_path, dest_path)

    if manifest.mtime_ms is not None and manifest.mtime_ms > 0:
        mtime_sec = manifest.mtime_ms / 1000.0
        try:
            os.utime(dest_path, (mtime_sec, mtime_sec))
        except OSError:
            pass

    return actual_sha256
