#!/usr/bin/env python3
"""Generate the git-ignored ESP32 TLS header from separately provisioned PEM files."""

import argparse
import os
from pathlib import Path
import subprocess
import tempfile

from sntch_tls import (
    MAX_PEM,
    certificate_sha256,
    hardware_id,
    read_bounded,
    read_private_key,
    validate_certificate,
    validate_key,
)


DEFAULT_OUTPUT = Path(__file__).resolve().parents[1] / "firmware/include/sntch_tls_material.local.h"


def embed(certificate, key, output, address, expected_hardware_id, anchor=None, replace=False):
    if output.is_symlink():
        raise ValueError("refusing to replace a TLS header symlink")
    if output.exists() and not replace:
        raise ValueError("TLS header already exists. Use --replace only for an authorized rotation")
    expected_hardware_id = hardware_id(expected_hardware_id)
    leaf = validate_certificate(certificate, address, expected_hardware_id, anchor)
    validate_key(leaf, key)
    lines = ["#pragma once", "#include <stdint.h>", "#define SNTCH_TLS_MATERIAL 1"]
    for name, pem in (("sntchTlsCert", certificate), ("sntchTlsKey", key)):
        lines.append(f"static constexpr uint8_t {name}[] = {{")
        for start in range(0, len(pem), 24):
            lines.append("    " + ", ".join(str(byte) for byte in pem[start:start + 24]) + ",")
        lines.extend(("    0", "};"))
    with tempfile.NamedTemporaryFile(mode="w", dir=output.parent, delete=False) as staged:
        staged_path = Path(staged.name)
        staged.write("\n".join(lines) + "\n")
    try:
        if replace:
            os.replace(staged_path, output)
        else:
            # This fails if another provisioner created the destination after the initial check.
            os.link(staged_path, output)
    finally:
        staged_path.unlink(missing_ok=True)


def embed_registered(
    certificate, key, output, address, expected_hardware_id,
    inventory_root, admin_key_file, anchor=None, replace=False, prototype=False,
):
    """Embed only TLS material already authenticated in the operator inventory."""
    from sntch_enrollment import verify_entry

    metadata, public_bundle = verify_entry(
        inventory_root=inventory_root,
        hardware_id=expected_hardware_id,
        admin_key_file=admin_key_file,
        min_days=7,
        prototype=prototype,
    )
    if metadata.get("address") != address:
        raise ValueError("TLS address does not match the authorized device registration")
    registered = read_bounded(public_bundle / "controller.pem", MAX_PEM)
    registered_leaf = validate_certificate(
        registered, address, expected_hardware_id, anchor,
    )
    leaf = validate_certificate(certificate, address, expected_hardware_id, anchor)
    if certificate_sha256(leaf) != metadata.get("certificateSha256") or \
            certificate_sha256(registered_leaf) != metadata.get("certificateSha256"):
        raise ValueError("TLS certificate does not match the authorized device registration")
    validate_key(leaf, key)
    return embed(
        certificate, key, output, address, expected_hardware_id,
        anchor=anchor, replace=replace,
    )


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("certificate", type=Path, help="leaf first, followed by any intermediate certificates")
    parser.add_argument("private_key", type=Path)
    parser.add_argument("--hardware-id", required=True, help="expected controller ID established from trusted identity")
    parser.add_argument("--inventory-root", required=True, type=Path,
                        help="operator-authorized mode-0700 device inventory")
    parser.add_argument("--admin-key-file", required=True, type=Path,
                        help="protected mode-0600 administrator key")
    parser.add_argument("--address", default="192.168.4.1", help="the IPv4 address clients use")
    parser.add_argument("--trust-anchor", type=Path, help="optional offline CA trust anchor")
    parser.add_argument("--prototype", action="store_true",
                        help="authorize embedding from an authenticated local prototype enrollment")
    parser.add_argument("--replace", action="store_true", help="explicitly replace an existing local header")
    args = parser.parse_args()
    try:
        if DEFAULT_OUTPUT.is_symlink():
            parser.error("Refusing to replace a TLS header symlink.")
        if DEFAULT_OUTPUT.exists() and not args.replace:
            parser.error("TLS header already exists. Use --replace only for an authorized rotation.")
        anchor = read_bounded(args.trust_anchor, MAX_PEM) if args.trust_anchor else None
        embed_registered(
            read_bounded(args.certificate, MAX_PEM),
            read_private_key(args.private_key),
            DEFAULT_OUTPUT,
            args.address,
            args.hardware_id,
            args.inventory_root,
            args.admin_key_file,
            anchor=anchor,
            replace=args.replace,
            prototype=args.prototype,
        )
    except (OSError, ValueError, subprocess.SubprocessError) as error:
        parser.exit(1, f"TLS embedding failed: {error}\n")
    print("Wrote local TLS material for the firmware build.")


if __name__ == "__main__":
    main()
