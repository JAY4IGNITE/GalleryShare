"""Media file sanitization, deduplication index, streaming save, and folder stats."""

from __future__ import annotations

from datetime import datetime, timezone
import errno
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import time
from typing import Any, AsyncIterator
import urllib.parse
import uuid

from fastapi import HTTPException

WINDOWS_RESERVED_NAMES = {
    "CON",
    "PRN",
    "AUX",
    "NUL",
    *(f"COM{i}" for i in range(1, 10)),
    *(f"LPT{i}" for i in range(1, 10)),
}
INVALID_FILENAME_CHARS_RE = re.compile(r'[<>:"/\\|?*\x00-\x1f]')


def sanitize_filename(raw_name: str) -> str:
    """Return a Windows-safe filename stripped of path components."""
    decoded = urllib.parse.unquote(raw_name or "").strip()
    base = decoded.replace("\\", "/").split("/")[-1].strip()
    cleaned = INVALID_FILENAME_CHARS_RE.sub("_", base).rstrip(" .")

    if not cleaned:
        cleaned = f"photo_{datetime.now().strftime('%Y%m%d_%H%M%S')}.jpg"

    stem, dot, ext = cleaned.partition(".")
    if stem.upper() in WINDOWS_RESERVED_NAMES:
        stem = f"_{stem}"
        cleaned = f"{stem}{dot}{ext}" if dot else stem

    return cleaned[:200]


def sanitize_relative_subdir(raw_path: str | None) -> list[str]:
    """Sanitize an optional relative folder path into safe directory segments."""
    if not raw_path:
        return []
    decoded = urllib.parse.unquote(raw_path).replace("\\", "/").strip("/")
    segments: list[str] = []
    for part in decoded.split("/"):
        piece = part.strip()
        if not piece or piece in {".", ".."} or ":" in piece:
            continue
        cleaned = INVALID_FILENAME_CHARS_RE.sub("_", piece).rstrip(" .")
        if not cleaned:
            continue
        if cleaned.upper() in WINDOWS_RESERVED_NAMES:
            cleaned = f"_{cleaned}"
        segments.append(cleaned[:80])
    return segments[:12]


def resolve_target_directory(
    base_dir: Path,
    filename: str,
    organize_by_category: bool,
    organize_by_date: bool,
    mtime_sec: float | None,
    relative_subdir: str | None = None,
) -> Path:
    """Compute and create the safe destination folder inside base_dir."""
    target = base_dir
    subdir_parts = sanitize_relative_subdir(relative_subdir)
    if subdir_parts:
        for part in subdir_parts:
            target = target / part
    else:
        if organize_by_category:
            target = target / category_folder_name(filename)
        if organize_by_date:
            dt = datetime.fromtimestamp(mtime_sec) if mtime_sec is not None else datetime.now()
            target = target / f"{dt.year:04d}-{dt.month:02d}"
    target.mkdir(parents=True, exist_ok=True)
    resolved_base = base_dir.resolve()
    resolved_target = target.resolve()
    if resolved_target != resolved_base and resolved_base not in resolved_target.parents:
        raise HTTPException(status_code=400, detail="Invalid destination path")
    return target


def get_disk_space_info(path: Path) -> dict[str, int]:
    """Return total, used, and free bytes for the drive hosting path."""
    target = path if path.exists() else path.parent
    usage = shutil.disk_usage(target)
    return {"total_bytes": usage.total, "used_bytes": usage.used, "free_bytes": usage.free}


def ensure_sufficient_disk_space(path: Path, required_bytes: int, reserve_bytes: int = 16 * 1024 * 1024) -> None:
    """Raise 507 Insufficient Storage if destination lacks space for an incoming transfer."""
    if required_bytes <= 0:
        return
    try:
        info = get_disk_space_info(path)
    except OSError:
        return
    if info["free_bytes"] < required_bytes + reserve_bytes:
        raise HTTPException(
            status_code=507,
            detail=f"Insufficient disk space: need {required_bytes} bytes, only {info['free_bytes']} bytes free.",
        )


def cleanup_orphaned_temp_files(base_dir: Path, max_age_sec: int = 3600) -> int:
    """Remove stale .upload_*.tmp files older than max_age_sec."""
    if not base_dir.exists():
        return 0
    cutoff = time.time() - max_age_sec
    removed = 0
    for entry in base_dir.rglob(".upload_*.tmp"):
        try:
            if entry.is_file() and entry.stat().st_mtime < cutoff:
                entry.unlink(missing_ok=True)
                removed += 1
        except OSError:
            continue
    return removed


