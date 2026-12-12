"""Tests for chunked resumable transfers, SHA-256 integrity, TCP GSYNC1, pairing, and security."""

from __future__ import annotations

import asyncio
import hashlib
from pathlib import Path
import sys

from fastapi.testclient import TestClient

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
import server  # noqa: E402
from gallery_sync.transfer.integrity import compute_bytes_sha256, compute_file_sha256  # noqa: E402
from gallery_sync.transfer.tcp_transport import TcpTransferClient  # noqa: E402


def _make_clients(tmp_path: Path, pin: str = ""):
    save_dir = tmp_path / "FixedGallery"
    cfg_path = tmp_path / "config.json"
    idx_path = tmp_path / ".sync_index.json"
    server.save_config(
        server.AppConfig(save_dir=str(save_dir), port=8765, tcp_port=0, pin=pin),
        cfg_path,
    )
    app = server.create_app(config_path=cfg_path, index_path=idx_path, enable_network_discovery=False)
    return app, save_dir, cfg_path, idx_path


def test_chunked_transfer_integrity_and_out_of_order_chunks(tmp_path: Path) -> None:
    app, save_dir, _, _ = _make_clients(tmp_path)
    # 2.5 MB binary payload containing null bytes and arbitrary bytes.
    chunk_size = 1024 * 1024
    raw = (b"\x00\xff\x10\x20GALLERY" * 240000)[: (2 * chunk_size + 321000)]
    full_sha = compute_bytes_sha256(raw)
    chunks = [raw[i : i + chunk_size] for i in range(0, len(raw), chunk_size)]

    local = TestClient(app, client=("127.0.0.1", 50000))
    with local:
        init_res = local.post(
            "/api/transfers",
            json={
                "filename": "archive_with_nulls.zip",
                "original_size": len(raw),
                "expected_sha256": full_sha,
                "chunk_size": chunk_size,
                "relative_subdir": "Backups/2026",
            },
        )
        assert init_res.status_code == 200
        tid = init_res.json()["transfer_id"]
        assert init_res.json()["total_chunks"] == 3

        # Upload chunks out of order (2, 0, 1).
        for idx in (2, 0, 1):
            c_sha = compute_bytes_sha256(chunks[idx])
            r = local.put(
                f"/api/transfers/{tid}/chunks/{idx}",
                content=chunks[idx],
                headers={"X-Chunk-SHA256": c_sha},
            )
            assert r.status_code == 200
            assert r.json()["chunk_sha256"] == c_sha

        # Before finalize, progress must never report 100.0%.
        mid = local.get(f"/api/transfers/{tid}").json()
        assert mid["progress_pct"] < 100.0

        fin = local.post(f"/api/transfers/{tid}/finalize")
        assert fin.status_code == 200
        body = fin.json()
        assert body["status"] == "completed"
        assert body["progress_pct"] == 100.0
        assert body["verified_sha256"] == full_sha
        saved = save_dir / "Backups" / "2026" / "archive_with_nulls.zip"
        assert saved.exists()
        assert compute_file_sha256(saved) == full_sha
        assert saved.read_bytes() == raw


def test_corrupted_chunk_and_full_hash_mismatch_rejected(tmp_path: Path) -> None:
    app, save_dir, _, _ = _make_clients(tmp_path)
    chunk_size = 1024 * 1024
    raw = b"A" * chunk_size + b"B" * 5000
    full_sha = compute_bytes_sha256(raw)

    local = TestClient(app, client=("127.0.0.1", 50000))
    with local:
        tid = local.post(
            "/api/transfers",
            json={
                "filename": "report.pdf",
                "original_size": len(raw),
                "expected_sha256": full_sha,
                "chunk_size": chunk_size,
            },
        ).json()["transfer_id"]

        # Corrupted chunk 0 (wrong SHA header).
        bad = local.put(
            f"/api/transfers/{tid}/chunks/0",
            content=raw[:chunk_size],
            headers={"X-Chunk-SHA256": "0" * 64},
        )
        assert bad.status_code == 422

        # Finalize while missing chunks must fail with 409.
        early_fin = local.post(f"/api/transfers/{tid}/finalize")
        assert early_fin.status_code == 409

        # Retry valid chunks and finalize cleanly.
        assert local.put(
            f"/api/transfers/{tid}/chunks/0",
            content=raw[:chunk_size],
            headers={"X-Chunk-SHA256": compute_bytes_sha256(raw[:chunk_size])},
        ).status_code == 200
        assert local.put(
            f"/api/transfers/{tid}/chunks/1",
            content=raw[chunk_size:],
            headers={"X-Chunk-SHA256": compute_bytes_sha256(raw[chunk_size:])},
        ).status_code == 200
        assert local.post(f"/api/transfers/{tid}/finalize").status_code == 200

        # Now test mismatched full-file SHA-256 on finalize.
        bad_tid = local.post(
            "/api/transfers",
            json={
                "filename": "bad_full.bin",
                "original_size": len(raw),
                "expected_sha256": "f" * 64,
                "chunk_size": chunk_size,
            },
        ).json()["transfer_id"]
        local.put(f"/api/transfers/{bad_tid}/chunks/0", content=raw[:chunk_size])
        local.put(f"/api/transfers/{bad_tid}/chunks/1", content=raw[chunk_size:])
        fin_bad = local.post(f"/api/transfers/{bad_tid}/finalize")
        assert fin_bad.status_code == 422
        assert not (save_dir / "Other" / "bad_full.bin").exists()


