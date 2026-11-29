#!/usr/bin/env python3
"""
Fills the Image Server with test images (macOS only: uses `sips`).

Sources (nothing is downloaded):
  - the macOS wallpapers in /System/Library/Desktop Pictures
  - the images in this project's images/ folder

Each source is cropped to different aspect ratios
(portrait, landscape, panorama, narrow, square), so the masonry layout
can be tested properly. Everything gets the tag "testdata", and most images are
linked to one or more test characters that this script creates.

Adding and removing requires the administrator account (HTTP Basic auth). The password
is taken from the environment variable APP_ADMIN_PASSWORD, otherwise the script asks for it.

Usage:
  python3 scripts/seed_test_images.py                 # add (server on :8080)
  python3 scripts/seed_test_images.py --remove        # delete everything tagged "testdata" and the test characters
  python3 scripts/seed_test_images.py --api http://localhost:9090
  APP_ADMIN_PASSWORD='...' python3 scripts/seed_test_images.py --user admin

Running it again is safe: identical files are recognised by the server (409) and skipped.
"""
from __future__ import annotations

import argparse
import base64
import getpass
import os
import json
import random
import shutil
import subprocess
import sys
import tempfile
import urllib.error
import urllib.parse
import urllib.request
import uuid
from pathlib import Path

TAG = "testdata"
PROJECT_ROOT = Path(__file__).resolve().parent.parent
MAC_WALLPAPERS = Path("/System/Library/Desktop Pictures")
# Description of the characters this script creates; --remove uses it to find them.
CHARACTER_DESCRIPTION = "Created for test data"

# Test characters: name -> aliases
CHARACTERS = {
    "Luna": ["Moon Girl", "Lulu"],
    "Orion": ["The Hunter"],
    "Nova": [],
    "Sol": ["Sunny"],
    "Iris": ["Rainbow"],
}

# (name, width ratio, height ratio, alignment) - None = original aspect ratio
VARIANTS = [
    ("original", None, None, "center"),
    ("portrait", 2, 3, "start"),
    ("landscape", 3, 2, "center"),
    ("panorama", 21, 9, "end"),
    ("narrow", 9, 16, "end"),
    ("square", 1, 1, "start"),
]

ARTISTS = ["Apple", "Anna de Vries", "Lars Jansen", "Mila Bakker", "Sem Visser", None]
COLORS = ["blue", "pink", "purple", "yellow", "orange", "green", "silver", "sky"]
DESCRIPTIONS = [
    "Test image for the masonry layout.",
    "Crop of a wallpaper, for testing different aspect ratios.",
    None,
    "Added automatically by scripts/seed_test_images.py.",
]


# ---------- HTTP ----------

class Api:
    def __init__(self, base: str, user: str, password: str):
        self.base = base.rstrip("/")
        token = base64.b64encode(f"{user}:{password}".encode()).decode()
        self.auth = f"Basic {token}"

    def request(self, method: str, path: str, body: bytes | None = None,
                content_type: str | None = None) -> tuple[int, dict | list | None]:
        req = urllib.request.Request(self.base + path, data=body, method=method)
        req.add_header("Authorization", self.auth)  # Basic auth: no CSRF token needed
        if content_type:
            req.add_header("Content-Type", content_type)
        try:
            with urllib.request.urlopen(req, timeout=60) as res:
                raw = res.read()
                return res.status, json.loads(raw) if raw else None
        except urllib.error.HTTPError as e:
            raw = e.read()
            try:
                return e.code, json.loads(raw) if raw else None
            except json.JSONDecodeError:
                return e.code, None

    def get(self, path: str, **query):
        qs = urllib.parse.urlencode({k: v for k, v in query.items() if v is not None}, doseq=True)
        return self.request("GET", f"{path}?{qs}" if qs else path)

    def post_json(self, path: str, data: dict):
        return self.request("POST", path, json.dumps(data).encode(), "application/json")

    def upload(self, file: Path, fields: dict[str, str | list[str]]):
        boundary = uuid.uuid4().hex
        parts: list[bytes] = []
        for name, value in fields.items():
            for v in value if isinstance(value, list) else [value]:
                parts.append(
                    f'--{boundary}\r\nContent-Disposition: form-data; name="{name}"\r\n\r\n{v}\r\n'.encode()
                )
        parts.append(
            f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="{file.name}"\r\n'
            f"Content-Type: application/octet-stream\r\n\r\n".encode()
        )
        parts.append(file.read_bytes())
        parts.append(f"\r\n--{boundary}--\r\n".encode())
        return self.request("POST", "/api/images", b"".join(parts), f"multipart/form-data; boundary={boundary}")


