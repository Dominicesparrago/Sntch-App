import binascii
import hashlib
import io
import json
import os
from pathlib import Path
import http.client
import ssl
import tempfile
from types import SimpleNamespace
import unittest
from unittest.mock import Mock, patch

import hardware_acceptance as acceptance


class FakeConnection:
    def __init__(self, status, body):
        self.status = status
        self.body = body
        self.requests = []
        self.closed = False

    def request(self, method, path, headers):
        self.requests.append((method, path, headers))

    def getresponse(self):
        return SimpleNamespace(status=self.status, read=io.BytesIO(self.body).read)

    def close(self):
        self.closed = True


class AcceptanceTests(unittest.TestCase):
    def test_only_identity_preflight_uses_no_bearer(self):
        connection = FakeConnection(200, b'{"ok":true,"protocol":2,"hardwareId":"wrong"}')
        with self.assertRaises(ValueError):
            acceptance.check_identity(connection, "expected")
        self.assertEqual(connection.requests, [
            ("GET", "/api/v2/capabilities", {"Accept": "application/json"})
        ])

    def test_origin_and_tls_policy(self):
        for origin in ("http://example.test", "https://example.test", "http://127.0.0.1/a",
                       "http://person@127.0.0.1", "http://127.0.0.1?query"):
            with self.subTest(origin=origin), self.assertRaises(ValueError):
                acceptance.loopback_connection(origin, 5)
        loopback = acceptance.loopback_connection("http://127.0.0.1:8097", 5)
        self.assertEqual((loopback.host, loopback.port), ("127.0.0.1", 8097))

    def test_each_physical_connection_checks_pin(self):
        certificate = b"synthetic certificate bytes"
        metadata = {"address": "192.168.4.1",
                    "certificateSha256": hashlib.sha256(certificate).hexdigest()}
        context = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
        with patch.object(acceptance, "client_context", return_value=context):
            connection = acceptance.PinnedConnection(metadata, b"trusted leaf", 443, 5)
        self.assertTrue(connection._context.check_hostname)
        self.assertEqual(connection._context.verify_mode, ssl.CERT_REQUIRED)
        with patch.object(http.client.HTTPSConnection, "connect") as dial:
            connection.sock = Mock()
            connection.sock.getpeercert.return_value = certificate
            connection.connect()
            connection.sock.getpeercert.return_value = b"different certificate"
            with self.assertRaises(ssl.SSLError):
                connection.connect()
            self.assertEqual(dial.call_count, 2)
            self.assertIsNone(connection.sock)

    def test_sample_filters_identifiers_and_never_reports_simulated_heap(self):
        body = {"ok": True, "protocol": 2, "hardwareId": "fixture", "storageHealthy": True,
                "associationCount": 6, "freeHeapBytes": 42000, "storageUsedBytes": 4096,
                "storageTotalBytes": 8192, "resetReason": 1, "phase": "distribution",
                "recovery": "active", "admission": {"participants": 15, "active": 5, "waiting": 10,
                "pending": 0, "classroomId": "private-room"}, "run": {"ready": ["private-person"]}}
        connection = FakeConnection(200, json.dumps(body).encode())
        args = SimpleNamespace(role="teacher", simulator=True, duration=0)
        output = io.StringIO()
        summary = acceptance.measure(connection, args, "mock-credential", output, "fixture")
        lines = [json.loads(line) for line in output.getvalue().splitlines()]
        self.assertEqual([row["event"] for row in lines], ["start", "sample", "summary"])
        self.assertEqual(lines[1]["waiting"], 10)
        self.assertEqual(summary["maxAssociationCount"], 6)
        self.assertIsNone(summary["minSampledFreeHeapBytes"])
        self.assertNotIn("freeHeapBytes", lines[1])
        self.assertNotIn("private-", output.getvalue())
        self.assertNotIn("mock-credential", output.getvalue())

    def test_http_failure_never_includes_server_message(self):
        connection = FakeConnection(401, b'{"error":{"message":"private"}}')
        result = acceptance.sample(connection, "state", "mock-credential", "fixture", "teacher")
        self.assertEqual(result["httpStatus"], 401)
        self.assertEqual(result["error"], "http")
        self.assertNotIn("private", repr(result))
        self.assertTrue(connection.closed)

    def test_collector_creates_a_private_file_without_overwriting(self):
        capabilities = b'{"ok":true,"hardwareId":"sntch-host","protocol":2}'
        state = {"ok": True, "protocol": 2, "hardwareId": "sntch-host", "storageHealthy": True,
                 "associationCount": 0, "freeHeapBytes": 0, "storageUsedBytes": 0,
                 "storageTotalBytes": 1, "resetReason": 1}
        connection = FakeConnection(200, capabilities)
        responses = [connection.getresponse(),
                     SimpleNamespace(status=200, read=io.BytesIO(json.dumps(state).encode()).read)]
        with tempfile.TemporaryDirectory() as temporary:
            destination = Path(temporary) / "sample.jsonl"
            args = SimpleNamespace(role="admin", simulator=True, duration=0, interval=3,
                                   timeout=5, client_bundle=None, origin="http://127.0.0.1",
                                   port=443, output=destination)
            with (patch.object(acceptance, "loopback_connection", return_value=connection),
                  patch.object(acceptance.sys.stdin, "isatty", return_value=True),
                  patch.object(acceptance.getpass, "getpass", return_value="mock-admin"),
                  patch.object(connection, "getresponse", side_effect=responses)):
                self.assertEqual(acceptance.collect(args), 0)
            if os.name == "posix":
                self.assertEqual(destination.stat().st_mode & 0o777, 0o600)
            self.assertNotIn("mock-admin", destination.read_text())
            self.assertEqual(connection.requests[-1][1], "/api/v2/admin/state")
            self.assertTrue(connection.closed)
            with self.assertRaises(FileExistsError):
                open(destination, "x", opener=acceptance.private_open)

    def test_fixture_integrity_and_no_overwrite(self):
        with tempfile.TemporaryDirectory() as temporary:
            destination = Path(temporary) / "fixtures"
            acceptance.fixtures(destination)
            manifest = json.loads((destination / "checksums.json").read_text())
            for name, size in (("activity-max.bin", 524288), ("submission-max.bin", 65536),
                               ("chunk-boundary.bin", 2049)):
                body = (destination / name).read_bytes()
                self.assertEqual(len(body), size)
                self.assertEqual(manifest[name]["crc32"], f"{binascii.crc32(body):08x}")
                self.assertEqual(manifest[name]["sha256"], hashlib.sha256(body).hexdigest())
            with self.assertRaises(FileExistsError):
                acceptance.fixtures(destination)


if __name__ == "__main__":
    unittest.main()
