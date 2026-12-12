"""Modular FastAPI API routers for transfers, devices, and ecosystem features."""

from .devices import build_devices_router
from .ecosystem import build_ecosystem_router
from .transfers import build_transfers_router

__all__ = ["build_devices_router", "build_ecosystem_router", "build_transfers_router"]
