"""Vietiniame DoTask serveryje paruošia demonstracinę paskyrą test."""
import json
import os
from getpass import getpass
from urllib.error import HTTPError
from urllib.request import Request, urlopen


def main():
    base = f"http://127.0.0.1:{os.getenv('API_PORT', '8080')}/api"
    headers = {"Content-Type": "application/json"}

    def request(method, path, body=None):
        data = json.dumps(body).encode() if body is not None else None
        with urlopen(Request(base + path, data, headers, method=method), timeout=15) as response:
            result = response.read()
            return json.loads(result) if result else None

    credentials = {"username": "test", "password": getpass("Paskyros test slaptažodis: ")}
    try:
        request("POST", "/auth/register", credentials)
    except HTTPError as error:
        if error.code == 409:
            print("Paskyra test jau yra. Esami duomenys išsaugoti.")
            return
        raise

    headers["Authorization"] = "Bearer " + request("POST", "/auth/login", credentials)["token"]
    headers["X-Workspace"] = request("PUT", "/workspaces/personal")["key"]
    for title, day, priority, minutes, done in [
        ("Paruošti gynimo skaidres", "06", "HIGH", 90, False),
        ("Patikrinti Android demonstraciją", "07", "MEDIUM", 60, False),
        ("Peržiūrėti reikalavimus", "05", "LOW", 0, True),
    ]:
        request("POST", "/tasks", {"title": title, "deadline": f"2026-10-{day}T21:30",
                "priority": priority, "remainingMinutes": minutes, "done": done})
    for day in ("05", "06"):
        request("POST", "/availability", {"start": f"2026-10-{day}T18:00", "end": f"2026-10-{day}T20:00"})
    schedule = request("POST", "/plan", {"planningStart": "2026-10-05T18:00", "horizonDays": 3})
    print(f"Paruošta paskyra test. Užduotys: 3. Laisvo laiko intervalai: 2. Sesijos: {len(schedule['sessions'])}.")


if __name__ == "__main__":
    main()
