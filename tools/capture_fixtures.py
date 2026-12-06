#!/usr/bin/env python3
"""Captures real controller responses into Android test fixtures.

The fixtures are produced by tools/host_sim (which runs the firmware's core) and
then parsed by the Android models in WireFixtureTest, so a drift between the C++
and Kotlin sides of the protocol fails a test.

Usage: python3 tools/capture_fixtures.py   (then re-run the Android tests)
"""
import json
import os
import shutil
import subprocess
import sys
import time
import urllib.error
import urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
EXE = os.environ.get("SNTCH_SIM_EXE", os.path.join(ROOT, ".build", "host_sim"))
if not os.path.exists(EXE) and os.path.exists(EXE + ".exe"):
    EXE += ".exe"
DATA = os.path.join(ROOT, ".build", "fixture-data")
OUT = os.path.join(ROOT, "android", "app", "src", "test", "resources", "controller")
PORT = int(os.environ.get("SNTCH_FIXTURE_PORT", "8100"))
BASE = f"http://127.0.0.1:{PORT}"


def req(method, path, body=None, token=None):
    data = json.dumps(body).encode() if body is not None else None
    request = urllib.request.Request(BASE + path, data=data, method=method)
    request.add_header("Content-Type", "application/json")
    if token:
        request.add_header("Authorization", "Bearer " + token)
    try:
        with urllib.request.urlopen(request, timeout=10) as response:
            return response.status, json.loads(response.read().decode())
    except urllib.error.HTTPError as error:
        return error.code, json.loads(error.read().decode())


def main():
    if not os.path.exists(EXE):
        raise SystemExit("build host_sim first: bash tools/native_build.sh")
    shutil.rmtree(DATA, ignore_errors=True)
    os.makedirs(OUT, exist_ok=True)
    server = subprocess.Popen([EXE, str(PPORT := PORT), DATA], cwd=ROOT,
                              stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    try:
        for _ in range(100):
            try:
                if req("GET", "/api/health")[0] == 200:
                    break
            except Exception:
                time.sleep(0.1)
        else:
            raise SystemExit("simulator did not start")

        _, login = req("POST", "/api/teacher/login", {"pin": "246810"})
        teacher = login.get("token") or login.get("teacherToken")
        req("POST", "/api/teacher/students", {"students": [
            {"number": "001", "name": "Ana Cruz", "section": "9-A"},
            {"number": "002", "name": "Ben Lim", "section": "9-A"},
        ]}, teacher)
        _, exam = req("POST", "/api/teacher/exams", {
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
        exam_id = exam["id"]
        req("POST", f"/api/teacher/exams/{exam_id}/publish", None, teacher)
        _, session = req("POST", "/api/teacher/sessions",
                         {"refType": "exam", "refId": exam_id, "expiresInMin": 30}, teacher)
        req("POST", f"/api/teacher/sessions/{session['id']}/start", None, teacher)
        _, before_join = req("GET", "/api/teacher/state", None, teacher)
        code = next(s["code"] for s in before_join["sessions"] if s["id"] == session["id"])

        _, joined = req("POST", "/api/student/join", {"code": code, "studentNumber": "001"})
        student = joined["studentToken"]
        _, attempt = req("POST", f"/api/student/exams/{exam_id}/start", None, student)
        q1, q2 = attempt["attempt"]["questions"][0]["id"], attempt["attempt"]["questions"][1]["id"]
        req("POST", f"/api/student/attempts/{exam_id}/answers",
            {"answers": {str(q1): 0, str(q2): "oxygen"}}, student)
        _, submitted = req("POST", "/api/student/submit",
                           {"refType": "exam", "refId": exam_id}, student)
        submission_id = submitted["submission"]["id"]
        _, student_state = req("GET", "/api/student/state", None, student)
        _, teacher_state = req("GET", "/api/teacher/state", None, teacher)
        _, teacher_detail = req("GET", f"/api/teacher/submissions/{submission_id}", None, teacher)
        _, student_detail = req("GET", f"/api/student/submissions/{submission_id}", None, student)

        # The activity lifecycle: submitted work waits for the teacher, and the
        # controller flips it to "reviewed" once the teacher opens it.
        _, activity = req("POST", "/api/teacher/activities", {
            "title": "Cell diagram",
            "instructions": "Label the parts of the cell.",
            "target": "9-A",
        }, teacher)
        activity_id = activity["id"]
        req("POST", f"/api/teacher/activities/{activity_id}/publish", None, teacher)
        _, a_session = req("POST", "/api/teacher/sessions",
                           {"refType": "activity", "refId": activity_id, "expiresInMin": 30}, teacher)
        req("POST", f"/api/teacher/sessions/{a_session['id']}/start", None, teacher)
        _, a_state = req("GET", "/api/teacher/state", None, teacher)
        a_code = next(s["code"] for s in a_state["sessions"] if s["id"] == a_session["id"])
        _, a_joined = req("POST", "/api/student/join", {"code": a_code, "studentNumber": "002"})
        a_student = a_joined["studentToken"]
        _, a_submitted = req("POST", "/api/student/submit", {
            "refType": "activity",
            "refId": activity_id,
            "text": "The nucleus holds the cell's genetic material.",
        }, a_student)
        activity_submission_id = a_submitted["submission"]["id"]
        _, activity_pending = req("GET", f"/api/teacher/submissions/{activity_submission_id}",
                                  None, teacher)
        req("POST", f"/api/teacher/submissions/{activity_submission_id}/review", None, teacher)
        _, activity_reviewed = req("GET", f"/api/teacher/submissions/{activity_submission_id}",
                                   None, teacher)
        _, teacher_state_after = req("GET", "/api/teacher/state", None, teacher)

        fixtures = {
            "teacher_state.json": teacher_state,
            "student_state.json": student_state,
            "exam_start.json": attempt,
            "teacher_submission.json": teacher_detail,
            "student_submission.json": student_detail,
            "activity_submission_pending.json": activity_pending,
            "activity_submission_reviewed.json": activity_reviewed,
            "teacher_state_after_review.json": teacher_state_after,
            "health.json": req("GET", "/api/health")[1],
        }
        for name, payload in fixtures.items():
            with open(os.path.join(OUT, name), "w", encoding="utf-8") as handle:
                json.dump(payload, handle, indent=2, sort_keys=True)
            print("wrote", name)
    finally:
        server.terminate()
        try:
            server.wait(timeout=5)
        except subprocess.TimeoutExpired:
            server.kill()


if __name__ == "__main__":
    main()
