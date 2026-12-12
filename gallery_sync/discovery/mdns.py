"""mDNS / DNS-SD advertisement and nearby device discovery (_gallerysync._tcp.local.)."""

from __future__ import annotations

import ipaddress
import socket
import threading
import time
from typing import Any

from zeroconf import ServiceBrowser, ServiceInfo, ServiceListener, Zeroconf

SERVICE_TYPE = "_gallerysync._tcp.local."


class _PeerListener(ServiceListener):
    def __init__(self, owner: MdnsDiscoveryService) -> None:
        self._owner = owner

    def add_service(self, zc: Zeroconf, type_: str, name: str) -> None:
        self._owner._resolve_service(zc, type_, name)

    def update_service(self, zc: Zeroconf, type_: str, name: str) -> None:
        self._owner._resolve_service(zc, type_, name)

    def remove_service(self, zc: Zeroconf, type_: str, name: str) -> None:
        self._owner._remove_service(name)


class MdnsDiscoveryService:
    """Advertises this node and discovers nearby GallerySync devices on the LAN/hotspot."""

    def __init__(self, self_device_id: str) -> None:
        self.self_device_id = self_device_id
        self._zc: Zeroconf | None = None
        self._browser: ServiceBrowser | None = None
        self._service_info: ServiceInfo | None = None
        self._lock = threading.Lock()
        self._peers: dict[str, dict[str, Any]] = {}
        self.active = False
        self.error: str | None = None

    def start(
        self,
        *,
        device_name: str,
        platform: str,
        http_port: int,
        tcp_port: int,
        ip_addresses: list[str],
        protocol_version: int = 1,
    ) -> None:
        """Start mDNS advertisement and peer browsing safely (non-fatal if multicast blocked)."""
        if self.active:
            return
        try:
            zc = Zeroconf()
            addr_bytes: list[bytes] = []
            for ip in ip_addresses:
                try:
                    parsed = ipaddress.IPv4Address(ip)
                    if not parsed.is_loopback:
                        addr_bytes.append(parsed.packed)
                except ValueError:
                    continue
            if not addr_bytes:
                addr_bytes.append(socket.inet_aton("127.0.0.1"))

            safe_label = "".join(c if c.isalnum() or c == "-" else "-" for c in device_name)[:30].strip("-") or "GallerySync"
            service_name = f"{safe_label}-{self.self_device_id[:6]}.{SERVICE_TYPE}"
            props = {
                b"id": self.self_device_id.encode("utf-8"),
                b"name": device_name[:64].encode("utf-8"),
                b"platform": platform.encode("utf-8"),
                b"proto": str(protocol_version).encode("utf-8"),
                b"http": str(http_port).encode("utf-8"),
                b"tcp": str(tcp_port).encode("utf-8"),
                b"caps": b"http,tcp,chunks,sha256",
            }
            info = ServiceInfo(
                SERVICE_TYPE,
                service_name,
                addresses=addr_bytes,
                port=tcp_port,
                properties=props,
            )
            zc.register_service(info)
            browser = ServiceBrowser(zc, SERVICE_TYPE, _PeerListener(self))
            self._zc = zc
            self._service_info = info
            self._browser = browser
            self.active = True
            self.error = None
        except Exception as exc:
            self.active = False
            self.error = str(exc)

    def stop(self) -> None:
        if self._zc is not None:
            try:
                if self._service_info is not None:
                    self._zc.unregister_service(self._service_info)
                self._zc.close()
            except Exception:
                pass
        self._zc = None
        self._browser = None
        self._service_info = None
        self.active = False

    def _resolve_service(self, zc: Zeroconf, type_: str, name: str) -> None:
        try:
            info = zc.get_service_info(type_, name, timeout=1500)
            if not info:
                return
            props = {
                k.decode("utf-8", errors="ignore"): v.decode("utf-8", errors="ignore") if isinstance(v, bytes) else str(v)
                for k, v in (info.properties or {}).items()
            }
            dev_id = props.get("id", "")
            if not dev_id or dev_id == self.self_device_id:
                return
            ips = info.parsed_scoped_addresses()
            peer = {
                "service_name": name,
                "device_id": dev_id,
                "display_name": props.get("name") or dev_id,
                "platform": props.get("platform") or "unknown",
                "protocol_version": int(props.get("proto") or 1),
                "http_port": int(props.get("http") or 8765),
                "tcp_port": int(props.get("tcp") or info.port or 8766),
                "capabilities": [c for c in props.get("caps", "").split(",") if c],
                "addresses": ips,
                "last_seen_at": time.time(),
            }
            with self._lock:
                self._peers[dev_id] = peer
        except Exception:
            pass

    def _remove_service(self, name: str) -> None:
        with self._lock:
            for dev_id in [k for k, v in self._peers.items() if v.get("service_name") == name]:
                del self._peers[dev_id]

    def list_nearby(self, stale_after_sec: float = 90.0) -> list[dict[str, Any]]:
        now = time.time()
        with self._lock:
            stale = [k for k, v in self._peers.items() if now - v.get("last_seen_at", 0) > stale_after_sec]
            for k in stale:
                del self._peers[k]
            return sorted(self._peers.values(), key=lambda p: p["last_seen_at"], reverse=True)