def test_zero_byte_file_and_resume_across_restart(tmp_path: Path) -> None:
    app1, save_dir, cfg_path, idx_path = _make_clients(tmp_path)
    empty_sha = hashlib.sha256(b"").hexdigest()
    chunk_size = 1024 * 1024
    raw = b"Z" * (chunk_size + 4096)
    raw_sha = compute_bytes_sha256(raw)

    with TestClient(app1, client=("127.0.0.1", 50000)) as c1:
        # Zero-byte file transfer.
        z_tid = c1.post(
            "/api/transfers",
            json={"filename": "empty.txt", "original_size": 0, "expected_sha256": empty_sha},
        ).json()["transfer_id"]
        z_fin = c1.post(f"/api/transfers/{z_tid}/finalize")
        assert z_fin.status_code == 200
        assert (save_dir / "Documents" / "empty.txt").read_bytes() == b""

        # Interrupted chunked transfer: upload chunk 0, pause, then restart app.
        tid = c1.post(
            "/api/transfers",
            json={
                "filename": "video.mp4",
                "original_size": len(raw),
                "expected_sha256": raw_sha,
                "chunk_size": chunk_size,
            },
        ).json()["transfer_id"]
        assert c1.put(f"/api/transfers/{tid}/chunks/0", content=raw[:chunk_size]).status_code == 200
        assert c1.post(f"/api/transfers/{tid}/pause").json()["status"] == "paused"

    # Restart server pointing to the same config & index paths.
    app2 = server.create_app(config_path=cfg_path, index_path=idx_path, enable_network_discovery=False)
    with TestClient(app2, client=("127.0.0.1", 50001)) as c2:
        manifest = c2.get(f"/api/transfers/{tid}").json()
        assert manifest["missing_chunks"] == [1]
        assert manifest["completed_chunks"] == [0]
        assert c2.post(f"/api/transfers/{tid}/resume").json()["status"] == "active"
        assert c2.put(f"/api/transfers/{tid}/chunks/1", content=raw[chunk_size:]).status_code == 200
        fin = c2.post(f"/api/transfers/{tid}/finalize")
        assert fin.status_code == 200
        assert (save_dir / "Videos" / "video.mp4").read_bytes() == raw


