"""FastAPI application factory and HTTP route definitions."""

from __future__ import annotations

import asyncio
from contextlib import asynccontextmanager
from datetime import datetime, timezone
import hmac
import io
import os
from pathlib import Path
import secrets
import subprocess
import sys
import threading

from fastapi import FastAPI, HTTPException, Request, Response, WebSocket
from fastapi.responses import FileResponse, HTMLResponse, JSONResponse, RedirectResponse
from fastapi.staticfiles import StaticFiles
import segno

from .api import build_devices_router, build_ecosystem_router, build_transfers_router
from .config import (
    APP_VERSION,
    CONFIG_PATH,
    INDEX_PATH,
    PROTOCOL_VERSION,
    STATIC_DIR,
    VALID_CHUNK_SIZES_MB,
    VALID_CONNECTION_MODES,
    AppConfig,
    ConfigUpdateRequest,
    load_config,
    save_config,
)
from .discovery import DeviceRegistry, MdnsDiscoveryService, PairingManager
from .network import ConnectionManager, TunnelManager, find_cloudflared, get_lan_ipv4_addresses
from .security import AUTH_COOKIE_NAME, SlidingWindowRateLimiter, TokenManager, is_local_request_with_proxies, sign_pin, verify_auth_cookie
from .security.authentication import extract_bearer_token
from .services import ClipboardService
from .storage import (
    OutboxManager,
    atomic_replace,
    category_folder_name,
    cleanup_orphaned_temp_files,
    find_existing_duplicate,
    get_disk_space_info,
    load_hash_index,
    sanitize_filename,
    save_hash_index,
    scan_folder_stats,
    stream_to_temp_file,
    unique_destination_path,
)
from .transfer import TransferManager, TransferStatus
from .transfer.tcp_transport import TcpTransferServer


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


def _load_or_create_secret(secret_path: Path) -> bytes:
    """Persist HMAC signing secret so paired device tokens survive app restarts."""
    if secret_path.exists():
        try:
            raw = secret_path.read_bytes()
            if len(raw) >= 32:
                return raw[:32]
        except OSError:
            pass
    secret = secrets.token_bytes(32)
    try:
        secret_path.parent.mkdir(parents=True, exist_ok=True)
        secret_path.write_bytes(secret)
    except OSError:
        pass
    return secret


