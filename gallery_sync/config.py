"""Application paths and persistent configuration management."""

from __future__ import annotations

from dataclasses import asdict, dataclass
import json
import os
from pathlib import Path
import sys

from pydantic import BaseModel, Field

BUNDLE_DIR = Path(getattr(sys, "_MEIPASS", Path(__file__).resolve().parent.parent))
APP_DIR = (
    Path(sys.executable).resolve().parent
    if getattr(sys, "frozen", False)
    else Path(__file__).resolve().parent.parent
)
STATIC_DIR = BUNDLE_DIR / "static"
CONFIG_PATH = APP_DIR / "config.json"
INDEX_PATH = APP_DIR / ".sync_index.json"
DEFAULT_SAVE_DIR = str(APP_DIR / "SavedPhotos")
DEFAULT_PORT = 8765
DEFAULT_MAX_BATCH_FILES = 500
DEFAULT_MAX_FILE_SIZE_MB = 4096


@dataclass
class AppConfig:
    """Persistent application settings."""

    save_dir: str = DEFAULT_SAVE_DIR
    port: int = DEFAULT_PORT
    organize_by_category: bool = True
    organize_by_date: bool = False
    pin: str = ""
    max_batch_files: int = DEFAULT_MAX_BATCH_FILES
    max_file_size_mb: int = DEFAULT_MAX_FILE_SIZE_MB


class ConfigUpdateRequest(BaseModel):
    """Payload for updating server configuration from localhost."""

    save_dir: str = Field(..., min_length=1, max_length=500)
    organize_by_category: bool = True
    organize_by_date: bool = False
    pin: str = Field(default="", max_length=32)
    max_batch_files: int = Field(default=DEFAULT_MAX_BATCH_FILES, ge=1, le=5000)
    max_file_size_mb: int = Field(default=DEFAULT_MAX_FILE_SIZE_MB, ge=1, le=20480)


def load_config(config_path: Path = CONFIG_PATH) -> AppConfig:
    """Load config from disk, creating defaults if missing."""
    if not config_path.exists():
        cfg = AppConfig()
        save_config(cfg, config_path)
        return cfg

    try:
        raw = json.loads(config_path.read_text(encoding="utf-8"))
        return AppConfig(
            save_dir=str(raw.get("save_dir") or DEFAULT_SAVE_DIR),
            port=int(raw.get("port") or DEFAULT_PORT),
            organize_by_category=bool(raw.get("organize_by_category", True)),
            organize_by_date=bool(raw.get("organize_by_date", False)),
            pin=str(raw.get("pin") or ""),
            max_batch_files=max(1, min(5000, int(raw.get("max_batch_files") or DEFAULT_MAX_BATCH_FILES))),
            max_file_size_mb=max(1, min(20480, int(raw.get("max_file_size_mb") or DEFAULT_MAX_FILE_SIZE_MB))),
        )
    except (OSError, ValueError, TypeError):
        return AppConfig()


def save_config(cfg: AppConfig, config_path: Path = CONFIG_PATH) -> None:
    """Persist config atomically to disk."""
    tmp_path = config_path.with_suffix(".json.tmp")
    tmp_path.write_text(json.dumps(asdict(cfg), indent=2), encoding="utf-8")
    os.replace(tmp_path, config_path)