def load_hash_index(index_path: Path) -> dict[str, str]:
    """Load mapping of '<resolved_save_dir>::<sha256>' -> relative path."""
    if not index_path.exists():
        return {}
    try:
        data = json.loads(index_path.read_text(encoding="utf-8"))
        return data if isinstance(data, dict) else {}
    except (OSError, ValueError):
        return {}


def save_hash_index(index: dict[str, str], index_path: Path) -> None:
    """Persist hash index atomically."""
    atomic_write_text(index_path, json.dumps(index), encoding="utf-8")


def _file_sha256(path: Path) -> str:
    hasher = hashlib.sha256()
    with path.open("rb") as handle:
        while chunk := handle.read(1024 * 1024):
            hasher.update(chunk)
    return hasher.hexdigest()


def find_existing_duplicate(
    base_dir: Path,
    hash_index: dict[str, str],
    index_path: Path,
    digest: str,
    file_size: int,
) -> str | None:
    """Return existing relative path in base_dir matching digest, scanning same-size files on disk if unindexed."""
    clean_sha = (digest or "").strip().lower()
    if not clean_sha:
        return None

    index_key = f"{base_dir}::{clean_sha}"
    existing_rel = hash_index.get(index_key)
    if existing_rel and (base_dir / existing_rel).is_file():
        return existing_rel

    if not base_dir.exists():
        return None

    changed = False
    for entry in base_dir.rglob("*"):
        if not entry.is_file():
            continue
        rel_parts = entry.relative_to(base_dir).parts
        if any(part.startswith(".") or part == "Outbox" for part in rel_parts):
            continue
        if entry.name.endswith(".tmp"):
            continue
        try:
            if entry.stat().st_size != file_size:
                continue
            file_sha = _file_sha256(entry).lower()
        except OSError:
            continue
        rel = "/".join(rel_parts)
        file_key = f"{base_dir}::{file_sha}"
        if hash_index.get(file_key) != rel:
            hash_index[file_key] = rel
            changed = True
        if file_sha == clean_sha:
            if changed:
                save_hash_index(hash_index, index_path)
            return rel

    if changed:
        save_hash_index(hash_index, index_path)
    return None


_WIN_LOCK_ERRORS = {5, 32}


def atomic_replace(src: Path, dst: Path, attempts: int = 12) -> None:
    """Replace dst with src, retrying Windows OneDrive/antivirus transient locks."""
    dst.parent.mkdir(parents=True, exist_ok=True)
    last_exc: OSError | None = None
    for attempt in range(attempts):
        try:
            os.replace(src, dst)
            return
        except PermissionError as exc:
            last_exc = exc
        except OSError as exc:
            if exc.errno == errno.EXDEV or getattr(exc, "winerror", None) == 17:
                shutil.copy2(src, dst)
                src.unlink(missing_ok=True)
                return
            if getattr(exc, "winerror", None) not in _WIN_LOCK_ERRORS:
                raise
            last_exc = exc
        time.sleep(min(0.25, 0.015 * (1.5 ** attempt)))
    if last_exc is not None:
        raise last_exc


def atomic_write_text(dst: Path, content: str, encoding: str = "utf-8") -> None:
    """Write text safely with a unique staging file and OneDrive lock fallback."""
    dst.parent.mkdir(parents=True, exist_ok=True)
    tmp_path = dst.with_name(f".{dst.name}.{uuid.uuid4().hex[:8]}.tmp")
    tmp_path.write_text(content, encoding=encoding)
    try:
        atomic_replace(tmp_path, dst)
    except PermissionError:
        tmp_path.unlink(missing_ok=True)
        for attempt in range(8):
            try:
                dst.write_text(content, encoding=encoding)
                return
            except PermissionError:
                if attempt == 7:
                    raise
                time.sleep(0.05 * (attempt + 1))


def unique_destination_path(target_dir: Path, filename: str) -> Path:
    """Return a non-colliding file path in target_dir."""
    candidate = target_dir / filename
    if not candidate.exists():
        return candidate

    stem = candidate.stem
    suffix = candidate.suffix
    counter = 1
    while True:
        numbered = target_dir / f"{stem} ({counter}){suffix}"
        if not numbered.exists():
            return numbered
        counter += 1


