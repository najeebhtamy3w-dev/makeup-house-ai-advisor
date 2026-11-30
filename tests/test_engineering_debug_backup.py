"""OpenSSL crypto fixtures only; never reads an actual cached engineering key."""
import hashlib
import json
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
SCRIPT = ROOT / "scripts/encrypt-engineering-debug.sh"


class EngineeringDebugBackupTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.openssl = shutil.which("openssl")
        cls.keytool = shutil.which("keytool")
        if not cls.openssl or not cls.keytool:
            raise unittest.SkipTest("Real OpenSSL and keytool required for isolated encryption fixtures")
        cls.fixture = tempfile.TemporaryDirectory(prefix="mh-encrypted-backup-fixtures-")
        cls.root = Path(cls.fixture.name)
        cls.key = cls.root / "isolated-debug.keystore"
        subprocess.run([cls.keytool, "-genkeypair", "-alias", "androiddebugkey", "-storetype", "JKS",
                        "-keystore", str(cls.key), "-storepass", "android", "-keypass", "android",
                        "-keyalg", "RSA", "-keysize", "3072", "-validity", "2",
                        "-dname", "CN=Isolated Debug Fixture,O=Test,C=US", "-noprompt"],
                       check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        cls.key.chmod(0o600)
        debug_certificate = subprocess.check_output([cls.keytool, "-exportcert", "-alias", "androiddebugkey",
            "-storepass", "android", "-keystore", str(cls.key)], stderr=subprocess.DEVNULL)
        cls.debug_fingerprint = hashlib.sha256(debug_certificate).hexdigest()
        cls.debug_public = cls.root / "debug-public.pem"
        cls.debug_public.write_bytes(subprocess.run([cls.openssl, "x509", "-inform", "DER", "-outform", "PEM"],
            input=debug_certificate, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, check=True).stdout)
        cls.owner_private, cls.owner_public = cls.root / "owner-fixture-private.pem", cls.root / "owner-fixture-public.pem"
        subprocess.run([cls.openssl, "req", "-x509", "-newkey", "rsa:3072", "-nodes", "-keyout", str(cls.owner_private),
                        "-out", str(cls.owner_public), "-days", "2", "-subj", "/CN=Isolated Independent Recipient"],
                       check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        cls.owner_der = subprocess.check_output([cls.openssl, "x509", "-in", str(cls.owner_public), "-outform", "DER"])
        cls.owner_fingerprint = hashlib.sha256(cls.owner_der).hexdigest()

    @classmethod
    def tearDownClass(cls):
        cls.fixture.cleanup()

    def setUp(self):
        self.directory = tempfile.TemporaryDirectory(prefix="mh-encrypted-backup-case-")
        self.addCleanup(self.directory.cleanup)
        self.case = Path(self.directory.name)
        self.pin = self.case / "public-pin.sha256"
        self.pin.write_text(self.debug_fingerprint + "\n")
        self.output = self.case / "ciphertext-only"

    def encrypt(self, recipient=None, fingerprint=None):
        command = ["bash", str(SCRIPT), "--keystore", str(self.key), "--certificate-pin", str(self.pin),
                   "--recipient-public-cert", str(recipient or self.owner_public),
                   "--output-directory", str(self.output), "--keytool", self.keytool, "--openssl", self.openssl]
        if fingerprint:
            command.extend(["--expected-recipient-sha256", fingerprint])
        return subprocess.run(command, capture_output=True, text=True, timeout=60)

    def test_real_cms_authenticated_roundtrip_ciphertext_only(self):
        original = self.key.read_bytes()
        result = self.encrypt(fingerprint=self.owner_fingerprint)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual({path.name for path in self.output.iterdir()}, {
            "MAKEUP_HOUSE_ENGINEERING_DEBUG_BACKUP.cms", "BACKUP_MANIFEST.json"})
        manifest = json.loads((self.output / "BACKUP_MANIFEST.json").read_text())
        ciphertext = self.output / manifest["ciphertext_file"]
        restored = self.case / "decrypted-fixture.keystore"
        subprocess.run([self.openssl, "cms", "-decrypt", "-binary", "-inform", "DER", "-in", str(ciphertext),
                        "-recip", str(self.owner_public), "-inkey", str(self.owner_private), "-out", str(restored)],
                       check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        self.assertEqual(restored.read_bytes(), original)
        self.assertEqual(self.key.read_bytes(), original)
        self.assertEqual(manifest["engineering_certificate_sha256"], self.debug_fingerprint)
        self.assertEqual(manifest["recipient_certificate_sha256"], self.owner_fingerprint)
        self.assertEqual(manifest["content_encryption"], "AES-256-GCM")
        self.assertEqual(manifest["key_transport"], "RSA-OAEP")
        self.assertEqual(manifest["oaep_digest"], "SHA-256")
        self.assertEqual(manifest["mgf1_digest"], "SHA-256")
        self.assertFalse(manifest["private_recipient_key_received"])
        self.assertFalse(manifest["plaintext_key_uploaded"])
        self.assertFalse(manifest["key_regenerated"])
        self.assertEqual(manifest["engineering_private_key_possession_check"], "CSR_SIGNATURE_VERIFIED")
        self.assertNotIn("PRIVATE KEY", result.stdout + result.stderr + (self.output / "BACKUP_MANIFEST.json").read_text())
        # Alter the authentication tag without breaking DER structure: decryption must fail.
        modified = bytearray(ciphertext.read_bytes()); modified[-1] ^= 1
        tampered = self.case / "tampered.cms"; tampered.write_bytes(modified)
        structure = subprocess.run([self.openssl, "cms", "-cmsout", "-print", "-inform", "DER", "-in", str(tampered)],
                                   stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        self.assertEqual(structure.returncode, 0, "tamper fixture must remain structurally valid CMS")
        rejected = subprocess.run([self.openssl, "cms", "-decrypt", "-binary", "-inform", "DER", "-in", str(tampered),
                                   "-recip", str(self.owner_public), "-inkey", str(self.owner_private),
                                   "-out", str(self.case / "rejected-temporary-plaintext")],
                                  stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        self.assertNotEqual(rejected.returncode, 0, "GCM authentication must reject changed ciphertext/tag")

    def test_pin_mismatch_refuses_without_changing_key(self):
        original = self.key.read_bytes(); self.pin.write_text("0" * 64 + "\n")
        result = self.encrypt()
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("ENGINEERING_DEBUG_CERTIFICATE_PIN_MISMATCH", result.stderr)
        self.assertEqual(self.key.read_bytes(), original)
        self.assertFalse(self.output.exists())

    def test_private_key_is_never_accepted_as_public_recipient(self):
        result = self.encrypt(recipient=self.owner_private)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("ONLY_ONE_PUBLIC_X509_CERTIFICATE_IS_ALLOWED", result.stderr)
        self.assertNotIn(self.owner_private.read_text(), result.stderr + result.stdout)
        self.assertFalse(self.output.exists())

    def test_recipient_must_be_independent_of_debug_identity(self):
        result = self.encrypt(recipient=self.debug_public)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("BACKUP_RECIPIENT_MUST_BE_INDEPENDENT_OF_DEBUG_KEY", result.stderr)
        self.assertFalse(self.output.exists())

    def test_expected_recipient_fingerprint_mismatch_refuses(self):
        result = self.encrypt(fingerprint="0" * 64)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("OWNER_PUBLIC_RECIPIENT_FINGERPRINT_MISMATCH", result.stderr)
        self.assertFalse(self.output.exists())

    def test_existing_backup_output_is_never_overwritten(self):
        self.output.mkdir(); existing = self.output / "previous-backup.cms"; existing.write_bytes(b"keep prior backup")
        result = self.encrypt()
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("BACKUP_OUTPUT_MUST_BE_NEW_OR_EMPTY", result.stderr)
        self.assertEqual(existing.read_bytes(), b"keep prior backup")

    def test_certificate_only_container_cannot_be_backed_up_as_a_signing_key(self):
        certificate_only = self.case / "certificate-only.keystore"
        subprocess.run([self.keytool, "-importcert", "-alias", "androiddebugkey", "-storetype", "JKS",
                        "-keystore", str(certificate_only), "-storepass", "android", "-file", str(self.debug_public),
                        "-noprompt"], check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        certificate_only.chmod(0o600)
        original_key = self.key
        try:
            self.key = certificate_only
            result = self.encrypt()
        finally:
            self.key = original_key
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("BACKUP_TOOL_OPERATION_FAILED", result.stderr)
        self.assertFalse(self.output.exists())

    def test_missing_public_recipient_is_explicitly_blocked(self):
        result = self.encrypt(recipient=self.case / "owner-recipient-not-supplied.pem")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("OWNER_PUBLIC_RECIPIENT_REQUIRED", result.stderr)
        self.assertFalse(self.output.exists())

    def test_zero_exit_without_verified_csr_signature_cannot_create_backup(self):
        wrapper = self.case / 'openssl-unverified'
        wrapper.write_text('#!/usr/bin/env python3\nimport os,sys\n'
                           'if sys.argv[1] == "req" and "-verify" in sys.argv:\n'
                           ' sys.stderr.write("Certificate request self-signature verify failure\\n");sys.exit(0)\n'
                           f'os.execv({self.openssl!r}, [{self.openssl!r}] + sys.argv[1:])\n')
        wrapper.chmod(0o700)
        original = self.openssl
        try:
            self.openssl = str(wrapper)
            result = self.encrypt()
        finally:
            self.openssl = original
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('ENGINEERING_DEBUG_PRIVATE_KEY_SIGNATURE_INVALID', result.stderr)
        self.assertFalse(self.output.exists())


if __name__ == "__main__":
    unittest.main()
