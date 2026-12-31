#!/usr/bin/env python3
"""
Compute SHA-256 checksums, scan release artifacts with VirusTotal API v3,
publish Shields.io endpoint JSONs to the `badges` branch via GitHub Git Data API,
and append a `## Security & Verification` section to release notes.
"""

from __future__ import annotations

import hashlib
import json
import os
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

ARTIFACTS = [
    ("LocalFlix-Windows-Setup.exe", "Windows Setup (.exe)", "virustotal-windows-setup.json"),
    ("LocalFlix-Windows.msi", "Windows Installer (.msi)", "virustotal-windows-msi.json"),
    ("LocalFlix-Windows-Portable.zip", "Windows Portable (.zip)", "virustotal-windows-portable.json"),
    ("LocalFlix-Phone.apk", "Android Phone (.apk)", "virustotal-phone.json"),
    ("LocalFlix-TV.apk", "Android TV (.apk)", "virustotal-tv.json"),
    ("LocalFlix-Server.zip", "Python Server (.zip)", "virustotal-server.json"),
]

VT_BASE = "https://www.virustotal.com/api/v3"
LARGE_THRESHOLD_BYTES = 30 * 1024 * 1024  # 30 MB


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        while True:
            chunk = f.read(1024 * 1024)
            if not chunk:
                break
            h.update(chunk)
    return h.hexdigest()


def vt_request(url: str, api_key: str, method: str = "GET", data: bytes | None = None, headers: dict[str, str] | None = None) -> tuple[int, dict]:
    req_headers = {"x-apikey": api_key, "Accept": "application/json"}
    if headers:
        req_headers.update(headers)
    for attempt in range(6):
        req = urllib.request.Request(url, data=data, headers=req_headers, method=method)
        try:
            with urllib.request.urlopen(req, timeout=180) as resp:
                raw = resp.read().decode("utf-8", errors="replace")
                return resp.status, json.loads(raw) if raw else {}
        except urllib.error.HTTPError as e:
            raw = e.read().decode("utf-8", errors="replace")
            if e.code == 429 or e.code >= 500:
                wait = 20 * (attempt + 1)
                print(f"VT HTTP {e.code} on {url}; waiting {wait}s...", file=sys.stderr)
                time.sleep(wait)
                continue
            try:
                body = json.loads(raw) if raw else {}
            except json.JSONDecodeError:
                body = {"error": raw}
            return e.code, body
        except urllib.error.URLError as e:
            wait = 10 * (attempt + 1)
            print(f"VT network error ({e}) on {url}; waiting {wait}s...", file=sys.stderr)
            time.sleep(wait)
    raise RuntimeError(f"VirusTotal request failed after retries: {url}")


def build_multipart_file(field_name: str, file_path: Path) -> tuple[bytes, str]:
    boundary = f"----LocalFlixVT{int(time.time() * 1000)}"
    header = (
        f"--{boundary}\r\n"
        f'Content-Disposition: form-data; name="{field_name}"; filename="{file_path.name}"\r\n'
        f"Content-Type: application/octet-stream\r\n\r\n"
    ).encode("utf-8")
    footer = f"\r\n--{boundary}--\r\n".encode("utf-8")
    body = header + file_path.read_bytes() + footer
    return body, f"multipart/form-data; boundary={boundary}"


def upload_to_vt(file_path: Path, api_key: str) -> str:
    size = file_path.stat().st_size
    if size > LARGE_THRESHOLD_BYTES:
        print(f"  {file_path.name} is {size / (1024 * 1024):.1f} MB (>30 MB); requesting upload_url...")
        status, resp = vt_request(f"{VT_BASE}/files/upload_url", api_key)
        if status != 200 or "data" not in resp:
            raise RuntimeError(f"Failed to get VT upload_url for {file_path.name}: {status} {resp}")
        upload_url = resp["data"]
    else:
        upload_url = f"{VT_BASE}/files"

    body, content_type = build_multipart_file("file", file_path)
    status, resp = vt_request(
        upload_url,
        api_key,
        method="POST",
        data=body,
        headers={"Content-Type": content_type},
    )
    if status not in (200, 201) or "data" not in resp:
        raise RuntimeError(f"Failed to upload {file_path.name} to VT: {status} {resp}")
    return resp["data"]["id"]


