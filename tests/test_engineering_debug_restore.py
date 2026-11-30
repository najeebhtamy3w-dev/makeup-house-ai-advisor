"""Real temporary engineering-key fixtures; no owner's keystore or secret is read."""
import base64
import hashlib
import importlib.util
import json
import os
from pathlib import Path
import shutil
import stat
import subprocess
import tempfile
import unittest
from unittest.mock import patch

ROOT = Path(__file__).resolve().parents[1]
SCRIPT = ROOT / "scripts/restore-engineering-debug.py"
SPEC = importlib.util.spec_from_file_location("engineering_debug_restore", SCRIPT)
RESTORE = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(RESTORE)


class EngineeringDebugRestoreTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.keytool = shutil.which("keytool")
        cls.openssl = shutil.which("openssl")
        if not cls.keytool or not cls.openssl:
            raise unittest.SkipTest("Real keytool and OpenSSL are required for engineering-key fixture checks")
        cls.fixture = tempfile.TemporaryDirectory(prefix="mh-test-engineering-key-")
        parent = Path(cls.fixture.name)
        cls.material = []
        cls.certificates = []
        for index in range(2):
            key = parent / f"isolated-{index}.keystore"
            subprocess.run([cls.keytool, "-genkeypair", "-alias", "androiddebugkey", "-storetype", "JKS",
                            "-keystore", str(key), "-storepass", "android", "-keypass", "android",
                            "-keyalg", "RSA", "-keysize", "2048", "-validity", "2",
                            "-dname", f"CN=Isolated Test {index},O=Test,C=US", "-noprompt"],
                           check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            certificate = subprocess.check_output(
                [cls.keytool, "-exportcert", "-alias", "androiddebugkey", "-storepass", "android",
                 "-keystore", str(key)], stderr=subprocess.DEVNULL)
            cls.material.append((key.read_bytes(), hashlib.sha256(certificate).hexdigest()))
            cls.certificates.append(certificate)

    @classmethod
    def tearDownClass(cls):
        cls.fixture.cleanup()

    def setUp(self):
        self.directory = tempfile.TemporaryDirectory(prefix="mh-restore-case-")
        self.addCleanup(self.directory.cleanup)
        self.root = Path(self.directory.name)
        self.key = self.root / "keys/debug.keystore"
        self.pin = self.root / "public.sha256"
        self.pin.write_text(self.material[0][1] + "\n")
        self.encoded = base64.b64encode(self.material[0][0]).decode("ascii")

    def run_restore(self, value=None):
        env = {RESTORE.SECRET_NAME: self.encoded if value is None else value}
        return RESTORE.restore(self.key, self.pin, self.keytool, env)

    def assert_clean_failure(self, expected, value=None):
        with self.assertRaisesRegex(RESTORE.RestoreError, "^" + expected + "$"):
            self.run_restore(value)
        self.assertFalse(self.key.exists())
        self.assertEqual(list(self.key.parent.glob(".mh-engineering-restore-*")), [])

    def test_restores_matching_real_key_as_mode_600(self):
        result = self.run_restore()
        self.assertEqual(result["status"], "DEDICATED_SECRET_RESTORED_PIN_VERIFIED")
        self.assertEqual(result["certificate_sha256"], self.material[0][1])
        self.assertEqual(result["private_key_possession_check"], "CSR_SIGNATURE_VERIFIED")
        self.assertEqual(self.key.read_bytes(), self.material[0][0])
        self.assertEqual(stat.S_IMODE(self.key.stat().st_mode), 0o600)
        self.assertEqual(list(self.key.parent.glob(".mh-engineering-*")), [])

    def test_existing_key_never_replaced_and_secret_not_parsed(self):
        self.key.parent.mkdir()
        self.key.write_bytes(b"existing key must go to normal preflight, not secret fallback")
        result = self.run_restore("invalid base64 must not be read")
        self.assertEqual(result["status"], "CACHED_KEY_PRESENT_NOT_REPLACED")
        self.assertFalse(result["secret_restored"])
        self.assertEqual(self.key.read_bytes(), b"existing key must go to normal preflight, not secret fallback")

    def test_missing_secret_is_blocked(self):
        self.assert_clean_failure("ENGINEERING_DEBUG_BACKUP_UNAVAILABLE", "")

    def test_missing_or_invalid_pin_cannot_authorize_new_identity(self):
        self.pin.unlink()
        self.assert_clean_failure("ENGINEERING_DEBUG_PIN_REQUIRED")
        self.pin.write_text("not a public certificate fingerprint")
        self.assert_clean_failure("INVALID_ENGINEERING_DEBUG_CERTIFICATE_PIN")

    def test_different_real_key_rejected_without_install(self):
        self.assert_clean_failure("ENGINEERING_DEBUG_BACKUP_CERTIFICATE_MISMATCH",
                                  base64.b64encode(self.material[1][0]).decode("ascii"))

    def test_certificate_only_matching_pin_is_rejected_before_install_and_not_logged(self):
        public = self.root / "fixture-public.der"; public.write_bytes(self.certificates[0])
        certificate_only = self.root / "certificate-only.keystore"
        subprocess.run([self.keytool, "-importcert", "-alias", "androiddebugkey", "-storetype", "JKS",
                        "-keystore", str(certificate_only), "-storepass", "android", "-file", str(public),
                        "-noprompt"], check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        encoded = base64.b64encode(certificate_only.read_bytes()).decode("ascii")
        self.assert_clean_failure("ENGINEERING_DEBUG_BACKUP_PRIVATE_KEY_INVALID", encoded)
        report = self.root / "public-rejection-report.json"
        result = subprocess.run(["python3", str(SCRIPT), "--keystore", str(self.key),
                                 "--certificate-pin", str(self.pin), "--keytool", self.keytool,
                                 "--report", str(report)], env={**os.environ, RESTORE.SECRET_NAME: encoded},
                                capture_output=True, text=True)
        self.assertNotEqual(result.returncode, 0)
        self.assertFalse(self.key.exists())
        self.assertEqual(json.loads(report.read_text())["error"], "ENGINEERING_DEBUG_BACKUP_PRIVATE_KEY_INVALID")
        self.assertNotIn(encoded, result.stdout + result.stderr + report.read_text())
        self.assertEqual(list(self.key.parent.glob(".mh-engineering-*")), [])

    def test_invalid_keystore_is_not_installed(self):
        self.assert_clean_failure("ENGINEERING_DEBUG_BACKUP_KEY_INVALID",
                                  base64.b64encode(b"invalid engineering fixture").decode("ascii"))

    def test_noncanonical_and_invalid_base64_rejected(self):
        for value in [self.encoded + "\n", " " + self.encoded, "not*base64", "YWJjZA===", "é"]:
            with self.subTest(shape=value[-8:]):
                with self.assertRaises(RESTORE.RestoreError):
                    self.run_restore(value)
                self.assertFalse(self.key.exists())

    def test_oversized_secret_rejected_before_install(self):
        self.assert_clean_failure("ENGINEERING_DEBUG_BACKUP_TOO_LARGE", "A" * (RESTORE.MAX_ENCODED_BYTES + 1))

    def test_concurrent_existing_key_is_not_overwritten(self):
        def concurrent_key_appears(source, destination):
            destination.write_bytes(b"concurrent existing file")
            raise FileExistsError()
        with patch.object(RESTORE.os, "link", side_effect=concurrent_key_appears):
            with self.assertRaisesRegex(RESTORE.RestoreError, "ENGINEERING_DEBUG_KEY_APPEARED_DURING_RESTORE"):
                self.run_restore()
        self.assertEqual(self.key.read_bytes(), b"concurrent existing file")
        self.assertEqual(list(self.key.parent.glob(".mh-engineering-restore-*")), [])

    def test_production_secret_is_ignored_and_cli_errors_do_not_echo_secrets(self):
        report = self.root / "public-report.json"
        env = dict(os.environ)
        env.pop(RESTORE.SECRET_NAME, None)
        env["ANDROID_KEYSTORE_BASE64"] = self.encoded
        result = subprocess.run(["python3", str(SCRIPT), "--keystore", str(self.key),
                                 "--certificate-pin", str(self.pin), "--keytool", self.keytool,
                                 "--report", str(report)], env=env, capture_output=True, text=True)
        self.assertNotEqual(result.returncode, 0)
        self.assertNotIn(self.encoded, result.stdout + result.stderr + report.read_text())
        self.assertEqual(json.loads(report.read_text())["error"], "ENGINEERING_DEBUG_BACKUP_UNAVAILABLE")
        self.assertFalse(self.key.exists())


if __name__ == "__main__":
    unittest.main()
