#!/usr/bin/env python3
"""Collect Option C acceptance evidence without changing classroom state."""

import argparse
import binascii
import getpass
import hashlib
import http.client
import ipaddress
import json
import os
from pathlib import Path
import re
import ssl
import statistics
import sys
import time
from urllib.parse import urlsplit

from sntch_tls import client_context, load_client_bundle, verify_peer


API = "/api/v2/"
MAX_RESPONSE = 16 * 1024
RECOVERY = {"idle", "active", "pending", "expired", "storageError"}
PHASE = {"none", "distribution", "answering", "submission", "complete"}
TELEMETRY = ("associationCount", "freeHeapBytes", "storageUsedBytes",
             "storageTotalBytes", "resetReason")
QUEUE = ("participants", "active", "waiting", "pending")


class PinnedConnection(http.client.HTTPSConnection):
    def __init__(self, metadata, leaf, port, timeout):
        super().__init__(metadata["address"], port, context=client_context(leaf), timeout=timeout)
        self.fingerprint = metadata["certificateSha256"]

    def connect(self):
        super().connect()
        try:
            verify_peer(self, self.fingerprint)
        except ValueError as error:
            self.close()
            raise ssl.SSLError("Controller certificate fingerprint mismatch.") from error


def loopback_connection(origin, timeout):
    parsed = urlsplit(origin)
    if (not parsed.hostname or parsed.username is not None or parsed.password is not None
            or parsed.path not in ("", "/") or parsed.query or parsed.fragment):
        raise ValueError("Use a controller origin with no credentials, path, query or fragment.")
    try:
        local = ipaddress.ip_address(parsed.hostname).is_loopback
    except ValueError:
        local = False
    if parsed.scheme != "http" or not local:
        raise ValueError("Simulator mode requires an HTTP loopback IP.")
    return http.client.HTTPConnection(parsed.hostname, parsed.port, timeout=timeout)


def get(connection, route, bearer=None):
    headers = {"Accept": "application/json"}
    if bearer:
        headers["Authorization"] = "Bearer " + bearer
    connection.request("GET", API + route, headers=headers)
    response = connection.getresponse()
    status = response.status
    content = response.read(MAX_RESPONSE + 1)
    if len(content) > MAX_RESPONSE:
        connection.close()
        return status, None
    try:
        body = json.loads(content)
    except (UnicodeError, ValueError):
        body = None
    return status, body if isinstance(body, dict) else None


def check_identity(connection, expected):
    status, value = get(connection, "capabilities")
    if (status != 200 or not value or value.get("ok") is not True
            or value.get("protocol") != 2 or value.get("hardwareId") != expected):
        raise ValueError("Controller ID or protocol did not match. No credential was sent.")


def clean_state(value, expected, role):
    if value.get("protocol") != 2 or value.get("hardwareId") != expected:
        raise ValueError("Controller ID or protocol changed.")
    if type(value.get("storageHealthy")) is not bool:
        raise ValueError("Storage status is missing.")
    state = {"storageHealthy": value["storageHealthy"]}
    for name in TELEMETRY:
        field = value.get(name)
        if type(field) is not int or field < 0:
            raise ValueError("Invalid controller telemetry.")
        state[name] = field
    if role == "teacher":
        admission = value.get("admission")
        if not isinstance(admission, dict):
            raise ValueError("Admission status is missing.")
        for name in QUEUE:
            field = admission.get(name)
            if type(field) is not int or field < 0:
                raise ValueError("Invalid queue telemetry.")
            state[name] = field
        for name, allowed in (("phase", PHASE), ("recovery", RECOVERY)):
            field = value.get(name)
            if not isinstance(field, str) or field not in allowed:
                raise ValueError("Invalid lifecycle telemetry.")
            state[name] = field
    return state


def sample(connection, route, bearer, expected, role):
    begin = time.monotonic()
    result = {}
    try:
        status, value = get(connection, route, bearer)
        result["httpStatus"] = status
        if status == 200 and value and value.get("ok") is True:
            result.update(clean_state(value, expected, role))
        else:
            result["error"] = "http" if status != 200 else "response"
    except ssl.SSLError:
        result["error"] = "tls"
    except (http.client.HTTPException, OSError):
        result["error"] = "transport"
    except ValueError:
        result["error"] = "response"
    if "error" in result:
        connection.close()
    result["elapsedMs"] = round((time.monotonic() - begin) * 1000, 1)
    return result


def write_json(stream, value):
    stream.write(json.dumps(value, sort_keys=True) + "\n")
    stream.flush()


