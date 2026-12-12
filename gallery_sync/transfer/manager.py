"""Unified resumable transfer coordinator shared by HTTP, WebSocket, and TCP transports."""

from __future__ import annotations

import asyncio
from collections import deque
from collections.abc import Callable
import os
from pathlib import Path
import time
from typing import Any
import uuid

from fastapi import HTTPException

from ..config import VALID_CHUNK_SIZES_MB, AppConfig
from ..storage import (
    ensure_sufficient_disk_space,
    find_existing_duplicate,
    resolve_target_directory,
    sanitize_filename,
    save_hash_index,
    unique_destination_path,
)
from .chunks import ChunkValidationError, verify_and_finalize_part_file, write_verified_chunk
from .manifest import TERMINAL_STATUSES, TransferManifest, TransferStatus


class _SpeedTracker:
    """Sliding-window byte-rate tracker for smooth speed and ETA reporting."""

    def __init__(self, window_sec: float = 5.0) -> None:
        self._window = window_sec
        self._samples: deque[tuple[float, int]] = deque()

    def record(self, byte_count: int) -> None:
        now = time.monotonic()
        self._samples.append((now, byte_count))
        self._prune(now)

    def speed_bps(self) -> float:
        now = time.monotonic()
        self._prune(now)
        if not self._samples:
            return 0.0
        total = sum(b for _, b in self._samples)
        span = max(0.25, now - self._samples[0][0])
        return total / span

    def _prune(self, now: float) -> None:
        cutoff = now - self._window
        while self._samples and self._samples[0][0] < cutoff:
            self._samples.popleft()


