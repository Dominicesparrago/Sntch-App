#!/usr/bin/env python3
"""Exercise the HTTP bench against its actual loopback controller process."""
import binascii
import json
import secrets
import sys
import time
from urllib.error import HTTPError
from urllib.request import Request, urlopen


def call(path, method="GET", data=None, token=None, expected=200, raw=False):
    body = None if data is None else json.dumps(data).encode()
    headers = {} if body is None else {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    request = Request(origin + path, data=body, headers=headers, method=method)
    try:
        reply = urlopen(request, timeout=3)
    except HTTPError as error:
        reply = error
    with reply:
        assert reply.status == expected, (method, path, reply.status, expected)
        return reply.read() if raw else json.load(reply)


def api(path, method="GET", data=None, token=None, expected=200):
    return call("/api/v2/" + path, method, data, token, expected)


def state():
    return call("/sim/state")


def control(action, **parameters):
    return call("/sim/control", "POST", {"action": action, **parameters})


def wait_online():
    for _ in range(30):
        if state()["online"]:
            return
        time.sleep(.1)
    raise AssertionError("Simulator startup did not finish.")


def pair():
    return api("pair", "POST", {
        "profileId": "test-teacher", "installationId": "test-teacher-phone",
        "installationKey": teacher_key, "invitation": state()["invitation"],
        "pin": "48372659",
    })["teacherToken"]


def anchor():
    return {"teacherTimeMs": state()["teacherTimeMs"], "timeVerified": True}


def upload(base, data, token, scope):
    crc = f"{binascii.crc32(data):08x}"
    manifest = api(base + "/manifest", "PUT",
                   {"bytes": len(data), "version": 1, "crc32": crc, **scope}, token, 201)
    for index, start in enumerate(range(0, len(data), manifest["chunkBytes"])):
        chunk = data[start:start + manifest["chunkBytes"]]
        api(base + f"/chunk/{index}", "PUT", {"data": chunk.hex()}, token)
        assert call("/sim/frame.bmp", raw=True)[:2] == b"BM"
    assert api(base + "/commit", "POST", {}, token)["state"] == "persisted"
    return crc


origin = sys.argv[1] if len(sys.argv) > 1 else "http://127.0.0.1:8097"
teacher_key = secrets.token_hex(32)

assert b"SNTCH hardware bench" in call("/", raw=True)
assert b"ready" in call("/bench.js", raw=True)
assert b"image-rendering" in call("/bench.css", raw=True)
wait_online()
frame = call("/sim/frame.bmp", raw=True)
assert frame[:2] == b"BM" and len(frame) == 54 + 160 * 128 * 3
assert api("capabilities")["studentSlots"] == 5

animation = call("/sim/animation")
expressions = animation["expressions"]
assert len(expressions) == 12 and len({face["name"] for face in expressions}) == 12
assert animation["transitionMs"] == 340 and animation["slideMs"] == 300
call("/sim/animation", "POST", {"source": -1, "target": 3}, expected=400)
for source in expressions:
    for target in expressions:
        selected = call("/sim/animation", "POST", {"source": source["id"], "target": target["id"]})
        assert selected["manual"] and selected["target"] == target["id"]
        if source != target:
            assert selected["source"] == source["id"] and selected["transitionElapsedMs"] == 0
        assert call("/sim/frame.bmp", raw=True)[:2] == b"BM"

call("/sim/animation", "POST", {"source": 1, "target": 3})
frames = []
for _ in range(18):
    frames.append(call("/sim/frame.bmp", raw=True))
    time.sleep(.06)
animation = call("/sim/animation")
assert animation["transitionElapsedMs"] == 340 and animation["current"] == 3
assert len(set(frames)) > 3 and animation["frames"] >= 12
assert 0 < animation["averageHostRenderUs"] <= animation["maxHostRenderUs"]
print("Host animation sample at 60 ms requested cadence: "
      f'{animation["observedHostFps"]:.1f} fps, '
      f'{animation["averageHostRenderUs"]:.1f} µs mean, {animation["maxHostRenderUs"]} µs max.')
assert call("/sim/animation", "POST", {"automatic": True})["manual"] is False

teacher = pair()
call("/sim/frame.bmp", raw=True)
assert call("/sim/animation")["hardwareState"] == "Teacher connected"
room = {"classroomId": "test-room", "name": "Fictional classroom"}
code = api("classroom", "POST", room, teacher, 201)["classroomCode"]
api("classroom/open", "POST", {"classroomId": room["classroomId"]}, teacher)
api("classroom/policy", "POST", {"enrollmentOpen": True}, teacher)
api("heartbeat", "POST", anchor(), teacher)

students = []
for index in range(1, 16):
    identity = {"profileId": f"mock-{index}", "installationId": f"phone-{index}"}
    grant = api("classroom/grant", "POST", {**identity, "studentNumber": f"S{index}"}, teacher)["grant"]
    api("admission/join", "POST", {**identity, "classroomId": room["classroomId"]}, grant, 201)
    result = api("admission/queue", "POST", {"purpose": "download"}, grant, 200 if index <= 5 else 202)
    assert result["queueState"] == ("active" if index <= 5 else "waiting")
    students.append(grant)
admission = api("state", token=teacher)["admission"]
assert (admission["participants"], admission["active"], admission["waiting"]) == (15, 5, 10)
call("/sim/frame.bmp", raw=True)
assert call("/sim/animation")["hardwareState"] == "Connection queue"

now = anchor()["teacherTimeMs"]
schedule = {"runId": "test-run", "activityId": "demo", "rulesVersion": 1,
            "startAtMs": now + 10000, "deadlineAtMs": now + 30000}
api("run", "PUT", schedule, teacher, 201)
call("/sim/frame.bmp", raw=True)
assert call("/sim/animation")["hardwareState"] == "Sending activity"
content = b"a" * 2600
activity = "packages/activity/demo"
crc = upload(activity, content, teacher, {"audience": "student"})
manifest = api(activity + "/manifest", token=students[0])
downloaded = b"".join(bytes.fromhex(api(activity + f"/chunk/{i}", token=students[0])["data"])
                      for i in range(manifest["chunks"]))
assert downloaded == content
api(activity + "/ack", "POST", {"crc32": crc}, students[0])
api("run/ready", "POST", {**schedule, "rulesAccepted": True, "compatible": True}, students[0])
assert api("admission", token=students[5])["queueState"] == "active"
for student in students[1:]:
    api("admission/cancel", "POST", {}, student)

control("advance", seconds=12)
api("admission/queue", "POST", {"purpose": "upload"}, students[0])
submission = "packages/submission/answer-1"
crc = upload(submission, b"mock answers", students[0], {"runId": schedule["runId"]})
assert api(submission + "/receipt", token=students[0])["state"] == "persisted"
api(submission + "/delivery", "POST", {"crc32": crc}, teacher)
api(submission + "/ack", "POST", {"crc32": crc}, teacher)

control("powerLoss")
assert call("/sim/frame.bmp", raw=True)[54:] == bytes(160 * 128 * 3)
control("power")
wait_online()
assert state()["recovery"] == "pending"
call("/sim/frame.bmp", raw=True)
assert call("/sim/animation")["hardwareState"] == "Session recovery"
teacher = pair()
api("recover", "POST", anchor(), teacher)
assert api(submission + "/receipt", token=students[0])["state"] == "acknowledged"
assert api("classroom", token=teacher)["classroomCode"] == code
api("heartbeat", "POST", anchor(), teacher)
control("powerLoss")
control("advance", seconds=360)
control("power")
wait_online()
teacher = pair()
expired = api("recover", "POST", anchor(), teacher, 410)
assert expired["error"]["code"] == "FRESH_PAIRING_REQUIRED"
print("Hardware bench HTTP, TFT frame, 15-student rotation, transfer and recovery checks passed.")