def measure(connection, args, bearer, output, expected):
    route = "state" if args.role == "teacher" else "admin/state"
    started = time.monotonic()
    heap, latency, associations = [], [], []
    failed = storage_errors = 0
    write_json(output, {"event": "start", "role": args.role, "hardwareId": expected,
                        "mode": "simulator" if args.simulator else "device"})
    while True:
        since_start = round((time.monotonic() - started) * 1000)
        record = sample(connection, route, bearer, expected, args.role)
        if args.simulator:
            record.pop("freeHeapBytes", None)
        write_json(output, {"event": "sample", "sinceStartMs": since_start, **record})
        if "error" in record:
            failed += 1
            if record["error"] == "tls" or record.get("httpStatus") in (401, 403):
                break
        else:
            latency.append(record["elapsedMs"])
            associations.append(record["associationCount"])
            storage_errors += int(not record["storageHealthy"])
            if not args.simulator and record["freeHeapBytes"] > 0:
                heap.append(record["freeHeapBytes"])
        remaining = args.duration - (time.monotonic() - started)
        if remaining <= 0:
            break
        time.sleep(min(args.interval, remaining))
    summary = {"event": "summary", "responses": len(latency), "failed": failed,
               "unhealthySamples": storage_errors, "minSampledFreeHeapBytes": min(heap, default=None),
               "maxAssociationCount": max(associations, default=None),
               "medianResponseMs": statistics.median(latency) if latency else None,
               "maxResponseMs": max(latency, default=None)}
    write_json(output, summary)
    return summary


def collect(args):
    if (not 0 <= args.duration <= 7200 or not 3 <= args.interval <= 300
            or not 1 <= args.timeout <= 30):
        raise ValueError("Use duration 0–7200 s, interval 3–300 s and timeout 1–30 s.")
    if args.simulator:
        if not args.origin or args.client_bundle or args.port != 443:
            raise ValueError("Use --simulator with --origin http://127.0.0.1:8097.")
        expected = "sntch-host"
        connection = loopback_connection(args.origin, args.timeout)
    else:
        if not args.client_bundle or args.origin or not 1 <= args.port <= 65535:
            raise ValueError("Supply --client-bundle for a provisioned controller and a valid port.")
        metadata, leaf = load_client_bundle(args.client_bundle)
        expected = metadata["hardwareId"]
        connection = PinnedConnection(metadata, leaf, args.port, args.timeout)
    try:
        check_identity(connection, expected)
        if not sys.stdin.isatty():
            raise ValueError("Run the sampler from a terminal to enter the bearer privately.")
        bearer = getpass.getpass("Existing test bearer: ")
        if not re.fullmatch(r"[!-~]{1,88}", bearer):
            raise ValueError("Invalid bearer format.")
        with open(args.output, "x", encoding="utf-8", opener=private_open) as output:
            summary = measure(connection, args, bearer, output, expected)
    finally:
        connection.close()
    print(f"Captured {summary['responses']} responses, {summary['failed']} failures "
          f"and {summary['unhealthySamples']} unhealthy samples.")
    return 2 if summary["failed"] or summary["unhealthySamples"] else 0


def private_open(path, flags):
    return os.open(path, flags, 0o600)


def fixtures(destination):
    destination.mkdir(mode=0o700)
    blocks = b"".join(hashlib.sha256(f"SNTCH acceptance fixture {index}".encode()).digest()
                     for index in range(16_384))
    manifest = {}
    for name, size in (("activity-max", 524288), ("submission-max", 65536),
                       ("chunk-boundary", 2049)):
        content = blocks[:size]
        filename = name + ".bin"
        (destination / filename).write_bytes(content)
        manifest[filename] = {"bytes": size, "crc32": f"{binascii.crc32(content):08x}",
                              "sha256": hashlib.sha256(content).hexdigest()}
    with (destination / "checksums.json").open("x", encoding="utf-8") as output:
        write_json(output, manifest)
    print(f"Wrote synthetic fixtures to {destination}.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    sampler = commands.add_parser("sample", help="Record read-only controller telemetry.")
    sampler.add_argument("--client-bundle", type=Path)
    sampler.add_argument("--port", type=int, default=443)
    sampler.add_argument("--origin", help="HTTP origin for --simulator mode only.")
    sampler.add_argument("--role", choices=("teacher", "admin"), default="teacher")
    sampler.add_argument("--duration", type=int, default=0)
    sampler.add_argument("--interval", type=int, default=3)
    sampler.add_argument("--timeout", type=int, default=5)
    sampler.add_argument("--simulator", action="store_true")
    sampler.add_argument("--output", required=True, type=Path, metavar="NEW_JSONL")
    generator = commands.add_parser("fixtures", help="Generate synthetic transfer bodies offline.")
    generator.add_argument("--output", required=True, type=Path, metavar="NEW_DIRECTORY")
    args = parser.parse_args()
    try:
        if args.command == "sample":
            return collect(args)
        fixtures(args.output)
        return 0
    except ssl.SSLError:
        print("TLS verification failed. Check the controller and trust file.", file=sys.stderr)
    except (OSError, http.client.HTTPException, ValueError) as error:
        print(f"Acceptance setup failed ({type(error).__name__}).", file=sys.stderr)
        if isinstance(error, ValueError):
            print(error, file=sys.stderr)
    return 1


if __name__ == "__main__":
    sys.exit(main())
