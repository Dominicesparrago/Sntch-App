#!/usr/bin/env python3
"""Seed a running SNTCH controller with a small demo roster.

The controller is the authority for the roster, so this script talks to it
over the same HTTP API the app uses - it does not touch its files.

    python3 tools/seed_controller.py http://127.0.0.1:8080

Options:
    --pin PASSCODE     teacher passcode (default 246810)
    --clear             remove the students again first (not supported by the
                        firmware, so this only reports what it cannot do)
"""

import argparse
import json
import urllib.error
import urllib.request

DEFAULT_ROSTER = [
    ("001", "Ana Cruz", "9-A"),
    ("002", "Ben Santos", "9-A"),
    ("003", "Chloe Reyes", "9-A"),
    ("004", "Diego Lim", "9-A"),
    ("005", "Ella Mendoza", "9-A"),
    ("006", "Marco Dela Cruz", "9-B"),
    ("007", "Nina Torres", "9-B"),
    ("008", "Paolo Garcia", "9-B"),
]


def call(base, method, path, body=None, token=None):
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(base + path, data=data, method=method)
    req.add_header("Content-Type", "application/json")
    if token:
        req.add_header("Authorization", "Bearer " + token)
    try:
        with urllib.request.urlopen(req, timeout=10) as r:
            return r.status, json.loads(r.read().decode())
    except urllib.error.HTTPError as e:
        try:
            return e.code, json.loads(e.read().decode())
        except Exception:
            return e.code, {}
    except urllib.error.URLError as e:
        raise SystemExit(f"cannot reach the controller at {base}: {e.reason}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("base", nargs="?", default="http://127.0.0.1:8080")
    parser.add_argument("--pin", default="246810")
    args = parser.parse_args()
    base = args.base.rstrip("/")

    status, body = call(base, "GET", "/api/health")
    if status != 200:
        raise SystemExit(f"controller at {base} answered {status}: {body}")
    print(f"controller: {body.get('deviceName', '?')} firmware {body.get('firmware', '?')}")

    status, body = call(base, "POST", "/api/teacher/login", {"pin": args.pin})
    token = body.get("teacherToken") or body.get("token")
    if status != 200 or not token:
        raise SystemExit(f"teacher login failed ({status}): {body}")

    status, body = call(base, "POST", "/api/teacher/students", {
        "students": [
            {"number": number, "name": name, "section": section}
            for number, name, section in DEFAULT_ROSTER
        ],
    }, token)
    if status != 200:
        raise SystemExit(f"roster upload failed ({status}): {body}")
    print(f"roster: added {body.get('added', 0)}, updated {body.get('updated', 0)}")
    for number, name, section in DEFAULT_ROSTER:
        print(f"  {number}  {name}  ({section})")

    status, state = call(base, "GET", "/api/teacher/state", token=token)
    print(f"students on the controller: {len(state.get('students', []))}")


if __name__ == "__main__":
    main()
