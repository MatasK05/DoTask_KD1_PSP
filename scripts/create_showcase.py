"""Vietiniame DoTask serveryje paruošia demonstracinę paskyrą test."""
import json
import os
from getpass import getpass
from urllib.error import HTTPError
from urllib.request import Request, urlopen


TASKS = (
    ("Paruošti gynimo skaidres", "2026-10-06T21:30", "HIGH", 90, False),
    ("Patikrinti Android demonstraciją", "2026-10-07T21:30", "MEDIUM", 60, False),
    ("Peržiūrėti reikalavimus", "2026-10-05T21:30", "LOW", 0, True),
    ("Suderinti komandos darbų planą", "2026-12-09T13:00", "HIGH", 45, False),
    ("Nubraižyti užduoties kūrimo sekų diagramą", "2026-12-09T19:00", "MEDIUM", 60, False),
    ("Išbandyti narių redagavimo teises", "2026-12-10T17:00", "HIGH", 90, False),
    ("Patikrinti grafiko atnaujinimą telefone", "2026-12-11T15:00", "MEDIUM", 75, False),
    ("Palyginti planavimo strategijų rezultatus", "2026-12-14T12:00", "MEDIUM", 60, False),
    ("Atnaujinti naudotojo instrukcijos pavyzdžius", "2026-12-15T16:00", "LOW", 45, False),
    ("Surengti bandomąjį projekto gynimą", "2026-12-16T15:00", "HIGH", 90, False),
)

AVAILABILITY = (
    ("2026-10-05T18:00", "2026-10-05T20:00"),
    ("2026-10-06T18:00", "2026-10-06T20:00"),
    ("2026-12-09T09:00", "2026-12-09T11:00"),
    ("2026-12-10T13:30", "2026-12-10T15:00"),
    ("2026-12-11T09:15", "2026-12-11T10:30"),
    ("2026-12-14T10:00", "2026-12-14T11:00"),
    ("2026-12-15T14:00", "2026-12-15T14:45"),
    ("2026-12-16T09:30", "2026-12-16T11:00"),
    ("2026-12-17T10:00", "2026-12-17T11:00"),
)

PLAN = {"planningStart": "2026-12-09T09:00", "horizonDays": 10}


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
    for title, deadline, priority, minutes, done in TASKS:
        request("POST", "/tasks", {"title": title, "deadline": deadline,
                "priority": priority, "remainingMinutes": minutes, "done": done})
    for start, end in AVAILABILITY:
        request("POST", "/availability", {"start": start, "end": end})
    schedule = request("POST", "/plan", PLAN)
    print(f"Paruošta {len(TASKS)} užduočių, {len(AVAILABILITY)} laisvo laiko intervalai ir {len(schedule['sessions'])} darbo sesijos.")


if __name__ == "__main__":
    main()
