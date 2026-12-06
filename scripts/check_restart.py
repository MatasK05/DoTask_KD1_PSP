"""Vienu žetonu perskaičiuoja demonstracinį grafiką ir perskaito jį perkrovus API."""
import json
import os
from pathlib import Path
import subprocess
import time
from urllib.error import URLError
from urllib.request import Request, urlopen

root = Path(__file__).resolve().parents[1]
env = dict(line.split("=", 1) for line in (root / ".env").read_text(encoding="utf-8-sig").splitlines() if "=" in line)
base = "http://127.0.0.1:" + os.getenv("API_PORT", env.get("API_PORT", "8080"))

def api(path, body=None, token=None):
    headers = {"Content-Type": "application/json", "X-Workspace": "fakultetas"}
    if token:
        headers["Authorization"] = "Bearer " + token
    data = None if body is None else json.dumps(body).encode()
    with urlopen(Request(base + "/api/" + path, data, headers), timeout=5) as response:
        return json.load(response)

token = api("auth/login", {"username": "fakultetas", "password": env["DEMO_PASSWORD"]})["token"]
before = api("plan", {"planningStart": "2026-10-05T18:00", "horizonDays": 3}, token)
subprocess.run(["docker", "compose", "restart", "api"], cwd=root, check=True)
for attempt in range(60):
    try:
        after = api("schedule", token=token)
        break
    except (OSError, URLError) as error:
        if attempt == 59 or getattr(error, "code", 503) in (401, 403):
            raise
        time.sleep(1)
if before != after:
    raise RuntimeError("Perkrauto API atsakymas skiriasi.")
print(f"Tas pats JWT, HTTP 200, sutampa visas grafikas ({len(after['sessions'])} sesijos).")
