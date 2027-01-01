"""Publishes Oscar AI Keyboard on Google Play, for .github/workflows/oscar-release.yml.

  python -I scripts/oscar_play.py next-version-code
      One more than the highest version code Play has seen on any track.
  python -I scripts/oscar_play.py check-notes
      Fails if store/release-notes.txt is not fit for the people who use the keyboard.
  python -I scripts/oscar_play.py upload app.aab --track internal [--track production]
      Uploads the bundle once, and makes it the live version of these tracks. Production waits for Google's review.

The key of the service account comes from the environment variable PLAY_SERVICE_ACCOUNT. In Play Console, the account
needs "Release apps to testing tracks" and "Release to production" for this app.
"""
import argparse
import json
import os
import re
import sys

from google.auth.transport.requests import AuthorizedSession
from google.oauth2 import service_account

PACKAGE = "com.oscar.aikeyboard"
API = f"https://androidpublisher.googleapis.com/androidpublisher/v3/applications/{PACKAGE}"
UPLOAD = f"https://androidpublisher.googleapis.com/upload/androidpublisher/v3/applications/{PACKAGE}"
MAX_NOTES = 500  # Play's limit per language
NOTES_FILE = "store/release-notes.txt"
TECHNICAL = re.compile(
    r"claude|anthropic|openai|gpt|co-?authored|commit|github|workflow|pipeline|\bci\b|gradle|kotlin|refactor|\bbump|"
    r"version ?code|internal test|service account|\bapi\b|\bsdk\b|\btests?\b|\bbuild\b|upstream|\bmerge|\.kt\b|\.py\b", re.I)


def session():
    raw = os.environ.get("PLAY_SERVICE_ACCOUNT", "").strip()
    if not raw:
        sys.exit("PLAY_SERVICE_ACCOUNT is not set.")
    creds = service_account.Credentials.from_service_account_info(
        json.loads(raw), scopes=["https://www.googleapis.com/auth/androidpublisher"])
    return AuthorizedSession(creds)


def ok(r):
    if r.status_code >= 300:
        sys.exit(f"Play API {r.request.method} {r.url.split('?')[0]} failed: {r.status_code} {r.text[:800]}")
    return r.json() if r.content else {}


def next_version_code(s):
    edit = ok(s.post(f"{API}/edits"))["id"]
    try:
        tracks = ok(s.get(f"{API}/edits/{edit}/tracks")).get("tracks", [])
        bundles = ok(s.get(f"{API}/edits/{edit}/bundles")).get("bundles", [])
    finally:
        s.delete(f"{API}/edits/{edit}")
    codes = [int(c) for t in tracks for r in t.get("releases", []) for c in r.get("versionCodes", [])]
    codes += [int(b["versionCode"]) for b in bundles]
    return max(codes, default=0) + 1


def read_notes():
    """What's new, written by a person for the people who use the keyboard. Lines with # are left out."""
    with open(NOTES_FILE, encoding="utf-8") as f:
        text = "\n".join(l for l in f.read().splitlines() if not l.lstrip().startswith("#")).strip()
    if not text:
        sys.exit(f"::error::{NOTES_FILE} is empty.")
    if len(text) > MAX_NOTES:
        sys.exit(f"::error::{NOTES_FILE} has {len(text)} characters; Play allows {MAX_NOTES}.")
    if word := TECHNICAL.search(text):
        sys.exit(f"::error::{NOTES_FILE} says \"{word.group(0)}\". Write only what people who use the keyboard notice.")
    return text


def upload(s, aab, tracks, name):
    notes = read_notes()
    edit = ok(s.post(f"{API}/edits"))["id"]
    with open(aab, "rb") as f:
        bundle = ok(s.post(f"{UPLOAD}/edits/{edit}/bundles?uploadType=media", data=f,
                           headers={"Content-Type": "application/octet-stream"}, timeout=600))
    code = str(bundle["versionCode"])
    release = {"versionCodes": [code], "status": "completed", "name": name or code,
               "releaseNotes": [{"language": "en-IN", "text": notes}]}
    for track in tracks:
        r = s.put(f"{API}/edits/{edit}/tracks/{track}", json={"track": track, "releases": [release]})
        ok(r)
    ok(s.post(f"{API}/edits/{edit}:commit"))
    print(f"Released version code {code} to {', '.join(tracks)}.")


def main():
    p = argparse.ArgumentParser()
    sub = p.add_subparsers(dest="cmd", required=True)
    sub.add_parser("next-version-code")
    sub.add_parser("check-notes")
    u = sub.add_parser("upload")
    u.add_argument("aab")
    u.add_argument("--track", action="append", dest="tracks", help="Repeat for several tracks (default: internal)")
    u.add_argument("--name", default="")
    a = p.parse_args()
    if a.cmd == "check-notes":
        print(read_notes())
    elif a.cmd == "next-version-code":
        print(next_version_code(session()))
    else:
        upload(session(), a.aab, a.tracks or ["internal"], a.name)


if __name__ == "__main__":
    main()
