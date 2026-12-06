"""Focused offline tests for SNTCH's per-device TLS tooling."""

import http.client
import ipaddress
import json
import os
from pathlib import Path
import ssl
import tempfile
import unittest
from unittest.mock import patch

from embed_hardware_tls import embed, embed_registered
import sntch_enrollment
from sntch_enrollment import register_controller
from sntch_tls import (
    client_context,
    hardware_id_from_base_mac,
    issue,
    load_client_bundle,
    openssl,
    probe,
    read_private_key,
    validate_certificate,
)


DEVICE = "sntch-001122334455"
ADDRESS = "192.168.4.1"


def handshake(client_context_value, server_context, address):
    client_input, client_output = ssl.MemoryBIO(), ssl.MemoryBIO()
    server_input, server_output = ssl.MemoryBIO(), ssl.MemoryBIO()
    client = client_context_value.wrap_bio(client_input, client_output, server_hostname=address)
    server = server_context.wrap_bio(server_input, server_output, server_side=True)
    client_ready = server_ready = False
    for _ in range(20):
        if not client_ready:
            try:
                client.do_handshake()
                client_ready = True
            except ssl.SSLWantReadError:
                pass
        server_input.write(client_output.read())
        if not server_ready:
            try:
                server.do_handshake()
                server_ready = True
            except ssl.SSLWantReadError:
                pass
        client_input.write(server_output.read())
        if client_ready and server_ready:
            return client
    raise AssertionError("mock TLS handshake did not finish")


class TlsProvisioningTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory(prefix="sntch-tls-test-")
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        self.bundle = self.root / "first"
        self.metadata = issue(self.bundle, DEVICE, ADDRESS, 40)
        self.client_folder = self.bundle / "client"
        self.certificate = self.client_folder / "controller.pem"
        self.key_file = self.bundle / "private/server-key.pem"
        self.key = read_private_key(self.key_file)

    def test_bundle_metadata_and_permissions(self):
        metadata, leaf = load_client_bundle(self.client_folder, min_days=7)
        self.assertEqual(metadata, self.metadata)
        self.assertEqual(metadata["hardwareId"], DEVICE)
        self.assertEqual(ipaddress.IPv4Address(metadata["address"]), ipaddress.IPv4Address(ADDRESS))
        self.assertEqual(sorted(path.name for path in self.client_folder.iterdir()),
                         ["controller.pem", "trust.json"])
        self.assertTrue(leaf.startswith(b"-----BEGIN CERTIFICATE-----"))
        if os.name == "posix":
            self.assertEqual(self.key_file.stat().st_mode & 0o777, 0o600)
            self.key_file.chmod(0o644)
            with self.assertRaisesRegex(ValueError, "restrict the private key"):
                read_private_key(self.key_file)
        with self.assertRaises(FileExistsError):
            issue(self.bundle, DEVICE, ADDRESS, 45)

    def test_base_mac_uses_direct_low_48_bit_format(self):
        self.assertEqual(hardware_id_from_base_mac(bytes.fromhex("001122334455")),
                         "sntch-001122334455")
        with self.assertRaisesRegex(ValueError, "six-byte"):
            hardware_id_from_base_mac(bytes.fromhex("0011223344"))
        with self.assertRaisesRegex(ValueError, "six-byte"):
            hardware_id_from_base_mac("001122334455")

    def test_san_expiry_and_fingerprint_checks(self):
        with self.assertRaisesRegex(ValueError, "IP SAN"):
            validate_certificate(self.certificate.read_bytes(), "192.168.4.10", DEVICE)
        with self.assertRaisesRegex(ValueError, "expires within"):
            load_client_bundle(self.client_folder, min_days=80)
        trust = self.client_folder / "trust.json"
        trust.write_text(json.dumps(self.metadata | {"certificateSha256": "0" * 64}))
        with self.assertRaisesRegex(ValueError, "fingerprint"):
            load_client_bundle(self.client_folder)

    def test_bundle_and_certificate_reject_mismatched_identity_uri(self):
        other = self.root / "other"
        other_metadata = issue(other, "sntch-554433221100", ADDRESS, 40)
        other_certificate = (other / "client/controller.pem").read_bytes()
        with self.assertRaisesRegex(ValueError, "identity URI SAN"):
            validate_certificate(other_certificate, ADDRESS, DEVICE)

        (self.client_folder / "controller.pem").write_bytes(other_certificate)
        (self.client_folder / "trust.json").write_text(json.dumps(
            self.metadata | {"certificateSha256": other_metadata["certificateSha256"]}
        ))
        with self.assertRaisesRegex(ValueError, "identity URI SAN"):
            load_client_bundle(self.client_folder)

    def test_embed_refuses_wrong_key_and_existing_header(self):
        other = self.root / "other"
        issue(other, "sntch-554433221100", ADDRESS, 40)
        output = self.root / "generated.h"
        certificate = self.certificate.read_bytes()
        other_key = read_private_key(other / "private/server-key.pem")
        with self.assertRaisesRegex(ValueError, "do not match"):
            embed(certificate, other_key, output, ADDRESS, DEVICE)
        self.assertFalse(output.exists())
        embed(certificate, self.key, output, ADDRESS, DEVICE)
        original = output.read_bytes()
        if os.name == "posix":
            self.assertEqual(output.stat().st_mode & 0o777, 0o600)
        with self.assertRaisesRegex(ValueError, "already exists"):
            embed(certificate, self.key, output, ADDRESS, DEVICE)
        self.assertEqual(output.read_bytes(), original)
        embed(certificate, self.key, output, ADDRESS, DEVICE, replace=True)
        self.assertEqual(output.read_bytes(), original)

    def test_embed_rejects_certificate_for_different_hardware_id(self):
        other = self.root / "other"
        issue(other, "sntch-554433221100", ADDRESS, 40)
        output = self.root / "wrong-device.h"
        with self.assertRaisesRegex(ValueError, "identity URI SAN"):
            embed((other / "client/controller.pem").read_bytes(),
                  read_private_key(other / "private/server-key.pem"),
                  output, ADDRESS, DEVICE)
        self.assertFalse(output.exists())

    def test_firmware_embedding_requires_matching_authenticated_inventory(self):
        admin_key_file = self.root / "admin.key"
        admin_key_file.write_text("b" * 64 + "\n", encoding="ascii")
        if os.name == "posix":
            admin_key_file.chmod(0o600)
        inventory = self.root / "inventory"
        metadata, client_bundle = register_controller(
            base_mac=bytes.fromhex("001122334455").hex(),
            address=ADDRESS,
            operator="test-operator",
            authorized_by="test-admin",
            approval_reference="TEST-APPROVAL",
            identity_verified_by="test-independent-verifier",
            identity_evidence_reference="TEST-EFUSE-EVIDENCE",
            admin_key_file=admin_key_file,
            inventory_root=inventory,
            confirmation=f"REGISTER {DEVICE}",
            days=40,
            efuse_verified=True,
        )
        self.assertEqual(metadata["hardwareId"], DEVICE)

        output = self.root / "registered.h"
        with self.assertRaisesRegex(ValueError, "authorized device registration"):
            embed_registered(
                self.certificate.read_bytes(),
                self.key,
                output,
                ADDRESS,
                DEVICE,
                inventory,
                admin_key_file,
            )
        self.assertFalse(output.exists())

        entry = inventory / DEVICE
        embed_registered(
            (client_bundle / "controller.pem").read_bytes(),
            read_private_key(entry / "private/server-key.pem"),
            output,
            ADDRESS,
            DEVICE,
            inventory,
            admin_key_file,
        )
        self.assertTrue(output.is_file())

    def test_firmware_embedding_accepts_explicitly_selected_prototype_entry(self):
        admin_key_file = self.root / "prototype-admin.key"
        admin_key_file.write_text("c" * 64 + "\n", encoding="ascii")
        if os.name == "posix":
            admin_key_file.chmod(0o600)
        inventory = self.root / "prototype-inventory"
        with patch.object(
            sntch_enrollment,
            "capture_efuse_identity",
            return_value=("001122334455", {
                "method": "esptool read_mac",
                "capturedAt": "2026-12-03T12:00:00+00:00",
            }),
        ):
            _, client_bundle = sntch_enrollment.register_prototype_controller(
                port="/dev/ttyUSB-test",
                address=ADDRESS,
                administrator="prototype-admin",
                admin_key_file=admin_key_file,
                inventory_root=inventory,
                confirmation=f"APPROVE PROTOTYPE ENROLLMENT {DEVICE}",
                days=40,
            )
        entry = inventory / DEVICE
        output = self.root / "prototype-registered.h"
        with self.assertRaisesRegex(ValueError, "independent eFuse"):
            embed_registered(
                (client_bundle / "controller.pem").read_bytes(),
                read_private_key(entry / "private/server-key.pem"),
                output,
                ADDRESS,
                DEVICE,
                inventory,
                admin_key_file,
            )
        embed_registered(
            (client_bundle / "controller.pem").read_bytes(),
            read_private_key(entry / "private/server-key.pem"),
            output,
            ADDRESS,
            DEVICE,
            inventory,
            admin_key_file,
            prototype=True,
        )
        self.assertTrue(output.is_file())

    def test_platform_tls_rejects_wrong_address_and_untrusted_cert(self):
        _, leaf = load_client_bundle(self.client_folder)
        server = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        server.load_cert_chain(self.certificate, self.key_file)
        client = handshake(client_context(leaf), server, ADDRESS)
        self.assertEqual(
            client.getpeercert()["subjectAltName"],
            (("IP Address", ADDRESS), ("URI", f"urn:sntch:controller:{DEVICE}")),
        )
        with self.assertRaises(ssl.SSLCertVerificationError):
            handshake(client_context(leaf), server, "192.168.4.2")
        other = self.root / "other"
        issue(other, "sntch-554433221100", ADDRESS, 40)
        server.load_cert_chain(other / "client/controller.pem", other / "private/server-key.pem")
        with self.assertRaises(ssl.SSLCertVerificationError):
            handshake(client_context(leaf), server, ADDRESS)

    def test_organization_ca_can_validate_and_embed_leaf(self):
        root_key, root_pem = self.root / "root.key", self.root / "root.pem"
        request, leaf_pem = self.root / "device.csr", self.root / "device.pem"
        extensions = self.root / "leaf.cnf"
        extensions.write_text(
            f"subjectAltName=IP:{ADDRESS}\nextendedKeyUsage=serverAuth\nbasicConstraints=CA:FALSE\n"
        )
        openssl("req", "-x509", "-newkey", "ec", "-pkeyopt", "ec_paramgen_curve:P-256",
                "-noenc", "-days", 40, "-config", os.devnull, "-subj", "/CN=Test CA only",
                "-addext", "basicConstraints=critical,CA:TRUE", "-addext", "keyUsage=critical,keyCertSign",
                "-keyout", root_key, "-out", root_pem)
        openssl("req", "-new", "-key", self.key_file, "-subj", f"/CN={DEVICE}",
                "-config", os.devnull, "-out", request)
        openssl("x509", "-req", "-in", request, "-CA", root_pem, "-CAkey", root_key,
                "-set_serial", "1", "-days", 30, "-extfile", extensions, "-out", leaf_pem)
        leaf = leaf_pem.read_bytes()
        with self.assertRaisesRegex(ValueError, "identity URI SAN"):
            validate_certificate(leaf, ADDRESS, DEVICE, anchor=root_pem.read_bytes())
        extensions.write_text(
            f"subjectAltName=IP:{ADDRESS},URI:urn:sntch:controller:{DEVICE}\n"
            "extendedKeyUsage=serverAuth\nbasicConstraints=CA:FALSE\n"
        )
        openssl("x509", "-req", "-in", request, "-CA", root_pem, "-CAkey", root_key,
                "-set_serial", "2", "-days", 30, "-extfile", extensions, "-out", leaf_pem)
        leaf = leaf_pem.read_bytes()
        with self.assertRaisesRegex(ValueError, "certificate chain"):
            validate_certificate(leaf, ADDRESS, DEVICE, anchor=self.certificate.read_bytes())
        output = self.root / "ca-generated.h"
        embed(leaf, self.key, output, ADDRESS, DEVICE, anchor=root_pem.read_bytes())
        self.assertTrue(output.is_file())

    def test_probe_only_reads_after_tls_and_checks_protocol_and_identity(self):
        der = ssl.PEM_cert_to_DER_cert(self.certificate.read_text())
        with patch.object(http.client, "HTTPSConnection") as connection:
            transport = connection.return_value
            transport.sock.getpeercert.return_value = der
            transport.sock.version.return_value = "TLSv1.2"
            response = transport.getresponse.return_value
            response.status = 200
            response.read.return_value = json.dumps({
                "ok": True, "protocol": 2, "hardwareId": DEVICE,
            }).encode()
            self.assertEqual(probe(self.client_folder, 443, 5), "TLSv1.2")
            transport.request.assert_called_once_with(
                "GET", "/api/v2/capabilities", headers={"Connection": "close"})
            response.read.return_value = b'{"ok":true,"protocol":2,"hardwareId":"sntch-554433221100"}'
            with self.assertRaisesRegex(ValueError, "hardware ID"):
                probe(self.client_folder, 443, 5)
            transport.request.reset_mock()
            transport.sock.getpeercert.return_value = b"wrong DER"
            with self.assertRaisesRegex(ValueError, "fingerprint"):
                probe(self.client_folder, 443, 5)
            transport.request.assert_not_called()


if __name__ == "__main__":
    unittest.main()
