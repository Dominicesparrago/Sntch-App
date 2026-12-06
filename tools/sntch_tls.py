#!/usr/bin/env python3
"""Issue and check a device-specific SNTCH TLS certificate offline."""

import argparse
import hashlib
import hmac
import http.client
import ipaddress
import json
import os
from pathlib import Path
import re
import ssl
import subprocess
import sys
import tempfile


MAX_PEM = 16384
MAX_RESPONSE = 4096
HARDWARE_ID = re.compile(r"sntch-[0-9a-f]{12}")
FINGERPRINT = re.compile(r"[0-9a-f]{64}")
CERTIFICATE = re.compile(
    rb"-----BEGIN CERTIFICATE-----\s+[A-Za-z0-9+/=\r\n]+-----END CERTIFICATE-----"
)
KEY_MARKERS = (b"PRIVATE KEY", b"EC PRIVATE KEY", b"RSA PRIVATE KEY")


def openssl(*arguments, data=None):
    result = subprocess.run(
        ["openssl", *map(str, arguments)], input=data, stdout=subprocess.PIPE,
        stderr=subprocess.PIPE, timeout=15, check=False,
    )
    if result.returncode != 0:
        raise ValueError(f"OpenSSL {arguments[0]} failed")
    return result.stdout


def read_bounded(path, limit):
    with path.open("rb") as source:
        data = source.read(limit + 1)
    if not data or len(data) > limit or b"\x00" in data:
        raise ValueError(f"{path.name} is empty, malformed or larger than {limit} bytes")
    return data


def read_private_key(path):
    if path.is_symlink() or not path.is_file():
        raise ValueError("the private key must be a regular file")
    if os.name == "posix" and path.stat().st_mode & 0o077:
        raise ValueError("restrict the private key to its owner, for example with chmod 600")
    data = read_bounded(path, MAX_PEM)
    if b"ENCRYPTED" in data or not any(
        data.startswith(b"-----BEGIN " + marker + b"-----") for marker in KEY_MARKERS
    ):
        raise ValueError("use an unencrypted PEM server key in the protected provisioning folder")
    return data


def leaf_certificate(data):
    certificates = CERTIFICATE.findall(data)
    if not certificates or CERTIFICATE.sub(b"", data).strip():
        raise ValueError("expected a leaf certificate followed by optional PEM chain certificates")
    return certificates[0] + b"\n"


def ipv4(value):
    try:
        if not isinstance(value, str):
            raise ValueError
        address = ipaddress.IPv4Address(value)
        if address.is_unspecified or address.is_multicast or address.is_reserved:
            raise ValueError
    except (ValueError, TypeError) as error:
        raise ValueError("address must be a unicast IPv4 address") from error
    return str(address)


def hardware_id(value):
    if not isinstance(value, str) or not HARDWARE_ID.fullmatch(value):
        raise ValueError("expected an ESP32 hardware identifier such as sntch-001122334455")
    return value


def hardware_id_from_base_mac(base_mac):
    """Format a verified six-byte eFuse base MAC as the firmware hardware ID."""
    if not isinstance(base_mac, bytes) or len(base_mac) != 6:
        raise ValueError("expected a verified six-byte eFuse base MAC")
    return f"sntch-{int.from_bytes(base_mac, byteorder='big'):012x}"