def scan_folder_stats(save_dir: Path, limit: int = 25) -> dict[str, Any]:
    """Count media files and collect the most recently modified files."""
    if not save_dir.exists():
        return {"file_count": 0, "total_bytes": 0, "recent_files": []}

    files: list[tuple[float, int, str]] = []
    total_bytes = 0
    for entry in save_dir.rglob("*"):
        if not entry.is_file() or entry.name.startswith(".upload_"):
            continue
        try:
            stat = entry.stat()
        except OSError:
            continue
        total_bytes += stat.st_size
        rel = str(entry.relative_to(save_dir)).replace("\\", "/")
        files.append((stat.st_mtime, stat.st_size, rel))

    files.sort(key=lambda item: item[0], reverse=True)
    recent = [
        {
            "name": rel,
            "size": size,
            "modified_at": datetime.fromtimestamp(mtime, tz=timezone.utc).isoformat(),
        }
        for mtime, size, rel in files[:limit]
    ]
    return {
        "file_count": len(files),
        "total_bytes": total_bytes,
        "recent_files": recent,
    }


async def stream_to_temp_file(
    chunks: AsyncIterator[bytes],
    target_dir: Path,
    expected_size: int | None,
    max_bytes: int | None = None,
) -> tuple[Path, str, int]:
    """Stream incoming bytes to a temp file while computing SHA-256 and verifying byte limits."""
    tmp_path = target_dir / f".upload_{uuid.uuid4().hex}.tmp"
    hasher = hashlib.sha256()
    total_bytes = 0

    try:
        with tmp_path.open("wb") as handle:
            async for chunk in chunks:
                if not chunk:
                    continue
                total_bytes += len(chunk)
                if max_bytes is not None and total_bytes > max_bytes:
                    raise HTTPException(
                        status_code=413,
                        detail=f"File exceeds max upload limit ({max_bytes // (1024 * 1024)} MB)",
                    )
                handle.write(chunk)
                hasher.update(chunk)
    except HTTPException:
        tmp_path.unlink(missing_ok=True)
        raise
    except Exception as exc:
        tmp_path.unlink(missing_ok=True)
        raise HTTPException(status_code=500, detail=f"Upload interrupted: {exc}") from exc

    if total_bytes == 0:
        tmp_path.unlink(missing_ok=True)
        raise HTTPException(status_code=400, detail="Empty file received")

    if expected_size is not None and total_bytes != expected_size:
        tmp_path.unlink(missing_ok=True)
        raise HTTPException(
            status_code=400,
            detail=f"Incomplete upload: expected {expected_size} bytes, got {total_bytes}",
        )

    return tmp_path, hasher.hexdigest(), total_bytes


_CATEGORY_RULES: tuple[tuple[str, str, set[str]], ...] = (
    ("PDFs", "PDF", {"pdf"}),
    ("Images", "IMG", {"jpg", "jpeg", "png", "gif", "webp", "bmp", "tif", "tiff", "heic", "heif", "avif", "svg", "dng", "raw", "cr2", "nef", "arw", "orf", "rw2"}),
    ("Videos", "VID", {"mp4", "mov", "mkv", "avi", "webm", "m4v", "3gp", "wmv", "flv", "ts", "mts"}),
    ("Documents", "DOC", {"doc", "docx", "txt", "md", "rtf", "odt", "csv", "xls", "xlsx", "ppt", "pptx", "ods", "odp", "epub"}),
    ("Audio", "AUD", {"mp3", "wav", "m4a", "flac", "aac", "ogg", "opus", "wma"}),
    ("Archives", "ZIP", {"zip", "rar", "7z", "tar", "gz", "bz2", "xz"}),
    ("Apps", "APK", {"apk", "xapk", "exe", "msi", "dmg", "appimage"}),
)
_EXT_TO_CATEGORY: dict[str, tuple[str, str]] = {
    ext: (folder, badge)
    for folder, badge, exts in _CATEGORY_RULES
    for ext in exts
}


def category_folder_name(filename: str) -> str:
    """Return the destination subfolder name for a file based on its extension."""
    ext = Path(filename).suffix.lower().lstrip(".")
    folder, _ = _EXT_TO_CATEGORY.get(ext, ("Other", "FILE"))
    return folder


def file_type_badge(filename: str) -> str:
    """Return a short uppercase category label for UI display."""
    ext = Path(filename).suffix.lower().lstrip(".")
    if ext in _EXT_TO_CATEGORY:
        return _EXT_TO_CATEGORY[ext][1]
    return ext[:4].upper() if ext else "FILE"


