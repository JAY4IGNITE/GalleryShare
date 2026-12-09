"""Automated tests for Mobile Gallery Sync server."""

from __future__ import annotations

from datetime import datetime
import os
from pathlib import Path
import sys
import urllib.parse

from fastapi.testclient import TestClient

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
import server  # noqa: E402


def make_test_client(tmp_path: Path) -> tuple[TestClient, Path, Path]:
    save_dir = tmp_path / "FixedGallery"
    cfg_path = tmp_path / "config.json"
    idx_path = tmp_path / ".sync_index.json"
    server.save_config(server.AppConfig(save_dir=str(save_dir), port=8765), cfg_path)
    app = server.create_app(config_path=cfg_path, index_path=idx_path)
    return TestClient(app, client=("127.0.0.1", 50000)), save_dir, cfg_path


def test_upload_stores_in_fixed_folder_and_deduplicates(tmp_path: Path) -> None:
    client, save_dir, _ = make_test_client(tmp_path)
    with client:
        content = b"fake-jpeg-binary-data-12345"
        mtime_ms = 1700000000000

        res1 = client.post(
            "/api/upload",
            content=content,
            headers={
                "X-File-Name": urllib.parse.quote("IMG_2026_01.jpg"),
                "X-Last-Modified": str(mtime_ms),
            },
        )
        assert res1.status_code == 200
        body1 = res1.json()
        assert body1["status"] == "saved"
        assert body1["filename"] == "Images/IMG_2026_01.jpg"
        saved_file = save_dir / "Images" / "IMG_2026_01.jpg"
        assert saved_file.exists()
        assert saved_file.read_bytes() == content
        assert int(saved_file.stat().st_mtime) == int(mtime_ms / 1000)

        # Re-uploading identical bytes should be detected as duplicate.
        res2 = client.post(
            "/api/upload",
            content=content,
            headers={"X-File-Name": urllib.parse.quote("IMG_2026_01.jpg")},
        )
        assert res2.status_code == 200
        assert res2.json()["status"] == "duplicate"

        # Different bytes with the same name should auto-rename instead of overwriting.
        different = b"different-photo-bytes-99999"
        res3 = client.post(
            "/api/upload",
            content=different,
            headers={"X-File-Name": urllib.parse.quote("IMG_2026_01.jpg")},
        )
        assert res3.status_code == 200
        body3 = res3.json()
        assert body3["status"] == "saved"
        assert body3["filename"] == "Images/IMG_2026_01 (1).jpg"
        assert (save_dir / "Images" / "IMG_2026_01 (1).jpg").read_bytes() == different


def test_filename_sanitization_prevents_path_traversal(tmp_path: Path) -> None:
    client, save_dir, _ = make_test_client(tmp_path)
    with client:
        res = client.post(
            "/api/upload",
            content=b"payload",
            headers={"X-File-Name": urllib.parse.quote("../../Windows/System32/CON.jpg")},
        )
        assert res.status_code == 200
        saved_name = res.json()["filename"]
        assert saved_name == "Images/_CON.jpg"
        assert (save_dir / "Images" / "_CON.jpg").exists()


def test_config_update_restricted_to_localhost(tmp_path: Path) -> None:
    save_dir = tmp_path / "FixedGallery"
    new_dir = tmp_path / "NewFixedGallery"
    cfg_path = tmp_path / "config.json"
    idx_path = tmp_path / ".sync_index.json"
    server.save_config(server.AppConfig(save_dir=str(save_dir), port=8765), cfg_path)
    app = server.create_app(config_path=cfg_path, index_path=idx_path)

    remote_client = TestClient(app, client=("192.168.100.55", 51000))
    with remote_client:
        denied = remote_client.post("/api/config", json={"save_dir": str(new_dir), "organize_by_date": False, "pin": ""})
        assert denied.status_code == 403

    local_client = TestClient(app, client=("127.0.0.1", 51001))
    with local_client:
        ok = local_client.post("/api/config", json={"save_dir": str(new_dir), "organize_by_date": True, "pin": "1234"})
        assert ok.status_code == 200
        assert new_dir.exists()

    # Remote upload without PIN should fail, with PIN should succeed into new_dir/YYYY-MM.
    with remote_client:
        unauth = remote_client.post("/api/upload", content=b"abc", headers={"X-File-Name": "pic.png"})
        assert unauth.status_code == 401

        mtime_ms = int(datetime(2026, 7, 15, 10, 0, 0).timestamp() * 1000)
        auth = remote_client.post(
            "/api/upload",
            content=b"abc",
            headers={"X-File-Name": "pic.png", "X-Last-Modified": str(mtime_ms), "X-Auth-Pin": "1234"},
        )
        assert auth.status_code == 200
        assert auth.json()["filename"] == "Images/2026-07/pic.png"
        assert (new_dir / "Images" / "2026-07" / "pic.png").exists()


