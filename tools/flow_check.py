#!/usr/bin/env python3
"""Drive a full teacher/student workflow against a running SNTCH controller.

Usage: python3 tools/flow_check.py [base-url]
Default base URL: http://127.0.0.1:8099 (tools/host_sim)"""

import json
import sys
import urllib.error
import urllib.request

BASE = sys.argv[1] if len(sys.argv) > 1 else "http://127.0.0.1:8099"
PIN = "246810"
checks = 0
failures = 0


def call(method, path, body=None, token=None):
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(BASE + path, data=data, method=method)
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


def check(cond, label):
    global checks, failures
    checks += 1
    print(("  ok   " if cond else "  FAIL ") + label)
    if not cond:
        failures += 1


print(f"controller: {BASE}")

status, body = call("GET", "/api/health")
check(status == 200 and body.get("ok"), "health")
print("  health:", json.dumps(body)[:160])

status, body = call("POST", "/api/teacher/login", {"pin": PIN})
teacher = body.get("teacherToken") or body.get("token") or ""
check(status == 200 and teacher, f"teacher login ({status}) {body}")

status, body = call("POST", "/api/teacher/login", {"pin": "000000"})
check(status == 401, "wrong pin rejected")

status, state = call("GET", "/api/teacher/state", token=teacher)
check(status == 200 and "students" in state, "teacher state")
print("  state keys:", sorted(state.keys()))

# The controller allows only a few open sessions at a time, so close whatever a
# previous run left behind.
for old in state.get("sessions", []):
    if old.get("state") in ("ready", "live", "paused"):
        call("POST", f"/api/teacher/sessions/{old['id']}/end", {}, teacher)

# roster
status, body = call("POST", "/api/teacher/students", {
    "students": [
        {"number": "001", "name": "Ana Cruz", "section": "9-A"},
        {"number": "002", "name": "Ben Santos", "section": "9-A"},
    ],
}, teacher)
check(status == 200, f"roster upload ({status}) {body}")

# exam
status, body = call("POST", "/api/teacher/exams", {
    "title": "Photosynthesis check",
    "instructions": "Answer every question.",
    "target": "9-A",
    "durationMin": 10,
    "passingPct": 60,
    "questions": [
        {"type": "mc", "prompt": "What do chloroplasts capture?",
         "options": ["Light", "Sound"], "correct": 0},
        {"type": "text", "prompt": "Which gas is released?", "keys": ["Oxygen", "O2"]},
    ],
}, teacher)
check(status == 200 and body.get("id"), f"exam created ({status}) {body}")
exam = body.get("id")

status, _ = call("POST", f"/api/teacher/exams/{exam}/publish", {}, teacher)
check(status == 200, f"exam published ({status})")

create_status, body = call("POST", "/api/teacher/sessions", {
    "refType": "exam", "refId": exam, "expiresInMin": 30,
}, teacher)
session = body.get("id")
# The controller returns only the id; the join code lives in the state snapshot.
status, state = call("GET", "/api/teacher/state", token=teacher)
code = next((s.get("code") for s in state.get("sessions", []) if s.get("id") == session), None)
check(create_status == 200 and code, f"session created ({create_status}) code={code}")

status, _ = call("POST", f"/api/teacher/sessions/{session}/start", {}, teacher)
check(status == 200, f"session started ({status})")

# student joins
status, body = call("POST", "/api/student/join", {"code": code, "studentNumber": "001"})
check(status == 200 and body.get("studentToken"), f"student join ({status}) {body}")
student = body.get("studentToken", "")

status, body = call("GET", "/api/student/state", token=student)
check(status == 200 and body.get("me"), f"student state ({status})")
print("  student state keys:", sorted(body.keys()))
work = body.get("availableWork") or []
check(len(work) >= 1, f"student sees {len(work)} assignment(s)")

status, body = call("POST", f"/api/student/exams/{exam}/start", {}, student)
check(status == 200 and body.get("attempt"), f"attempt started ({status}) {body}")
attempt = body.get("attempt") or {}
print("  attempt keys:", sorted(attempt.keys()))
# The controller numbers questions globally, so use the ids it handed out.
questions = attempt.get("questions") or []
mc_id = next((q["id"] for q in questions if q.get("type") == "mc"), None)
text_id = next((q["id"] for q in questions if q.get("type") == "text"), None)
answers = {}
if mc_id is not None:
    answers[str(mc_id)] = 0
if text_id is not None:
    answers[str(text_id)] = "oxygen"

status, _ = call("POST", f"/api/student/attempts/{exam}/answers", {"answers": answers}, student)
check(status == 200, f"autosave ({status}) {answers}")

status, body = call("POST", "/api/student/submit", {
    "refType": "exam", "refId": exam, "answers": answers,
}, student)
check(status == 200 and body.get("submission"), f"submit ({status}) {body}")
sub = body.get("submission") or {}
print("  submission:", json.dumps(sub)[:220])

status, body = call("GET", "/api/teacher/state", token=teacher)
subs = body.get("submissions") or []
check(len(subs) >= 1, f"teacher sees {len(subs)} submission(s)")

# activity flow
status, body = call("POST", "/api/teacher/activities", {
    "title": "Cell diagram", "instructions": "Label the parts.", "target": "9-A",
}, teacher)
check(status == 200 and body.get("id"), f"activity created ({status}) {body}")
activity = body.get("id")
call("POST", f"/api/teacher/activities/{activity}/publish", {}, teacher)
create_status, body = call("POST", "/api/teacher/sessions", {
    "refType": "activity", "refId": activity, "expiresInMin": 30,
}, teacher)
a_session = body.get("id")
status, state = call("GET", "/api/teacher/state", token=teacher)
a_code = next((s.get("code") for s in state.get("sessions", []) if s.get("id") == a_session), None)
call("POST", f"/api/teacher/sessions/{a_session}/start", {}, teacher)
status, body = call("POST", "/api/student/join", {"code": a_code, "studentNumber": "002"})
a_student = body.get("studentToken", "")
status, body = call("POST", "/api/student/submit", {
    "refType": "activity", "refId": activity,
    "text": "The nucleus holds the cell's genetic material.",
}, a_student)
check(status == 200 and body.get("submission"), f"activity submit ({status}) {body}")
a_sub = (body.get("submission") or {}).get("id")

if a_sub:
    status, _ = call("POST", f"/api/teacher/submissions/{a_sub}/review", {}, teacher)
    check(status == 200, f"activity reviewed ({status})")

# error paths
status, _ = call("POST", "/api/student/join", {"code": "SNT-ZZZZ", "studentNumber": "001"})
check(status in (404, 409), f"bad session code rejected ({status})")
status, _ = call("POST", "/api/student/join", {"code": code, "studentNumber": "999"})
check(status in (403, 404), f"unknown student rejected ({status})")
status, _ = call("GET", "/api/teacher/state")
check(status == 401, f"teacher state needs a token ({status})")

print()
print(f"{checks - failures}/{checks} checks passed")
sys.exit(1 if failures else 0)
