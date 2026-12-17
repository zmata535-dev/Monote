#!/usr/bin/env python3
"""Small standard-library LAN client used by the Monote Quickshell widget."""
import json
import ipaddress
import os
import re
import socket
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

DISCOVERY_PORT = 45454
DEFAULT_HTTP_PORT = 45455
MAX_RESPONSE = 2_000_000


def paths():
    root = Path(os.environ.get("XDG_DATA_HOME", Path.home() / ".local" / "share")) / "Monote"
    return root / "notes.json", root / "settings.json"


def read_json(path, default):
    try:
        value = json.loads(path.read_text(encoding="utf-8"))
        return value
    except (OSError, json.JSONDecodeError):
        return default


def safe_notes(value):
    if not isinstance(value, list):
        return []
    notes = []
    for note in value[:1000]:
        if not isinstance(note, dict):
            continue
        note_id = note.get("id")
        text = note.get("text", "")
        color = note.get("color", "#554B68")
        if not isinstance(note_id, str) or not note_id or len(note_id) > 128:
            continue
        if not isinstance(text, str) or len(text) > 50000:
            continue
        if not isinstance(color, str) or not re.fullmatch(r"#[0-9a-fA-F]{6}", color):
            color = "#554B68"
        try:
            raw_updated_at = int(note.get("updated_at") or 0)
        except (TypeError, ValueError):
            raw_updated_at = 0
        clean = {
            "id": note_id,
            "text": text,
            "color": color,
            "deleted": bool(note.get("deleted", False)),
            "updated_at": max(0, min(raw_updated_at, 9_999_999_999_999)),
            "updated_by": str(note.get("updated_by", ""))[:128],
        }
        if isinstance(note.get("marked"), bool):
            clean["marked"] = note["marked"]
        if isinstance(note.get("pinned"), bool):
            clean["pinned"] = note["pinned"]
        marker = note.get("marker_line")
        if isinstance(marker, int) and not isinstance(marker, bool) and 0 <= marker < 50000:
            clean["marker_line"] = marker
        notes.append(clean)
    return notes


def packet(notes, settings):
    return {"notes": notes if isinstance(notes, list) else [],
            "settings": settings if isinstance(settings, dict) else {}}


def discover():
    found = None
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as sock:
        sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        if hasattr(socket, "SO_REUSEPORT"):
            sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEPORT, 1)
        sock.bind(("", DISCOVERY_PORT))
        sock.settimeout(0.35)
        until = time.monotonic() + 4.5
        while time.monotonic() < until:
            try:
                data, address = sock.recvfrom(8192)
            except socket.timeout:
                continue
            try:
                beacon = json.loads(data.decode("utf-8"))
            except (UnicodeDecodeError, json.JSONDecodeError):
                continue
            if beacon.get("app") == "monote" and beacon.get("kind") == "host":
                found = {"ip": address[0], "port": int(beacon.get("port", DEFAULT_HTTP_PORT)),
                         "device": str(beacon.get("device", "Monote Server"))[:128]}
                break
    if not found:
        raise RuntimeError("No Monote Server found on this network.")
    return {"mode": "discover", "ok": True, **found}


def request(host, port, push=False, notes=None):
    host = host.strip()
    if host.startswith("[") and host.endswith("]"):
        host = host[1:-1]
    if not host:
        raise ValueError("Enter a valid server IP address or host name.")
    try:
        address = ipaddress.ip_address(host)
        url_host = f"[{address.compressed}]" if address.version == 6 else address.compressed
    except ValueError:
        hostname = r"(?=.{1,253}$)(?:[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?)(?:\.(?:[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?))*"
        if not re.fullmatch(hostname, host):
            raise ValueError("Enter a valid server IP address or host name.")
        url_host = host
    port = int(port)
    if not 1 <= port <= 65535:
        raise ValueError("Server port must be between 1 and 65535.")
    endpoint = "sync" if push else "notes"
    data = json.dumps({"notes": notes or []}, ensure_ascii=False).encode("utf-8") if push else None
    req = urllib.request.Request(
        f"http://{url_host}:{port}/v1/{endpoint}", data=data,
        headers={"Content-Type": "application/json"} if push else {},
        method="POST" if push else "GET")
    try:
        with urllib.request.urlopen(req, timeout=7) as response:
            raw = response.read(MAX_RESPONSE + 1)
    except (urllib.error.URLError, TimeoutError, OSError) as error:
        raise RuntimeError(f"Could not reach {host}:{port}: {error}") from error
    if len(raw) > MAX_RESPONSE:
        raise RuntimeError("Server response is too large.")
    result = json.loads(raw.decode("utf-8"))
    if result.get("app") != "monote" or not isinstance(result.get("notes"), list):
        raise RuntimeError("Server returned an invalid Monote response.")
    return result["notes"]


def run(args):
    if not args or args[0] == "init":
        notes_path, settings_path = paths()
        notes_path.parent.mkdir(parents=True, exist_ok=True)
        if not notes_path.exists():
            notes_path.write_text("[]\n", encoding="utf-8")
        if not settings_path.exists():
            settings_path.write_text("{}\n", encoding="utf-8")
        notes = safe_notes(read_json(notes_path, []))
        settings = read_json(settings_path, {})
        return packet(notes, settings)
    mode = args[0]
    if mode == "discover":
        return discover()
    if mode not in ("pull", "push") or len(args) < 3:
        raise ValueError("Invalid Monote sync operation.")
    host, port = args[1], args[2]
    if mode == "pull":
        if len(args) < 4:
            raise ValueError("A note ID is required for Pull.")
        notes = safe_notes(request(host, port))
        return {"ok": True, "mode": mode, "id": args[3], "notes": notes}
    note = json.load(sys.stdin)
    clean = safe_notes([note])
    if not clean:
        raise ValueError("The selected note is invalid.")
    note = clean[0]
    notes = safe_notes(request(host, port, push=True, notes=[note]))
    return {"ok": True, "mode": mode, "id": note["id"], "notes": notes}


def main():
    try:
        result = run(sys.argv[1:])
        print(json.dumps({"ok": True, **result}, ensure_ascii=False))
    except Exception as error:
        print(json.dumps({"ok": False, "error": str(error)[:500]}, ensure_ascii=False))
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