def test_info_and_qr_endpoints(tmp_path: Path) -> None:
    client, _, _ = make_test_client(tmp_path)
    with client:
        info = client.get("/api/info")
        assert info.status_code == 200
        data = info.json()
        assert data["is_local"] is True
        assert "save_dir" in data

        qr = client.get("/api/qr.svg")
        assert qr.status_code == 200
        assert 'xmlns="http://www.w3.org/2000/svg"' in qr.text
        assert "<svg" in qr.text


def test_upload_rejects_size_mismatch_and_saves_exact_bytes(tmp_path: Path) -> None:
    client, save_dir, _ = make_test_client(tmp_path)
    with client:
        truncated = client.post(
            "/api/upload",
            content=b"partial-bytes",
            headers={
                "X-File-Name": "photo.heic",
                "X-File-Size": "9999",
            },
        )
        assert truncated.status_code == 400
        assert not (save_dir / "photo.heic").exists()
        assert list(save_dir.glob(".upload_*.tmp")) == []

        payload = b"exact-original-raw-bytes-0123456789"
        exact = client.post(
            "/api/upload",
            content=payload,
            headers={
                "X-File-Name": "photo.heic",
                "X-File-Size": str(len(payload)),
            },
        )
        assert exact.status_code == 200
        assert exact.json()["bytes"] == len(payload)
        assert (save_dir / "Images" / "photo.heic").read_bytes() == payload


def test_proxied_localhost_requests_cannot_access_config_or_bypass_pin(tmp_path: Path) -> None:
    save_dir = tmp_path / "FixedGallery"
    cfg_path = tmp_path / "config.json"
    idx_path = tmp_path / ".sync_index.json"
    server.save_config(server.AppConfig(save_dir=str(save_dir), port=8765, pin="9999"), cfg_path)
    app = server.create_app(config_path=cfg_path, index_path=idx_path)

    # Simulate a local reverse proxy / tunnel (127.0.0.1 socket with forwarding headers).
    tunneled_client = TestClient(app, client=("127.0.0.1", 52000))
    proxy_headers = {"CF-Connecting-IP": "203.0.113.10", "X-Forwarded-For": "203.0.113.10"}
    with tunneled_client:
        info = tunneled_client.get("/api/info", headers=proxy_headers)
        assert info.status_code == 200
        assert info.json()["is_local"] is False

        cfg_res = tunneled_client.post(
            "/api/config",
            json={"save_dir": str(tmp_path / "Other"), "organize_by_date": False, "pin": ""},
            headers=proxy_headers,
        )
        assert cfg_res.status_code == 403

        tunnel_res = tunneled_client.post("/api/tunnel/start", headers=proxy_headers)
        assert tunnel_res.status_code == 403

        unauth_upload = tunneled_client.post(
            "/api/upload",
            content=b"abc",
            headers={**proxy_headers, "X-File-Name": "remote.jpg"},
        )
        assert unauth_upload.status_code == 401

        auth_upload = tunneled_client.post(
            "/api/upload",
            content=b"abc",
            headers={**proxy_headers, "X-File-Name": "remote.jpg", "X-Auth-Pin": "9999"},
        )
        assert auth_upload.status_code == 200


def test_tunnel_requires_pin_before_starting(tmp_path: Path) -> None:
    client, _, _ = make_test_client(tmp_path)
    with client:
        res = client.post("/api/tunnel/start")
        assert res.status_code == 400
        assert "PIN" in res.json()["detail"]


def test_pwa_assets_served(tmp_path: Path) -> None:
    client, _, _ = make_test_client(tmp_path)
    with client:
        manifest = client.get("/manifest.webmanifest")
        assert manifest.status_code == 200
        data = manifest.json()
        assert data["share_target"]["action"] == "/share-target"

        sw = client.get("/sw.js")
        assert sw.status_code == 200
        assert "share-target" in sw.text

        for icon_path in ("/icon.svg", "/icon-192.png", "/icon-512.png", "/static/styles.css", "/static/app.js"):
            res = client.get(icon_path)
            assert res.status_code == 200
            assert len(res.content) > 0


def test_bulk_upload_limits_config_and_enforcement(tmp_path: Path) -> None:
    client, save_dir, _ = make_test_client(tmp_path)
    with client:
        info = client.get("/api/info").json()
        assert info["max_batch_files"] == 500
        assert info["max_file_size_mb"] == 4096

        cfg_res = client.post(
            "/api/config",
            json={
                "save_dir": str(save_dir),
                "organize_by_date": False,
                "pin": "",
                "max_batch_files": 1200,
                "max_file_size_mb": 1,
            },
        )
        assert cfg_res.status_code == 200
        assert cfg_res.json()["max_batch_files"] == 1200
        assert cfg_res.json()["max_file_size_mb"] == 1

        oversized = b"x" * (1024 * 1024 + 10)
        res = client.post(
            "/api/upload",
            content=oversized,
            headers={"X-File-Name": "too_big.mp4"},
        )
        assert res.status_code == 413
        assert not (save_dir / "too_big.mp4").exists()
        assert list(save_dir.glob(".upload_*.tmp")) == []


