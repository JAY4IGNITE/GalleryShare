"""Local device discovery (mDNS/DNS-SD), trusted device registry, and QR pairing."""

from .mdns import MdnsDiscoveryService
from .pairing import PairingManager
from .registry import DeviceRecord, DeviceRegistry

__all__ = ["DeviceRecord", "DeviceRegistry", "MdnsDiscoveryService", "PairingManager"]
