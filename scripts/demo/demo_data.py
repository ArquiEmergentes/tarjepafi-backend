"""Saves a clean copy of the demo database and puts it back.

  python scripts/demo/demo_data.py check      says whether a restore would work (changes nothing)
  python scripts/demo/demo_data.py snapshot   saves the current data as the clean copy
  python scripts/demo/demo_data.py restore    replaces the data with the clean copy

Needs Docker running, ~/.tarjepafi-neon.env and ~/.tarjepafi-secrets.env. The application can stay running and
Azure is not used. The copy is kept in ~/.tarjepafi-demo: it holds password hashes, never put it in the repository.
See docs/DEPLOYMENT.md, "Reset the demo data".
"""

import argparse
import datetime
import json
import os
import pathlib
import subprocess
import sys
import time
import urllib.error
import urllib.request

API = "https://tarjepafi-api-pafi7k2.azurewebsites.net"
ADMIN_EMAIL = "admin@upc.edu.pe"
DEMO_START = "2026-10-07T09:50:00"
IMAGE = "postgres:18-alpine"  # the client must not be older than the server

HOME = pathlib.Path.home()
FOLDER = HOME / ".tarjepafi-demo"
DATA = FOLDER / "snapshot.sql"
INFO = FOLDER / "snapshot.json"
END_OF_DUMP = b"PostgreSQL database dump complete"


class Problem(Exception):
    """Something the person has to solve; printed without a stack trace."""


def settings(name, *keys):
    path = HOME / name
    if not path.exists():
        raise Problem(f"missing file {path}")
    values = {}
    for line in path.read_text(encoding="utf-8-sig").splitlines():
        line = line.strip().removeprefix("export ")
        if "=" in line and not line.startswith("#"):
            key, value = line.split("=", 1)
            values[key.strip()] = value.strip().strip("\"'")
    missing = [key for key in keys if not values.get(key)]
    if missing:
        raise Problem(f"{path} lacks {', '.join(missing)}")
    return values


class Database:
    def __init__(self):
        env = settings(".tarjepafi-neon.env", "DB_URL", "DB_USERNAME", "DB_PASSWORD")
        self.url = env["DB_URL"].removeprefix("jdbc:")
        self.user = env["DB_USERNAME"]
        self.password = env["DB_PASSWORD"]
        try:
            docker = subprocess.run(["docker", "info"], capture_output=True, timeout=60)
        except (FileNotFoundError, subprocess.TimeoutExpired):
            docker = None
        if docker is None or docker.returncode != 0:
            raise Problem("Docker is not running: open Docker Desktop, wait until it is ready and try again")

    def run(self, program, *arguments, script=b""):
        # The password travels in the environment, so it is not visible in the command line.
        command = ["docker", "run", "--rm", "-i", "-e", "PGPASSWORD", IMAGE, program, self.url, "-U", self.user]
        try:
            result = subprocess.run(command + list(arguments), input=script, capture_output=True, timeout=300,
                                    env={**os.environ, "PGPASSWORD": self.password})
        except subprocess.TimeoutExpired:
            raise Problem("the database did not answer in 5 minutes: check the internet connection")
        if result.returncode != 0:
            error = result.stderr.decode("utf-8", "replace").replace(self.password, "***").strip()
            raise Problem("database command failed:\n" + error[:800])
        return result.stdout

    def query(self, sql):
        return self.run("psql", "-At", "-v", "ON_ERROR_STOP=1", "-c", sql).decode("utf-8").strip()

    def tables(self):
        return self.query("SELECT tablename FROM pg_tables WHERE schemaname = 'public' "
                          "AND tablename <> 'flyway_schema_history' ORDER BY 1").split()

    def schema_version(self):
        return self.query("SELECT string_agg(version, ',' ORDER BY installed_rank) FROM flyway_schema_history "
                          "WHERE success")

    def counts(self, tables):
        union = " UNION ALL ".join(f"SELECT '{table}', count(*) FROM {table}" for table in tables)
        return {name: int(rows) for name, rows in (line.split("|") for line in self.query(union).splitlines())}


def request(method, path, token=None, body=None):
    data = json.dumps(body).encode() if body is not None else None
    call = urllib.request.Request(API + path, data=data, method=method, headers={"Content-Type": "application/json"})
    if token:
        call.add_header("Authorization", "Bearer " + token)
    try:
        with urllib.request.urlopen(call, timeout=60) as response:
            status, raw = response.status, response.read()
    except urllib.error.HTTPError as error:
        status, raw = error.code, error.read()
    except OSError:
        return None, None
    try:
        return status, json.loads(raw)
    except ValueError:
        return status, None


def app_health():
    status, body = request("GET", "/actuator/health")
    if body and "status" in body:
        return body["status"]
    return "UNREACHABLE" if status is None else f"STOPPED OR STARTING (HTTP {status})"


def sign_in():
    """The administrator's token, or None with the reason."""
    password = settings(".tarjepafi-secrets.env", "ADMIN_PASS")["ADMIN_PASS"]
    status, body = request("POST", "/api/v1/auth/sign-in", body={"email": ADMIN_EMAIL, "password": password})
    if status == 200:
        return body["token"], None
    return None, f"the administrator could not sign in (HTTP {status})"


def read_clock():
    token, _ = sign_in()
    if token:
        status, body = request("GET", "/api/v1/simulation/clock", token)
        if status == 200:
            return body["now"]
    return None


def set_clock(when):
    token, reason = sign_in()
    if not token:
        return reason
    status, _ = request("PUT", "/api/v1/simulation/clock", token, {"now": when})
    return None if status == 200 else f"the clock was not moved (HTTP {status})"