# ---------- creating images ----------

def sips(*args: str) -> str:
    return subprocess.run(["sips", *args], check=True, capture_output=True, text=True).stdout


def size_of(path: Path) -> tuple[int, int]:
    out = sips("-g", "pixelWidth", "-g", "pixelHeight", str(path))
    values = [int(line.split(":")[1]) for line in out.splitlines() if "pixel" in line]
    return values[0], values[1]


def make_variant(src: Path, out: Path, ratio_w: int | None, ratio_h: int | None, align: str) -> bool:
    """Scales to max 2400px and crops to the requested aspect ratio if needed."""
    sips("-s", "format", "jpeg", "-s", "formatOptions", "85", "-Z", "2400", str(src), "--out", str(out))
    if ratio_w is None or ratio_h is None:
        return True
    w, h = size_of(out)
    target_w, target_h = w, round(w * ratio_h / ratio_w)
    if target_h > h:
        target_w, target_h = round(h * ratio_w / ratio_h), h
    if target_w < 300 or target_h < 300:
        return False
    if (target_w, target_h) == (w, h):
        return True
    offset = {"start": 0.0, "center": 0.5, "end": 1.0}[align]
    off_x = round((w - target_w) * offset)
    off_y = round((h - target_h) * offset)
    sips("-c", str(target_h), str(target_w), "--cropOffset", str(off_y), str(off_x), str(out))
    return True


def sources() -> list[tuple[Path, str, bool]]:
    """(file, title, is_wallpaper)"""
    found: list[tuple[Path, str, bool]] = []
    if MAC_WALLPAPERS.exists():
        for f in sorted(MAC_WALLPAPERS.rglob("*.heic")):
            if ".thumbnails" in f.parts or f.stat().st_size < 150_000:
                continue
            found.append((f, f.stem, True))
    images_dir = PROJECT_ROOT / "images"
    if images_dir.exists():
        for i, f in enumerate(sorted(images_dir.glob("*.png")), start=1):
            found.append((f, f"Test image {i}", False))
    return found


# ---------- characters ----------

def character_id(api: Api, name: str, aliases: list[str]) -> str:
    """The id of the character with this name; created (as test data) if it does not exist yet."""
    status, page = api.get("/api/characters", search=name, size=100)
    if status == 200 and isinstance(page, dict):
        for c in page["content"]:
            if c["name"].lower() == name.lower():
                return c["id"]
    status, created = api.post_json("/api/characters",
                                    {"name": name, "description": CHARACTER_DESCRIPTION, "aliases": aliases})
    if status != 201 or not isinstance(created, dict):
        sys.exit(f"Could not create character '{name}': {status} {created}")
    return created["id"]


def test_characters(api: Api) -> list[dict]:
    """All characters created by this script (recognised by their description)."""
    found: list[dict] = []
    page_number = 0
    while True:
        status, page = api.get("/api/characters", size=100, page=page_number)
        if status != 200 or not isinstance(page, dict):
            break
        found += [c for c in page["content"] if c.get("description") == CHARACTER_DESCRIPTION]
        if page["last"]:
            break
        page_number += 1
    return found


# ---------- actions ----------

