"""Device identity, QR pairing, trusted device registry, and revocation endpoints."""

from __future__ import annotations

from collections.abc import Callable
import io

from fastapi import APIRouter, HTTPException, Request, Response
from fastapi.responses import JSONResponse
from pydantic import BaseModel, Field
import segno

from ..config import APP_VERSION, PROTOCOL_VERSION, AppConfig
from ..discovery.mdns import MdnsDiscoveryService
from ..discovery.pairing import PairingManager
from ..discovery.registry import DeviceRegistry
from ..network import get_lan_ipv4_addresses
from ..security.rate_limit import SlidingWindowRateLimiter
from ..security.tokens import TokenManager


class PairClaimRequest(BaseModel):
    pair_id: str = Field(..., min_length=4, max_length=64)
    pair_secret: str = Field(..., min_length=8, max_length=128)
    device_id: str = Field(..., min_length=4, max_length=80)
    display_name: str = Field(..., min_length=1, max_length=80)
    platform: str = Field(default="android", max_length=32)
    app_version: str = Field(default="1.0.0", max_length=32)
    capabilities: list[str] = Field(default_factory=lambda: ["http", "tcp", "chunks", "sha256"])


class PairByCodeRequest(BaseModel):
    confirm_code: str = Field(..., min_length=6, max_length=12)
    device_id: str = Field(..., min_length=4, max_length=80)
    display_name: str = Field(..., min_length=1, max_length=80)
    platform: str = Field(default="android", max_length=32)
    app_version: str = Field(default="2.0.0", max_length=32)
    capabilities: list[str] = Field(default_factory=lambda: ["http", "tcp", "chunks", "sha256"])


class DirectPairRequest(BaseModel):
    device_id: str = Field(..., min_length=4, max_length=80)
    display_name: str = Field(..., min_length=1, max_length=80)
    platform: str = Field(default="android", max_length=32)
    app_version: str = Field(default="2.0.0", max_length=32)
    capabilities: list[str] = Field(default_factory=lambda: ["http", "tcp", "chunks", "sha256"])


class PairConfirmRequest(BaseModel):
    approved: bool = True


class DeviceUpdateRequest(BaseModel):
    display_name: str | None = Field(default=None, min_length=1, max_length=80)
    auto_accept: bool | None = None