def test_qr_pairing_approval_and_device_revocation(tmp_path: Path) -> None:
    app, save_dir, _, _ = _make_clients(tmp_path, pin="9988")
    local = TestClient(app, client=("127.0.0.1", 50000))
    remote = TestClient(app, client=("192.168.100.55", 50001))

    payload = b"paired-device-photo"
    sha = compute_bytes_sha256(payload)

    with local, remote:
        pair_init = local.post("/api/devices/pair/start").json()
        pid = pair_init["pair_id"]
        psec = pair_init["pair_secret"]

        qr_svg = local.get(f"/api/devices/pair/qr.svg?pair_id={pid}")
        assert qr_svg.status_code == 200
        assert 'xmlns="http://www.w3.org/2000/svg"' in qr_svg.text

        claim = remote.post(
            "/api/devices/pair/claim",
            json={
                "pair_id": pid,
                "pair_secret": psec,
                "device_id": "pixel-9-pro",
                "display_name": "Pixel 9 Pro",
                "platform": "android",
            },
        )
        assert claim.status_code == 200
        assert claim.json()["status"] == "awaiting_approval"

        confirm = local.post(f"/api/devices/pair/{pid}/confirm", json={"approved": True})
        assert confirm.status_code == 200

        status_res = remote.get(f"/api/devices/pair/{pid}/status?pair_secret={psec}").json()
        assert status_res["status"] == "approved"
        token = status_res["device_token"]
        headers = {"Authorization": f"Bearer {token}"}

        # Untrusted/default paired device requires receiver approval before chunk upload.
        offer = remote.post(
            "/api/transfers",
            json={"filename": "shot.png", "original_size": len(payload), "expected_sha256": sha},
            headers=headers,
        ).json()
        assert offer["status"] == "pending_approval"
        tid = offer["transfer_id"]
        assert remote.put(f"/api/transfers/{tid}/chunks/0", content=payload, headers=headers).status_code == 409

        assert local.post(f"/api/transfers/{tid}/approve").json()["status"] == "active"
        assert remote.put(f"/api/transfers/{tid}/chunks/0", content=payload, headers=headers).status_code == 200
        assert remote.post(f"/api/transfers/{tid}/finalize", headers=headers).status_code == 200
        assert (save_dir / "Images" / "shot.png").read_bytes() == payload

        # Revoking device immediately invalidates its token.
        assert local.post("/api/devices/pixel-9-pro/revoke").status_code == 200
        assert remote.get("/api/devices", headers=headers).status_code == 401


def test_offline_direct_mode_rate_limit_clipboard_and_ws(tmp_path: Path) -> None:
    app, _, _, _ = _make_clients(tmp_path, pin="1234")
    local = TestClient(app, client=("127.0.0.1", 50000))
    remote = TestClient(app, client=("192.168.100.77", 50001))

    with local, remote:
        # Offline direct mode must block Cloudflare tunnel startup.
        mode_res = local.post("/api/connection/mode", json={"mode": "offline_direct"})
        assert mode_res.status_code == 200
        assert mode_res.json()["offline_locked"] is True
        assert local.post("/api/tunnel/start").status_code == 400

        # Clipboard share + delete.
        clip = local.post("/api/clipboard", json={"text": "https://example.org/docs"}).json()["entry"]
        assert clip["kind"] == "url"
        assert len(local.get("/api/clipboard").json()["entries"]) == 1
        assert local.delete(f"/api/clipboard/{clip['id']}").status_code == 200

        # WebSocket snapshot.
        with local.websocket_connect("/ws/transfers") as ws:
            snap = ws.receive_json()
            assert snap["event"] == "snapshot"

        # Rate limiter blocks brute-force PIN attempts.
        for _ in range(15):
            assert remote.post("/api/auth", headers={"X-Auth-Pin": "0000"}).status_code == 401
        assert remote.post("/api/auth", headers={"X-Auth-Pin": "0000"}).status_code == 429


def test_tcp_gsync1_encrypted_transfer(tmp_path: Path) -> None:
    app, save_dir, _, _ = _make_clients(tmp_path, pin="5566")
    payload = b"binary-tcp-gsync1-payload-\x00\x01\x02" * 5000
    sha = compute_bytes_sha256(payload)

    with TestClient(app, client=("127.0.0.1", 50000)) as local:
        tcp_port = app.state.tcp_server.bound_port
        assert tcp_port is not None

        async def run_tcp() -> dict:
            client = TcpTransferClient("127.0.0.1", tcp_port, "android-test", "Test Phone")
            await client.connect_and_auth(pin="5566", encrypt=True)
            offer = await client.offer_transfer(
                {
                    "filename": "tcp_doc.pdf",
                    "original_size": len(payload),
                    "expected_sha256": sha,
                    "chunk_size": 1024 * 1024,
                    "require_approval": False,
                }
            )
            tid = offer["transfer_id"]
            ack = await client.send_chunk(tid, 0, sha, payload)
            assert ack["bytes_received"] == len(payload)
            fin = await client.finalize(tid)
            await client.close()
            return fin

        result = asyncio.run(run_tcp())
        assert result["status"] == "completed"
        assert result["verified_sha256"] == sha
        assert (save_dir / "PDFs" / "tcp_doc.pdf").read_bytes() == payload


