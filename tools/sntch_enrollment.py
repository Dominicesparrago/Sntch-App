#!/usr/bin/env python3
"""Create or verify an append-only, operator-authorized controller inventory entry."""

import argparse
import ctypes
import datetime as dt
import errno
import hashlib
import hmac
import json
import os
from pathlib import Path
import re
import shutil
import stat
import subprocess
import sys
import tempfile
import uuid

import sntch_tls


MAC = re.compile(r"(?:[0-9a-fA-F]{12}|[0-9a-fA-F]{2}(?P<sep>[:-])(?:[0-9a-fA-F]{2}(?P=sep)){4}[0-9a-fA-F]{2})")
KEY = re.compile(r"[0-9a-f]{64}")
REGISTRATION_VERSION = 1
EFUSE_ASSERTION = (
    "The listed identity verifier attests that the supplied base MAC came from an "
    "independent eFuse identity check."
)


def canonical_mac(value):
    """Return the eFuse base MAC as lowercase hex in canonical octet order."""
    if not isinstance(value, str) or not MAC.fullmatch(value):
        raise ValueError("eFuse base MAC must be 12 hex digits or six consistently separated octets")
    result = value.replace(":", "").replace("-", "").lower()
    octets = bytes.fromhex(result)
    if not any(octets) or all(octet == 0xff for octet in octets) or octets[0] & 1:
        raise ValueError("eFuse base MAC must be a unicast, nonzero MAC address")
    return result


def hardware_id_from_mac(value):
    """Match the controller's canonical MAC octet order."""
    return "sntch-" + canonical_mac(value)


def _reject_symlink_components(path):
    path = Path(os.path.abspath(os.fspath(path)))
    for component in reversed((path, *path.parents)):
        try:
            mode = component.lstat().st_mode
        except FileNotFoundError:
            continue
        if stat.S_ISLNK(mode):
            raise ValueError(f"symlinks are not allowed in protected paths: {component.name}")
    return path


def read_admin_key(path):
    """Read the separately provisioned 64-hex admin key without following symlinks."""
    if os.name != "posix":
        raise ValueError("administrator key permissions require a POSIX filesystem")
    path = _reject_symlink_components(path)
    flags = os.O_RDONLY | getattr(os, "O_NOFOLLOW", 0)
    try:
        descriptor = os.open(path, flags)
    except OSError as error:
        raise ValueError("cannot open the protected administrator key file") from error
    try:
        info = os.fstat(descriptor)
        if not stat.S_ISREG(info.st_mode) or stat.S_IMODE(info.st_mode) != 0o600:
            raise ValueError("administrator key file must be regular and mode 0600")
        if info.st_uid != os.getuid():
            raise ValueError("administrator key file must be owned by the current operator")
        with os.fdopen(descriptor, "rb", closefd=False) as stream:
            raw = stream.read(256)
        if len(raw) >= 256:
            raise ValueError("administrator key file is malformed")
    finally:
        os.close(descriptor)

    try:
        text = raw.decode("ascii")
    except UnicodeDecodeError as error:
        raise ValueError("administrator key file must contain ASCII") from error
    direct = text[:-1] if text.endswith("\n") else text
    if KEY.fullmatch(direct):
        value = direct
    else:
        value = None
        for line in text.splitlines():
            if not line or line.lstrip().startswith("#"):
                continue
            assignment = re.fullmatch(r"(?:export )?([A-Za-z_][A-Za-z0-9_]*)=([^\r\n]*)", line)
            if assignment is None:
                raise ValueError("administrator key file must use plain environment assignments")
            if assignment.group(1) == "SNTCH_HARDWARE_ADMIN_KEY":
                if value is not None:
                    raise ValueError("administrator key file contains duplicate administrator keys")
                value = assignment.group(2)
    if not isinstance(value, str) or not KEY.fullmatch(value):
        raise ValueError("administrator key must be 64 lowercase hex characters or an assignment")
    return value.encode("ascii")


