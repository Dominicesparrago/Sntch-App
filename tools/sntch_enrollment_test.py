"""Focused offline tests for authorized SNTCH controller enrollment."""

import json
import os
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch

import sntch_enrollment as enrollment


ADDRESS = "192.168.4.1"
BASE_MAC = "00:11:22:33:44:55"
DEVICE = "sntch-001122334455"
FINGERPRINT = "a" * 64
LEAF = b"synthetic certificate for mocked offline tests"
ADMIN_KEY = "b" * 64


def fake_issue(bundle, hardware_id, address, days):
    bundle.mkdir(mode=0o700)
    private = bundle / "private"
    client = bundle / "client"
    private.mkdir(mode=0o700)
    client.mkdir(mode=0o700)
    (private / "server-key.pem").write_text("synthetic private key\n", encoding="ascii")
    (client / "controller.pem").write_bytes(LEAF)
    metadata = {
        "version": 1,
        "hardwareId": hardware_id,
        "address": address,
        "certificateSha256": FINGERPRINT,
    }
    (client / "trust.json").write_text(json.dumps(metadata), encoding="utf-8")
    return metadata


def fake_load_client_bundle(bundle, min_days=0):
    return json.loads((bundle / "trust.json").read_text(encoding="utf-8")), LEAF


class EnrollmentTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory(prefix="sntch-enrollment-test-")
        self.addCleanup(temporary.cleanup)
        self.temp = Path(temporary.name)
        self.root = self.temp / "inventory"
        self.key_file = self.temp / "admin.key"
        self.key_file.write_text(ADMIN_KEY + "\n", encoding="ascii")
        if os.name == "posix":
            self.key_file.chmod(0o600)
        self.patches = [
            patch.object(enrollment.sntch_tls, "issue", side_effect=fake_issue),
            patch.object(enrollment.sntch_tls, "load_client_bundle", side_effect=fake_load_client_bundle),
            patch.object(enrollment.sntch_tls, "openssl", return_value=(
                b"X509v3 Subject Alternative Name:\n"
                b"    IP Address:192.168.4.1, URI:urn:sntch:controller:sntch-001122334455\n"
            )),
            patch.object(enrollment.sntch_tls, "validate_key"),
        ]
        self.mocks = [item.start() for item in self.patches]
        self.addCleanup(lambda: [item.stop() for item in reversed(self.patches)])

    def register(self, **overrides):
        values = dict(
            base_mac=BASE_MAC,
            address=ADDRESS,
            operator="operator-example",
            authorized_by="approver-example",
            approval_reference="AUTH-123",
            identity_verified_by="independent-reviewer",
            identity_evidence_reference="EFUSE-EVIDENCE-1",
            admin_key_file=self.key_file,
            inventory_root=self.root,
            confirmation=f"REGISTER {DEVICE}",
            days=90,
            efuse_verified=True,
        )
        values.update(overrides)
        return enrollment.register_controller(**values)

    def test_mac_mapping_is_direct_not_reversed(self):
        self.assertEqual(enrollment.hardware_id_from_mac(BASE_MAC), DEVICE)
        self.assertEqual(enrollment.hardware_id_from_mac("001122334455"), DEVICE)
        self.assertNotEqual(DEVICE, "sntch-554433221100")

    def test_invalid_mac_and_unverified_or_wrong_confirmation_refuse_before_issuance(self):
        for values, message in (
            ({"base_mac": "00:11:22:33:44:5g"}, "base MAC"),
            ({"base_mac": "00:00:00:00:00:00"}, "unicast"),
            ({"efuse_verified": False}, "eFuse identity verifier"),
            ({"identity_verified_by": "operator-example"}, "independent from"),
            ({"identity_evidence_reference": ""}, "identity evidence"),
            ({"confirmation": "REGISTER sntch-554433221100"}, "confirmation"),
        ):
            with self.subTest(values=values), self.assertRaisesRegex(ValueError, message):
                self.register(**values)
        self.mocks[0].assert_not_called()
        self.assertFalse(self.root.exists())

    def test_missing_admin_authorization_refuses_before_writes(self):
        with self.assertRaisesRegex(ValueError, "administrator key"):
            self.register(admin_key_file=self.temp / "missing.key")
        self.mocks[0].assert_not_called()
        self.assertFalse(self.root.exists())

    def test_certificate_must_bind_the_direct_firmware_identity_uri(self):
        with patch.object(
            enrollment.sntch_tls,
            "openssl",
            return_value=b"X509v3 Subject Alternative Name:\n    URI:urn:sntch:controller:sntch-554433221100\n",
        ):
            with self.assertRaisesRegex(ValueError, "identity URI SAN"):
                self.register()
        self.assertFalse((self.root / DEVICE).exists())

    def test_verify_does_not_create_a_missing_inventory_root(self):
        with self.assertRaisesRegex(ValueError, "does not exist"):
            enrollment.verify_entry(
                inventory_root=self.root,
                hardware_id=DEVICE,
                admin_key_file=self.key_file,
            )
        self.assertFalse(self.root.exists())

    def test_duplicate_entry_is_not_overwritten(self):
        self.register()
        record = self.root / DEVICE / "registration.json"
        original = record.read_bytes()
        with self.assertRaises(FileExistsError):
            self.register()
        self.assertEqual(record.read_bytes(), original)
        self.assertEqual(self.mocks[0].call_count, 1)

    def test_entry_hmac_authenticates_canonical_metadata_and_detects_tampering(self):
        metadata, public_bundle = self.register()
        verified, verified_bundle = enrollment.verify_entry(
            inventory_root=self.root,
            hardware_id=DEVICE,
            admin_key_file=self.key_file,
        )
        self.assertEqual(verified, metadata)
        self.assertEqual(verified_bundle, public_bundle)

        record = self.root / DEVICE / "registration.json"
        envelope = json.loads(record.read_text(encoding="utf-8"))
        envelope["metadata"]["approvalReference"] = "TAMPERED"
        record.write_text(json.dumps(envelope), encoding="utf-8")
        record.chmod(0o600)
        with self.assertRaisesRegex(ValueError, "HMAC"):
            enrollment.verify_entry(
                inventory_root=self.root,
                hardware_id=DEVICE,
                admin_key_file=self.key_file,
            )

    def test_android_qr_export_requires_and_uses_authenticated_registration(self):
        self.register()
        payload = enrollment.trust_qr_payload(
            inventory_root=self.root,
            hardware_id=DEVICE,
            admin_key_file=self.key_file,
            min_days=7,
        )
        envelope = json.loads(payload)
        self.assertEqual(envelope["type"], "sntch-controller-trust")
        self.assertEqual(envelope["trust"]["hardwareId"], DEVICE)
        self.assertEqual(envelope["certificatePem"], LEAF.decode("ascii"))
        self.assertNotIn(ADMIN_KEY, payload)
        self.assertNotIn("hmacSha256", payload)
        self.assertNotIn("server-key.pem", payload)

        registration = self.root / DEVICE / "registration.json"
        data = json.loads(registration.read_text(encoding="utf-8"))
        data["metadata"]["operator"] = "unauthorized-edit"
        registration.write_text(json.dumps(data), encoding="utf-8")
        registration.chmod(0o600)
        with self.assertRaisesRegex(ValueError, "HMAC"):
            enrollment.trust_qr_payload(
                inventory_root=self.root,
                hardware_id=DEVICE,
                admin_key_file=self.key_file,
                min_days=7,
            )

    def prototype_enroll(self, **overrides):
        values = dict(
            port="/dev/ttyUSB-test",
            address=ADDRESS,
            administrator="prototype-admin",
            admin_key_file=self.key_file,
            inventory_root=self.root,
            confirmation=f"APPROVE PROTOTYPE ENROLLMENT {DEVICE}",
            days=90,
        )
        values.update(overrides)
        with patch.object(
            enrollment, "capture_efuse_identity",
            return_value=(BASE_MAC.replace(":", ""), {
                "method": "esptool read_mac",
                "capturedAt": "2026-12-03T12:00:00+00:00",
            }),
        ):
            return enrollment.register_prototype_controller(**values)

    def test_prototype_capture_uses_only_read_mac_and_requires_one_mac_result(self):
        with patch.object(
            enrollment.subprocess,
            "run",
            return_value=subprocess.CompletedProcess(
                ["esptool"], 0,
                "MAC: 00:11:22:33:44:55\nMAC: 00:11:22:33:44:55\n", "",
            ),
        ) as run:
            mac, evidence = enrollment.capture_efuse_identity(
                "/dev/ttyUSB0", executable="esptool",
            )
        self.assertEqual(mac, BASE_MAC.replace(":", ""))
        self.assertEqual(evidence["method"], "esptool read_mac")
        self.assertEqual(run.call_args.args[0], ["esptool", "--port", "/dev/ttyUSB0", "read_mac"])
        self.assertFalse(run.call_args.kwargs["check"])

        with patch.object(
            enrollment.subprocess,
            "run",
            return_value=subprocess.CompletedProcess(
                ["esptool"], 0,
                "MAC: 00:11:22:33:44:55\nMAC: 00:11:22:33:44:56\n", "",
            ),
        ):
            with self.assertRaisesRegex(ValueError, "one unambiguous factory MAC"):
                enrollment.capture_efuse_identity("/dev/ttyUSB0", executable="esptool")

    def test_prototype_esptool_resolution_uses_existing_platformio_environment(self):
        with patch.object(enrollment.shutil, "which", return_value=None):
            with patch.object(Path, "is_file", return_value=True):
                self.assertEqual(
                    enrollment._esptool_executable(),
                    str(Path.home() / ".platformio" / "packages" / "tool-esptool" / "esptool"),
                )

    def test_prototype_enrollment_is_separate_authenticated_and_exports_android_trust(self):
        metadata, public_bundle = self.prototype_enroll()
        self.assertEqual(metadata["enrollmentMode"], "prototype")
        self.assertRegex(metadata["enrollmentReference"], r"^prototype-[0-9a-f]{16}$")
        self.assertEqual(metadata["approvedBy"], "prototype-admin")
        self.assertEqual(metadata["approvalMethod"], "local-console-confirmation-and-admin-key")
        self.assertEqual(metadata["identityEvidence"]["baseMac"], BASE_MAC.replace(":", ""))
        self.assertEqual(metadata["approvedAt"], metadata["registeredAt"])
        self.assertTrue((public_bundle / "controller.pem").is_file())

        verified, _ = enrollment.verify_entry(
            inventory_root=self.root,
            hardware_id=DEVICE,
            admin_key_file=self.key_file,
            prototype=True,
        )
        self.assertEqual(verified, metadata)
        with self.assertRaisesRegex(ValueError, "independent eFuse"):
            enrollment.verify_entry(
                inventory_root=self.root,
                hardware_id=DEVICE,
                admin_key_file=self.key_file,
            )
        payload = json.loads(enrollment.trust_qr_payload(
            inventory_root=self.root,
            hardware_id=DEVICE,
            admin_key_file=self.key_file,
            prototype=True,
        ))
        self.assertEqual(payload["trust"]["hardwareId"], DEVICE)
        self.assertNotIn(ADMIN_KEY, json.dumps(payload))

    def test_prototype_requires_explicit_local_admin_confirmation(self):
        with self.assertRaisesRegex(ValueError, "confirmation"):
            self.prototype_enroll(confirmation="not approved")
        self.assertFalse(self.root.exists())

    @unittest.skipUnless(os.name == "posix", "POSIX permission checks")
    def test_created_paths_are_protected_and_public_bundle_excludes_secrets(self):
        _, public_bundle = self.register()
        entry = self.root / DEVICE
        self.assertEqual(self.root.stat().st_mode & 0o777, 0o700)
        self.assertEqual(entry.stat().st_mode & 0o777, 0o700)
        for path in entry.rglob("*"):
            if path.is_dir():
                self.assertEqual(path.stat().st_mode & 0o777, 0o700)
            else:
                self.assertEqual(path.stat().st_mode & 0o777, 0o600)
        self.assertEqual(sorted(path.name for path in public_bundle.iterdir()),
                         ["controller.pem", "trust.json"])
        self.assertTrue((entry / "private/server-key.pem").is_file())
        serialized = (entry / "registration.json").read_text(encoding="utf-8")
        self.assertNotIn(ADMIN_KEY, serialized)
        self.assertNotIn("synthetic private key", serialized)

    @unittest.skipUnless(os.name == "posix", "POSIX symlink checks")
    def test_admin_key_symlink_is_rejected(self):
        link = self.temp / "admin-link"
        link.symlink_to(self.key_file)
        with self.assertRaisesRegex(ValueError, "symlinks"):
            self.register(admin_key_file=link)
        self.assertFalse(self.root.exists())

    @unittest.skipUnless(os.name == "posix", "POSIX mode checks")
    def test_admin_key_must_be_mode_0600(self):
        self.key_file.chmod(0o640)
        with self.assertRaisesRegex(ValueError, "mode 0600"):
            self.register()
        self.assertFalse(self.root.exists())

    @unittest.skipUnless(os.name == "posix", "POSIX permission checks")
    def test_reads_admin_key_from_existing_private_provisioning_env(self):
        env_file = self.temp / "credentials.env"
        env_file.write_text(
            "SNTCH_AP_PASSWORD=private-ap-value\n"
            "SNTCH_TEACHER_PIN=12345678\n"
            f"SNTCH_HARDWARE_ADMIN_KEY={ADMIN_KEY}\n",
            encoding="ascii",
        )
        env_file.chmod(0o600)
        self.assertEqual(enrollment.read_admin_key(env_file), ADMIN_KEY.encode("ascii"))

    @unittest.skipUnless(os.name == "posix", "POSIX permission checks")
    def test_rejects_duplicate_admin_keys_in_provisioning_env(self):
        env_file = self.temp / "duplicate-credentials.env"
        env_file.write_text(
            f"SNTCH_HARDWARE_ADMIN_KEY={ADMIN_KEY}\n"
            f"SNTCH_HARDWARE_ADMIN_KEY={ADMIN_KEY}\n",
            encoding="ascii",
        )
        env_file.chmod(0o600)
        with self.assertRaisesRegex(ValueError, "duplicate"):
            enrollment.read_admin_key(env_file)


if __name__ == "__main__":
    unittest.main()
