"""Local Wi-Fi Mobile Gallery Sync Server.

Serves a mobile-friendly upload web app for Android phones and a laptop dashboard
with a QR code, fixed destination folder configuration, and live transfer status.
"""

from __future__ import annotations

import argparse
import asyncio
from contextlib import asynccontextmanager
from dataclasses import asdict, dataclass
from datetime import datetime, timezone
import hashlib
import ipaddress
import json
import os
from pathlib import Path
import re
import shutil
import socket
import subprocess
import sys
import threading
from typing import Any
import urllib.parse
import uuid

from fastapi import FastAPI, HTTPException, Request, Response
from fastapi.responses import FileResponse, HTMLResponse, JSONResponse, RedirectResponse
from pydantic import BaseModel, Field
import segno
import uvicorn

BUNDLE_DIR = Path(getattr(sys, "_MEIPASS", Path(__file__).resolve().parent))
APP_DIR = (
    Path(sys.executable).resolve().parent
    if getattr(sys, "frozen", False)
    else Path(__file__).resolve().parent
)
STATIC_DIR = BUNDLE_DIR / "static"
CONFIG_PATH = APP_DIR / "config.json"
INDEX_PATH = APP_DIR / ".sync_index.json"
DEFAULT_SAVE_DIR = str(APP_DIR / "SavedPhotos")
DEFAULT_PORT = 8765
TRYCLOUDFLARE_URL_RE = re.compile(r"https://[a-zA-Z0-9-]+\.trycloudflare\.com")
PROXY_HEADERS = (
    "cf-connecting-ip",
    "true-client-ip",
    "x-forwarded-for",
    "x-real-ip",
    "forwarded",
    "cf-ray",
    "tailscale-user-login",
)

WINDOWS_RESERVED_NAMES = {
    "CON",
    "PRN",
    "AUX",
    "NUL",
    *(f"COM{i}" for i in range(1, 10)),
    *(f"LPT{i}" for i in range(1, 10)),
}
INVALID_FILENAME_CHARS_RE = re.compile(r'[<>:"/\\|?*\x00-\x1f]')
VIRTUAL_ADAPTER_HINTS = (
    "vethernet",
    "wsl",
    "hyper-v",
    "virtualbox",
    "vmware",
    "loopback",
    "tailscale",
    "zerotier",
    "docker",
    "vpn",
)


@dataclass
class AppConfig:
    """Persistent application settings."""

    save_dir: str = DEFAULT_SAVE_DIR
    port: int = DEFAULT_PORT
    organize_by_date: bool = False
    pin: str = ""


class ConfigUpdateRequest(BaseModel):
    """Payload for updating server configuration from localhost."""

    save_dir: str = Field(..., min_length=1, max_length=500)
    organize_by_date: bool = False
    pin: str = Field(default="", max_length=32)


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
            organize_by_date=bool(raw.get("organize_by_date", False)),
            pin=str(raw.get("pin") or ""),
        )
    except (OSError, ValueError, TypeError):
        return AppConfig()


def save_config(cfg: AppConfig, config_path: Path = CONFIG_PATH) -> None:
    """Persist config atomically to disk."""
    tmp_path = config_path.with_suffix(".json.tmp")
    tmp_path.write_text(json.dumps(asdict(cfg), indent=2), encoding="utf-8")
    os.replace(tmp_path, config_path)


def sanitize_filename(raw_name: str) -> str:
    """Return a Windows-safe filename stripped of path components."""
    decoded = urllib.parse.unquote(raw_name or "").strip()
    # Replace backslashes too in case a client sends Windows-style paths.
    base = decoded.replace("\\", "/").split("/")[-1].strip()
    cleaned = INVALID_FILENAME_CHARS_RE.sub("_", base).rstrip(" .")

    if not cleaned:
        cleaned = f"photo_{datetime.now().strftime('%Y%m%d_%H%M%S')}.jpg"

    stem, dot, ext = cleaned.partition(".")
    if stem.upper() in WINDOWS_RESERVED_NAMES:
        stem = f"_{stem}"
        cleaned = f"{stem}{dot}{ext}" if dot else stem

    return cleaned[:200]