def validate_certificate(certificate, address, expected_hardware_id, anchor=None, min_days=0):
    leaf = leaf_certificate(certificate)
    address = ipv4(address)
    expected_hardware_id = hardware_id(expected_hardware_id)
    san = openssl("x509", "-noout", "-ext", "subjectAltName", data=leaf)
    if not re.search(rb"(?:^|[,\s])IP Address:" + re.escape(address.encode()) + rb"(?:$|[,\s])", san):
        raise ValueError("server leaf requires the controller IPv4 address in an IP SAN")
    uri_names = re.findall(rb"(?:^|[,\s])URI:([^,\s]+)", san)
    expected_uri = f"urn:sntch:controller:{expected_hardware_id}".encode("ascii")
    if uri_names != [expected_uri]:
        raise ValueError("server leaf requires exactly the expected controller identity URI SAN")
    with tempfile.TemporaryDirectory(prefix="sntch-tls-verify-") as staging:
        directory = Path(staging)
        trusted = directory / "anchor.pem"
        chain = directory / "chain.pem"
        trust_material = anchor if anchor is not None else leaf
        leaf_certificate(trust_material)
        trusted.write_bytes(trust_material)
        chain.write_bytes(certificate)
        try:
            openssl("verify", "-trusted", trusted, "-untrusted", chain, "-partial_chain",
                    "-check_ss_sig", "-auth_level", "2", "-purpose", "sslserver",
                    "-verify_ip", address, data=leaf)
        except ValueError as error:
            raise ValueError("certificate chain, validity period or server purpose is invalid") from error
    if min_days:
        try:
            openssl("x509", "-checkend", str(min_days * 86400), "-noout", data=leaf)
        except ValueError as error:
            raise ValueError(f"certificate expires within {min_days} days") from error
    return leaf


def validate_key(leaf, key):
    certificate_key = openssl("x509", "-pubkey", "-noout", data=leaf)
    private_public_key = openssl("pkey", "-passin", "pass:", "-pubout", data=key)
    if not hmac.compare_digest(certificate_key, private_public_key):
        raise ValueError("the certificate and private key do not match")


def certificate_sha256(leaf):
    return hashlib.sha256(ssl.PEM_cert_to_DER_cert(leaf.decode("ascii"))).hexdigest()


def issue(bundle, device, address, days):
    device = hardware_id(device)
    address = ipv4(address)
    if not 1 <= days <= 365:
        raise ValueError("choose a certificate lifetime of 1 to 365 days")
    bundle.mkdir(mode=0o700)
    private_dir = bundle / "private"
    client_dir = bundle / "client"
    private_dir.mkdir(mode=0o700)
    client_dir.mkdir(mode=0o700)
    key = private_dir / "server-key.pem"
    certificate = client_dir / "controller.pem"
    key.touch(mode=0o600, exist_ok=False)
    openssl("req", "-x509", "-newkey", "ec", "-pkeyopt", "ec_paramgen_curve:P-256",
            "-sha256", "-noenc", "-days", days, "-config", os.devnull,
            "-subj", f"/CN={device}",
            "-addext", f"subjectAltName=IP:{address},URI:urn:sntch:controller:{device}",
            "-addext", "basicConstraints=critical,CA:FALSE", "-addext", "keyUsage=critical,digitalSignature",
            "-addext", "extendedKeyUsage=serverAuth", "-keyout", key, "-out", certificate)
    leaf = validate_certificate(read_bounded(certificate, MAX_PEM), address, device)
    validate_key(leaf, read_private_key(key))
    metadata = dict(version=1, hardwareId=device, address=address, certificateSha256=certificate_sha256(leaf))
    with (client_dir / "trust.json").open("x", encoding="utf-8") as stream:
        json.dump(metadata, stream, indent=2)
        stream.write("\n")
    return metadata


def load_client_bundle(bundle, min_days=0):
    metadata = json.loads(read_bounded(bundle / "trust.json", 1024))
    if not isinstance(metadata, dict) or type(metadata.get("version")) is not int or metadata["version"] != 1:
        raise ValueError("unsupported trust record version")
    hardware_id(metadata.get("hardwareId"))
    leaf = validate_certificate(read_bounded(bundle / "controller.pem", MAX_PEM),
                                ipv4(metadata.get("address")), metadata["hardwareId"],
                                min_days=min_days)
    expected = metadata.get("certificateSha256")
    if not isinstance(expected, str) or not FINGERPRINT.fullmatch(expected) or not hmac.compare_digest(
        certificate_sha256(leaf), expected
    ):
        raise ValueError("public certificate does not match the provisioned fingerprint")
    return metadata, leaf


