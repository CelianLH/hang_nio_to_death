"""Refresh a single search term using the backend's authenticated loopback API."""

import http.client
import json
import os
import sys
import time
from pathlib import Path
from urllib.parse import urlencode


def query(term, key):
    port = int(os.environ.get("STATION_BACKEND_PORT", "8080"))
    conn = http.client.HTTPConnection("127.0.0.1", port, timeout=12)
    try:
        path = "/api/v1/stations/search?" + urlencode({"name": term})
        conn.request("GET", path, headers={"Authorization": "Bearer " + key})
        response = conn.getresponse()
        if response.status != 200:
            raise RuntimeError("backend unavailable")
        data = json.loads(response.read(1048576))
        if data.get("source") not in ("remote", "merged"):
            raise RuntimeError("upstream unavailable")
        return len({s["station_id"] for s in data["stations"]})
    finally:
        conn.close()


def main():
    root = Path(__file__).resolve().parent
    key = (Path(os.environ["CREDENTIALS_DIRECTORY"]) / "query").read_text().strip()
    path = Path(os.environ["STATE_DIRECTORY"]) / "cursor.json"
    terms = Path(os.environ.get("STATION_KEYWORDS", root / "keywords.txt"))
    words = list(dict.fromkeys(terms.read_text(encoding="utf-8").split()))
    if not words or not key:
        sys.exit("Configure a query credential and at least one keyword.")
    state = json.loads(path.read_text()) if path.exists() else {}
    if time.time() < state.get("resume", 0):
        return
    index = state.get("index", 0) % len(words)
    failed = state.get("failed", 0)
    try:
        count = query(words[index], key)
    except (OSError, http.client.HTTPException, RuntimeError, ValueError, KeyError, TypeError) as exc:
        failed += 1
        if failed % 3 == 0:
            index = (index + 1) % len(words)
        delay = min(21600, 600 * 2 ** min(failed - 1, 6))
        state = dict(index=index, failed=failed, resume=int(time.time()) + delay)
        print("deferred", type(exc).__name__, failed)
    else:
        state = dict(index=(index + 1) % len(words), failed=0, resume=0)
        print("directory %d/%d matches=%d" % (index + 1, len(words), count))
    pending = path.with_suffix(".new")
    pending.write_text(json.dumps(state))
    os.replace(pending, path)
    if state["failed"]:
        sys.exit(1)


if __name__ == "__main__":
    main()
