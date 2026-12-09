"""FastAPI application factory and HTTP route definitions."""

from __future__ import annotations

import asyncio
from contextlib import asynccontextmanager
from datetime import datetime, timezone
import hashlib
import hmac
import io
import os
from pathlib import Path
import secrets
import subprocess
import sys

from fastapi import FastAPI, HTTPException, Request, Response
from fastapi.responses import FileResponse, HTMLResponse, JSONResponse, RedirectResponse
from fastapi.staticfiles import StaticFiles
import segno

from .config import (
    CONFIG_PATH,
    INDEX_PATH,
    STATIC_DIR,
    AppConfig,
    ConfigUpdateRequest,
    load_config,
    save_config,
)
from .network import TunnelManager, find_cloudflared, get_lan_ipv4_addresses, is_local_request
from .storage import (
    OutboxManager,
    category_folder_name,
    load_hash_index,
    sanitize_filename,
    save_hash_index,
    scan_folder_stats,
    stream_to_temp_file,
    unique_destination_path,
)

AUTH_COOKIE_NAME = "gallery_auth"


def _sign_pin(pin: str, secret: bytes) -> str:
    return hmac.new(secret, pin.encode("utf-8"), hashlib.sha256).hexdigest()


def _verify_auth_cookie(cookie_val: str | None, pin: str, secret: bytes) -> bool:
    if not cookie_val or not pin:
        return False
    expected = _sign_pin(pin, secret)
    return hmac.compare_digest(cookie_val, expected)


def _parse_positive_float(raw: str | None) -> float | None:
    if not raw:
        return None
    try:
        val = float(raw)
        return val if val > 0 else None
    except ValueError:
        return None


def _parse_positive_int(raw: str | None) -> int | None:
    if not raw:
        return None
    try:
        val = int(raw)
        return val if val > 0 else None
    except ValueError:
        return None