def test_bidirectional_any_file_sharing_and_pin_auth(tmp_path: Path) -> None:
    save_dir = tmp_path / "FixedGallery"
    cfg_path = tmp_path / "config.json"
    idx_path = tmp_path / ".sync_index.json"
    server.save_config(server.AppConfig(save_dir=str(save_dir), port=8765, pin="4321"), cfg_path)
    app = server.create_app(config_path=cfg_path, index_path=idx_path)

    local_client = TestClient(app, client=("127.0.0.1", 50000))
    remote_client = TestClient(app, client=("192.168.100.77", 50001))

    pdf_bytes = b"%PDF-1.7\n1 0 obj\n<< /Type /Catalog >>\nendobj\n%%EOF"

    with local_client, remote_client:
        # 1. Phone -> Laptop: PDF upload with PIN.
        up_res = remote_client.post(
            "/api/upload",
            content=pdf_bytes,
            headers={
                "X-File-Name": urllib.parse.quote("notes.pdf"),
                "X-File-Size": str(len(pdf_bytes)),
                "X-Auth-Pin": "4321",
            },
        )
        assert up_res.status_code == 200
        assert (save_dir / "PDFs" / "notes.pdf").read_bytes() == pdf_bytes

        # 2. Remote client cannot push to or delete from laptop outbox.
        denied_post = remote_client.post(
            "/api/outbox",
            content=pdf_bytes,
            headers={"X-File-Name": "hack.pdf"},
        )
        assert denied_post.status_code == 403

        # 3. Laptop adds a PDF to outbox for phone to download.
        out_res = local_client.post(
            "/api/outbox",
            content=pdf_bytes,
            headers={
                "X-File-Name": urllib.parse.quote("contract.pdf"),
                "X-File-Size": str(len(pdf_bytes)),
            },
        )
        assert out_res.status_code == 200
        file_entry = out_res.json()["file"]
        assert file_entry["name"] == "contract.pdf"
        assert file_entry["kind"] == "PDF"
        file_id = file_entry["id"]

        # 4. Unauthenticated remote client cannot see outbox filenames or download.
        unauth_info = remote_client.get("/api/info").json()
        assert unauth_info["authenticated"] is False
        assert unauth_info["outbox_count"] == 1
        assert unauth_info["outbox_files"] == []

        unauth_dl = remote_client.get(f"/api/outbox/{file_id}/download")
        assert unauth_dl.status_code == 401

        # 5. Authenticating via /api/auth sets cookie allowing list + download.
        auth_res = remote_client.post("/api/auth", headers={"X-Auth-Pin": "4321"})
        assert auth_res.status_code == 200

        auth_info = remote_client.get("/api/info").json()
        assert auth_info["authenticated"] is True
        assert len(auth_info["outbox_files"]) == 1
        assert auth_info["outbox_files"][0]["name"] == "contract.pdf"

        dl_res = remote_client.get(f"/api/outbox/{file_id}/download")
        assert dl_res.status_code == 200
        assert dl_res.content == pdf_bytes
        assert "attachment" in dl_res.headers.get("content-disposition", "")

        # 6. Laptop removes the file from outbox.
        del_res = local_client.delete(f"/api/outbox/{file_id}")
        assert del_res.status_code == 200
        assert local_client.get("/api/outbox").json()["files"] == []


def test_category_subfolders_and_toggle(tmp_path: Path) -> None:
    client, save_dir, _ = make_test_client(tmp_path)
    samples = [
        ("shot.jpg", "Images"),
        ("clip.mp4", "Videos"),
        ("manual.pdf", "PDFs"),
        ("report.docx", "Documents"),
        ("voice.m4a", "Audio"),
        ("bundle.zip", "Archives"),
        ("installer.apk", "Apps"),
        ("data.bin", "Other"),
    ]
    with client:
        for idx, (filename, folder) in enumerate(samples):
            payload = f"content-{idx}".encode()
            res = client.post("/api/upload", content=payload, headers={"X-File-Name": filename})
            assert res.status_code == 200
            assert res.json()["filename"] == f"{folder}/{filename}"
            assert (save_dir / folder / filename).read_bytes() == payload

        # Disabling organize_by_category should store files directly in save_dir.
        cfg_res = client.post(
            "/api/config",
            json={"save_dir": str(save_dir), "organize_by_category": False, "organize_by_date": False, "pin": ""},
        )
        assert cfg_res.status_code == 200
        flat_res = client.post("/api/upload", content=b"flat-pdf", headers={"X-File-Name": "flat.pdf"})
        assert flat_res.status_code == 200
        assert flat_res.json()["filename"] == "flat.pdf"
        assert (save_dir / "flat.pdf").read_bytes() == b"flat-pdf"
