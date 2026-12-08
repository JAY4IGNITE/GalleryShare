"""Windows desktop system-tray application for Mobile Gallery Sync."""

from __future__ import annotations

import os
from pathlib import Path
import sys
import threading
import time
import webbrowser

from PIL import Image
import pystray
import uvicorn

from gallery_sync import create_app, load_config
from gallery_sync.config import STATIC_DIR
from gallery_sync.network import is_port_listening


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
    return Image.new("RGB", (64, 64), color="#0f766e")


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

    uv_config = uvicorn.Config(
        create_app(),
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

    def on_open_dashboard(icon: pystray.Icon, _item: pystray.MenuItem) -> None:
        open_dashboard(port)

    def on_open_folder(icon: pystray.Icon, _item: pystray.MenuItem) -> None:
        open_saved_folder()

    def on_exit(icon: pystray.Icon, _item: pystray.MenuItem) -> None:
        uv_server.should_exit = True
        icon.stop()

    tray = pystray.Icon(
        "MobileGallerySync",
        load_tray_image(),
        "Mobile Gallery Sync",
        menu=pystray.Menu(
            pystray.MenuItem("Open Dashboard", on_open_dashboard, default=True),
            pystray.MenuItem("Open Saved Folder", on_open_folder),
            pystray.Menu.SEPARATOR,
            pystray.MenuItem("Exit", on_exit),
        ),
    )
    tray.run()
    uv_server.should_exit = True
    server_thread.join(timeout=3)


if __name__ == "__main__":
    run_desktop_app()