def create_app(
    config_path: Path = CONFIG_PATH,
    index_path: Path = INDEX_PATH,
    outbox_dir: Path | None = None,
) -> FastAPI:
    """Create and configure the FastAPI application."""
    resolved_outbox = outbox_dir or (config_path.parent / "Outbox")

    @asynccontextmanager
    async def lifespan(application: FastAPI):
        cfg = load_config(config_path)
        Path(cfg.save_dir).mkdir(parents=True, exist_ok=True)
        static_live = os.environ.get("GALLERY_LIVE_URL", "").strip() or None

        application.state.config = cfg
        application.state.config_path = config_path
        application.state.index_path = index_path
        application.state.upload_lock = asyncio.Lock()
        application.state.outbox_lock = asyncio.Lock()
        application.state.hash_index = load_hash_index(index_path)
        application.state.outbox = OutboxManager(resolved_outbox)
        application.state.recent_uploads = []
        application.state.auth_secret = secrets.token_bytes(32)
        application.state.tunnel = TunnelManager(static_live_url=static_live)
        try:
            yield
        finally:
            application.state.tunnel.stop()

    app = FastAPI(title="Mobile Gallery Sync", lifespan=lifespan)
    app.mount("/static", StaticFiles(directory=STATIC_DIR), name="static")

    def require_local(request: Request, message: str) -> None:
        if not is_local_request(request):
            raise HTTPException(status_code=403, detail=message)

    def is_request_authenticated(request: Request) -> bool:
        cfg: AppConfig = app.state.config
        if not cfg.pin or is_local_request(request):
            return True
        provided = request.headers.get("X-Auth-Pin", "")
        if provided and hmac.compare_digest(provided, cfg.pin):
            return True
        return _verify_auth_cookie(
            request.cookies.get(AUTH_COOKIE_NAME), cfg.pin, app.state.auth_secret
        )

    def ensure_pin(request: Request) -> None:
        if not is_request_authenticated(request):
            raise HTTPException(status_code=401, detail="Invalid or missing PIN")

    @app.get("/", response_class=HTMLResponse)
    async def index() -> FileResponse:
        return FileResponse(STATIC_DIR / "index.html", headers={"Cache-Control": "no-store"})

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
        tunnel: TunnelManager = app.state.tunnel

        ips = get_lan_ipv4_addresses()
        urls = [
            {"url": f"http://{item['ip']}:{cfg.port}", "interface": item["interface"], "ip": item["ip"]}
            for item in ips
        ]
        live_url = tunnel.active_url
        if live_url:
            urls.insert(0, {"url": live_url, "interface": "Live Internet Tunnel (HTTPS)", "ip": "HTTPS"})
        primary_url = urls[0]["url"] if urls else f"http://127.0.0.1:{cfg.port}"
        stats = scan_folder_stats(save_dir)
        authenticated = is_request_authenticated(request)
        all_outbox = app.state.outbox.list_files()

        return JSONResponse(
            {
                "is_local": is_local_request(request),
                "pin_required": bool(cfg.pin),
                "authenticated": authenticated,
                "save_dir": str(save_dir),
                "organize_by_category": cfg.organize_by_category,
                "organize_by_date": cfg.organize_by_date,
                "port": cfg.port,
                "max_batch_files": cfg.max_batch_files,
                "max_file_size_mb": cfg.max_file_size_mb,
                "primary_url": primary_url,
                "urls": urls,
                "live_url": live_url,
                "tunnel_running": tunnel.is_running,
                "tunnel_error": tunnel.error,
                "cloudflared_installed": bool(find_cloudflared()),
                "file_count": stats["file_count"],
                "total_bytes": stats["total_bytes"],
                "recent_files": stats["recent_files"],
                "recent_uploads": app.state.recent_uploads[:20],
                "outbox_count": len(all_outbox),
                "outbox_files": all_outbox if authenticated else [],
            }
        )

    @app.post("/api/auth")
    async def authenticate_pin(request: Request) -> JSONResponse:
        cfg: AppConfig = app.state.config
        if not cfg.pin or is_local_request(request):
            return JSONResponse({"authenticated": True})

        provided = request.headers.get("X-Auth-Pin", "")
        if not provided or not hmac.compare_digest(provided, cfg.pin):
            raise HTTPException(status_code=401, detail="Invalid or missing PIN")

        response = JSONResponse({"authenticated": True})
        response.set_cookie(
            key=AUTH_COOKIE_NAME,
            value=_sign_pin(cfg.pin, app.state.auth_secret),
            httponly=True,
            samesite="lax",
            path="/",
        )
        return response

    @app.get("/api/outbox")
    async def list_outbox(request: Request) -> JSONResponse:
        ensure_pin(request)
        return JSONResponse({"files": app.state.outbox.list_files()})

    @app.post("/api/outbox")
    async def add_to_outbox(request: Request) -> JSONResponse:
        require_local(request, "Only the laptop can add files to send to phones.")
        raw_name = request.headers.get("X-File-Name", "")
        if not raw_name:
            raise HTTPException(status_code=400, detail="Missing X-File-Name header")

        cfg: AppConfig = app.state.config
        expected_size = _parse_positive_int(request.headers.get("X-File-Size"))
        max_bytes = cfg.max_file_size_mb * 1024 * 1024
        declared_size = expected_size or _parse_positive_int(request.headers.get("Content-Length"))
        if declared_size is not None and declared_size > max_bytes:
            raise HTTPException(
                status_code=413,
                detail=f"File exceeds max upload limit ({cfg.max_file_size_mb} MB)",
            )

        async with app.state.outbox_lock:
            entry = await app.state.outbox.add_stream(
                raw_name, request.stream(), expected_size, max_bytes=max_bytes
            )
        return JSONResponse({"status": "ready", "file": entry})

    @app.get("/api/outbox/{file_id}/download")
    async def download_from_outbox(file_id: str, request: Request) -> FileResponse:
        ensure_pin(request)
        found = app.state.outbox.get_file_path(file_id)
        if not found:
            raise HTTPException(status_code=404, detail="Shared file not found")
        path, filename = found
        return FileResponse(
            path,
            filename=filename,
            media_type="application/octet-stream",
            headers={"Cache-Control": "no-store"},
        )

    @app.delete("/api/outbox/{file_id}")
    async def delete_from_outbox(file_id: str, request: Request) -> JSONResponse:
        require_local(request, "Only the laptop can remove shared files.")
        removed = app.state.outbox.remove_file(file_id)
        if not removed:
            raise HTTPException(status_code=404, detail="Shared file not found")
        return JSONResponse({"status": "removed"})

    @app.delete("/api/outbox")
    async def clear_outbox(request: Request) -> JSONResponse:
        require_local(request, "Only the laptop can clear shared files.")
        app.state.outbox.clear()
        return JSONResponse({"status": "cleared"})

    @app.get("/api/qr.svg")
    async def get_qr_svg(url: str | None = None) -> Response:
        cfg: AppConfig = app.state.config
        tunnel: TunnelManager = app.state.tunnel
        ips = get_lan_ipv4_addresses()
        allowed_urls = {f"http://{item['ip']}:{cfg.port}" for item in ips}
        allowed_urls.add(f"http://127.0.0.1:{cfg.port}")
        if tunnel.active_url:
            allowed_urls.add(tunnel.active_url)

        default_url = tunnel.active_url or (
            f"http://{ips[0]['ip']}:{cfg.port}" if ips else f"http://127.0.0.1:{cfg.port}"
        )
        target_url = url if (url and url in allowed_urls) else default_url
        qr = segno.make(target_url, error="m")
        buf = io.BytesIO()
        qr.save(buf, kind="svg", scale=6, border=2, dark="#1d1d1f", light="#ffffff")
        return Response(
            content=buf.getvalue(),
            media_type="image/svg+xml",
            headers={"Cache-Control": "no-store"},
        )

    @app.post("/api/tunnel/start")
    async def start_tunnel(request: Request) -> JSONResponse:
        require_local(request, "Tunnel control is only allowed from the laptop.")
        cfg: AppConfig = app.state.config
        if not cfg.pin:
            raise HTTPException(
                status_code=400,
                detail="Please set an Upload PIN first before opening a public Live Internet Tunnel.",
            )
        live_url = await app.state.tunnel.start(cfg.port)
        return JSONResponse({"status": "running", "live_url": live_url})

    @app.post("/api/tunnel/stop")
    async def stop_tunnel(request: Request) -> JSONResponse:
        require_local(request, "Tunnel control is only allowed from the laptop.")
        app.state.tunnel.stop()
        return JSONResponse({"status": "stopped"})

    @app.post("/api/config")
    async def update_config(payload: ConfigUpdateRequest, request: Request) -> JSONResponse:
        require_local(request, "Configuration can only be changed from the laptop.")

        candidate_dir = Path(payload.save_dir.strip()).expanduser()
        if not candidate_dir.is_absolute():
            raise HTTPException(
                status_code=400,
                detail="Please enter a full folder path (e.g. C:\\Users\\ramuv\\MobileGallery).",
            )

        try:
            resolved_dir = candidate_dir.resolve()
            resolved_dir.mkdir(parents=True, exist_ok=True)
        except OSError as exc:
            raise HTTPException(status_code=400, detail=f"Cannot create or access folder: {exc}") from exc

        cfg: AppConfig = app.state.config
        new_pin = payload.pin.strip()
        if not new_pin and app.state.tunnel.is_running:
            app.state.tunnel.stop()

        cfg.save_dir = str(resolved_dir)
        cfg.organize_by_category = payload.organize_by_category
        cfg.organize_by_date = payload.organize_by_date
        cfg.pin = new_pin
        cfg.max_batch_files = payload.max_batch_files
        cfg.max_file_size_mb = payload.max_file_size_mb
        save_config(cfg, app.state.config_path)

        return JSONResponse(
            {
                "status": "ok",
                "save_dir": cfg.save_dir,
                "organize_by_category": cfg.organize_by_category,
                "organize_by_date": cfg.organize_by_date,
                "pin_required": bool(cfg.pin),
                "max_batch_files": cfg.max_batch_files,
                "max_file_size_mb": cfg.max_file_size_mb,
            }
        )

    @app.post("/api/open-folder")
    async def open_folder(request: Request) -> JSONResponse:
        require_local(request, "Only allowed from the laptop.")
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
        mtime_ms = _parse_positive_float(request.headers.get("X-Last-Modified"))
        mtime_sec = mtime_ms / 1000.0 if mtime_ms is not None else None
        expected_size = _parse_positive_int(request.headers.get("X-File-Size"))
        max_bytes = cfg.max_file_size_mb * 1024 * 1024
        declared_size = expected_size or _parse_positive_int(request.headers.get("Content-Length"))
        if declared_size is not None and declared_size > max_bytes:
            raise HTTPException(
                status_code=413,
                detail=f"File exceeds max upload limit ({cfg.max_file_size_mb} MB)",
            )

        target_dir = base_dir
        if cfg.organize_by_category:
            target_dir = target_dir / category_folder_name(safe_name)
        if cfg.organize_by_date:
            dt = datetime.fromtimestamp(mtime_sec) if mtime_sec is not None else datetime.now()
            target_dir = target_dir / f"{dt.year:04d}-{dt.month:02d}"
        target_dir.mkdir(parents=True, exist_ok=True)

        tmp_path, digest, total_bytes = await stream_to_temp_file(
            request.stream(), target_dir, expected_size, max_bytes=max_bytes
        )
        index_key = f"{base_dir}::{digest}"

        async with app.state.upload_lock:
            hash_index: dict[str, str] = app.state.hash_index
            existing_rel = hash_index.get(index_key)
            if existing_rel and (base_dir / existing_rel).exists():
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
