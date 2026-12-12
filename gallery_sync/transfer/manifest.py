"""Persistent transfer manifest model and status lifecycle."""

from __future__ import annotations

from dataclasses import asdict, dataclass, field
import json
import math
import os
from pathlib import Path
import time
from typing import Any


class TransferStatus:
    PENDING_APPROVAL = "pending_approval"
    ACTIVE = "active"
    PAUSED = "paused"
    VERIFYING = "verifying"
    COMPLETED = "completed"
    FAILED = "failed"
    CANCELLED = "cancelled"
    REJECTED = "rejected"
    EXPIRED = "expired"


TERMINAL_STATUSES = {
    TransferStatus.COMPLETED,
    TransferStatus.CANCELLED,
    TransferStatus.REJECTED,
    TransferStatus.EXPIRED,
}


@dataclass
class TransferManifest:
    """Persistent state for a resumable chunked file transfer."""

    transfer_id: str
    direction: str  # "incoming" | "outgoing"
    source_device_id: str
    source_device_name: str
    target_device_id: str
    filename: str
    original_size: int
    expected_sha256: str
    chunk_size: int
    total_chunks: int
    mime_type: str = "application/octet-stream"
    relative_subdir: str = ""
    mtime_ms: float | None = None
    completed_chunks: list[int] = field(default_factory=list)
    chunk_hashes: dict[str, str] = field(default_factory=dict)
    status: str = TransferStatus.ACTIVE
    error_message: str = ""
    saved_relative_path: str = ""
    verified_sha256: str = ""
    bytes_received: int = 0
    created_at: float = field(default_factory=time.time)
    updated_at: float = field(default_factory=time.time)

    @classmethod
    def compute_total_chunks(cls, original_size: int, chunk_size: int) -> int:
        if original_size == 0:
            return 0
        return int(math.ceil(original_size / chunk_size))

    def missing_chunks(self) -> list[int]:
        done = set(self.completed_chunks)
        return [idx for idx in range(self.total_chunks) if idx not in done]

    def expected_chunk_size(self, chunk_index: int) -> int:
        if chunk_index < 0 or chunk_index >= self.total_chunks:
            raise ValueError(f"Invalid chunk index {chunk_index}")
        if chunk_index < self.total_chunks - 1:
            return self.chunk_size
        remainder = self.original_size - (chunk_index * self.chunk_size)
        return remainder

    def to_public_dict(self, speed_bps: float = 0.0) -> dict[str, Any]:
        remaining_bytes = max(0, self.original_size - self.bytes_received)
        eta_sec = (remaining_bytes / speed_bps) if (speed_bps > 0 and remaining_bytes > 0) else None
        progress_pct = (
            100.0
            if (self.original_size == 0 and self.status == TransferStatus.COMPLETED)
            else (
                round((self.bytes_received / self.original_size) * 100.0, 2)
                if self.original_size > 0
                else 0.0
            )
        )
        # Never report 100% completed before integrity verification finishes.
        if self.status != TransferStatus.COMPLETED and progress_pct >= 100.0:
            progress_pct = 99.9

        return {
            "transfer_id": self.transfer_id,
            "direction": self.direction,
            "source_device_id": self.source_device_id,
            "source_device_name": self.source_device_name,
            "target_device_id": self.target_device_id,
            "filename": self.filename,
            "original_size": self.original_size,
            "expected_sha256": self.expected_sha256,
            "verified_sha256": self.verified_sha256,
            "chunk_size": self.chunk_size,
            "total_chunks": self.total_chunks,
            "completed_count": len(self.completed_chunks),
            "completed_chunks": sorted(self.completed_chunks),
            "missing_chunks": self.missing_chunks(),
            "bytes_received": self.bytes_received,
            "progress_pct": progress_pct,
            "speed_bps": round(speed_bps, 1),
            "eta_sec": round(eta_sec, 1) if eta_sec is not None else None,
            "status": self.status,
            "error_message": self.error_message,
            "saved_relative_path": self.saved_relative_path,
            "mime_type": self.mime_type,
            "relative_subdir": self.relative_subdir,
            "mtime_ms": self.mtime_ms,
            "created_at": self.created_at,
            "updated_at": self.updated_at,
        }

    def save(self, manifest_path: Path) -> None:
        manifest_path.parent.mkdir(parents=True, exist_ok=True)
        tmp_path = manifest_path.with_suffix(".json.tmp")
        tmp_path.write_text(json.dumps(asdict(self), indent=2), encoding="utf-8")
        os.replace(tmp_path, manifest_path)

    @classmethod
    def load(cls, manifest_path: Path) -> TransferManifest | None:
        if not manifest_path.exists():
            return None
        try:
            raw = json.loads(manifest_path.read_text(encoding="utf-8"))
            return cls(**raw)
        except (OSError, ValueError, TypeError):
            return None