def poll_analysis(analysis_id: str, api_key: str, label: str) -> None:
    deadline = time.time() + 15 * 60
    while time.time() < deadline:
        status, resp = vt_request(f"{VT_BASE}/analyses/{analysis_id}", api_key)
        if status == 200:
            state = resp.get("data", {}).get("attributes", {}).get("status")
            print(f"  Analysis {label}: {state}")
            if state == "completed":
                return
        time.sleep(20)
    raise TimeoutError(f"Timed out waiting for VirusTotal analysis {analysis_id} ({label})")


def scan_file(file_path: Path, api_key: str) -> tuple[str, int, int]:
    digest = sha256_file(file_path)
    print(f"Scanning {file_path.name} (sha256={digest})...")
    status, resp = vt_request(f"{VT_BASE}/files/{digest}", api_key)
    if status == 404:
        analysis_id = upload_to_vt(file_path, api_key)
        poll_analysis(analysis_id, api_key, file_path.name)
        status, resp = vt_request(f"{VT_BASE}/files/{digest}", api_key)

    if status != 200:
        raise RuntimeError(f"Failed to fetch VT report for {file_path.name}: {status} {resp}")

    stats = resp.get("data", {}).get("attributes", {}).get("last_analysis_stats", {})
    malicious = int(stats.get("malicious", 0))
    suspicious = int(stats.get("suspicious", 0))
    undetected = int(stats.get("undetected", 0))
    harmless = int(stats.get("harmless", 0))
    detected = malicious + suspicious
    total = detected + undetected + harmless
    if total == 0:
        total = sum(int(v) for v in stats.values() if isinstance(v, (int, float)))
    print(f"  Result {file_path.name}: {detected}/{total} detected")
    return digest, detected, total


def make_badge_json(label: str, detected: int, total: int) -> dict:
    return {
        "schemaVersion": 1,
        "label": label,
        "message": f"{detected}/{total} clean",
        "color": "#0dac08" if detected == 0 else "#ff9800",
        "namedLogo": "virustotal",
        "logoColor": "white",
    }