def _canonical_json(value):
    return json.dumps(
        value, ensure_ascii=False, sort_keys=True, separators=(",", ":"), allow_nan=False,
    ).encode("utf-8")


def _hmac_hex(key, metadata):
    return hmac.new(key, _canonical_json(metadata), hashlib.sha256).hexdigest()


def _check_text(value, label):
    if not isinstance(value, str) or not value.strip() or len(value) > 256:
        raise ValueError(f"{label} is required and must be at most 256 characters")
    if any(ord(char) < 0x20 or ord(char) == 0x7f for char in value):
        raise ValueError(f"{label} must not contain control characters")
    return value.strip()


def _ensure_secure_root(path, *, create=True):
    if os.name != "posix":
        raise ValueError("protected inventory permissions require a POSIX filesystem")
    path = _reject_symlink_components(path)
    repository = Path(__file__).resolve().parents[1]
    if path == repository or path.is_relative_to(repository):
        raise ValueError("keep the protected enrollment inventory outside the repository")
    missing = []
    current = path
    while not current.exists():
        missing.append(current)
        current = current.parent
    if missing and not create:
        raise ValueError("inventory root does not exist")
    if not current.is_dir():
        raise ValueError("inventory root parent must be a directory")
    for directory in reversed(missing):
        directory.mkdir(mode=0o700)
        directory.chmod(0o700)
    info = path.lstat()
    if not stat.S_ISDIR(info.st_mode) or stat.S_IMODE(info.st_mode) != 0o700:
        raise ValueError("inventory root must be a real directory with mode 0700")
    if info.st_uid != os.getuid():
        raise ValueError("inventory root must be owned by the current operator")
    return path


def _read_regular(path, mode=None):
    path = _reject_symlink_components(path)
    info = path.lstat()
    if not stat.S_ISREG(info.st_mode):
        raise ValueError(f"{path.name} must be a regular file")
    if mode is not None and stat.S_IMODE(info.st_mode) != mode:
        raise ValueError(f"{path.name} must have mode {mode:04o}")
    return path.read_bytes()


def _assert_identity_uri(leaf, hardware_id):
    result = sntch_tls.openssl("x509", "-noout", "-ext", "subjectAltName", data=leaf)
    expected = f"urn:sntch:controller:{hardware_id}".encode("ascii")
    uris = re.findall(rb"(?:^|[, \t])URI:([^\s,]+)", result)
    if not any(hmac.compare_digest(uri, expected) for uri in uris):
        raise ValueError("TLS certificate is missing the exact controller identity URI SAN")


def _set_private_modes(directory):
    directory.chmod(0o700)
    for path in directory.rglob("*"):
        if path.is_symlink():
            raise ValueError("TLS issuer produced an unexpected symlink")
        if path.is_dir():
            path.chmod(0o700)
        elif path.is_file():
            path.chmod(0o600)
        else:
            raise ValueError("TLS issuer produced an unexpected file type")


def _fsync_tree(directory):
    for path in directory.rglob("*"):
        if path.is_file():
            descriptor = os.open(path, os.O_RDONLY | getattr(os, "O_NOFOLLOW", 0))
            try:
                os.fsync(descriptor)
            finally:
                os.close(descriptor)
    for path in sorted((directory, *directory.rglob("*")), key=lambda item: len(item.parts), reverse=True):
        if path.is_dir():
            descriptor = os.open(path, os.O_RDONLY | getattr(os, "O_DIRECTORY", 0))
            try:
                os.fsync(descriptor)
            finally:
                os.close(descriptor)