def get_lan_ipv4_addresses() -> list[dict[str, str]]:
    """Discover reachable LAN IPv4 addresses on this machine."""
    candidates: list[dict[str, str]] = []
    seen_ips: set[str] = set()

    # Primary route IP via UDP socket connect (sends no packets).
    primary_ip: str | None = None
    try:
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as sock:
            sock.connect(("8.8.8.8", 80))
            ip = sock.getsockname()[0]
            if ip and not ip.startswith("127."):
                primary_ip = ip
    except OSError:
        primary_ip = None

    # Enumerate interface addresses via PowerShell on Windows for friendly adapter names.
    if os.name == "nt":
        try:
            ps_cmd = (
                "Get-NetIPAddress -AddressFamily IPv4 | "
                "Where-Object { $_.IPAddress -notlike '127.*' -and $_.IPAddress -notlike '169.254.*' } | "
                "Select-Object InterfaceAlias, IPAddress | ConvertTo-Json -Compress"
            )
            proc = subprocess.run(
                ["powershell", "-NoProfile", "-Command", ps_cmd],
                capture_output=True,
                text=True,
                timeout=3,
                check=False,
                creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0),
            )
            if proc.returncode == 0 and proc.stdout.strip():
                parsed = json.loads(proc.stdout)
                rows = parsed if isinstance(parsed, list) else [parsed]
                for row in rows:
                    ip = str(row.get("IPAddress", "")).strip()
                    alias = str(row.get("InterfaceAlias", "Network")).strip()
                    if not ip or ip in seen_ips:
                        continue
                    try:
                        addr = ipaddress.ip_address(ip)
                        if addr.is_loopback or addr.is_link_local:
                            continue
                    except ValueError:
                        continue
                    seen_ips.add(ip)
                    candidates.append({"ip": ip, "interface": alias})
        except (OSError, subprocess.SubprocessError, ValueError):
            pass

    if primary_ip and primary_ip not in seen_ips:
        candidates.insert(0, {"ip": primary_ip, "interface": "Primary"})
        seen_ips.add(primary_ip)

    # Sort: primary IP first, physical/Wi-Fi adapters before virtual adapters.
    def sort_key(item: dict[str, str]) -> tuple[int, int, str]:
        ip = item["ip"]
        alias_lower = item["interface"].lower()
        is_primary = 0 if ip == primary_ip else 1
        is_virtual = 1 if any(hint in alias_lower for hint in VIRTUAL_ADAPTER_HINTS) else 0
        is_wifi = 0 if ("wi-fi" in alias_lower or "wifi" in alias_lower or "wlan" in alias_lower) else 1
        return (is_primary, is_virtual, f"{is_wifi}_{alias_lower}")

    candidates.sort(key=sort_key)
    return candidates


def is_local_request(request: Request) -> bool:
    """Return True only when the request originates directly from localhost (not via a tunnel/proxy)."""
    host = request.client.host if request.client else ""
    if host not in {"127.0.0.1", "::1", "localhost"}:
        return False
    if any(request.headers.get(header) for header in PROXY_HEADERS):
        return False
    return True


def find_cloudflared() -> str | None:
    """Locate the cloudflared executable if installed on this machine."""
    found = shutil.which("cloudflared")
    if found:
        return found
    if os.name == "nt":
        candidates = [
            Path(os.environ.get("ProgramFiles", r"C:\Program Files")) / "cloudflared" / "cloudflared.exe",
            Path(os.environ.get("ProgramFiles(x86)", r"C:\Program Files (x86)")) / "cloudflared" / "cloudflared.exe",
            Path(os.environ.get("LOCALAPPDATA", "")) / "Microsoft" / "WinGet" / "Links" / "cloudflared.exe",
        ]
        for path in candidates:
            if path.is_file():
                return str(path)
    return None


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


