"""Refresh a single directory keyword per invocation, using the normal API key."""
import http.client
import json
from itertools import zip_longest
import os
import sys
import time
from pathlib import Path
from urllib.parse import urlencode

REGION_TTL = 24 * 3600
LOCAL_INTERVAL = 6 * 3600


def regions(path):
    groups = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        if not line.strip():
            continue
        code, *names = line.split()
        if not names or len(code) != 2 or not code.isdecimal() or code in groups:
            raise ValueError("invalid directory region")
        groups[code] = list(dict.fromkeys(names))
    return groups


def preference(credential, source, now):
    try:
        age = now - source.stat().st_mtime
        value = credential.read_bytes().decode("ascii")
    except (OSError, UnicodeError):
        return None
    return value if 0 <= age < REGION_TTL and value != "00" else None


def choose(groups, code, state, now):
    if code not in groups:
        code = None
    if state.get("region") != code:
        state.update(region=code, local=0, next_local=0)
    words = list(dict.fromkeys(w for row in zip_longest(*groups.values()) for w in row if w))
    if code and now >= state.get("next_local", 0):
        local = groups[code]
        i = state.get("local", 0) % len(local)
        # Keep at least two national turns between priority requests.
        return local[i], dict(local=(i + 1) % len(local),
                              next_local=now + max(17 * 60, LOCAL_INTERVAL // len(local)))
    i = state.get("index", 0) % len(words)
    for _ in words:
        if not code or words[i] not in groups[code]:
            break
        i = (i + 1) % len(words)
    return words[i], dict(index=(i + 1) % len(words))


def query(term, key):
    port = int(os.getenv("STATION_API_PORT", "8080"))
    conn = http.client.HTTPConnection("127.0.0.1", port, timeout=12)
    try:
        path = "/api/v1/stations/search?" + urlencode({"name": term})
        conn.request("GET", path, headers={"Authorization": "Bearer " + key})
        response = conn.getresponse()
        if response.status != 200:
            raise RuntimeError("station search failed")
        data = json.loads(response.read(1048576))
        if data.get("source") not in ("remote", "merged") or not isinstance(data.get("stations"), list):
            raise RuntimeError("upstream unavailable")
        return len({s["station_id"] for s in data["stations"]})
    finally:
        conn.close()


def main():
    credentials = Path(os.environ["CREDENTIALS_DIRECTORY"])
    path = Path(os.environ["STATE_DIRECTORY"]) / "cursor.json"
    state = json.loads(path.read_text()) if path.exists() else {}
    now = int(time.time())
    if now < state.get("resume", 0):
        return 0
    groups = regions(Path(__file__).with_name("regions.txt"))
    source = Path(os.environ.get("STATION_REGION_FILE", "/run/niops-edge/region/current"))
    region = preference(credentials / "region", source, time.time())
    word, advance = choose(groups, region, state, now)
    key = (credentials / "query").read_text().strip()
    if not key:
        raise ValueError("missing station API key")
    try:
        count = query(word, key)
    except (OSError, http.client.HTTPException, RuntimeError, ValueError, KeyError, TypeError) as exc:
        failed = state.get("failed", 0) + 1
        if failed % 3 == 0:
            state.update(advance)
        state.update(failed=failed, resume=now + min(21600, 600 * 2 ** min(failed - 1, 6)))
        print("directory deferred", type(exc).__name__, failed)
    else:
        state.update(advance)
        state.update(failed=0, resume=0)
        print("directory updated, matches=%d" % count)
    pending = path.with_suffix(".new")
    pending.write_text(json.dumps(state))
    os.replace(pending, path)
    return int(bool(state["failed"]))


if __name__ == "__main__":
    sys.exit(main())