def _rename_directory_noreplace(source, destination):
    """Atomically publish a staged entry without replacing an existing registration."""
    if not sys.platform.startswith("linux"):
        raise OSError(errno.ENOTSUP, "atomic no-replace directory publication requires Linux")
    libc = ctypes.CDLL(None, use_errno=True)
    renameat2 = getattr(libc, "renameat2", None)
    if renameat2 is None:
        raise OSError(errno.ENOTSUP, "atomic no-replace directory publication is unavailable")
    renameat2.argtypes = (ctypes.c_int, ctypes.c_char_p, ctypes.c_int, ctypes.c_char_p, ctypes.c_uint)
    renameat2.restype = ctypes.c_int
    result = renameat2(-100, os.fsencode(source), -100, os.fsencode(destination), 1)  # RENAME_NOREPLACE
    if result != 0:
        error = ctypes.get_errno()
        raise OSError(error, os.strerror(error), os.fspath(destination))


def register_controller(
    *, base_mac, address, operator, authorized_by, approval_reference,
    identity_verified_by, identity_evidence_reference,
    admin_key_file, inventory_root, confirmation, days=90, efuse_verified=False,
):
    """Issue credentials and atomically append one authorized inventory entry."""
    base_mac = canonical_mac(base_mac)
    device = "sntch-" + base_mac
    address = sntch_tls.ipv4(address)
    operator = _check_text(operator, "operator")
    authorized_by = _check_text(authorized_by, "authorized-by")
    approval_reference = _check_text(approval_reference, "approval reference")
    identity_verified_by = _check_text(identity_verified_by, "identity verifier")
    identity_evidence_reference = _check_text(identity_evidence_reference, "identity evidence reference")
    if identity_verified_by.casefold() == operator.casefold():
        raise ValueError("eFuse identity verifier must be independent from the enrolling operator")
    if efuse_verified is not True:
        raise ValueError("the eFuse identity verifier must attest independent verification")
    if not 1 <= days <= 365:
        raise ValueError("certificate lifetime must be within 1..365 days")
    admin_key = read_admin_key(admin_key_file)
    required_confirmation = f"REGISTER {device}"
    if confirmation != required_confirmation:
        raise ValueError(f"confirmation must exactly match {required_confirmation}")

    root = _ensure_secure_root(inventory_root)
    destination = root / device
    if destination.exists() or destination.is_symlink():
        raise FileExistsError(f"controller already has an inventory entry: {device}")

    stage = Path(tempfile.mkdtemp(prefix=".enrollment-stage-", dir=root))
    try:
        issued = stage / "issued"
        issued_metadata = sntch_tls.issue(issued, device, address, days)
        public_metadata, leaf = sntch_tls.load_client_bundle(issued / "client")
        if public_metadata != issued_metadata:
            raise ValueError("TLS issuer metadata does not match the issued public trust bundle")
        if public_metadata.get("hardwareId") != device or public_metadata.get("address") != address:
            raise ValueError("TLS issuer identity does not match the verified controller inputs")
        _assert_identity_uri(leaf, device)

        # Keep the TLS server key in the protected local inventory. The client bundle
        # is the only exportable material; the admin key is never copied into the entry.
        os.replace(issued / "private", stage / "private")
        os.replace(issued / "client", stage / "client")
        issued.rmdir()
        metadata = {
            "version": REGISTRATION_VERSION,
            "baseMac": base_mac,
            "hardwareId": device,
            "address": address,
            "certificateSha256": public_metadata["certificateSha256"],
            "operator": operator,
            "authorizedBy": authorized_by,
            "approvalReference": approval_reference,
            "identityVerification": {
                "verifiedBy": identity_verified_by,
                "evidenceReference": identity_evidence_reference,
                "assertion": EFUSE_ASSERTION,
            },
            "registeredAt": dt.datetime.now(dt.timezone.utc).isoformat(timespec="seconds"),
            "efuseVerification": {
                "attested": True,
                "assertion": EFUSE_ASSERTION,
            },
        }
        envelope = {"metadata": metadata, "hmacSha256": _hmac_hex(admin_key, metadata)}
        record = stage / "registration.json"
        with record.open("x", encoding="utf-8") as stream:
            json.dump(envelope, stream, ensure_ascii=False, sort_keys=True, indent=2)
            stream.write("\n")

        _set_private_modes(stage)
        _fsync_tree(stage)
        _rename_directory_noreplace(stage, destination)
        parent_fd = os.open(root, os.O_RDONLY | getattr(os, "O_DIRECTORY", 0))
        try:
            os.fsync(parent_fd)
        finally:
            os.close(parent_fd)
        return metadata, destination / "client"
    finally:
        if stage.exists():
            shutil.rmtree(stage)


