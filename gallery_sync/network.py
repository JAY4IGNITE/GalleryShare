"""LAN IP discovery, localhost verification, and Cloudflare Quick Tunnel management."""

from __future__ import annotations

import asyncio
import ipaddress
import json
import os
from pathlib import Path
import re
import shutil
import socket
import subprocess
import threading
import time

from fastapi import HTTPException, Request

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


def is_port_listening(port: int, host: str = "127.0.0.1") -> bool:
    """Return True if a TCP service is already listening on host:port."""
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as sock:
        sock.settimeout(0.35)
        return sock.connect_ex((host, port)) == 0


def is_local_request(request: Request) -> bool:
    """Return True only when the request originates directly from localhost (not via a tunnel/proxy)."""
    host = request.client.host if request.client else ""
    if host not in {"127.0.0.1", "::1", "localhost"}:
        return False
    return not any(request.headers.get(header) for header in PROXY_HEADERS)


_LAN_CACHE_TTL_SEC = 15.0
_lan_cache_lock = threading.Lock()
_lan_cache_ts = 0.0
_lan_cache_ips: list[dict[str, str]] = []


def get_lan_ipv4_addresses() -> list[dict[str, str]]:
    """Discover reachable LAN IPv4 addresses on this machine, prioritizing Wi-Fi/physical NICs."""
    global _lan_cache_ts, _lan_cache_ips
    now = time.monotonic()
    with _lan_cache_lock:
        if _lan_cache_ips and (now - _lan_cache_ts) < _LAN_CACHE_TTL_SEC:
            return list(_lan_cache_ips)

    candidates: list[dict[str, str]] = []
    seen_ips: set[str] = set()

    primary_ip: str | None = None
    try:
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as sock:
            sock.connect(("8.8.8.8", 80))
            ip = sock.getsockname()[0]
            if ip and not ip.startswith("127."):
                primary_ip = ip
    except OSError:
        primary_ip = None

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

    def sort_key(item: dict[str, str]) -> tuple[int, int, str]:
        alias_lower = item["interface"].lower()
        is_primary = 0 if item["ip"] == primary_ip else 1
        is_virtual = 1 if any(hint in alias_lower for hint in VIRTUAL_ADAPTER_HINTS) else 0
        is_wifi = 0 if ("wi-fi" in alias_lower or "wifi" in alias_lower or "wlan" in alias_lower) else 1
        return (is_primary, is_virtual, f"{is_wifi}_{alias_lower}")

    candidates.sort(key=sort_key)
    with _lan_cache_lock:
        _lan_cache_ips = list(candidates)
        _lan_cache_ts = time.monotonic()
    return candidates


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


class TunnelManager:
    """Manages an optional Cloudflare Quick Tunnel subprocess."""

    def __init__(self, static_live_url: str | None = None) -> None:
        self._static_live_url = static_live_url
        self.live_url: str | None = static_live_url
        self.error: str | None = None
        self._proc: subprocess.Popen[str] | None = None

    @property
    def is_running(self) -> bool:
        return bool(self._proc is not None and self._proc.poll() is None)

    @property
    def active_url(self) -> str | None:
        if self.is_running or self._static_live_url:
            return self.live_url
        return None

    async def start(self, port: int) -> str:
        """Start cloudflared and wait for its HTTPS URL."""
        if self.is_running and self.live_url:
            return self.live_url

        exe = find_cloudflared()
        if not exe:
            raise HTTPException(
                status_code=400,
                detail="cloudflared is not installed. Run: winget install Cloudflare.cloudflared",
            )

        self.live_url = None
        self.error = None
        proc = subprocess.Popen(
            [exe, "tunnel", "--no-autoupdate", "--url", f"http://127.0.0.1:{port}"],
            stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT,
            text=True,
            encoding="utf-8",
            errors="replace",
            creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0),
        )
        self._proc = proc

        url_found = threading.Event()
        recent_lines: list[str] = []

        def read_output() -> None:
            assert proc.stdout is not None
            for line in proc.stdout:
                recent_lines.append(line.strip())
                if len(recent_lines) > 25:
                    recent_lines.pop(0)
                match = TRYCLOUDFLARE_URL_RE.search(line)
                if match and not self.live_url:
                    self.live_url = match.group(0)
                    url_found.set()

        threading.Thread(target=read_output, daemon=True).start()

        deadline = asyncio.get_running_loop().time() + 18.0
        while asyncio.get_running_loop().time() < deadline:
            if url_found.is_set() and self.live_url:
                return self.live_url
            if proc.poll() is not None:
                break
            await asyncio.sleep(0.25)

        if proc.poll() is not None:
            self.error = " ".join(recent_lines[-3:]) or "cloudflared exited unexpectedly."
            raise HTTPException(status_code=500, detail=self.error)

        self.error = "Timed out waiting for Cloudflare tunnel URL."
        self.stop()
        raise HTTPException(status_code=504, detail=self.error)

    def stop(self) -> None:
        """Terminate any active cloudflared process."""
        if self._proc is not None and self._proc.poll() is None:
            self._proc.terminate()
            try:
                self._proc.wait(timeout=3)
            except subprocess.TimeoutExpired:
                self._proc.kill()
        self._proc = None
        self.live_url = self._static_live_url
        self.error = None
