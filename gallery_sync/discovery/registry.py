"""Persistent trusted device registry with capability tracking and instant revocation."""

from __future__ import annotations

from dataclasses import asdict, dataclass, field
import json
import os
from pathlib import Path
import time
from typing import Any


@dataclass
class DeviceRecord:
    """Registered peer device metadata and trust state."""

    device_id: str
    display_name: str
    platform: str = "android"
    app_version: str = "1.0.0"
    protocol_version: int = 1
    capabilities: list[str] = field(default_factory=lambda: ["http", "tcp", "chunks", "sha256"])
    trusted: bool = False
    auto_accept: bool = False
    revoked: bool = False
    token_version: int = 1
    paired_at: float | None = None
    last_seen_at: float = field(default_factory=time.time)
    last_ip: str = ""

    def to_public_dict(self) -> dict[str, Any]:
        return asdict(self)


class DeviceRegistry:
    """Manages registered and trusted devices in .devices.json."""

    def __init__(self, registry_path: Path) -> None:
        self.registry_path = registry_path
        self._devices: dict[str, DeviceRecord] = self._load()

    def _load(self) -> dict[str, DeviceRecord]:
        if not self.registry_path.exists():
            return {}
        try:
            raw = json.loads(self.registry_path.read_text(encoding="utf-8"))
            if not isinstance(raw, dict):
                return {}
            out: dict[str, DeviceRecord] = {}
            for dev_id, entry in raw.items():
                if isinstance(entry, dict):
                    out[str(dev_id)] = DeviceRecord(**entry)
            return out
        except (OSError, ValueError, TypeError):
            return {}

    def _save(self) -> None:
        self.registry_path.parent.mkdir(parents=True, exist_ok=True)
        tmp_path = self.registry_path.with_suffix(".json.tmp")
        payload = {dev_id: asdict(rec) for dev_id, rec in self._devices.items()}
        tmp_path.write_text(json.dumps(payload, indent=2), encoding="utf-8")
        os.replace(tmp_path, self.registry_path)

    def get(self, device_id: str) -> DeviceRecord | None:
        return self._devices.get(device_id)

    def list_devices(self) -> list[dict[str, Any]]:
        items = sorted(self._devices.values(), key=lambda d: d.last_seen_at, reverse=True)
        return [d.to_public_dict() for d in items]

    def register_or_update(
        self,
        *,
        device_id: str,
        display_name: str,
        platform: str = "android",
        app_version: str = "1.0.0",
        protocol_version: int = 1,
        capabilities: list[str] | None = None,
        last_ip: str = "",
        mark_trusted: bool | None = None,
    ) -> DeviceRecord:
        existing = self._devices.get(device_id)
        now = time.time()
        if existing is None:
            rec = DeviceRecord(
                device_id=device_id,
                display_name=display_name[:80],
                platform=platform[:32],
                app_version=app_version[:32],
                protocol_version=protocol_version,
                capabilities=list(capabilities or ["http", "tcp", "chunks", "sha256"]),
                trusted=bool(mark_trusted),
                auto_accept=False,
                revoked=False,
                paired_at=now if mark_trusted else None,
                last_seen_at=now,
                last_ip=last_ip,
            )
            self._devices[device_id] = rec
        else:
            existing.display_name = display_name[:80] or existing.display_name
            existing.platform = platform[:32] or existing.platform
            existing.app_version = app_version[:32] or existing.app_version
            existing.protocol_version = protocol_version
            if capabilities is not None:
                existing.capabilities = list(capabilities)
            if last_ip:
                existing.last_ip = last_ip
            existing.last_seen_at = now
            if mark_trusted is True:
                existing.trusted = True
                existing.revoked = False
                if existing.paired_at is None:
                    existing.paired_at = now
            rec = existing
        self._save()
        return rec

    def rename(self, device_id: str, new_name: str) -> DeviceRecord | None:
        rec = self._devices.get(device_id)
        if not rec:
            return None
        rec.display_name = new_name.strip()[:80] or rec.display_name
        self._save()
        return rec

    def set_auto_accept(self, device_id: str, enabled: bool) -> DeviceRecord | None:
        rec = self._devices.get(device_id)
        if not rec or not rec.trusted or rec.revoked:
            return None
        rec.auto_accept = bool(enabled)
        self._save()
        return rec

    def revoke(self, device_id: str) -> DeviceRecord | None:
        rec = self._devices.get(device_id)
        if not rec:
            return None
        rec.trusted = False
        rec.auto_accept = False
        rec.revoked = True
        rec.token_version += 1
        self._save()
        return rec

    def remove(self, device_id: str) -> bool:
        if device_id not in self._devices:
            return False
        del self._devices[device_id]
        self._save()
        return True