def saved_copy():
    if not DATA.exists() or not INFO.exists():
        raise Problem(f"there is no clean copy in {FOLDER}: run 'snapshot' first")
    info = json.loads(INFO.read_text(encoding="utf-8"))
    data = DATA.read_bytes()
    if END_OF_DUMP not in data[-300:] or len(data) != info["bytes"]:
        raise Problem(f"{DATA} is incomplete or was edited: take a new snapshot")
    return info, data


def confirm(question, assume_yes):
    if assume_yes:
        return
    try:
        answer = input(question + " Type yes to continue: ")
    except EOFError:
        answer = ""
    if answer.strip().lower() not in ("yes", "y", "si", "s"):
        raise Problem("cancelled, nothing was changed")


def check(_):
    database = Database()
    print("OK   Docker is running")
    version = database.schema_version()
    print("OK   the database answers")
    info, _ = saved_copy()
    if info["schema"] != version:
        raise Problem("the tables changed since the clean copy was saved: take a new snapshot")
    print(f"OK   clean copy of {info['created']} (clock {info['clock']}) matches the tables")
    health = app_health()
    if health != "UP":
        print(f"!!   the application is {health}. A restore still works; start the broker and the app to use it.")
        return
    print("OK   the application is UP")
    _, reason = sign_in()
    print(f"!!   {reason}: the clock cannot be moved before the restore" if reason else "OK   the administrator signs in")
    print("Ready to restore.")


def snapshot(arguments):
    if DATA.exists() and not arguments.force:
        raise Problem(f"there is already a clean copy in {FOLDER}; add --force to replace it")
    database = Database()
    clock = read_clock() if app_health() == "UP" else None
    tables = database.tables()
    counts = database.counts(tables)
    if not counts.get("users"):
        raise Problem("the database has no users: it is empty, not a clean copy")
    print(", ".join(f"{name}={rows}" for name, rows in counts.items()))
    confirm(f"The data as it is NOW becomes the clean copy (clock {clock or DEMO_START}).", arguments.yes)
    data = database.run("pg_dump", "--data-only", "--no-owner", "--schema=public",
                        "--exclude-table-data=public.flyway_schema_history")
    if END_OF_DUMP not in data[-300:]:
        raise Problem("the copy is incomplete, nothing was saved")
    FOLDER.mkdir(exist_ok=True)
    for file in (DATA, INFO):
        if file.exists():
            file.replace(file.with_name(file.name + ".previous"))
    DATA.write_bytes(data)
    INFO.write_text(json.dumps({
        "created": f"{datetime.datetime.now():%Y-%m-%d %H:%M}",
        "schema": database.schema_version(),
        "clock": clock or DEMO_START,
        "bytes": len(data),
        "counts": counts,
    }, indent=2), encoding="utf-8")
    print(f"Saved {DATA} ({len(data)} bytes)")


def restore(arguments):
    database = Database()
    info, data = saved_copy()
    if info["schema"] != database.schema_version():
        raise Problem("the tables changed since the clean copy was saved: restoring it is refused, take a new snapshot")
    tables = database.tables()
    confirm(f"ALL the demo data is replaced by the copy of {info['created']}. Turn the Wokwi reader off first.",
            arguments.yes)
    started = time.monotonic()
    running = app_health() == "UP"
    if running:
        # Moved before the data, so the scheduled jobs never see the clean data with a later time.
        set_clock(info["clock"])
    # The explicit COMMIT comes last: if anything fails or the input is cut, nothing changes.
    script = (f"BEGIN;\nSET LOCAL lock_timeout = '30s';\nTRUNCATE {', '.join(tables)} RESTART IDENTITY CASCADE;\n"
              .encode() + data + b"\nCOMMIT;\n")
    for attempt in (1, 2, 3):
        try:
            database.run("psql", "-q", "-v", "ON_ERROR_STOP=1", "-f", "-", script=script)
            break
        except Problem as problem:
            busy = "deadlock detected" in str(problem) or "lock timeout" in str(problem)
            if not busy or attempt == 3:
                raise
            print("The application was writing at the same moment, trying again...")
            time.sleep(5)
    print("Data restored.")
    counts = database.counts(tables)
    different = {name: (rows, counts.get(name)) for name, rows in info["counts"].items() if counts.get(name) != rows}
    if different:
        print("!!   row counts differ from the copy (expected, found):", different)
        print("     Probably pending messages of a reader were processed: turn it off and restore again.")
    health = app_health()
    if health == "UP":
        reason = set_clock(info["clock"])
        if reason:
            print(f"!!   {reason}. Move it to {info['clock']} from the web app or Swagger.")
        else:
            print(f"Clock at {info['clock']}.")
        print(f"Done in {time.monotonic() - started:.0f} s. Reload the web page.")
    else:
        print(f"!!   the application is {health}. Start the broker and then the app; the demo clock starts by itself.")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("action", choices=("check", "snapshot", "restore"))
    parser.add_argument("--yes", action="store_true", help="do not ask for confirmation")
    parser.add_argument("--force", action="store_true", help="snapshot: replace the existing clean copy")
    arguments = parser.parse_args()
    try:
        {"check": check, "snapshot": snapshot, "restore": restore}[arguments.action](arguments)
    except Problem as problem:
        sys.exit(f"ERROR: {problem}")
    except KeyboardInterrupt:
        sys.exit("Interrupted. Run 'restore' again to be sure of the state of the data.")


if __name__ == "__main__":
    main()