def create_app(
    config_path: Path = CONFIG_PATH,
    index_path: Path = INDEX_PATH,
    outbox_dir: Path | None = None,
    enable_network_discovery: bool | None = None,
) -> FastAPI:
    """Create and configure the FastAPI application."""
    base_app_dir = config_path.parent
    resolved_outbox = outbox_dir or (base_app_dir / "Outbox")
    transfers_dir = base_app_dir / ".transfers"
    registry_path = base_app_dir / ".devices.json"
    clipboard_path = base_app_dir / ".clipboard.json"
    secret_path = base_app_dir / ".auth_secret"

    @asynccontextmanager
    async def lifespan(application: FastAPI):
        cfg = load_config(config_path)
        save_dir_path = Path(cfg.save_dir).expanduser().resolve()
        save_dir_path.mkdir(parents=True, exist_ok=True)
        static_live = os.environ.get("GALLERY_LIVE_URL", "").strip() or None
        auth_secret = _load_or_create_secret(secret_path)

        application.state.config = cfg
        application.state.config_path = config_path
        application.state.index_path = index_path
        application.state.upload_lock = asyncio.Lock()
        application.state.outbox_lock = asyncio.Lock()
        application.state.hash_index = load_hash_index(index_path)
        application.state.outbox = OutboxManager(resolved_outbox)
        application.state.recent_uploads = []
        application.state.auth_secret = auth_secret
        application.state.token_manager = TokenManager(auth_secret)
        application.state.rate_limiter = SlidingWindowRateLimiter(max_attempts=15, window_sec=60.0)
        application.state.device_registry = DeviceRegistry(registry_path)
        application.state.pairing_manager = PairingManager()
        application.state.clipboard_service = ClipboardService(clipboard_path)
        application.state.tunnel = TunnelManager(static_live_url=static_live)
        application.state.connection_manager = ConnectionManager(application.state.tunnel)
        application.state.transfer_manager = TransferManager(
            transfers_dir=transfers_dir,
            get_config=lambda: application.state.config,
            hash_index=application.state.hash_index,
            index_path=index_path,
            index_lock=application.state.upload_lock,
            recent_uploads=application.state.recent_uploads,
        )
        application.state.transfer_manager.cleanup_expired()
        cleanup_orphaned_temp_files(save_dir_path)

        def verify_tcp_creds(device_id: str, token: str, pin: str) -> tuple[bool, str | None, bool]:
            cur_cfg: AppConfig = application.state.config
            if token:
                verified = application.state.token_manager.verify_token(token, application.state.device_registry)
                if verified:
                    rec = application.state.device_registry.get(verified.device_id)
                    auto_accept = bool(rec and rec.auto_accept)
                    return True, token, auto_accept
            if cur_cfg.pin and pin and hmac.compare_digest(pin, cur_cfg.pin):
                return True, pin, False
            if not cur_cfg.pin and not token:
                rec = application.state.device_registry.get(device_id)
                if rec and rec.revoked:
                    return False, None, False
                return True, None, False
            return False, None, False

        tcp_server = TcpTransferServer(
            get_config=lambda: application.state.config,
            transfer_manager=application.state.transfer_manager,
            verify_credentials=verify_tcp_creds,
        )
        application.state.tcp_server = tcp_server
        tcp_port = await tcp_server.start(port=cfg.tcp_port)

        mdns = MdnsDiscoveryService(cfg.device_id)
        application.state.mdns = mdns
        use_mdns = (
            enable_network_discovery
            if enable_network_discovery is not None
            else (not os.environ.get("PYTEST_CURRENT_TEST"))
        )
        if use_mdns:
            ips = [item["ip"] for item in get_lan_ipv4_addresses()]
            threading.Thread(
                target=mdns.start,
                kwargs={
                    "device_name": cfg.device_name,
                    "platform": "windows",
                    "http_port": cfg.port,
                    "tcp_port": tcp_port,
                    "ip_addresses": ips,
                    "protocol_version": PROTOCOL_VERSION,
                },
                daemon=True,
            ).start()

        try:
            yield
        finally:
            mdns.stop()
            await tcp_server.stop()
            application.state.tunnel.stop()

    app = FastAPI(title="Mobile Gallery Sync", lifespan=lifespan)
    app.mount("/static", StaticFiles(directory=STATIC_DIR), name="static")

    def is_local(request: Request) -> bool:
        cfg: AppConfig = app.state.config
        return is_local_request_with_proxies(request, cfg.trusted_proxies)

    def require_local(request: Request, message: str) -> None:
        if not is_local(request):
            raise HTTPException(status_code=403, detail=message)

    def authenticate_caller(request: Request) -> tuple[bool, str | None]:
        cfg: AppConfig = app.state.config
        if is_local(request):
            return True, None
        bearer = extract_bearer_token(request)
        if bearer:
            verified = app.state.token_manager.verify_token(bearer, app.state.device_registry)
            if verified:
                return True, verified.device_id
            return False, None
        if not cfg.pin:
            return True, None
        provided = request.headers.get("X-Auth-Pin", "")
        if provided and hmac.compare_digest(provided, cfg.pin):
            return True, None
        if verify_auth_cookie(request.cookies.get(AUTH_COOKIE_NAME), cfg.pin, app.state.auth_secret):
            return True, None
        return False, None

    def ensure_auth(request: Request) -> str | None:
        ok, dev_id = authenticate_caller(request)
        if not ok:
            raise HTTPException(status_code=401, detail="Invalid or missing authentication")
        return dev_id

    def verify_ws_auth(websocket: WebSocket) -> bool:
        cfg: AppConfig = app.state.config
        host = websocket.client.host if websocket.client else ""
        if host in {"127.0.0.1", "::1", "localhost"} and not any(
            websocket.headers.get(h) for h in ("cf-connecting-ip", "x-forwarded-for", "forwarded")
        ):
            return True
        token = websocket.query_params.get("token", "").strip()
        if not token:
            auth_h = websocket.headers.get("Authorization", "")
            if auth_h.lower().startswith("bearer "):
                token = auth_h[7:].strip()
        if token and app.state.token_manager.verify_token(token, app.state.device_registry):
            return True
        if not cfg.pin:
            return True
        pin_q = websocket.query_params.get("pin", "")
        if pin_q and hmac.compare_digest(pin_q, cfg.pin):
            return True
        return verify_auth_cookie(
            websocket.cookies.get(AUTH_COOKIE_NAME), cfg.pin, app.state.auth_secret
        )

    app.include_router(
        build_transfers_router(
            ensure_auth=ensure_auth,
            require_local=require_local,
            is_local=is_local,
            verify_ws_auth=verify_ws_auth,
        )
    )
    app.include_router(build_devices_router(ensure_auth=ensure_auth, require_local=require_local))
    app.include_router(
        build_ecosystem_router(ensure_auth=ensure_auth, require_local=require_local, is_local=is_local)
    )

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
        live_url = tunnel.active_url if cfg.connection_mode != "offline_direct" else None
        if live_url:
            urls.insert(0, {"url": live_url, "interface": "Live Internet Tunnel (HTTPS)", "ip": "HTTPS"})
        primary_url = urls[0]["url"] if urls else f"http://127.0.0.1:{cfg.port}"
        stats = scan_folder_stats(save_dir)
        authenticated, _ = authenticate_caller(request)
        all_outbox = [
            {**item, "sender_name": cfg.device_name}
            for item in app.state.outbox.list_files()
        ]
        pending_approvals = [
            t for t in app.state.transfer_manager.list_transfers()
            if t["status"] == TransferStatus.PENDING_APPROVAL
        ]

        return JSONResponse(
            {
                "is_local": is_local(request),
                "pin_required": bool(cfg.pin),
                "authenticated": authenticated,
                "device_id": cfg.device_id,
                "device_name": cfg.device_name,
                "app_version": APP_VERSION,
                "protocol_version": PROTOCOL_VERSION,
                "connection_mode": cfg.connection_mode,
                "chunk_size_mb": cfg.chunk_size_mb,
                "tcp_port": app.state.tcp_server.bound_port or cfg.tcp_port,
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
                "mdns_active": app.state.mdns.active,
                "nearby_count": len(app.state.mdns.list_nearby()),
                "trusted_count": sum(1 for d in app.state.device_registry.list_devices() if d["trusted"]),
                "pending_approvals": pending_approvals,
                "disk": get_disk_space_info(save_dir),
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
        if not cfg.pin or is_local(request):
            return JSONResponse({"authenticated": True})

        client_ip = request.client.host if request.client else "unknown"
        rate_key = f"auth:{client_ip}"
        limiter: SlidingWindowRateLimiter = app.state.rate_limiter
        limiter.check(rate_key)

        provided = request.headers.get("X-Auth-Pin", "")
        if not provided or not hmac.compare_digest(provided, cfg.pin):
            limiter.record_failure(rate_key)
            raise HTTPException(status_code=401, detail="Invalid or missing PIN")

        limiter.reset(rate_key)
        response = JSONResponse({"authenticated": True})
        response.set_cookie(
            key=AUTH_COOKIE_NAME,
            value=sign_pin(cfg.pin, app.state.auth_secret),
            httponly=True,
            samesite="lax",
            path="/",
        )
        return response

    @app.get("/api/outbox")
    async def list_outbox(request: Request) -> JSONResponse:
        ensure_auth(request)
        cfg: AppConfig = app.state.config
        files = [{**item, "sender_name": cfg.device_name} for item in app.state.outbox.list_files()]
        return JSONResponse({"files": files})

    @app.get("/api/files/download")
    async def download_saved_file(path: str, request: Request) -> FileResponse:
        ensure_auth(request)
        cfg: AppConfig = app.state.config
        base_dir = Path(cfg.save_dir).expanduser().resolve()
        rel = (path or "").replace("\\", "/").lstrip("/")
        if not rel:
            raise HTTPException(status_code=400, detail="Missing file path")
        target = (base_dir / rel).resolve()
        if target == base_dir or base_dir not in target.parents:
            raise HTTPException(status_code=403, detail="Invalid file path")
        rel_parts = target.relative_to(base_dir).parts
        if any(part.startswith(".") or part == "Outbox" for part in rel_parts):
            raise HTTPException(status_code=403, detail="Restricted file path")
        if not target.is_file():
            raise HTTPException(status_code=404, detail="File not found")
        return FileResponse(
            target,
            filename=target.name,
            media_type="application/octet-stream",
            headers={"Cache-Control": "no-store"},
        )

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
        ensure_auth(request)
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
        if cfg.connection_mode == "offline_direct":
            raise HTTPException(
                status_code=400,
                detail="Cannot start Cloudflare Tunnel while Offline Direct mode is active. Switch to Local or Remote mode first.",
            )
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
        if payload.device_name is not None and payload.device_name.strip():
            cfg.device_name = payload.device_name.strip()
        if payload.connection_mode is not None and payload.connection_mode in VALID_CONNECTION_MODES:
            cfg.connection_mode = payload.connection_mode
            if cfg.connection_mode == "offline_direct" and app.state.tunnel.is_running:
                app.state.tunnel.stop()
        if payload.chunk_size_mb is not None and payload.chunk_size_mb in VALID_CHUNK_SIZES_MB:
            cfg.chunk_size_mb = payload.chunk_size_mb
        if payload.auto_accept_trusted is not None:
            cfg.auto_accept_trusted = payload.auto_accept_trusted
        if payload.trusted_proxies is not None:
            cfg.trusted_proxies = [p.strip() for p in payload.trusted_proxies if p.strip()]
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
                "device_name": cfg.device_name,
                "connection_mode": cfg.connection_mode,
                "chunk_size_mb": cfg.chunk_size_mb,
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
        ensure_auth(request)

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
            existing_rel = find_existing_duplicate(
                base_dir, hash_index, app.state.index_path, digest, total_bytes
            )
            if existing_rel:
                tmp_path.unlink(missing_ok=True)
                return JSONResponse(
                    {
                        "status": "duplicate",
                        "filename": existing_rel,
                        "bytes": total_bytes,
                    }
                )

            dest_path = unique_destination_path(target_dir, safe_name)
            atomic_replace(tmp_path, dest_path)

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