def _esptool_executable():
    system_esptool = shutil.which("esptool")
    if system_esptool:
        return system_esptool
    platformio_esptool = Path.home() / ".platformio" / "packages" / "tool-esptool" / "esptool"
    if platformio_esptool.is_file():
        return os.fspath(platformio_esptool)
    return "esptool"


def capture_efuse_identity(port, *, executable=None):
    """Read the factory base MAC through esptool's read-only read_mac command."""
    if not isinstance(port, str) or not port.strip() or len(port) > 256:
        raise ValueError("a serial port is required for eFuse identity capture")
    command = [executable or _esptool_executable(), "--port", port.strip(), "read_mac"]
    result = subprocess.run(
        command, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
        text=True, timeout=30, check=False,
    )
    if result.returncode:
        raise ValueError("esptool read_mac failed; no enrollment was created")
    matches = re.findall(
        r"(?i)\bMAC\s*:\s*((?:[0-9a-f]{2}[:-]){5}[0-9a-f]{2})\b",
        result.stdout + "\n" + result.stderr,
    )
    canonical = {canonical_mac(match) for match in matches}
    if len(canonical) != 1:
        raise ValueError("esptool did not return one unambiguous factory MAC; no enrollment was created")
    base_mac = canonical.pop()
    return base_mac, {
        "method": "esptool read_mac",
        "capturedAt": dt.datetime.now(dt.timezone.utc).isoformat(timespec="seconds"),
    }


def register_prototype_controller(
    *, port, address, administrator,
    admin_key_file, inventory_root, confirmation, days=90,
):
    """Enroll locally with direct administrator approval and captured eFuse evidence."""
    base_mac, identity_evidence = capture_efuse_identity(port)
    base_mac = canonical_mac(base_mac)
    device = "sntch-" + base_mac
    address = sntch_tls.ipv4(address)
    administrator = _check_text(administrator, "administrator")
    if not isinstance(identity_evidence, dict) or identity_evidence.get("method") != "esptool read_mac":
        raise ValueError("prototype enrollment requires automatically captured eFuse identity evidence")
    captured_at = identity_evidence.get("capturedAt")
    if not isinstance(captured_at, str) or not captured_at:
        raise ValueError("captured eFuse evidence is missing its timestamp")
    if not 1 <= days <= 365:
        raise ValueError("certificate lifetime must be within 1..365 days")
    admin_key = read_admin_key(admin_key_file)
    required_confirmation = f"APPROVE PROTOTYPE ENROLLMENT {device}"
    if callable(confirmation):
        confirmation = confirmation(device)
    if confirmation != required_confirmation:
        raise ValueError(f"confirmation must exactly match {required_confirmation}")

    root = _ensure_secure_root(inventory_root)
    destination = root / device
    if destination.exists() or destination.is_symlink():
        raise FileExistsError(f"controller already has an inventory entry: {device}")

    stage = Path(tempfile.mkdtemp(prefix=".enrollment-stage-", dir=root))
    try:
        issued = stage / "issued"
        issued_metadata = sntch_tls.issue(issued, device, address, days)
        public_metadata, leaf = sntch_tls.load_client_bundle(issued / "client")
        if public_metadata != issued_metadata:
            raise ValueError("TLS issuer metadata does not match the issued public trust bundle")
        if public_metadata.get("hardwareId") != device or public_metadata.get("address") != address:
            raise ValueError("TLS issuer identity does not match the captured controller identity")
        _assert_identity_uri(leaf, device)

        os.replace(issued / "private", stage / "private")
        os.replace(issued / "client", stage / "client")
        issued.rmdir()
        registered_at = dt.datetime.now(dt.timezone.utc).isoformat(timespec="seconds")
        metadata = {
            "version": REGISTRATION_VERSION,
            "enrollmentMode": "prototype",
            "enrollmentReference": "prototype-" + uuid.uuid4().hex[:16],
            "baseMac": base_mac,
            "hardwareId": device,
            "address": address,
            "certificateSha256": public_metadata["certificateSha256"],
            "approvedBy": administrator,
            "approvalMethod": "local-console-confirmation-and-admin-key",
            "approvedAt": registered_at,
            "registeredAt": registered_at,
            "identityEvidence": {
                **identity_evidence,
                "baseMac": base_mac,
            },
        }
        with (stage / "registration.json").open("x", encoding="utf-8") as stream:
            json.dump(
                {"metadata": metadata, "hmacSha256": _hmac_hex(admin_key, metadata)},
                stream, ensure_ascii=False, sort_keys=True, indent=2,
            )
            stream.write("\n")

        _set_private_modes(stage)
        _fsync_tree(stage)
        _rename_directory_noreplace(stage, destination)
        parent_fd = os.open(root, os.O_RDONLY | getattr(os, "O_DIRECTORY", 0))
        try:
            os.fsync(parent_fd)
        finally:
            os.close(parent_fd)
        return metadata, destination / "client"
    finally:
        if stage.exists():
            shutil.rmtree(stage)


