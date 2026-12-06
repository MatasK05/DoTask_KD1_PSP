"""Penkių naudotojų HTTP bandymas atskirame vietiniame Compose projekte."""
import argparse
import csv
import hashlib
import hmac
import json
import math
import os
from pathlib import Path
import shutil
import statistics
import subprocess
import tempfile
import time
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen

ROOT = Path(__file__).resolve().parents[1]
DATA = ROOT / "PsipND3/target/measurements"
PORT = 18085
PROJECT = "dotask-bench"
NAMES = [f"matavimas-{i}" for i in range(1, 6)]


def compose(*args, sql=None):
    env = dict(os.environ, DB_NAME="dotask_bench", DB_USER="dotask", API_PORT=str(PORT), DOTASK_TASK_ORDER="deadline")
    return subprocess.run(["docker", "compose", "-p", PROJECT, *args], cwd=ROOT, env=env,
                          input=sql, text=True, encoding="utf-8", check=True, stdout=subprocess.PIPE if sql else None)


def database(sql):
    return compose("exec", "-T", "db", "psql", "-XAtq", "-v", "ON_ERROR_STOP=1",
                   "-U", "dotask", "-d", "dotask_bench", sql=sql).stdout.strip()


def register_or_login(action, name, password):
    payload = json.dumps({"username": name, "password": password}).encode()
    req = Request(f"http://127.0.0.1:{PORT}/api/auth/{action}", payload, {"Content-Type": "application/json"})
    try:
        with urlopen(req, timeout=10) as response:
            return json.loads(response.read() or b"null")
    except HTTPError as error:
        if action != "register" or error.code != 409:
            raise


def prepare_data():
    tasks = (DATA / "tasks.csv").read_text().strip()
    intervals = (DATA / "availability.csv").read_text().strip()
    names = ",".join(f"'{name}'" for name in NAMES)
    database(f"""BEGIN;
CREATE TEMP TABLE people AS SELECT id FROM app_account WHERE username IN ({names});
INSERT INTO workspace VALUES (90,'matavimas','Spartumo bandymas',120,15,180) ON CONFLICT DO NOTHING;
DO $$ BEGIN
 IF current_database() <> 'dotask_bench' OR (SELECT COUNT(*) FROM people) <> 5
    OR NOT EXISTS (SELECT 1 FROM workspace WHERE id=90 AND workspace_key='matavimas')
 THEN RAISE EXCEPTION 'Netinkama matavimo aplinka'; END IF;
END $$;
INSERT INTO demo_context(tenant_id,user_id,name) SELECT 90,id,'Spartumo bandymas' FROM people ON CONFLICT DO NOTHING;
INSERT INTO workspace_member SELECT 90,id,'MEMBER' FROM people ON CONFLICT DO NOTHING;
DELETE FROM task WHERE tenant_id=90 AND owner_user_id IN (SELECT id FROM people);
DELETE FROM availability WHERE tenant_id=90 AND owner_user_id IN (SELECT id FROM people);
CREATE TEMP TABLE inputs(seq integer,deadline timestamptz,priority text,minutes integer);
COPY inputs FROM STDIN WITH (FORMAT csv);
{tasks}
\\.
CREATE TEMP TABLE windows(seq integer,beg timestamptz,fin timestamptz);
COPY windows FROM STDIN WITH (FORMAT csv);
{intervals}
\\.
INSERT INTO task(id,tenant_id,owner_user_id,title,deadline,priority,remaining_minutes,done)
 SELECT p.id*10000+i.seq,90,p.id,'Darbas '||i.seq,i.deadline,i.priority,i.minutes,false FROM inputs i CROSS JOIN people p;
INSERT INTO availability(id,tenant_id,owner_user_id,starts_at,ends_at)
 SELECT p.id*10000+w.seq,90,p.id,w.beg,w.fin FROM windows w CROSS JOIN people p;
COMMIT;""")
    return [int(database(f"SELECT id FROM app_account WHERE username='{name}';")) for name in NAMES]


def summarize(result):
    with result.open(encoding="utf-8-sig", newline="") as stream:
        samples = list(csv.DictReader(stream))
    durations = sorted(int(row["elapsed"]) for row in samples)
    failed = sum(row["success"].lower() != "true" for row in samples)
    missing = max(0, 100 - len(samples))
    if not durations:
        raise RuntimeError("Negauta nė vieno HTTP matavimo.")
    p95 = durations[math.ceil(0.95 * len(durations)) - 1]
    print(f"HTTP {len(samples)}/100, mediana {statistics.median(durations)} ms, p95 {p95} ms, "
          f"klaidos {failed}, trūksta {missing}.")
    if len(samples) != 100 or failed or p95 > 1500:
        raise SystemExit(1)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--jmeter", default="jmeter.bat")
    parser.add_argument("--out", type=Path, default=DATA / "api.jtl")
    args = parser.parse_args()
    executable = shutil.which(args.jmeter)
    if executable is None:
        parser.error("JMeter nerastas. Parametrui --jmeter perduokite kelią iki jmeter.bat.")
    expected = (DATA / "expected.sha256").read_text().strip()
    config = dict(line.split("=", 1) for line in (ROOT / ".env").read_text(encoding="utf-8-sig").splitlines() if "=" in line)
    key = config["JWT_SECRET"].encode()
    compose("up", "--build", "-d", "api")
    for attempt in range(60):
        try:
            with urlopen(f"http://127.0.0.1:{PORT}/", timeout=2):
                break
        except (URLError, OSError):
            if attempt == 59:
                raise
            time.sleep(1)
    tokens = []
    for name in NAMES:
        password = hmac.new(key, name.encode(), hashlib.sha256).hexdigest()
        register_or_login("register", name, password)
        tokens.append(register_or_login("login", name, password)["token"])
    ids = prepare_data()
    args.out.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as temp:
        path = Path(temp)
        props = [f"expected={expected}", f"api.port={PORT}"]
        for index, token in enumerate(tokens):
            props.extend([f"token.{index}={token}", f"base.{index}={ids[index]*10000}"])
        (path / "accounts.properties").write_text("\n".join(props), encoding="ascii")
        subprocess.run([executable, "-n", "-t", str(ROOT / "performance/plan.jmx"),
                        "-q", str(path / "accounts.properties"), "-l", str(path / "api.jtl"),
                        "-j", str(path / "jmeter.log")], check=True)
        shutil.copyfile(path / "api.jtl", args.out)
    summarize(args.out)


if __name__ == "__main__":
    main()