def test_health_connection_capabilities_and_frontend_assets(tmp_path: Path) -> None:
    app, _, _, _ = _make_clients(tmp_path)
    local = TestClient(app, client=("127.0.0.1", 50000))
    with local:
        health = local.get("/api/health")
        assert health.status_code == 200
        hdata = health.json()
        assert hdata["status"] == "ok"
        assert hdata["protocol_version"] == 1
        assert "disk" in hdata

        conn = local.get("/api/connection")
        assert conn.status_code == 200
        cdata = conn.json()
        assert cdata["mode"] == "local_network"
        assert cdata["http_port"] == 8765

        self_dev = local.get("/api/devices/self")
        assert self_dev.status_code == 200
        assert "sha256" in self_dev.json()["capabilities"]

        sha_js = local.get("/static/sha256.js")
        assert sha_js.status_code == 200
        assert "GallerySha256" in sha_js.text

        index = local.get("/")
        assert index.status_code == 200
        assert "sha256.js" in index.text


def test_mdns_lifecycle_and_desktop_helpers(tmp_path: Path, monkeypatch) -> None:
    import time
    from gallery_sync.discovery import mdns as mdns_mod
    import desktop_app

    registered = []

    class FakeZc:
        def register_service(self, info) -> None:
            registered.append(info)

        def unregister_service(self, _info) -> None:
            return

        def close(self) -> None:
            return

    monkeypatch.setattr(mdns_mod, "Zeroconf", FakeZc)
    monkeypatch.setattr(mdns_mod, "ServiceBrowser", lambda *args, **kwargs: object())

    svc = mdns_mod.MdnsDiscoveryService("win-dev-123456")
    svc.start(
        device_name="Workstation",
        platform="windows",
        http_port=8765,
        tcp_port=8766,
        ip_addresses=["192.168.137.1"],
    )
    assert svc.active is True
    assert len(registered) == 1
    assert registered[0].properties[b"tcp"] == b"8766"

    svc._peers["peer-fresh"] = {
        "service_name": "Phone._gallerysync._tcp.local.",
        "device_id": "peer-fresh",
        "display_name": "Phone",
        "last_seen_at": time.time(),
    }
    svc._peers["peer-stale"] = {
        "service_name": "Old._gallerysync._tcp.local.",
        "device_id": "peer-stale",
        "display_name": "Old",
        "last_seen_at": time.time() - 300.0,
    }
    nearby = svc.list_nearby(stale_after_sec=60.0)
    assert [p["device_id"] for p in nearby] == ["peer-fresh"]

    svc.stop()
    assert svc.active is False

    img = desktop_app.load_tray_image()
    assert img.size[0] > 0
    assert desktop_app.switch_local_connection_mode(59999, "offline_direct") is False


def test_onedrive_transient_permission_error_resilience(tmp_path: Path, monkeypatch) -> None:
    import os
    from gallery_sync import storage as storage_mod

    app, save_dir, _, _ = _make_clients(tmp_path)
    payload = b"winerror5-retry-payload" * 30000
    sha = compute_bytes_sha256(payload)

    real_replace = os.replace
    calls = {"count": 0}

    def flaky_replace(src, dst):
        calls["count"] += 1
        # Simulate OneDrive/antivirus holding a brief WinError 5 lock on overwrite.
        if str(dst).endswith(".json") and calls["count"] % 2 == 1:
            raise PermissionError(13, "Access is denied")
        return real_replace(src, dst)

    monkeypatch.setattr(storage_mod.os, "replace", flaky_replace)

    with TestClient(app, client=("127.0.0.1", 50000)) as local:
        init_res = local.post(
            "/api/transfers",
            json={
                "filename": "locked.pdf",
                "original_size": len(payload),
                "expected_sha256": sha,
                "chunk_size": 1024 * 1024,
            },
        )
        assert init_res.status_code == 200
        tid = init_res.json()["transfer_id"]
        assert local.put(f"/api/transfers/{tid}/chunks/0", content=payload).status_code == 200
        fin = local.post(f"/api/transfers/{tid}/finalize")
        assert fin.status_code == 200
        assert (save_dir / "PDFs" / "locked.pdf").read_bytes() == payload