def verify_entry(*, inventory_root, hardware_id, admin_key_file, min_days=0, prototype=False):
    hardware_id = sntch_tls.hardware_id(hardware_id)
    root = _ensure_secure_root(inventory_root, create=False)
    entry = root / hardware_id
    info = entry.lstat()
    if not stat.S_ISDIR(info.st_mode) or stat.S_IMODE(info.st_mode) != 0o700:
        raise ValueError("inventory entry must be a real directory with mode 0700")
    if info.st_uid != os.getuid():
        raise ValueError("inventory entry must be owned by the current operator")

    key = read_admin_key(admin_key_file)
    envelope = json.loads(_read_regular(entry / "registration.json", 0o600))
    if not isinstance(envelope, dict) or set(envelope) != {"metadata", "hmacSha256"}:
        raise ValueError("inventory entry has an invalid registration envelope")
    metadata, signature = envelope["metadata"], envelope["hmacSha256"]
    if not isinstance(metadata, dict) or not isinstance(signature, str) or not re.fullmatch(r"[0-9a-f]{64}", signature):
        raise ValueError("inventory entry has invalid authenticated metadata")
    if not hmac.compare_digest(_hmac_hex(key, metadata), signature):
        raise ValueError("inventory entry HMAC authentication failed")
    if metadata.get("version") != REGISTRATION_VERSION:
        raise ValueError("unsupported inventory entry version")
    base_mac = canonical_mac(metadata.get("baseMac"))
    if metadata.get("hardwareId") != hardware_id or hardware_id != "sntch-" + base_mac:
        raise ValueError("inventory MAC and hardware identity do not match")
    if prototype:
        evidence = metadata.get("identityEvidence")
        if (
            metadata.get("enrollmentMode") != "prototype"
            or not isinstance(metadata.get("enrollmentReference"), str)
            or not re.fullmatch(r"prototype-[0-9a-f]{16}", metadata.get("enrollmentReference", ""))
            or not isinstance(metadata.get("approvedBy"), str)
            or not metadata.get("approvedBy", "").strip()
            or metadata.get("approvalMethod") != "local-console-confirmation-and-admin-key"
            or not isinstance(metadata.get("approvedAt"), str)
            or metadata.get("approvedAt") != metadata.get("registeredAt")
            or not isinstance(evidence, dict)
            or evidence.get("method") != "esptool read_mac"
            or evidence.get("baseMac") != base_mac
            or not isinstance(evidence.get("capturedAt"), str)
        ):
            raise ValueError("prototype enrollment record is missing administrator approval or captured identity evidence")
    else:
        identity_verification = metadata.get("identityVerification")
        if (
            not isinstance(identity_verification, dict)
            or identity_verification.get("assertion") != EFUSE_ASSERTION
            or not isinstance(identity_verification.get("verifiedBy"), str)
            or not identity_verification.get("verifiedBy", "").strip()
            or not isinstance(identity_verification.get("evidenceReference"), str)
            or not identity_verification.get("evidenceReference", "").strip()
            or identity_verification.get("verifiedBy", "").strip().casefold()
                == str(metadata.get("operator", "")).strip().casefold()
            or metadata.get("efuseVerification") != {
                "attested": True,
                "assertion": EFUSE_ASSERTION,
            }
        ):
            raise ValueError("inventory entry lacks independent eFuse identity attestation")

    public_metadata, leaf = sntch_tls.load_client_bundle(entry / "client", min_days=min_days)
    for key_name in ("hardwareId", "address", "certificateSha256"):
        if metadata.get(key_name) != public_metadata.get(key_name):
            raise ValueError(f"inventory and public trust {key_name} do not match")
    _assert_identity_uri(leaf, hardware_id)
    private_key = _read_regular(entry / "private/server-key.pem", 0o600)
    sntch_tls.validate_key(leaf, private_key)
    return metadata, entry / "client"


