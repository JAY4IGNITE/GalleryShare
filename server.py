"""CLI / ASGI entry point for the Mobile Gallery Sync server."""

from __future__ import annotations

import argparse
from pathlib import Path

import segno
import uvicorn

from gallery_sync import AppConfig, create_app, load_config, save_config
from gallery_sync.network import get_lan_ipv4_addresses, is_port_listening

app = create_app()


def main() -> None:
    """CLI entry point for starting the gallery sync server."""
    parser = argparse.ArgumentParser(description="Mobile Gallery to Laptop Wi-Fi Sync Server")
    parser.add_argument("--dir", dest="save_dir", help="Fixed destination folder path for received media")
    parser.add_argument("--port", type=int, help="Port to listen on (default: 8765)")
    args = parser.parse_args()

    cfg = load_config()
    if args.save_dir:
        cfg.save_dir = str(Path(args.save_dir).expanduser().resolve())
    if args.port:
        cfg.port = args.port
    save_config(cfg)

    Path(cfg.save_dir).mkdir(parents=True, exist_ok=True)
    ips = get_lan_ipv4_addresses()
    primary_url = f"http://{ips[0]['ip']}:{cfg.port}" if ips else f"http://127.0.0.1:{cfg.port}"

    print("=" * 60)
    print("  Mobile Gallery Sync Server")
    print("=" * 60)
    print(f"  Laptop Dashboard : http://127.0.0.1:{cfg.port}")
    print(f"  Mobile Upload URL: {primary_url}")
    print(f"  Fixed Save Folder: {cfg.save_dir}")
    print("=" * 60)

    try:
        qr = segno.make(primary_url, error="m")
        qr.terminal(compact=True)
    except Exception:
        pass

    if is_port_listening(cfg.port):
        print(f"\nAlready running on port {cfg.port}.")
        print(f"Open http://127.0.0.1:{cfg.port} or exit the running tray/server instance first.")
        return

    uvicorn.run(app, host="0.0.0.0", port=cfg.port, log_level="warning")


if __name__ == "__main__":
    main()