def create_app(config_path: Path = CONFIG_PATH, index_path: Path = INDEX_PATH) -> FastAPI:
    """Create and configure the FastAPI application."""

    @asynccontextmanager
    async def lifespan(application: FastAPI):
        cfg = load_config(config_path)
        Path(cfg.save_dir).mkdir(parents=True, exist_ok=True)
        application.state.config = cfg
        application.state.config_path = config_path
        application.state.index_path = index_path
        application.state.upload_lock = asyncio.Lock()
        application.state.hash_index = load_hash_index(index_path)
        application.state.recent_uploads = []
        application.state.live_url = os.environ.get("GALLERY_LIVE_URL", "").strip() or None
        application.state.tunnel_proc = None
        application.state.tunnel_error = None
        try:
            yield
        finally:
            proc = application.state.tunnel_proc
            if proc is not None and proc.poll() is None:
                proc.terminate()
                try:
                    proc.wait(timeout=3)
                except subprocess.TimeoutExpired:
                    proc.kill()

    app = FastAPI(title="Mobile Gallery Sync", lifespan=lifespan)

    def ensure_pin(request: Request) -> None:
        cfg: AppConfig = app.state.config
        if not cfg.pin:
            return
        if is_local_request(request):
            return
        provided = request.headers.get("X-Auth-Pin", "")
        if provided != cfg.pin:
            raise HTTPException(status_code=401, detail="Invalid or missing PIN")

    @app.get("/", response_class=HTMLResponse)
    async def index() -> FileResponse:
        return FileResponse(STATIC_DIR / "index.html")

    @app.get("/manifest.webmanifest")
    async def manifest() -> FileResponse:
        return FileResponse(STATIC_DIR / "manifest.webmanifest", media_type="application/manifest+json")

    @app.get("/sw.js")
    async def service_worker() -> FileResponse:
        return FileResponse(STATIC_DIR / "sw.js", media_type="application/javascript")

    @app.get("/icon.svg")
    async def icon_svg() -> FileResponse:
        return FileResponse(STATIC_DIR / "icon.svg", media_type="image/svg+xml")

    @app.get("/icon-192.png")
    async def icon_192() -> FileResponse:
        return FileResponse(STATIC_DIR / "icon-192.png", media_type="image/png")

    @app.get("/icon-512.png")
    async def icon_512() -> FileResponse:
        return FileResponse(STATIC_DIR / "icon-512.png", media_type="image/png")

    @app.post("/share-target")
    async def share_target_fallback() -> RedirectResponse:
        return RedirectResponse("/", status_code=303)

    @app.get("/api/info")
    async def get_info(request: Request) -> JSONResponse:
        cfg: AppConfig = app.state.config
        save_dir = Path(cfg.save_dir).expanduser().resolve()
        save_dir.mkdir(parents=True, exist_ok=True)
        is_local = is_local_request(request)
        ips = get_lan_ipv4_addresses()
        urls = [
            {"url": f"http://{item['ip']}:{cfg.port}", "interface": item["interface"], "ip": item["ip"]}
            for item in ips
        ]
        tunnel_proc = app.state.tunnel_proc
        tunnel_running = bool(tunnel_proc is not None and tunnel_proc.poll() is None)
        live_url = app.state.live_url if (tunnel_running or os.environ.get("GALLERY_LIVE_URL")) else None
        if live_url:
            urls.insert(0, {"url": live_url, "interface": "Live Internet Tunnel (HTTPS)", "ip": "HTTPS"})
        primary_url = urls[0]["url"] if urls else f"http://127.0.0.1:{cfg.port}"
        stats = scan_folder_stats(save_dir)

        return JSONResponse(
            {
                "is_local": is_local,
                "pin_required": bool(cfg.pin),
                "save_dir": str(save_dir),
                "organize_by_date": cfg.organize_by_date,
                "port": cfg.port,
                "primary_url": primary_url,
                "urls": urls,
                "live_url": live_url,
                "tunnel_running": tunnel_running,
                "tunnel_error": app.state.tunnel_error,
                "cloudflared_installed": bool(find_cloudflared()),
                "file_count": stats["file_count"],
                "total_bytes": stats["total_bytes"],
                "recent_files": stats["recent_files"],
                "recent_uploads": app.state.recent_uploads[:20],
            }
        )

    @app.get("/api/qr.svg")
    async def get_qr_svg(url: str | None = None) -> Response:
        cfg: AppConfig = app.state.config
        ips = get_lan_ipv4_addresses()
        allowed_urls = {f"http://{item['ip']}:{cfg.port}" for item in ips}
        allowed_urls.add(f"http://127.0.0.1:{cfg.port}")
        if app.state.live_url:
            allowed_urls.add(app.state.live_url)

        default_url = app.state.live_url or (
            f"http://{ips[0]['ip']}:{cfg.port}" if ips else f"http://127.0.0.1:{cfg.port}"
        )
        target_url = url if (url and url in allowed_urls) else default_url
        qr = segno.make(target_url, error="m")
        svg_bytes = qr.svg_inline(scale=6, border=2, dark="#111827", light="#ffffff")
        return Response(content=svg_bytes, media_type="image/svg+xml")

    @app.post("/api/tunnel/start")
    async def start_tunnel(request: Request) -> JSONResponse:
        if not is_local_request(request):
            raise HTTPException(status_code=403, detail="Tunnel control is only allowed from the laptop.")

        cfg: AppConfig = app.state.config
        if not cfg.pin:
            raise HTTPException(
                status_code=400,
                detail="Please set an Upload PIN first before opening a public Live Internet Tunnel.",
            )

        existing = app.state.tunnel_proc
        if existing is not None and existing.poll() is None and app.state.live_url:
            return JSONResponse({"status": "running", "live_url": app.state.live_url})

        exe = find_cloudflared()
        if not exe:
            raise HTTPException(
                status_code=400,
                detail="cloudflared is not installed. Run: winget install Cloudflare.cloudflared",
            )

        app.state.live_url = None
        app.state.tunnel_error = None
        proc = subprocess.Popen(
            [exe, "tunnel", "--no-autoupdate", "--url", f"http://127.0.0.1:{cfg.port}"],
            stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT,
            text=True,
            encoding="utf-8",
            errors="replace",
            creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0),
        )
        app.state.tunnel_proc = proc

        url_found = threading.Event()
        recent_lines: list[str] = []

        def read_tunnel_output() -> None:
            assert proc.stdout is not None
            for line in proc.stdout:
                recent_lines.append(line.strip())
                if len(recent_lines) > 25:
                    recent_lines.pop(0)
                match = TRYCLOUDFLARE_URL_RE.search(line)
                if match and not app.state.live_url:
                    app.state.live_url = match.group(0)
                    url_found.set()

        reader = threading.Thread(target=read_tunnel_output, daemon=True)
        reader.start()

        deadline = asyncio.get_running_loop().time() + 18.0
        while asyncio.get_running_loop().time() < deadline:
            if url_found.is_set():
                return JSONResponse({"status": "running", "live_url": app.state.live_url})
            if proc.poll() is not None:
                break
            await asyncio.sleep(0.25)

        if proc.poll() is not None:
            app.state.tunnel_error = " ".join(recent_lines[-3:]) or "cloudflared exited unexpectedly."
            raise HTTPException(status_code=500, detail=app.state.tunnel_error)

        app.state.tunnel_error = "Timed out waiting for Cloudflare tunnel URL."
        proc.terminate()
        raise HTTPException(status_code=504, detail=app.state.tunnel_error)

    @app.post("/api/tunnel/stop")
    async def stop_tunnel(request: Request) -> JSONResponse:
        if not is_local_request(request):
            raise HTTPException(status_code=403, detail="Tunnel control is only allowed from the laptop.")

        proc = app.state.tunnel_proc
        if proc is not None and proc.poll() is None:
            proc.terminate()
            try:
                proc.wait(timeout=3)
            except subprocess.TimeoutExpired:
                proc.kill()
        app.state.tunnel_proc = None
        app.state.live_url = None
        app.state.tunnel_error = None
        return JSONResponse({"status": "stopped"})

    @app.post("/api/config")
    async def update_config(payload: ConfigUpdateRequest, request: Request) -> JSONResponse:
        if not is_local_request(request):
            raise HTTPException(status_code=403, detail="Configuration can only be changed from the laptop.")

        candidate_dir = Path(payload.save_dir.strip()).expanduser()
        if not candidate_dir.is_absolute():
            raise HTTPException(status_code=400, detail="Please enter a full folder path (e.g. C:\\Users\\ramuv\\MobileGallery).")

        try:
            resolved_dir = candidate_dir.resolve()
            resolved_dir.mkdir(parents=True, exist_ok=True)
        except OSError as exc:
            raise HTTPException(status_code=400, detail=f"Cannot create or access folder: {exc}") from exc

        cfg: AppConfig = app.state.config
        cfg.save_dir = str(resolved_dir)
        cfg.organize_by_date = payload.organize_by_date
        cfg.pin = payload.pin.strip()
        save_config(cfg, app.state.config_path)

        return JSONResponse(
            {
                "status": "ok",
                "save_dir": cfg.save_dir,
                "organize_by_date": cfg.organize_by_date,
                "pin_required": bool(cfg.pin),
            }
        )

    @app.post("/api/open-folder")
    async def open_folder(request: Request) -> JSONResponse:
        if not is_local_request(request):
            raise HTTPException(status_code=403, detail="Only allowed from the laptop.")

        cfg: AppConfig = app.state.config
        save_dir = Path(cfg.save_dir).expanduser().resolve()
        save_dir.mkdir(parents=True, exist_ok=True)

        if os.name == "nt":
            os.startfile(str(save_dir))  # type: ignore[attr-defined]
        elif sys.platform == "darwin":
            subprocess.Popen(["open", str(save_dir)])
        else:
            subprocess.Popen(["xdg-open", str(save_dir)])

        return JSONResponse({"status": "ok", "save_dir": str(save_dir)})

    @app.post("/api/upload")
    async def upload_file(request: Request) -> JSONResponse:
        ensure_pin(request)

        cfg: AppConfig = app.state.config
        base_dir = Path(cfg.save_dir).expanduser().resolve()
        base_dir.mkdir(parents=True, exist_ok=True)

        raw_name = request.headers.get("X-File-Name", "")
        if not raw_name:
            raise HTTPException(status_code=400, detail="Missing X-File-Name header")

        safe_name = sanitize_filename(raw_name)

        # Parse original modified timestamp (milliseconds since epoch) if provided.
        mtime_sec: float | None = None
        raw_mtime = request.headers.get("X-Last-Modified")
        if raw_mtime:
            try:
                parsed_ms = float(raw_mtime)
                if parsed_ms > 0:
                    mtime_sec = parsed_ms / 1000.0
            except ValueError:
                mtime_sec = None

        expected_size: int | None = None
        raw_size = request.headers.get("X-File-Size")
        if raw_size:
            try:
                parsed_size = int(raw_size)
                if parsed_size > 0:
                    expected_size = parsed_size
            except ValueError:
                expected_size = None

        target_dir = base_dir
        if cfg.organize_by_date:
            dt = (
                datetime.fromtimestamp(mtime_sec)
                if mtime_sec is not None
                else datetime.now()
            )
            target_dir = base_dir / f"{dt.year:04d}-{dt.month:02d}"
            target_dir.mkdir(parents=True, exist_ok=True)

        tmp_path = target_dir / f".upload_{uuid.uuid4().hex}.tmp"
        hasher = hashlib.sha256()
        total_bytes = 0

        try:
            with tmp_path.open("wb") as handle:
                async for chunk in request.stream():
                    if not chunk:
                        continue
                    handle.write(chunk)
                    hasher.update(chunk)
                    total_bytes += len(chunk)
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

        digest = hasher.hexdigest()
        index_key = f"{base_dir}::{digest}"

        async with app.state.upload_lock:
            hash_index: dict[str, str] = app.state.hash_index
            existing_rel = hash_index.get(index_key)
            if existing_rel:
                existing_path = base_dir / existing_rel
                if existing_path.exists():
                    tmp_path.unlink(missing_ok=True)
                    return JSONResponse(
                        {
                            "status": "duplicate",
                            "filename": existing_rel,
                            "bytes": total_bytes,
                        }
                    )

            dest_path = unique_destination_path(target_dir, safe_name)
            os.replace(tmp_path, dest_path)

            if mtime_sec is not None:
                try:
                    os.utime(dest_path, (mtime_sec, mtime_sec))
                except OSError:
                    pass

            rel_saved = str(dest_path.relative_to(base_dir)).replace("\\", "/")
            hash_index[index_key] = rel_saved
            save_hash_index(hash_index, app.state.index_path)

            app.state.recent_uploads.insert(
                0,
                {
                    "filename": rel_saved,
                    "bytes": total_bytes,
                    "saved_at": datetime.now(tz=timezone.utc).isoformat(),
                },
            )
            app.state.recent_uploads = app.state.recent_uploads[:50]

        return JSONResponse(
            {
                "status": "saved",
                "filename": rel_saved,
                "bytes": total_bytes,
                "save_dir": str(base_dir),
            }
        )

    return app