def trust_qr_payload(*, inventory_root, hardware_id, admin_key_file, min_days=7, prototype=False):
    """Export only public trust material from an authenticated enrollment entry."""
    metadata, public_bundle = verify_entry(
        inventory_root=inventory_root,
        hardware_id=hardware_id,
        admin_key_file=admin_key_file,
        min_days=min_days,
        prototype=prototype,
    )
    trust, leaf = sntch_tls.load_client_bundle(public_bundle, min_days=min_days)
    if trust["hardwareId"] != metadata["hardwareId"]:
        raise ValueError("registered inventory identity does not match its public trust bundle")
    envelope = {
        "type": "sntch-controller-trust",
        "version": 1,
        "trust": trust,
        "certificatePem": leaf.decode("ascii"),
    }
    payload = json.dumps(envelope, separators=(",", ":"))
    if len(payload.encode("utf-8")) > 3_000:
        raise ValueError("public trust bundle is too large for the app's QR scanner")
    return payload


def _parser():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    register = commands.add_parser("register", help="append a first-time authorized controller entry")
    register.add_argument("--efuse-base-mac", required=True, help="independently verified six-byte base MAC")
    register.add_argument("--address", required=True, help="controller IPv4 address")
    register.add_argument("--operator", required=True, help="operator performing registration")
    register.add_argument("--authorized-by", required=True, help="person granting authorization")
    register.add_argument("--approval-reference", required=True, help="approval/ticket reference")
    register.add_argument("--identity-verified-by", required=True,
                          help="independent verifier of the eFuse base MAC")
    register.add_argument("--identity-evidence-reference", required=True,
                          help="reference for the independently recorded eFuse identity evidence")
    register.add_argument("--efuse-verified", required=True, action="store_true",
                          help="attest that the independent eFuse verification evidence was checked")
    register.add_argument("--admin-key-file", required=True, type=Path,
                          help="protected mode-0600 administrator key file")
    register.add_argument("--inventory-root", required=True, type=Path,
                          help="operator-owned mode-0700 inventory directory")
    register.add_argument("--days", type=int, default=90, help="TLS certificate lifetime, 1..365 days")

    prototype = commands.add_parser(
        "prototype-enroll", help="locally approve a prototype using captured eFuse identity",
    )
    prototype.add_argument("--port", required=True, help="authorized ESP32 serial port for read-only esptool read_mac")
    prototype.add_argument("--address", default="192.168.4.1")
    prototype.add_argument("--administrator", required=True, help="administrator approving this local prototype enrollment")
    prototype.add_argument("--admin-key-file", required=True, type=Path)
    prototype.add_argument("--inventory-root", required=True, type=Path)
    prototype.add_argument("--days", type=int, default=90)

    verify = commands.add_parser("verify", help="authenticate an inventory entry and its public trust bundle")
    verify.add_argument("--hardware-id", required=True)
    verify.add_argument("--admin-key-file", required=True, type=Path)
    verify.add_argument("--inventory-root", required=True, type=Path)
    verify.add_argument("--min-days", type=int, default=0, choices=range(366), metavar="0..365")
    verify.add_argument("--prototype", action="store_true", help="verify a local prototype enrollment")

    qr = commands.add_parser("qr-payload", help="export an authorized entry's public Android trust QR")
    qr.add_argument("--hardware-id", required=True)
    qr.add_argument("--admin-key-file", required=True, type=Path)
    qr.add_argument("--inventory-root", required=True, type=Path)
    qr.add_argument("--min-days", type=int, default=7, choices=range(366), metavar="0..365")
    qr.add_argument("--prototype", action="store_true", help="export trust for a local prototype enrollment")
    return parser