class OutboxManager:
    """Manages files shared from the laptop so phones can download them."""

    def __init__(self, outbox_dir: Path) -> None:
        self.outbox_dir = outbox_dir
        self.index_path = outbox_dir / ".outbox_index.json"
        self.outbox_dir.mkdir(parents=True, exist_ok=True)
        self._items: dict[str, dict[str, Any]] = self._load_index()

    def _load_index(self) -> dict[str, dict[str, Any]]:
        if not self.index_path.exists():
            return {}
        try:
            raw = json.loads(self.index_path.read_text(encoding="utf-8"))
            if not isinstance(raw, dict):
                return {}
            valid: dict[str, dict[str, Any]] = {}
            for file_id, entry in raw.items():
                if not isinstance(entry, dict):
                    continue
                stored_name = str(entry.get("stored_name", ""))
                if stored_name and (self.outbox_dir / stored_name).is_file():
                    valid[str(file_id)] = entry
            return valid
        except (OSError, ValueError):
            return {}

    def _save_index(self) -> None:
        self.outbox_dir.mkdir(parents=True, exist_ok=True)
        atomic_write_text(self.index_path, json.dumps(self._items, indent=2), encoding="utf-8")

    async def add_stream(
        self,
        raw_filename: str,
        chunks: AsyncIterator[bytes],
        expected_size: int | None,
        max_bytes: int | None = None,
    ) -> dict[str, Any]:
        """Store an uploaded laptop file in the outbox and return its metadata."""
        self.outbox_dir.mkdir(parents=True, exist_ok=True)
        safe_name = sanitize_filename(raw_filename)
        file_id = uuid.uuid4().hex[:16]
        stored_name = f"{file_id}_{safe_name}"

        tmp_path, digest, total_bytes = await stream_to_temp_file(
            chunks, self.outbox_dir, expected_size, max_bytes=max_bytes
        )
        for existing in self._items.values():
            existing_path = self.outbox_dir / existing.get("stored_name", "")
            if not existing_path.is_file() or existing.get("size") != total_bytes:
                continue
            existing_sha = existing.get("sha256")
            if not existing_sha:
                try:
                    existing_sha = _file_sha256(existing_path)
                    existing["sha256"] = existing_sha
                except OSError:
                    continue
            if existing_sha == digest:
                tmp_path.unlink(missing_ok=True)
                return {**self._public_entry(existing), "duplicate": True}

        dest_path = self.outbox_dir / stored_name
        atomic_replace(tmp_path, dest_path)

        entry = {
            "id": file_id,
            "name": safe_name,
            "stored_name": stored_name,
            "size": total_bytes,
            "sha256": digest,
            "kind": file_type_badge(safe_name),
            "shared_at": datetime.now(tz=timezone.utc).isoformat(),
        }
        self._items[file_id] = entry
        self._save_index()
        return self._public_entry(entry)

    @staticmethod
    def _public_entry(entry: dict[str, Any]) -> dict[str, Any]:
        return {
            "id": entry["id"],
            "name": entry["name"],
            "size": entry["size"],
            "kind": entry["kind"],
            "shared_at": entry["shared_at"],
        }

    def list_files(self) -> list[dict[str, Any]]:
        """Return outbox items sorted newest-first, pruning missing disk files."""
        changed = False
        active: list[dict[str, Any]] = []
        for file_id in list(self._items.keys()):
            entry = self._items[file_id]
            path = self.outbox_dir / entry["stored_name"]
            if not path.is_file():
                del self._items[file_id]
                changed = True
                continue
            active.append(self._public_entry(entry))
        if changed:
            self._save_index()
        active.sort(key=lambda item: item["shared_at"], reverse=True)
        return active

    def get_file_path(self, file_id: str) -> tuple[Path, str] | None:
        """Look up a safe on-disk path and display filename for a shared item."""
        entry = self._items.get(file_id)
        if not entry:
            return None
        path = (self.outbox_dir / entry["stored_name"]).resolve()
        if not path.is_file() or path.parent != self.outbox_dir.resolve():
            return None
        return path, entry["name"]

    def remove_file(self, file_id: str) -> bool:
        """Delete a single file from the outbox."""
        entry = self._items.pop(file_id, None)
        if not entry:
            return False
        (self.outbox_dir / entry["stored_name"]).unlink(missing_ok=True)
        self._save_index()
        return True

    def clear(self) -> None:
        """Remove all shared files from the outbox."""
        for entry in list(self._items.values()):
            (self.outbox_dir / entry["stored_name"]).unlink(missing_ok=True)
        self._items.clear()
        self._save_index()