def seed(api: Api) -> None:
    random.seed(42)  # same distribution of artists/tags/favorites on every run
    srcs = sources()
    if not srcs:
        sys.exit("No source images found.")
    characters = [character_id(api, name, aliases) for name, aliases in CHARACTERS.items()]

    added = skipped = failed = 0
    tmp = Path(tempfile.mkdtemp(prefix="image-seed-"))
    try:
        for src, title, is_wallpaper in srcs:
            variants = VARIANTS if is_wallpaper else VARIANTS[1:]  # originals from images/ often already exist
            for variant, rw, rh, align in variants:
                out = tmp / f"{uuid.uuid4().hex}.jpg"
                try:
                    if not make_variant(src, out, rw, rh, align):
                        continue
                except subprocess.CalledProcessError as e:
                    print(f"  ! {title} ({variant}): sips failed: {e.stderr.strip()}")
                    failed += 1
                    continue

                lower = title.lower()
                tags = [TAG, variant]
                tags += [color for color in COLORS if color in lower]
                if is_wallpaper:
                    landscape = any(w in lower for w in ("sonoma", "horizon", "big sur", "catalina"))
                    tags.append("landscape" if landscape else "abstract")
                else:
                    tags.append("screen")
                # 0 to 3 random characters (about a quarter of the images has none)
                shown = random.sample(characters, k=random.choice([0, 1, 1, 2, 3]))

                fields: dict[str, str | list[str]] = {
                    "name": f"{title} ({variant})",
                    "tags": tags,
                }
                artist = random.choice(ARTISTS)
                if artist:
                    fields["artist"] = artist
                description = random.choice(DESCRIPTIONS)
                if description:
                    fields["description"] = description
                if shown:
                    fields["characterIds"] = shown

                status, body = api.upload(out, fields)
                out.unlink(missing_ok=True)
                if status == 201 and isinstance(body, dict):
                    added += 1
                    if random.random() < 0.15:
                        api.request("PUT", f"/api/images/{body['id']}/favorite")
                    print(f"  + {fields['name']}")
                elif status == 409:
                    skipped += 1
                else:
                    failed += 1
                    detail = body.get("detail") if isinstance(body, dict) else body
                    print(f"  ! {fields['name']}: {status} {detail}")
    finally:
        shutil.rmtree(tmp, ignore_errors=True)

    print(f"\nDone: {added} added, {skipped} skipped (already existed), {failed} failed.")
    print("Remove them with: python3 scripts/seed_test_images.py --remove")


def remove(api: Api) -> None:
    removed = 0
    while True:
        status, page = api.get("/api/images", tags=TAG, size=100)
        if status != 200 or not isinstance(page, dict) or not page["content"]:
            break
        for image in page["content"]:
            s, _ = api.request("DELETE", f"/api/images/{image['id']}")
            if s == 204:
                removed += 1
            else:
                sys.exit(f"Deleting {image['id']} failed: {s}")
    # Only the characters this script created; deleting a character never deletes images
    characters_removed = 0
    for c in test_characters(api):
        s, _ = api.request("DELETE", f"/api/characters/{c['id']}")
        if s == 204:
            characters_removed += 1
            print(f"  - character {c['name']}")
        else:
            print(f"  ! deleting character {c['name']} failed: {s}")
    print(f"Done: {removed} test images and {characters_removed} test characters deleted.")


def main() -> None:
    parser = argparse.ArgumentParser(description="Add or remove test images.")
    parser.add_argument("--api", default="http://localhost:8080", help="server address")
    parser.add_argument("--remove", action="store_true", help='delete everything tagged "testdata" and the test characters')
    parser.add_argument("--user", default=os.environ.get("APP_ADMIN_USERNAME", "admin"),
                        help="administrator username (default: admin)")
    args = parser.parse_args()

    if shutil.which("sips") is None and not args.remove:
        sys.exit("This script uses 'sips' and therefore only works on macOS.")
    password = os.environ.get("APP_ADMIN_PASSWORD") or getpass.getpass(f"Password for '{args.user}': ")
    api = Api(args.api, args.user, password)
    try:
        status, me = api.get("/api/auth/me")
    except urllib.error.URLError:
        sys.exit(f"Server not reachable at {args.api}. Is the server running?")
    if status == 401:
        sys.exit(f"Login failed for '{args.user}': wrong username or password.")
    if status != 200:
        sys.exit(f"Server not reachable at {args.api} (status {status}). Is the server running?")
    if not (isinstance(me, dict) and me.get("admin")):
        sys.exit(f"'{args.user}' is not an administrator.")

    remove(api) if args.remove else seed(api)


if __name__ == "__main__":
    main()
