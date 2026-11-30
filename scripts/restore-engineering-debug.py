#!/usr/bin/env python3
"""Restore an absent engineering Debug key from its dedicated secret, never rotate it.

Only ENGINEERING_DEBUG_KEYSTORE_BASE64 is read. Owner/production secrets are not
inputs. Existing keys are left to the caller's normal certificate preflight.
"""
from __future__ import annotations

import argparse
import base64
import binascii
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile

SECRET_NAME = "ENGINEERING_DEBUG_KEYSTORE_BASE64"
MAX_ENCODED_BYTES = 65536
MAX_DECODED_BYTES = 49152


class RestoreError(Exception):
    """A public error code without credential contents or subprocess stderr."""


def restore(keystore: Path, certificate_pin: Path, keytool: str,
            environ: dict[str, str] | None = None, *, openssl: str = "openssl") -> dict[str, object]:
    environ = os.environ if environ is None else environ
    if keystore.is_symlink():
        raise RestoreError("ENGINEERING_DEBUG_KEY_PATH_INVALID")
    if keystore.exists():
        if not keystore.is_file():
            raise RestoreError("ENGINEERING_DEBUG_KEY_PATH_INVALID")
        # Do not replace a cached key, even if a backup secret is present. The
        # build's existing preflight must fail on a cached certificate mismatch.
        return {"status": "CACHED_KEY_PRESENT_NOT_REPLACED", "secret_restored": False,
                "certificate_checked_here": False, "production_secrets_used": False}
    if certificate_pin.is_symlink() or not certificate_pin.is_file():
        raise RestoreError("ENGINEERING_DEBUG_PIN_REQUIRED")
    if certificate_pin.stat().st_size > 128:
        raise RestoreError("INVALID_ENGINEERING_DEBUG_CERTIFICATE_PIN")
    try:
        expected = certificate_pin.read_text(encoding="ascii").strip()
    except (OSError, UnicodeError):
        raise RestoreError("INVALID_ENGINEERING_DEBUG_CERTIFICATE_PIN") from None
    if not re.fullmatch(r"[0-9a-f]{64}", expected):
        raise RestoreError("INVALID_ENGINEERING_DEBUG_CERTIFICATE_PIN")

    encoded = environ.get(SECRET_NAME, "")
    if not encoded:
        raise RestoreError("ENGINEERING_DEBUG_BACKUP_UNAVAILABLE")
    if len(encoded) > MAX_ENCODED_BYTES:
        raise RestoreError("ENGINEERING_DEBUG_BACKUP_TOO_LARGE")
    try:
        encoded_bytes = encoded.encode("ascii")
        decoded = base64.b64decode(encoded_bytes, validate=True)
    except (UnicodeError, binascii.Error, ValueError):
        raise RestoreError("ENGINEERING_DEBUG_BACKUP_BASE64_INVALID") from None
    if not decoded or len(decoded) > MAX_DECODED_BYTES:
        raise RestoreError("ENGINEERING_DEBUG_BACKUP_SIZE_INVALID")
    if base64.b64encode(decoded) != encoded_bytes:
        raise RestoreError("ENGINEERING_DEBUG_BACKUP_BASE64_NOT_CANONICAL")

    keystore.parent.mkdir(mode=0o700, parents=True, exist_ok=True)
    temporary: Path | None = None
    try:
        descriptor, name = tempfile.mkstemp(prefix=".mh-engineering-restore-", dir=keystore.parent)
        temporary = Path(name)
        with os.fdopen(descriptor, "wb") as target:
            os.fchmod(target.fileno(), 0o600)
            target.write(decoded)
            target.flush()
            os.fsync(target.fileno())
        try:
            certificate = subprocess.run(
                [keytool, "-exportcert", "-alias", "androiddebugkey", "-storepass", "android",
                 "-keystore", str(temporary)], check=True, stdout=subprocess.PIPE,
                stderr=subprocess.DEVNULL, timeout=20,
            ).stdout
        except (OSError, subprocess.SubprocessError):
            raise RestoreError("ENGINEERING_DEBUG_BACKUP_KEY_INVALID") from None
        actual = hashlib.sha256(certificate).hexdigest()
        if actual != expected:
            raise RestoreError("ENGINEERING_DEBUG_BACKUP_CERTIFICATE_MISMATCH")
        # A matching public certificate alone is not a private signing key. Prove
        # possession before installation, without rescanning an existing cache.
        try:
            with tempfile.TemporaryDirectory(prefix=".mh-engineering-proof-", dir=keystore.parent) as raw:
                request = Path(raw) / "public-possession.csr"
                subprocess.run(
                    [keytool, "-certreq", "-alias", "androiddebugkey", "-storepass", "android",
                     "-keypass", "android", "-keystore", str(temporary), "-file", str(request)],
                    check=True, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, timeout=20,
                )
                verified = subprocess.run(
                    [openssl, "req", "-in", str(request), "-verify", "-noout"],
                    stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=20,
                )
                # Require explicit positive verification too: older OpenSSL
                # releases could report verification failure with a zero exit.
                if verified.returncode != 0 or not re.search(
                    rb"(?:Certificate request self-signature )?verify OK\b",
                    verified.stdout + verified.stderr,
                ):
                    raise RestoreError("ENGINEERING_DEBUG_BACKUP_PRIVATE_KEY_INVALID")
                request_public = subprocess.run(
                    [openssl, "req", "-in", str(request), "-pubkey", "-noout"],
                    check=True, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, timeout=20,
                ).stdout
                certificate_public = subprocess.run(
                    [openssl, "x509", "-inform", "DER", "-pubkey", "-noout"], input=certificate,
                    check=True, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, timeout=20,
                ).stdout
                if request_public != certificate_public:
                    raise RestoreError("ENGINEERING_DEBUG_BACKUP_PRIVATE_KEY_PROOF_MISMATCH")
        except (OSError, subprocess.SubprocessError):
            raise RestoreError("ENGINEERING_DEBUG_BACKUP_PRIVATE_KEY_INVALID") from None
        try:
            # Same-directory hard-link installation is atomic and exclusive. An
            # existing or concurrently restored key can never be overwritten.
            os.link(temporary, keystore)
        except FileExistsError:
            raise RestoreError("ENGINEERING_DEBUG_KEY_APPEARED_DURING_RESTORE") from None
        except OSError:
            raise RestoreError("ENGINEERING_DEBUG_BACKUP_INSTALL_FAILED") from None
        return {"status": "DEDICATED_SECRET_RESTORED_PIN_VERIFIED", "secret_restored": True,
                "certificate_sha256": actual, "certificate_checked_here": True,
                "private_key_possession_check": "CSR_SIGNATURE_VERIFIED",
                "production_secrets_used": False, "private_material_logged": False}
    finally:
        if temporary is not None:
            temporary.unlink(missing_ok=True)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--keystore", required=True, type=Path)
    parser.add_argument("--certificate-pin", required=True, type=Path)
    parser.add_argument("--keytool", default="keytool")
    parser.add_argument("--openssl", default="openssl")
    parser.add_argument("--report", type=Path)
    args = parser.parse_args()
    if args.report and args.report.resolve() in {
        args.keystore.resolve(), args.certificate_pin.resolve()
    }:
        parser.error("Report must not overwrite the keystore or certificate pin")
    try:
        result = restore(args.keystore, args.certificate_pin, args.keytool, openssl=args.openssl)
        code = 0
    except RestoreError as error:
        result = {"status": "FAILED", "error": str(error), "secret_restored": False,
                  "production_secrets_used": False, "private_material_logged": False}
        code = 1
    except OSError:
        result = {"status": "FAILED", "error": "ENGINEERING_DEBUG_BACKUP_IO_ERROR",
                  "secret_restored": False, "production_secrets_used": False,
                  "private_material_logged": False}
        code = 1
    serialized = json.dumps(result, sort_keys=True) + "\n"
    if args.report:
        args.report.parent.mkdir(parents=True, exist_ok=True)
        args.report.write_text(serialized, encoding="utf-8")
    (sys.stdout if code == 0 else sys.stderr).write(serialized)
    return code


if __name__ == "__main__":
    raise SystemExit(main())
