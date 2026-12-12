"""Windows desktop system-tray application for GallerySync / Mobile Gallery Sync."""

from __future__ import annotations

import json
import os
from pathlib import Path
import sys
import threading
import time
import urllib.request
import webbrowser

from PIL import Image
import pystray
import uvicorn

from gallery_sync import create_app, load_config
from gallery_sync.config import STATIC_DIR
from gallery_sync.network import is_port_listening

_STARTUP_REG_PATH = r"Software\Microsoft\Windows\CurrentVersion\Run"
_STARTUP_VALUE_NAME = "GallerySync"
_MODE_LABELS = {
    "offline_direct": "Offline Direct (Hotspot / Wi-Fi Direct)",
    "local_network": "Local Wi-Fi Network",
    "remote_tunnel": "Remote HTTPS Tunnel",
}


def ensure_stdio_streams() -> None:
    """Prevent crashes when running under PyInstaller --noconsole where stdio is None."""
    if sys.stdout is None:
        sys.stdout = open(os.devnull, "w", encoding="utf-8")
    if sys.stderr is None:
        sys.stderr = open(os.devnull, "w", encoding="utf-8")


def open_dashboard(port: int) -> None:
    """Open the laptop dashboard in the default browser."""
    webbrowser.open(f"http://127.0.0.1:{port}")


def open_saved_folder() -> None:
    """Open the currently configured destination folder in Windows Explorer."""
    cfg = load_config()
    target = Path(cfg.save_dir).expanduser().resolve()
    target.mkdir(parents=True, exist_ok=True)
    if os.name == "nt":
        os.startfile(str(target))  # type: ignore[attr-defined]


def load_tray_image() -> Image.Image:
    """Load the tray icon image from bundled static assets."""
    icon_path = STATIC_DIR / "icon-192.png"
    if icon_path.exists():
        return Image.open(icon_path)
    return Image.new("RGB", (64, 64), color="#ed5564")


def _startup_command() -> str:
    if getattr(sys, "frozen", False):
        return f'"{sys.executable}"'
    return f'"{sys.executable}" "{Path(__file__).resolve()}"'


def is_startup_enabled() -> bool:
    """Return True if GallerySync is registered in Windows current-user Run key."""
    if os.name != "nt":
        return False
    try:
        import winreg

        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, _STARTUP_REG_PATH, 0, winreg.KEY_READ) as key:
            winreg.QueryValueEx(key, _STARTUP_VALUE_NAME)
            return True
    except OSError:
        return False


def set_startup_enabled(enabled: bool) -> bool:
    """Enable or disable automatic Windows sign-in launch via HKCU Run."""
    if os.name != "nt":
        return False
    try:
        import winreg

        with winreg.OpenKey(
            winreg.HKEY_CURRENT_USER,
            _STARTUP_REG_PATH,
            0,
            winreg.KEY_SET_VALUE,
        ) as key:
            if enabled:
                winreg.SetValueEx(key, _STARTUP_VALUE_NAME, 0, winreg.REG_SZ, _startup_command())
            else:
                try:
                    winreg.DeleteValue(key, _STARTUP_VALUE_NAME)
                except FileNotFoundError:
                    pass
        return True
    except OSError:
        return False


def switch_local_connection_mode(port: int, mode: str) -> bool:
    """Ask the local running GallerySync HTTP server to switch connection modes."""
    payload = json.dumps({"mode": mode}).encode("utf-8")
    req = urllib.request.Request(
        f"http://127.0.0.1:{port}/api/connection/mode",
        data=payload,
        headers={"Content-Type": "application/json"},
        method="POST",
    )
    try:
        with urllib.request.urlopen(req, timeout=3) as resp:
            return 200 <= resp.status < 300
    except Exception:
        return False


def run_desktop_app() -> None:
    """Launch the background sync server and system tray icon."""
    ensure_stdio_streams()
    cfg = load_config()
    port = cfg.port

    # If an instance is already running, bring up its dashboard and exit.
    if is_port_listening(port):
        open_dashboard(port)
        return

    Path(cfg.save_dir).mkdir(parents=True, exist_ok=True)
    app = create_app()

    uv_config = uvicorn.Config(
        app,
        host="0.0.0.0",
        port=port,
        log_config=None,
        access_log=False,
    )
    uv_server = uvicorn.Server(uv_config)
    uv_server.install_signal_handlers = lambda: None  # type: ignore[method-assign]

    server_thread = threading.Thread(target=uv_server.run, daemon=True)
    server_thread.start()

    def wait_and_open() -> None:
        for _ in range(30):
            if is_port_listening(port):
                open_dashboard(port)
                return
            time.sleep(0.15)

    threading.Thread(target=wait_and_open, daemon=True).start()

    def pending_label(_item: pystray.MenuItem) -> str:
        try:
            tm = getattr(app.state, "transfer_manager", None)
            count = len(tm.list_pending_approvals()) if tm else 0
            return f"Pending Approvals: {count}"
        except Exception:
            return "Pending Approvals: 0"

    def current_mode() -> str:
        try:
            cm = getattr(app.state, "connection_manager", None)
            return cm.mode if cm else load_config().connection_mode
        except Exception:
            return "local_network"

    def make_mode_handler(mode: str):
        def _handler(_icon: pystray.Icon, _item: pystray.MenuItem) -> None:
            switch_local_connection_mode(port, mode)

        return _handler

    def on_open_dashboard(_icon: pystray.Icon, _item: pystray.MenuItem) -> None:
        open_dashboard(port)

    def on_open_folder(_icon: pystray.Icon, _item: pystray.MenuItem) -> None:
        open_saved_folder()

    def on_toggle_startup(_icon: pystray.Icon, _item: pystray.MenuItem) -> None:
        set_startup_enabled(not is_startup_enabled())

    def on_exit(icon: pystray.Icon, _item: pystray.MenuItem) -> None:
        uv_server.should_exit = True
        icon.stop()

    tray = pystray.Icon(
        "GallerySync",
        load_tray_image(),
        f"GallerySync ({cfg.device_name})",
        menu=pystray.Menu(
            pystray.MenuItem("Open Dashboard", on_open_dashboard, default=True),
            pystray.MenuItem("Open Saved Folder", on_open_folder),
            pystray.MenuItem(pending_label, on_open_dashboard),
            pystray.Menu.SEPARATOR,
            pystray.MenuItem(
                "Connection Mode",
                pystray.Menu(
                    pystray.MenuItem(
                        _MODE_LABELS["offline_direct"],
                        make_mode_handler("offline_direct"),
                        checked=lambda _item: current_mode() == "offline_direct",
                        radio=True,
                    ),
                    pystray.MenuItem(
                        _MODE_LABELS["local_network"],
                        make_mode_handler("local_network"),
                        checked=lambda _item: current_mode() == "local_network",
                        radio=True,
                    ),
                    pystray.MenuItem(
                        _MODE_LABELS["remote_tunnel"],
                        make_mode_handler("remote_tunnel"),
                        checked=lambda _item: current_mode() == "remote_tunnel",
                        radio=True,
                    ),
                ),
            ),
            pystray.MenuItem(
                "Launch at Windows Sign-in",
                on_toggle_startup,
                checked=lambda _item: is_startup_enabled(),
            ),
            pystray.Menu.SEPARATOR,
            pystray.MenuItem("Exit", on_exit),
        ),
    )
    tray.run()
    uv_server.should_exit = True
    server_thread.join(timeout=3)


if __name__ == "__main__":
    run_desktop_app()