def build_devices_router(
    *,
    ensure_auth: Callable[[Request], str | None],
    require_local: Callable[[Request, str], None],
) -> APIRouter:
    router = APIRouter()

    @router.get("/api/devices/self")
    async def get_self_device(request: Request) -> JSONResponse:
        cfg: AppConfig = request.app.state.config
        tcp_server = request.app.state.tcp_server
        return JSONResponse(
            {
                "device_id": cfg.device_id,
                "display_name": cfg.device_name,
                "platform": "windows",
                "app_version": APP_VERSION,
                "protocol_version": PROTOCOL_VERSION,
                "http_port": cfg.port,
                "tcp_port": tcp_server.bound_port or cfg.tcp_port,
                "connection_mode": cfg.connection_mode,
                "capabilities": ["http", "tcp", "chunks", "sha256", "clipboard"],
            }
        )

    @router.get("/api/devices")
    async def list_devices(request: Request) -> JSONResponse:
        ensure_auth(request)
        registry: DeviceRegistry = request.app.state.device_registry
        mdns: MdnsDiscoveryService = request.app.state.mdns
        pairing: PairingManager = request.app.state.pairing_manager
        return JSONResponse(
            {
                "devices": registry.list_devices(),
                "nearby": mdns.list_nearby(),
                "mdns_active": mdns.active,
                "pending_pairings": pairing.list_pending(),
            }
        )

    @router.post("/api/devices/pair/start")
    async def start_pairing(request: Request) -> JSONResponse:
        require_local(request, "Only the host device can initiate pairing.")
        cfg: AppConfig = request.app.state.config
        pairing: PairingManager = request.app.state.pairing_manager
        tcp_server = request.app.state.tcp_server

        ips = get_lan_ipv4_addresses()
        host_urls = [f"http://{item['ip']}:{cfg.port}" for item in ips]
        if cfg.connection_mode != "offline_direct" and request.app.state.tunnel.active_url:
            host_urls.insert(0, request.app.state.tunnel.active_url)

        session = pairing.create_session(
            host_urls=host_urls,
            tcp_port=tcp_server.bound_port or cfg.tcp_port,
            device_id=cfg.device_id,
            device_name=cfg.device_name,
        )
        return JSONResponse(session)

    @router.get("/api/devices/pair/qr.svg")
    async def pairing_qr_svg(pair_id: str, request: Request) -> Response:
        require_local(request, "Only the host device can render pairing QR codes.")
        cfg: AppConfig = request.app.state.config
        pairing: PairingManager = request.app.state.pairing_manager
        sess = pairing.get_session(pair_id)
        if not sess or sess.is_expired():
            raise HTTPException(status_code=404, detail="Pairing session not found or expired")

        ips = get_lan_ipv4_addresses()
        host_urls = [f"http://{item['ip']}:{cfg.port}" for item in ips]
        if cfg.connection_mode != "offline_direct" and request.app.state.tunnel.active_url:
            host_urls.insert(0, request.app.state.tunnel.active_url)
        tcp_port = request.app.state.tcp_server.bound_port or cfg.tcp_port

        import json
        import urllib.parse

        payload = json.dumps(
            {
                "v": 1,
                "device_id": cfg.device_id,
                "device_name": cfg.device_name,
                "pair_id": sess.pair_id,
                "secret": sess.pair_secret,
                "code": sess.confirm_code,
                "urls": host_urls,
                "tcp_port": tcp_port,
            },
            separators=(",", ":"),
        )
        qr_uri = f"gallerysync://pair?data={urllib.parse.quote(payload)}"
        qr = segno.make(qr_uri, error="m")
        buf = io.BytesIO()
        qr.save(buf, kind="svg", scale=5, border=2, dark="#1d1d1f", light="#ffffff")
        return Response(content=buf.getvalue(), media_type="image/svg+xml", headers={"Cache-Control": "no-store"})

    @router.post("/api/devices/pair/claim")
    async def claim_pairing(payload: PairClaimRequest, request: Request) -> JSONResponse:
        limiter: SlidingWindowRateLimiter = request.app.state.rate_limiter
        client_ip = request.client.host if request.client else "unknown"
        rate_key = f"pair:{client_ip}"
        limiter.check(rate_key)

        pairing: PairingManager = request.app.state.pairing_manager
        try:
            sess = pairing.submit_peer_claim(
                pair_id=payload.pair_id,
                pair_secret=payload.pair_secret,
                device_id=payload.device_id,
                display_name=payload.display_name,
                platform=payload.platform,
                app_version=payload.app_version,
                capabilities=payload.capabilities,
                peer_ip=client_ip,
            )
            limiter.reset(rate_key)
        except ValueError as exc:
            limiter.record_failure(rate_key)
            raise HTTPException(status_code=400, detail=str(exc)) from exc

        return JSONResponse(sess.to_public_dict())

    @router.post("/api/devices/pair/claim-by-code")
    async def claim_pairing_by_code(payload: PairByCodeRequest, request: Request) -> JSONResponse:
        cfg: AppConfig = request.app.state.config
        tcp_server = request.app.state.tcp_server
        limiter: SlidingWindowRateLimiter = request.app.state.rate_limiter
        client_ip = request.client.host if request.client else "unknown"
        rate_key = f"pair_code:{client_ip}"
        limiter.check(rate_key)

        pairing: PairingManager = request.app.state.pairing_manager
        try:
            sess = pairing.claim_by_code(
                confirm_code=payload.confirm_code,
                device_id=payload.device_id,
                display_name=payload.display_name,
                platform=payload.platform,
                app_version=payload.app_version,
                capabilities=payload.capabilities,
                peer_ip=client_ip,
            )
            limiter.reset(rate_key)
        except ValueError as exc:
            limiter.record_failure(rate_key)
            raise HTTPException(status_code=400, detail=str(exc)) from exc

        out = sess.to_public_dict(include_secret=True)
        out["host_device_id"] = cfg.device_id
        out["host_device_name"] = cfg.device_name
        out["tcp_port"] = tcp_server.bound_port or cfg.tcp_port
        return JSONResponse(out)

    @router.post("/api/devices/pair/request")
    async def request_direct_pairing(payload: DirectPairRequest, request: Request) -> JSONResponse:
        cfg: AppConfig = request.app.state.config
        tcp_server = request.app.state.tcp_server
        limiter: SlidingWindowRateLimiter = request.app.state.rate_limiter
        client_ip = request.client.host if request.client else "unknown"
        rate_key = f"pair_req:{client_ip}"
        limiter.check(rate_key)
        limiter.record_failure(rate_key)

        pairing: PairingManager = request.app.state.pairing_manager
        sess = pairing.create_peer_initiated_session(
            device_id=payload.device_id,
            display_name=payload.display_name,
            platform=payload.platform,
            app_version=payload.app_version,
            capabilities=payload.capabilities,
            peer_ip=client_ip,
        )
        out = sess.to_public_dict(include_secret=True)
        out["host_device_id"] = cfg.device_id
        out["host_device_name"] = cfg.device_name
        out["tcp_port"] = tcp_server.bound_port or cfg.tcp_port
        return JSONResponse(out)

    @router.get("/api/devices/pair/{pair_id}/status")
    async def pairing_status(pair_id: str, pair_secret: str, request: Request) -> JSONResponse:
        import hmac

        pairing: PairingManager = request.app.state.pairing_manager
        sess = pairing.get_session(pair_id)
        if not sess:
            raise HTTPException(status_code=404, detail="Pairing session not found")
        if not hmac.compare_digest(sess.pair_secret, pair_secret):
            raise HTTPException(status_code=401, detail="Invalid pairing secret")
        out = sess.to_public_dict()
        if sess.status == "approved" and sess.issued_token:
            out["device_token"] = sess.issued_token
        return JSONResponse(out)

    @router.post("/api/devices/pair/{pair_id}/confirm")
    async def confirm_pairing(pair_id: str, payload: PairConfirmRequest, request: Request) -> JSONResponse:
        require_local(request, "Only the host device can confirm pairing.")
        pairing: PairingManager = request.app.state.pairing_manager
        registry: DeviceRegistry = request.app.state.device_registry
        tokens: TokenManager = request.app.state.token_manager

        sess = pairing.get_session(pair_id)
        if not sess or sess.is_expired():
            raise HTTPException(status_code=404, detail="Pairing session not found or expired")

        token = ""
        if payload.approved:
            rec = registry.register_or_update(
                device_id=sess.peer_device_id,
                display_name=sess.peer_display_name,
                platform=sess.peer_platform,
                app_version=sess.peer_app_version,
                capabilities=sess.peer_capabilities,
                last_ip=sess.peer_ip,
                mark_trusted=True,
            )
            token = tokens.issue_token(device_id=rec.device_id, token_version=rec.token_version)
        try:
            updated = pairing.resolve_session(pair_id, payload.approved, token=token)
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc
        return JSONResponse(updated.to_public_dict())

    @router.patch("/api/devices/{device_id}")
    async def update_device(device_id: str, payload: DeviceUpdateRequest, request: Request) -> JSONResponse:
        require_local(request, "Only the host device can manage paired devices.")
        registry: DeviceRegistry = request.app.state.device_registry
        rec = registry.get(device_id)
        if not rec:
            raise HTTPException(status_code=404, detail="Device not found")
        if payload.display_name is not None:
            rec = registry.rename(device_id, payload.display_name)
        if payload.auto_accept is not None:
            updated = registry.set_auto_accept(device_id, payload.auto_accept)
            if updated is None:
                raise HTTPException(status_code=400, detail="Only active trusted devices can enable auto-accept")
            rec = updated
        assert rec is not None
        return JSONResponse(rec.to_public_dict())

    @router.post("/api/devices/{device_id}/revoke")
    async def revoke_device(device_id: str, request: Request) -> JSONResponse:
        require_local(request, "Only the host device can revoke device access.")
        registry: DeviceRegistry = request.app.state.device_registry
        rec = registry.revoke(device_id)
        if not rec:
            raise HTTPException(status_code=404, detail="Device not found")
        return JSONResponse(rec.to_public_dict())

    @router.delete("/api/devices/{device_id}")
    async def delete_device(device_id: str, request: Request) -> JSONResponse:
        require_local(request, "Only the host device can remove devices.")
        registry: DeviceRegistry = request.app.state.device_registry
        if not registry.remove(device_id):
            raise HTTPException(status_code=404, detail="Device not found")
        return JSONResponse({"status": "removed", "device_id": device_id})

    return router
