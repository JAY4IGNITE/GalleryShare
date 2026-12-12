"""Health, connection manager, and manual clipboard sync endpoints."""

from __future__ import annotations

from collections.abc import Callable
from pathlib import Path

from fastapi import APIRouter, HTTPException, Request
from fastapi.responses import JSONResponse
from pydantic import BaseModel, Field

from ..config import APP_VERSION, PROTOCOL_VERSION, VALID_CONNECTION_MODES, AppConfig, save_config
from ..discovery.mdns import MdnsDiscoveryService
from ..discovery.registry import DeviceRegistry
from ..network import ConnectionManager
from ..services.clipboard_service import ClipboardService
from ..storage import get_disk_space_info
from ..transfer.manager import TransferManager


class ConnectionModeRequest(BaseModel):
    mode: str = Field(..., max_length=32)


class ClipboardCreateRequest(BaseModel):
    text: str = Field(..., min_length=1, max_length=65536)
    source_device_name: str | None = Field(default=None, max_length=80)


def build_ecosystem_router(
    *,
    ensure_auth: Callable[[Request], str | None],
    require_local: Callable[[Request, str], None],
    is_local: Callable[[Request], bool],
) -> APIRouter:
    router = APIRouter()

    @router.get("/api/health")
    async def health(request: Request) -> JSONResponse:
        cfg: AppConfig = request.app.state.config
        save_dir = Path(cfg.save_dir).expanduser().resolve()
        save_dir.mkdir(parents=True, exist_ok=True)
        mgr: TransferManager = request.app.state.transfer_manager
        mdns: MdnsDiscoveryService = request.app.state.mdns
        tcp_server = request.app.state.tcp_server
        return JSONResponse(
            {
                "status": "ok",
                "app_version": APP_VERSION,
                "protocol_version": PROTOCOL_VERSION,
                "connection_mode": cfg.connection_mode,
                "tcp_port": tcp_server.bound_port or cfg.tcp_port,
                "mdns_active": mdns.active,
                "disk": get_disk_space_info(save_dir),
                "transfers_count": len(mgr.list_transfers()),
            }
        )

    @router.get("/api/connection")
    async def connection_status(request: Request) -> JSONResponse:
        ensure_auth(request)
        cfg: AppConfig = request.app.state.config
        cm: ConnectionManager = request.app.state.connection_manager
        mdns: MdnsDiscoveryService = request.app.state.mdns
        tcp_server = request.app.state.tcp_server
        status = cm.evaluate(
            mode=cfg.connection_mode,
            http_port=cfg.port,
            tcp_port=tcp_server.bound_port or cfg.tcp_port,
            mdns_active=mdns.active,
            nearby_count=len(mdns.list_nearby()),
        )
        return JSONResponse(status)

    @router.post("/api/connection/mode")
    async def set_connection_mode(payload: ConnectionModeRequest, request: Request) -> JSONResponse:
        require_local(request, "Connection mode can only be changed from this computer.")
        if payload.mode not in VALID_CONNECTION_MODES:
            raise HTTPException(status_code=400, detail=f"Invalid mode. Use one of: {', '.join(VALID_CONNECTION_MODES)}")

        cfg: AppConfig = request.app.state.config
        cfg.connection_mode = payload.mode
        if payload.mode == "offline_direct" and request.app.state.tunnel.is_running:
            request.app.state.tunnel.stop()
        save_config(cfg, request.app.state.config_path)

        cm: ConnectionManager = request.app.state.connection_manager
        mdns: MdnsDiscoveryService = request.app.state.mdns
        tcp_server = request.app.state.tcp_server
        return JSONResponse(
            cm.evaluate(
                mode=cfg.connection_mode,
                http_port=cfg.port,
                tcp_port=tcp_server.bound_port or cfg.tcp_port,
                mdns_active=mdns.active,
                nearby_count=len(mdns.list_nearby()),
            )
        )

    @router.get("/api/clipboard")
    async def list_clipboard(request: Request) -> JSONResponse:
        ensure_auth(request)
        svc: ClipboardService = request.app.state.clipboard_service
        return JSONResponse({"entries": svc.list_entries()})

    @router.post("/api/clipboard")
    async def add_clipboard(payload: ClipboardCreateRequest, request: Request) -> JSONResponse:
        token_dev_id = ensure_auth(request)
        svc: ClipboardService = request.app.state.clipboard_service
        registry: DeviceRegistry = request.app.state.device_registry

        src_name = payload.source_device_name or ("This Computer" if is_local(request) else "Remote Device")
        if token_dev_id:
            rec = registry.get(token_dev_id)
            if rec:
                src_name = rec.display_name
        try:
            entry = svc.add(payload.text, source_device_name=src_name)
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc
        return JSONResponse({"status": "saved", "entry": entry})

    @router.delete("/api/clipboard/{entry_id}")
    async def delete_clipboard(entry_id: str, request: Request) -> JSONResponse:
        require_local(request, "Only the host device can delete clipboard entries.")
        svc: ClipboardService = request.app.state.clipboard_service
        if not svc.delete(entry_id):
            raise HTTPException(status_code=404, detail="Clipboard entry not found")
        return JSONResponse({"status": "removed"})

    @router.delete("/api/clipboard")
    async def clear_clipboard(request: Request) -> JSONResponse:
        require_local(request, "Only the host device can clear clipboard entries.")
        svc: ClipboardService = request.app.state.clipboard_service
        svc.clear()
        return JSONResponse({"status": "cleared"})

    return router