def client_context(leaf):
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
    context.minimum_version = ssl.TLSVersion.TLSv1_2
    context.verify_flags |= ssl.VERIFY_X509_PARTIAL_CHAIN
    context.load_verify_locations(cadata=leaf.decode("ascii"))
    return context


def verify_peer(connection, expected, address, expected_hardware_id):
    peer = connection.sock.getpeercert(binary_form=True)
    if not hmac.compare_digest(hashlib.sha256(peer).hexdigest(), expected):
        raise ValueError("connected certificate does not match the provisioned fingerprint")
    validate_certificate(ssl.DER_cert_to_PEM_cert(peer).encode("ascii"),
                         address, expected_hardware_id)


def probe(client_bundle, port, timeout):
    metadata, leaf = load_client_bundle(client_bundle)
    context = client_context(leaf)
    connection = http.client.HTTPSConnection(metadata["address"], port, timeout=timeout, context=context)
    try:
        connection.connect()
        tls_version = connection.sock.version()
        verify_peer(connection, metadata["certificateSha256"], metadata["address"],
                    metadata["hardwareId"])
        connection.request("GET", "/api/v2/capabilities", headers={"Connection": "close"})
        response = connection.getresponse()
        if response.status != 200:
            raise ValueError(f"controller returned HTTP {response.status}")
        data = response.read(MAX_RESPONSE + 1)
        if len(data) > MAX_RESPONSE:
            raise ValueError("capabilities response exceeds the expected size")
        capabilities = json.loads(data)
        if not isinstance(capabilities, dict) or capabilities.get("ok") is not True or capabilities.get("protocol") != 2:
            raise ValueError("endpoint did not return valid v2 capabilities")
        if capabilities.get("hardwareId") != metadata["hardwareId"]:
            raise ValueError("controller hardware ID does not match the provisioned device")
        return tls_version
    finally:
        connection.close()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    issuance = commands.add_parser("issue", help="create protected build inputs and a separate public client bundle")
    issuance.add_argument("--output", required=True, type=Path, help="new directory outside version control")
    issuance.add_argument("--hardware-id", required=True)
    issuance.add_argument("--address", default="192.168.4.1")
    issuance.add_argument("--days", type=int, default=90)
    verification = commands.add_parser("verify", help="check a public client bundle offline")
    verification.add_argument("--client-bundle", required=True, type=Path)
    verification.add_argument("--private-key", type=Path, help="optionally verify matching protected build key")
    verification.add_argument("--min-days", type=int, choices=range(366), default=7, metavar="0..365")
    live = commands.add_parser("probe", help="read capabilities from an already provisioned controller")
    live.add_argument("--client-bundle", required=True, type=Path)
    live.add_argument("--port", type=int, default=443)
    args = parser.parse_args()
    try:
        if args.command == "issue":
            if args.output.resolve().is_relative_to(Path(__file__).resolve().parents[1]):
                raise ValueError("keep private provisioning material outside the SNTCH repository")
            metadata = issue(args.output, args.hardware_id, args.address, args.days)
            print(f'Issued the certificate for {metadata["hardwareId"]}.')
        elif args.command == "verify":
            metadata, leaf = load_client_bundle(args.client_bundle, args.min_days)
            if args.private_key:
                validate_key(leaf, read_private_key(args.private_key))
            print(f'Offline certificate checks passed for {metadata["hardwareId"]}.')
        else:
            if not 1 <= args.port <= 65535:
                raise ValueError("port must be within 1..65535")
            print(f"{probe(args.client_bundle, args.port, 5)} v2 capabilities verified.")
    except (OSError, ValueError, subprocess.SubprocessError, http.client.HTTPException) as error:
        parser.exit(1, f"TLS check failed: {error}\n")


if __name__ == "__main__":
    main()
