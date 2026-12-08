"""Media file sanitization, deduplication index, streaming save, and folder stats."""

from __future__ import annotations

from datetime import datetime, timezone
import hashlib
import json
import os
from pathlib import Path
import re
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
    tmp_path = index_path.with_suffix(".json.tmp")
    tmp_path.write_text(json.dumps(index), encoding="utf-8")
    os.replace(tmp_path, index_path)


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