app = create_app()


def main() -> None:
    """CLI entry point for starting the gallery sync server."""
    parser = argparse.ArgumentParser(description="Mobile Gallery to Laptop Wi-Fi Sync Server")
    parser.add_argument("--dir", dest="save_dir", help="Fixed destination folder path for received media")
    parser.add_argument("--port", type=int, help="Port to listen on (default: 8765)")
    args = parser.parse_args()

    cfg = load_config()
    if args.save_dir:
        cfg.save_dir = str(Path(args.save_dir).expanduser().resolve())
    if args.port:
        cfg.port = args.port
    save_config(cfg)

    Path(cfg.save_dir).mkdir(parents=True, exist_ok=True)
    ips = get_lan_ipv4_addresses()
    primary_url = f"http://{ips[0]['ip']}:{cfg.port}" if ips else f"http://127.0.0.1:{cfg.port}"

    print("=" * 60)
    print("  Mobile Gallery Sync Server")
    print("=" * 60)
    print(f"  Laptop Dashboard : http://127.0.0.1:{cfg.port}")
    print(f"  Mobile Upload URL: {primary_url}")
    print(f"  Fixed Save Folder: {cfg.save_dir}")
    print("=" * 60)

    try:
        qr = segno.make(primary_url, error="m")
        qr.terminal(compact=True)
    except Exception:
        pass

    uvicorn.run(app, host="0.0.0.0", port=cfg.port, log_level="warning")


if __name__ == "__main__":
    main()
