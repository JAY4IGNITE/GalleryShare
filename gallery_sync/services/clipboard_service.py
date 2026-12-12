"""Explicit, permission-controlled manual clipboard/text/URL sharing service."""

from __future__ import annotations

from dataclasses import asdict, dataclass, field
import json
import os
from pathlib import Path
import time
from typing import Any
import uuid

MAX_CLIPBOARD_CHARS = 65536
MAX_CLIPBOARD_ENTRIES = 30


@dataclass
class ClipboardEntry:
    id: str
    text: str
    source_device_name: str
    kind: str = "text"  # "url" | "text"
    created_at: float = field(default_factory=time.time)

    def to_dict(self) -> dict[str, Any]:
        return asdict(self)


class ClipboardService:
    """Stores manually shared snippets/URLs in .clipboard.json without OS clipboard polling."""

    def __init__(self, store_path: Path) -> None:
        self.store_path = store_path
        self._entries: list[ClipboardEntry] = self._load()

    def _load(self) -> list[ClipboardEntry]:
        if not self.store_path.exists():
            return []
        try:
            raw = json.loads(self.store_path.read_text(encoding="utf-8"))
            if not isinstance(raw, list):
                return []
            return [ClipboardEntry(**item) for item in raw if isinstance(item, dict)][:MAX_CLIPBOARD_ENTRIES]
        except (OSError, ValueError, TypeError):
            return []

    def _save(self) -> None:
        self.store_path.parent.mkdir(parents=True, exist_ok=True)
        tmp_path = self.store_path.with_suffix(".json.tmp")
        tmp_path.write_text(json.dumps([e.to_dict() for e in self._entries], indent=2), encoding="utf-8")
        os.replace(tmp_path, self.store_path)

    def add(self, text: str, source_device_name: str = "Device") -> dict[str, Any]:
        cleaned = (text or "").strip()
        if not cleaned:
            raise ValueError("Clipboard text cannot be empty")
        if len(cleaned) > MAX_CLIPBOARD_CHARS:
            raise ValueError(f"Clipboard text exceeds {MAX_CLIPBOARD_CHARS} characters")
        lower = cleaned.lower()
        kind = "url" if (lower.startswith("http://") or lower.startswith("https://")) else "text"
        entry = ClipboardEntry(
            id=uuid.uuid4().hex[:12],
            text=cleaned,
            source_device_name=source_device_name[:80],
            kind=kind,
        )
        self._entries.insert(0, entry)
        self._entries = self._entries[:MAX_CLIPBOARD_ENTRIES]
        self._save()
        return entry.to_dict()

    def list_entries(self) -> list[dict[str, Any]]:
        return [e.to_dict() for e in self._entries]

    def delete(self, entry_id: str) -> bool:
        before = len(self._entries)
        self._entries = [e for e in self._entries if e.id != entry_id]
        if len(self._entries) == before:
            return False
        self._save()
        return True

    def clear(self) -> None:
        self._entries.clear()
        self._save()