def main(argv=None):
    parser = _parser()
    args = parser.parse_args(argv)
    try:
        if args.command == "register":
            device = hardware_id_from_mac(args.efuse_base_mac)
            typed = input(f"Type REGISTER {device} to confirm authorized registration: ")
            metadata, public_bundle = register_controller(
                base_mac=args.efuse_base_mac,
                address=args.address,
                operator=args.operator,
                authorized_by=args.authorized_by,
                approval_reference=args.approval_reference,
                identity_verified_by=args.identity_verified_by,
                identity_evidence_reference=args.identity_evidence_reference,
                admin_key_file=args.admin_key_file,
                inventory_root=args.inventory_root,
                confirmation=typed,
                days=args.days,
                efuse_verified=args.efuse_verified,
            )
            print(f'Registered {metadata["hardwareId"]}. Public trust bundle: {public_bundle}')
        elif args.command == "prototype-enroll":
            def confirm_prototype(device):
                print(f"Captured controller identity {device} using esptool read_mac.")
                return input(f"Type APPROVE PROTOTYPE ENROLLMENT {device} to authorize enrollment: ")

            metadata, public_bundle = register_prototype_controller(
                port=args.port,
                address=args.address,
                administrator=args.administrator,
                admin_key_file=args.admin_key_file,
                inventory_root=args.inventory_root,
                confirmation=confirm_prototype,
                days=args.days,
            )
            print(f'Enrolled {metadata["hardwareId"]} ({metadata["enrollmentReference"]}). Public trust bundle: {public_bundle}')
        elif args.command == "verify":
            metadata, public_bundle = verify_entry(
                inventory_root=args.inventory_root,
                hardware_id=args.hardware_id,
                admin_key_file=args.admin_key_file,
                min_days=args.min_days,
                prototype=args.prototype,
            )
            print(f'Inventory entry verified for {metadata["hardwareId"]}. Public trust bundle: {public_bundle}')
        else:
            payload = trust_qr_payload(
                inventory_root=args.inventory_root,
                hardware_id=args.hardware_id,
                admin_key_file=args.admin_key_file,
                min_days=args.min_days,
                prototype=args.prototype,
            )
            sys.stdout.write(payload)
    except (OSError, ValueError, json.JSONDecodeError, sntch_tls.subprocess.SubprocessError) as error:
        parser.exit(1, f"Enrollment operation failed: {error}\n")


if __name__ == "__main__":
    main()
