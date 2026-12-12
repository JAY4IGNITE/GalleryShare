"""Chunked resumable transfer endpoints and WebSocket live progress stream."""

from __future__ import annotations

import asyncio
from collections.abc import Callable
from typing import Any

from fastapi import APIRouter, HTTPException, Request, WebSocket, WebSocketDisconnect
from fastapi.responses import JSONResponse
from pydantic import BaseModel, Field

from ..discovery.registry import DeviceRegistry
from ..transfer.manager import TransferManager


class InitTransferRequest(BaseModel):
    filename: str = Field(..., min_length=1, max_length=300)
    original_size: int = Field(..., ge=0)
    expected_sha256: str = Field(..., min_length=64, max_length=64)
    chunk_size: int | None = Field(default=None, ge=1048576, le=4194304)
    mime_type: str = Field(default="application/octet-stream", max_length=160)
    relative_subdir: str = Field(default="", max_length=500)
    mtime_ms: float | None = None
    transfer_id: str | None = Field(default=None, max_length=64)
    source_device_id: str | None = Field(default=None, max_length=80)
    source_device_name: str | None = Field(default=None, max_length=80)
    require_approval: bool | None = None
    chunk_hashes: dict[str, str] | None = None


def build_transfers_router(
    *,
    ensure_auth: Callable[[Request], str | None],
    require_local: Callable[[Request, str], None],
    is_local: Callable[[Request], bool],
    verify_ws_auth: Callable[[WebSocket], bool],
) -> APIRouter:
    router = APIRouter()

    @router.get("/api/transfers")
    async def list_transfers(request: Request) -> JSONResponse:
        ensure_auth(request)
        mgr: TransferManager = request.app.state.transfer_manager
        return JSONResponse({"transfers": mgr.list_transfers()})

    @router.post("/api/transfers")
    async def init_transfer(payload: InitTransferRequest, request: Request) -> JSONResponse:
        token_device_id = ensure_auth(request)
        mgr: TransferManager = request.app.state.transfer_manager
        registry: DeviceRegistry = request.app.state.device_registry

        src_id = token_device_id or payload.source_device_id or ("localhost" if is_local(request) else "browser")
        src_name = payload.source_device_name or ("This Computer" if is_local(request) else "Remote Device")

        # Determine whether explicit receiver approval is required.
        if is_local(request):
            requires_approval = False
        elif payload.require_approval is not None:
            requires_approval = payload.require_approval
        elif token_device_id:
            rec = registry.get(token_device_id)
            if rec:
                src_name = rec.display_name
                requires_approval = not (rec.trusted and not rec.revoked and rec.auto_accept)
            else:
                requires_approval = True
        else:
            # Direct PIN-authenticated browser transfer: auto-accept unless explicitly requested.
            requires_approval = False

        result = await mgr.init_transfer(
            filename=payload.filename,
            original_size=payload.original_size,
            expected_sha256=payload.expected_sha256,
            chunk_size=payload.chunk_size,
            mime_type=payload.mime_type,
            relative_subdir=payload.relative_subdir,
            mtime_ms=payload.mtime_ms,
            source_device_id=src_id,
            source_device_name=src_name,
            transfer_id=payload.transfer_id,
            requires_approval=requires_approval,
            chunk_hashes=payload.chunk_hashes,
        )
        return JSONResponse(result)

    @router.get("/api/transfers/{transfer_id}")
    async def get_transfer(transfer_id: str, request: Request) -> JSONResponse:
        ensure_auth(request)
        mgr: TransferManager = request.app.state.transfer_manager
        return JSONResponse(mgr.get_transfer(transfer_id))

    @router.put("/api/transfers/{transfer_id}/chunks/{chunk_index}")
    async def upload_chunk(transfer_id: str, chunk_index: int, request: Request) -> JSONResponse:
        ensure_auth(request)
        mgr: TransferManager = request.app.state.transfer_manager
        chunk_sha = request.headers.get("X-Chunk-SHA256")
        data = await request.body()
        if not data:
            raise HTTPException(status_code=400, detail="Empty chunk payload")
        ack = await mgr.receive_chunk(transfer_id, chunk_index, data, chunk_sha)
        return JSONResponse(ack)

    @router.post("/api/transfers/{transfer_id}/finalize")
    async def finalize_transfer(transfer_id: str, request: Request) -> JSONResponse:
        ensure_auth(request)
        mgr: TransferManager = request.app.state.transfer_manager
        result = await mgr.finalize_transfer(transfer_id)
        return JSONResponse(result)

    @router.post("/api/transfers/{transfer_id}/pause")
    async def pause_transfer(transfer_id: str, request: Request) -> JSONResponse:
        ensure_auth(request)
        mgr: TransferManager = request.app.state.transfer_manager
        return JSONResponse(await mgr.set_status(transfer_id, "pause"))

    @router.post("/api/transfers/{transfer_id}/resume")
    async def resume_transfer(transfer_id: str, request: Request) -> JSONResponse:
        ensure_auth(request)
        mgr: TransferManager = request.app.state.transfer_manager
        return JSONResponse(await mgr.set_status(transfer_id, "resume"))

    @router.post("/api/transfers/{transfer_id}/cancel")
    async def cancel_transfer(transfer_id: str, request: Request) -> JSONResponse:
        ensure_auth(request)
        mgr: TransferManager = request.app.state.transfer_manager
        return JSONResponse(await mgr.set_status(transfer_id, "cancel"))

    @router.post("/api/transfers/{transfer_id}/approve")
    async def approve_transfer(transfer_id: str, request: Request) -> JSONResponse:
        require_local(request, "Only the receiving computer can approve transfers.")
        mgr: TransferManager = request.app.state.transfer_manager
        return JSONResponse(await mgr.set_status(transfer_id, "approve"))

    @router.post("/api/transfers/{transfer_id}/reject")
    async def reject_transfer(transfer_id: str, request: Request) -> JSONResponse:
        require_local(request, "Only the receiving computer can reject transfers.")
        mgr: TransferManager = request.app.state.transfer_manager
        return JSONResponse(await mgr.set_status(transfer_id, "reject"))

    @router.websocket("/ws/transfers")
    async def transfers_ws(websocket: WebSocket) -> None:
        if not verify_ws_auth(websocket):
            await websocket.close(code=4401)
            return
        await websocket.accept()
        mgr: TransferManager = websocket.app.state.transfer_manager
        queue = mgr.subscribe()
        try:
            await websocket.send_json({"event": "snapshot", "transfers": mgr.list_transfers()})
            while True:
                try:
                    event = await asyncio.wait_for(queue.get(), timeout=20.0)
                    await websocket.send_json(event)
                except asyncio.TimeoutError:
                    await websocket.send_json({"event": "heartbeat"})
        except WebSocketDisconnect:
            pass
        finally:
            mgr.unsubscribe(queue)

    return router