class TransferManager:
    """Coordinates chunked, resumable, SHA-256-verified transfers."""

    def __init__(
        self,
        transfers_dir: Path,
        get_config: Callable[[], AppConfig],
        hash_index: dict[str, str],
        index_path: Path,
        index_lock: asyncio.Lock,
        recent_uploads: list[dict[str, Any]],
    ) -> None:
        self.transfers_dir = transfers_dir
        self.transfers_dir.mkdir(parents=True, exist_ok=True)
        self._get_config = get_config
        self._hash_index = hash_index
        self._index_path = index_path
        self._index_lock = index_lock
        self._recent_uploads = recent_uploads

        self._manifests: dict[str, TransferManifest] = {}
        self._locks: dict[str, asyncio.Lock] = {}
        self._speeds: dict[str, _SpeedTracker] = {}
        self._subscribers: set[asyncio.Queue[dict[str, Any]]] = set()
        self._load_existing_manifests()

    def _manifest_path(self, transfer_id: str) -> Path:
        return self.transfers_dir / f"{transfer_id}.json"

    def _part_path(self, transfer_id: str) -> Path:
        return self.transfers_dir / f"{transfer_id}.part"

    def _get_lock(self, transfer_id: str) -> asyncio.Lock:
        if transfer_id not in self._locks:
            self._locks[transfer_id] = asyncio.Lock()
        return self._locks[transfer_id]

    def _load_existing_manifests(self) -> None:
        for entry in self.transfers_dir.glob("*.json"):
            if entry.name.endswith(".json.tmp"):
                continue
            manifest = TransferManifest.load(entry)
            if manifest is not None:
                # Re-open interrupted verifying/active transfers as paused/active for resume.
                if manifest.status == TransferStatus.VERIFYING:
                    manifest.status = TransferStatus.PAUSED
                self._manifests[manifest.transfer_id] = manifest
                self._speeds[manifest.transfer_id] = _SpeedTracker()

    def subscribe(self) -> asyncio.Queue[dict[str, Any]]:
        q: asyncio.Queue[dict[str, Any]] = asyncio.Queue(maxsize=128)
        self._subscribers.add(q)
        return q

    def unsubscribe(self, q: asyncio.Queue[dict[str, Any]]) -> None:
        self._subscribers.discard(q)

    def _broadcast(self, event_type: str, manifest: TransferManifest) -> None:
        payload = {
            "event": event_type,
            "transfer": self.serialize_manifest(manifest),
        }
        for q in list(self._subscribers):
            if q.full():
                try:
                    q.get_nowait()
                except asyncio.QueueEmpty:
                    pass
            try:
                q.put_nowait(payload)
            except asyncio.QueueFull:
                pass

    def serialize_manifest(self, manifest: TransferManifest) -> dict[str, Any]:
        tracker = self._speeds.get(manifest.transfer_id)
        speed = tracker.speed_bps() if tracker and manifest.status == TransferStatus.ACTIVE else 0.0
        return manifest.to_public_dict(speed_bps=speed)

    def list_transfers(self) -> list[dict[str, Any]]:
        items = sorted(self._manifests.values(), key=lambda m: m.updated_at, reverse=True)
        return [self.serialize_manifest(m) for m in items[:100]]

    def get_transfer(self, transfer_id: str) -> dict[str, Any]:
        manifest = self._manifests.get(transfer_id)
        if not manifest:
            raise HTTPException(status_code=404, detail="Transfer not found")
        return self.serialize_manifest(manifest)

    async def init_transfer(
        self,
        *,
        filename: str,
        original_size: int,
        expected_sha256: str,
        chunk_size: int | None = None,
        mime_type: str = "application/octet-stream",
        relative_subdir: str = "",
        mtime_ms: float | None = None,
        source_device_id: str = "unknown",
        source_device_name: str = "Remote device",
        transfer_id: str | None = None,
        requires_approval: bool = False,
        chunk_hashes: dict[str, str] | None = None,
    ) -> dict[str, Any]:
        cfg = self._get_config()
        if original_size < 0:
            raise HTTPException(status_code=400, detail="File size cannot be negative")
        max_bytes = cfg.max_file_size_mb * 1024 * 1024
        if original_size > max_bytes:
            raise HTTPException(
                status_code=413,
                detail=f"File exceeds max upload limit ({cfg.max_file_size_mb} MB)",
            )

        clean_sha = (expected_sha256 or "").strip().lower()
        if len(clean_sha) != 64 or any(c not in "0123456789abcdef" for c in clean_sha):
            raise HTTPException(status_code=400, detail="Valid 64-char hex expected_sha256 is required")

        chosen_chunk = chunk_size or (cfg.chunk_size_mb * 1024 * 1024)
        valid_bytes = {mb * 1024 * 1024 for mb in VALID_CHUNK_SIZES_MB}
        if chosen_chunk not in valid_bytes:
            chosen_chunk = cfg.chunk_size_mb * 1024 * 1024

        safe_name = sanitize_filename(filename)
        base_dir = Path(cfg.save_dir).expanduser().resolve()
        base_dir.mkdir(parents=True, exist_ok=True)
        ensure_sufficient_disk_space(base_dir, original_size)

        # Resume existing transfer if transfer_id matches an active/paused session.
        if transfer_id and transfer_id in self._manifests:
            existing = self._manifests[transfer_id]
            if (
                existing.expected_sha256 == clean_sha
                and existing.original_size == original_size
                and existing.status not in {TransferStatus.CANCELLED, TransferStatus.REJECTED, TransferStatus.EXPIRED}
            ):
                if existing.status == TransferStatus.PAUSED:
                    existing.status = TransferStatus.ACTIVE
                    existing.updated_at = time.time()
                    existing.save(self._manifest_path(existing.transfer_id))
                    self._broadcast("transfer_resumed", existing)
                return self.serialize_manifest(existing)

        # Check deduplication index and unindexed existing files if identical content already exists.
        async with self._index_lock:
            existing_rel = find_existing_duplicate(
                base_dir, self._hash_index, self._index_path, clean_sha, original_size
            )
        if existing_rel:
            tid = transfer_id or uuid.uuid4().hex
            dup_manifest = TransferManifest(
                transfer_id=tid,
                direction="incoming",
                source_device_id=source_device_id,
                source_device_name=source_device_name,
                target_device_id=cfg.device_id,
                filename=safe_name,
                original_size=original_size,
                expected_sha256=clean_sha,
                chunk_size=chosen_chunk,
                total_chunks=0,
                mime_type=mime_type,
                relative_subdir=relative_subdir,
                mtime_ms=mtime_ms,
                status=TransferStatus.COMPLETED,
                saved_relative_path=existing_rel,
                verified_sha256=clean_sha,
                bytes_received=original_size,
            )
            self._manifests[tid] = dup_manifest
            dup_manifest.save(self._manifest_path(tid))
            self._broadcast("transfer_duplicate", dup_manifest)
            result = self.serialize_manifest(dup_manifest)
            result["duplicate"] = True
            return result

        tid = transfer_id or uuid.uuid4().hex
        total_chunks = TransferManifest.compute_total_chunks(original_size, chosen_chunk)
        manifest = TransferManifest(
            transfer_id=tid,
            direction="incoming",
            source_device_id=source_device_id,
            source_device_name=source_device_name,
            target_device_id=cfg.device_id,
            filename=safe_name,
            original_size=original_size,
            expected_sha256=clean_sha,
            chunk_size=chosen_chunk,
            total_chunks=total_chunks,
            mime_type=mime_type,
            relative_subdir=relative_subdir,
            mtime_ms=mtime_ms,
            chunk_hashes=dict(chunk_hashes or {}),
            status=TransferStatus.PENDING_APPROVAL if requires_approval else TransferStatus.ACTIVE,
        )
        self._manifests[tid] = manifest
        self._speeds[tid] = _SpeedTracker()
        manifest.save(self._manifest_path(tid))
        self._broadcast("transfer_created", manifest)
        return self.serialize_manifest(manifest)

    async def receive_chunk(
        self,
        transfer_id: str,
        chunk_index: int,
        data: bytes,
        chunk_sha256: str | None = None,
    ) -> dict[str, Any]:
        manifest = self._manifests.get(transfer_id)
        if not manifest:
            raise HTTPException(status_code=404, detail="Transfer not found")

        async with self._get_lock(transfer_id):
            if manifest.status == TransferStatus.PENDING_APPROVAL:
                raise HTTPException(status_code=409, detail="Transfer is awaiting receiver approval")
            if manifest.status == TransferStatus.PAUSED:
                raise HTTPException(status_code=409, detail="Transfer is paused")
            if manifest.status in TERMINAL_STATUSES:
                raise HTTPException(status_code=409, detail=f"Transfer is already {manifest.status}")

            try:
                newly_added, actual_hash = write_verified_chunk(
                    self._part_path(transfer_id), manifest, chunk_index, data, chunk_sha256
                )
            except ChunkValidationError as exc:
                manifest.error_message = str(exc)
                manifest.updated_at = time.time()
                manifest.save(self._manifest_path(transfer_id))
                self._broadcast("chunk_error", manifest)
                raise HTTPException(status_code=exc.status_code, detail=str(exc)) from exc

            manifest.error_message = ""
            manifest.updated_at = time.time()
            manifest.save(self._manifest_path(transfer_id))
            if newly_added:
                self._speeds.setdefault(transfer_id, _SpeedTracker()).record(len(data))
            self._broadcast("chunk_received", manifest)
            return {
                "transfer_id": transfer_id,
                "chunk_index": chunk_index,
                "chunk_sha256": actual_hash,
                "newly_added": newly_added,
                "bytes_received": manifest.bytes_received,
                "completed_count": len(manifest.completed_chunks),
                "total_chunks": manifest.total_chunks,
            }

    async def finalize_transfer(self, transfer_id: str) -> dict[str, Any]:
        manifest = self._manifests.get(transfer_id)
        if not manifest:
            raise HTTPException(status_code=404, detail="Transfer not found")

        async with self._get_lock(transfer_id):
            if manifest.status == TransferStatus.COMPLETED:
                return self.serialize_manifest(manifest)
            if manifest.status in {TransferStatus.CANCELLED, TransferStatus.REJECTED, TransferStatus.EXPIRED}:
                raise HTTPException(status_code=409, detail=f"Cannot finalize {manifest.status} transfer")

            manifest.status = TransferStatus.VERIFYING
            manifest.updated_at = time.time()
            manifest.save(self._manifest_path(transfer_id))
            self._broadcast("transfer_verifying", manifest)

            cfg = self._get_config()
            base_dir = Path(cfg.save_dir).expanduser().resolve()
            base_dir.mkdir(parents=True, exist_ok=True)

            mtime_sec = (manifest.mtime_ms / 1000.0) if (manifest.mtime_ms and manifest.mtime_ms > 0) else None
            target_dir = resolve_target_directory(
                base_dir=base_dir,
                filename=manifest.filename,
                organize_by_category=cfg.organize_by_category,
                organize_by_date=cfg.organize_by_date,
                mtime_sec=mtime_sec,
                relative_subdir=manifest.relative_subdir,
            )

            async with self._index_lock:
                index_key = f"{base_dir}::{manifest.expected_sha256}"
                existing_rel = find_existing_duplicate(
                    base_dir,
                    self._hash_index,
                    self._index_path,
                    manifest.expected_sha256,
                    manifest.original_size,
                )
                if existing_rel:
                    self._part_path(transfer_id).unlink(missing_ok=True)
                    manifest.status = TransferStatus.COMPLETED
                    manifest.saved_relative_path = existing_rel
                    manifest.verified_sha256 = manifest.expected_sha256
                    manifest.updated_at = time.time()
                    manifest.save(self._manifest_path(transfer_id))
                    self._broadcast("transfer_completed", manifest)
                    result = self.serialize_manifest(manifest)
                    result["duplicate"] = True
                    return result

                dest_path = unique_destination_path(target_dir, manifest.filename)
                try:
                    verified_sha = verify_and_finalize_part_file(
                        self._part_path(transfer_id), manifest, dest_path
                    )
                except ChunkValidationError as exc:
                    manifest.status = TransferStatus.FAILED
                    manifest.error_message = str(exc)
                    manifest.updated_at = time.time()
                    manifest.save(self._manifest_path(transfer_id))
                    self._broadcast("transfer_failed", manifest)
                    raise HTTPException(status_code=exc.status_code, detail=str(exc)) from exc

                rel_saved = str(dest_path.relative_to(base_dir)).replace("\\", "/")
                self._hash_index[index_key] = rel_saved
                save_hash_index(self._hash_index, self._index_path)

                self._recent_uploads.insert(
                    0,
                    {
                        "filename": rel_saved,
                        "bytes": manifest.original_size,
                        "saved_at": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
                    },
                )
                del self._recent_uploads[50:]

            manifest.status = TransferStatus.COMPLETED
            manifest.saved_relative_path = rel_saved
            manifest.verified_sha256 = verified_sha
            manifest.error_message = ""
            manifest.updated_at = time.time()
            manifest.save(self._manifest_path(transfer_id))
            self._broadcast("transfer_completed", manifest)
            return self.serialize_manifest(manifest)

    async def set_status(self, transfer_id: str, action: str) -> dict[str, Any]:
        manifest = self._manifests.get(transfer_id)
        if not manifest:
            raise HTTPException(status_code=404, detail="Transfer not found")

        async with self._get_lock(transfer_id):
            if action == "approve":
                if manifest.status == TransferStatus.PENDING_APPROVAL:
                    manifest.status = TransferStatus.ACTIVE
            elif action == "reject":
                if manifest.status in {TransferStatus.PENDING_APPROVAL, TransferStatus.ACTIVE, TransferStatus.PAUSED}:
                    manifest.status = TransferStatus.REJECTED
                    self._part_path(transfer_id).unlink(missing_ok=True)
            elif action == "pause":
                if manifest.status == TransferStatus.ACTIVE:
                    manifest.status = TransferStatus.PAUSED
            elif action == "resume":
                if manifest.status in {TransferStatus.PAUSED, TransferStatus.FAILED}:
                    manifest.status = TransferStatus.ACTIVE
                    manifest.error_message = ""
            elif action == "cancel":
                if manifest.status != TransferStatus.COMPLETED:
                    manifest.status = TransferStatus.CANCELLED
                    self._part_path(transfer_id).unlink(missing_ok=True)
            else:
                raise HTTPException(status_code=400, detail=f"Unsupported action: {action}")

            manifest.updated_at = time.time()
            manifest.save(self._manifest_path(transfer_id))
            self._broadcast(f"transfer_{action}", manifest)
            return self.serialize_manifest(manifest)

    def cleanup_expired(self, incomplete_ttl_sec: int = 86400, completed_ttl_sec: int = 604800) -> int:
        """Remove expired incomplete .part/.json staging files."""
        now = time.time()
        removed = 0
        for tid in list(self._manifests.keys()):
            manifest = self._manifests[tid]
            age = now - manifest.updated_at
            is_terminal = manifest.status in TERMINAL_STATUSES
            if (not is_terminal and age > incomplete_ttl_sec) or (is_terminal and age > completed_ttl_sec):
                self._part_path(tid).unlink(missing_ok=True)
                self._manifest_path(tid).unlink(missing_ok=True)
                del self._manifests[tid]
                self._speeds.pop(tid, None)
                removed += 1
        # Also clean orphan .part files with no matching manifest.
        for part in self.transfers_dir.glob("*.part"):
            tid = part.stem
            if tid not in self._manifests:
                try:
                    if now - part.stat().st_mtime > 3600:
                        part.unlink(missing_ok=True)
                        removed += 1
                except OSError:
                    pass
        return removed