def gh_api(repo: str, token: str, path: str, method: str = "GET", payload: dict | None = None) -> tuple[int, dict]:
    url = f"https://api.github.com/repos/{repo}{path}"
    data = json.dumps(payload).encode("utf-8") if payload is not None else None
    headers = {
        "Authorization": f"Bearer {token}",
        "Accept": "application/vnd.github+json",
        "X-GitHub-Api-Version": "2022-11-28",
        "Content-Type": "application/json",
    }
    req = urllib.request.Request(url, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            raw = resp.read().decode("utf-8", errors="replace")
            return resp.status, json.loads(raw) if raw else {}
    except urllib.error.HTTPError as e:
        raw = e.read().decode("utf-8", errors="replace")
        try:
            body = json.loads(raw) if raw else {}
        except json.JSONDecodeError:
            body = {"error": raw}
        return e.code, body


def push_badges_branch(repo: str, token: str, files: dict[str, dict], tag: str) -> None:
    """Atomically commits all badge JSONs to the dedicated `badges` branch via Git Data API."""
    tree_items = []
    for name, content_obj in files.items():
        text = json.dumps(content_obj, indent=2) + "\n"
        status, blob = gh_api(repo, token, "/git/blobs", "POST", {"content": text, "encoding": "utf-8"})
        if status not in (200, 201):
            raise RuntimeError(f"Failed to create blob for {name}: {status} {blob}")
        tree_items.append({"path": name, "mode": "100644", "type": "blob", "sha": blob["sha"]})

    ref_status, ref_data = gh_api(repo, token, "/git/ref/heads/badges")
    parents: list[str] = []
    base_tree: str | None = None
    if ref_status == 200:
        parent_sha = ref_data["object"]["sha"]
        parents = [parent_sha]
        _, commit_data = gh_api(repo, token, f"/git/commits/{parent_sha}")
        base_tree = commit_data.get("tree", {}).get("sha")

    tree_payload: dict = {"tree": tree_items}
    if base_tree:
        tree_payload["base_tree"] = base_tree
    t_status, tree_resp = gh_api(repo, token, "/git/trees", "POST", tree_payload)
    if t_status not in (200, 201):
        raise RuntimeError(f"Failed to create tree on badges branch: {t_status} {tree_resp}")

    c_status, commit_resp = gh_api(
        repo,
        token,
        "/git/commits",
        "POST",
        {
            "message": f"chore(badges): update VirusTotal badges for {tag}",
            "tree": tree_resp["sha"],
            "parents": parents,
        },
    )
    if c_status not in (200, 201):
        raise RuntimeError(f"Failed to create commit on badges branch: {c_status} {commit_resp}")

    new_sha = commit_resp["sha"]
    if ref_status == 200:
        u_status, u_resp = gh_api(repo, token, "/git/refs/heads/badges", "PATCH", {"sha": new_sha, "force": True})
        if u_status != 200:
            raise RuntimeError(f"Failed to update badges branch ref: {u_status} {u_resp}")
    else:
        u_status, u_resp = gh_api(repo, token, "/git/refs", "POST", {"ref": "refs/heads/badges", "sha": new_sha})
        if u_status not in (200, 201):
            raise RuntimeError(f"Failed to create badges branch ref: {u_status} {u_resp}")
    print(f"Published {len(files)} badge JSON files to {repo}@badges ({new_sha[:7]})")


def main() -> int:
    if len(sys.argv) != 4:
        print("Usage: vt_scan_and_badges.py <dist_dir> <notes_path> <tag>", file=sys.stderr)
        return 2

    dist_dir = Path(sys.argv[1])
    notes_path = Path(sys.argv[2])
    tag = sys.argv[3]

    vt_key = os.environ.get("VIRUSTOTAL_API_KEY", "").strip()
    gh_token = os.environ.get("GITHUB_TOKEN", "").strip()
    repo = os.environ.get("GITHUB_REPOSITORY", "").strip()
    if not vt_key or not gh_token or not repo:
        print("Missing VIRUSTOTAL_API_KEY, GITHUB_TOKEN, or GITHUB_REPOSITORY", file=sys.stderr)
        return 1

    results = []
    badge_files: dict[str, dict] = {}
    total_detected = 0
    total_engines = 0

    for idx, (filename, display_name, badge_name) in enumerate(ARTIFACTS):
        file_path = dist_dir / filename
        if not file_path.is_file():
            print(f"Skipping missing artifact: {file_path}", file=sys.stderr)
            continue

        # Stay comfortably within VirusTotal public API rate limits (4 req/min)
        if idx > 0:
            time.sleep(16)

        digest, detected, engines = scan_file(file_path, vt_key)
        checksum_path = dist_dir / f"{filename}.sha256"
        checksum_path.write_text(f"{digest}  {filename}\n", encoding="utf-8")

        total_detected += detected
        total_engines += engines
        badge_files[badge_name] = make_badge_json(display_name, detected, engines)
        results.append((filename, display_name, badge_name, digest, detected, engines))

    badge_files["virustotal.json"] = make_badge_json("VirusTotal", total_detected, total_engines)
    push_badges_branch(repo, gh_token, badge_files, tag)

    owner = repo.split("/")[0]
    overall_badge_url = (
        f"https://img.shields.io/endpoint?url="
        f"https://raw.githubusercontent.com/{repo}/badges/virustotal.json"
    )

    sec_lines = [
        "",
        "## Security & Verification",
        "",
        f"[![VirusTotal]({overall_badge_url})](https://github.com/{repo}/releases/tag/{tag}#security--verification)",
        "",
        f"All release files have downloadable `.sha256` checksums and GitHub build provenance attestations (`gh attestation verify <file> --owner {owner}`).",
        "",
        "| File | VirusTotal | Report | SHA-256 |",
        "|---|---|---|---|",
    ]
    for filename, display_name, badge_name, digest, detected, engines in results:
        vt_url = f"https://www.virustotal.com/gui/file/{digest}"
        file_badge = (
            f"https://img.shields.io/endpoint?url="
            f"https://raw.githubusercontent.com/{repo}/badges/{badge_name}"
        )
        sec_lines.append(
            f"| `{filename}` ({display_name}) | [![{display_name}]({file_badge})]({vt_url}) | "
            f"[{detected}/{engines} clean]({vt_url}) | `{digest}` |"
        )

    existing = notes_path.read_text(encoding="utf-8") if notes_path.is_file() else ""
    notes_path.write_text(existing.rstrip() + "\n" + "\n".join(sec_lines) + "\n", encoding="utf-8")
    print("Updated release notes with Security & Verification section.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