def test_duplicate_files_skipped_on_chunked_unindexed_disk_and_outbox(tmp_path: Path) -> None:
    app, save_dir, _, _ = _make_clients(tmp_path)
    existing_bytes = b"already-on-disk-photo-bytes" * 400
    existing_sha = compute_bytes_sha256(existing_bytes)

    # Pre-populate a file directly on disk before any .sync_index.json entry exists.
    images_dir = save_dir / "Images"
    images_dir.mkdir(parents=True, exist_ok=True)
    (images_dir / "existing.png").write_bytes(existing_bytes)

    different_bytes = b"same-name-but-different-contents"
    different_sha = compute_bytes_sha256(different_bytes)

    with TestClient(app, client=("127.0.0.1", 50000)) as local:
        # 1. Chunked upload of identical bytes (even under another filename) must skip as duplicate.
        dup_res = local.post(
            "/api/transfers",
            json={
                "filename": "copy_from_phone.png",
                "original_size": len(existing_bytes),
                "expected_sha256": existing_sha,
            },
        )
        assert dup_res.status_code == 200
        dup_data = dup_res.json()
        assert dup_data["duplicate"] is True
        assert dup_data["status"] == "completed"
        assert dup_data["saved_relative_path"] == "Images/existing.png"
        assert not (images_dir / "copy_from_phone.png").exists()

        # 2. Same filename with different bytes must NOT be skipped; safely renamed instead.
        new_res = local.post(
            "/api/transfers",
            json={
                "filename": "existing.png",
                "original_size": len(different_bytes),
                "expected_sha256": different_sha,
            },
        )
        assert new_res.status_code == 200
        assert new_res.json().get("duplicate") is not True
        tid = new_res.json()["transfer_id"]
        assert local.put(f"/api/transfers/{tid}/chunks/0", content=different_bytes).status_code == 200
        assert local.post(f"/api/transfers/{tid}/finalize").status_code == 200
        assert (images_dir / "existing (1).png").read_bytes() == different_bytes

        # 3. Outbox (Send to phone) also skips duplicate content without storing twice.
        o1 = local.post("/api/outbox", content=existing_bytes, headers={"X-File-Name": "share.png"}).json()
        o2 = local.post("/api/outbox", content=existing_bytes, headers={"X-File-Name": "share.png"}).json()
        assert o1["file"].get("duplicate") is not True
        assert o2["file"]["duplicate"] is True
        outbox_list = local.get("/api/outbox").json()["files"]
        assert len(outbox_list) == 1
        assert "sender_name" in outbox_list[0]


def test_code_and_direct_pairing_and_file_download(tmp_path: Path) -> None:
    app, save_dir, _, _ = _make_clients(tmp_path, pin="4455")
    local = TestClient(app, client=("127.0.0.1", 50000))
    remote = TestClient(app, client=("192.168.100.88", 50001))

    sample = b"%PDF-1.4\nlossless-download-test\n"
    pdf_dir = save_dir / "PDFs"
    pdf_dir.mkdir(parents=True, exist_ok=True)
    (pdf_dir / "invoice.pdf").write_bytes(sample)

    with local, remote:
        # 1. Pair using 6-digit code shown on laptop.
        started = local.post("/api/devices/pair/start").json()
        code = started["confirm_code"]
        claimed = remote.post(
            "/api/devices/pair/claim-by-code",
            json={
                "confirm_code": code,
                "device_id": "galaxy-s25",
                "display_name": "Galaxy S25",
            },
        )
        assert claimed.status_code == 200
        cdata = claimed.json()
        assert cdata["status"] == "awaiting_approval"
        assert local.post(f"/api/devices/pair/{cdata['pair_id']}/confirm", json={"approved": True}).status_code == 200
        tok = remote.get(
            f"/api/devices/pair/{cdata['pair_id']}/status",
            params={"pair_secret": cdata["pair_secret"]},
        ).json()["device_token"]
        assert tok

        # 2. Direct 1-tap pairing request initiated by Android peer.
        req_pair = remote.post(
            "/api/devices/pair/request",
            json={"device_id": "tablet-01", "display_name": "Galaxy Tab"},
        )
        assert req_pair.status_code == 200
        rdata = req_pair.json()
        assert rdata["status"] == "awaiting_approval"
        assert local.post(f"/api/devices/pair/{rdata['pair_id']}/confirm", json={"approved": True}).status_code == 200

        # 3. Saved file download endpoint serves exact bytes and blocks path traversal.
        dl = local.get("/api/files/download", params={"path": "PDFs/invoice.pdf"})
        assert dl.status_code == 200
        assert dl.content == sample
        assert local.get("/api/files/download", params={"path": "../secret.txt"}).status_code == 403



