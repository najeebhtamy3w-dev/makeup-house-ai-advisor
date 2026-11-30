# Engineering Debug identity: independent backup boundary

This concerns only `com.makeuphouse.advisor.engineering`. Production signing,
owner JKS files and production secret names are excluded.

## Implemented restore seam

`scripts/restore-engineering-debug.py` reads only the optional dedicated secret
`ENGINEERING_DEBUG_KEYSTORE_BASE64`. When the cached key is absent it requires
the existing public certificate pin, strictly decodes bounded canonical Base64
into a mode600 temporary file, exports the public `androiddebugkey` certificate,
checks SHA-256 against that pin, and installs the same key exclusively without
overwriting a concurrent file. A mismatch fails closed. Existing cached keys
are never replaced by this helper, including mismatched or damaged cached keys;
the ordinary CI certificate preflight remains responsible for checking them.

Suggested caller arguments:

```sh
python3 scripts/restore-engineering-debug.py \
  --keystore "$TASK_DEBUG_KEYSTORE" \
  --certificate-pin "$TASK_DEBUG_PIN" \
  --keytool "$JAVA_HOME/bin/keytool" \
  --report "$OUTPUT/logs/engineering-debug-restore.json"
```

No key, encoded key, password, subprocess stderr or credential is printed.
The helper does not generate a key or populate a repository secret. Standard
Android Debug alias/password values are used only to inspect the dedicated
engineering backup; no owner/production credentials are read.

## Current external blocker

A durable encrypted backup of the current engineering key has **not** been
created or proven by this helper. The source currently references a branch-scoped
Actions cache; actual repository/environment secret contents remain unknown.
The GitHub connector exposes no secret-write operation and rejects secret APIs;
the local GitHub CLI is installed but was unauthenticated at this investigation.
The deferred `owner-signing` environment is not a Debug backup and was not used.

An owner-approved secret-write channel or an owner-held backup-encryption public
recipient is still needed. Never request the private key, password or token in
chat. A public-recipient route can encrypt the existing pinned key inside a
reviewed runner before any ciphertext transfer; the owner retains the matching
private decryption key outside ChatGPT. Reinstallation of the app is unrelated
to this custody step and no owner app/data deletion is required.

The cache is not secure permanent custody: it can be evicted, and GitHub warns
that workflows able to read a cache can extract its contents. A certificate pin
protects identity/integrity; it does not make cached private material confidential.
Do not delete or rotate the existing engineering identity while arranging a
recoverable protected backup.

Primary cache-security sources:

- https://docs.github.com/en/actions/concepts/workflows-and-actions/dependency-caching
- https://docs.github.com/en/actions/reference/workflows-and-actions/dependency-caching

Unit tests generate isolated temporary Debug keys; they do not read the current
CI key. A passing fixture test is not proof that a real backup secret exists,
that cache-loss recovery has happened in GitHub Actions, or that Android update
installation has passed on Samsung.

## V8.1 — ready owner-recipient encrypted backup mechanism

Implemented `.github/workflows/engineering-debug-backup.yml` and
`scripts/encrypt-engineering-debug.sh`. They do not run as part of an APK build.
The workflow accepts a deliberate manual dispatch, or the explicit public request
file described below when the owner public-recipient variable is present. No
request file or real recipient was supplied during implementation; the actual
engineering-key backup remains **BLOCKED / NOT CREATED**.

The workflow restores the existing branch cache with fail-on-miss, verifies its
certificate against `android/engineering-debug-certificate.sha256`, proves private-key possession by signing and verifying a temporary public CSR, and encrypts
that existing key. A certificate-only container is rejected. It never regenerates a missing key, reads production secrets,
or receives the owner's private decryption key. Encryption uses OpenSSL CMS
AuthEnvelopedData DER, AES-256-GCM, and RSA-OAEP with SHA-256 for both OAEP and MGF1.
It requires an independent RSA recipient certificate of at least3072bits; a
certificate using the engineering signing key itself is rejected as circular
and unrecoverable custody.

Only these files are uploaded:

- `MAKEUP_HOUSE_ENGINEERING_DEBUG_BACKUP.cms`: authenticated ciphertext.
- `BACKUP_MANIFEST.json`: public certificate fingerprints, checksums, algorithms
  and explicit untested-recovery status. No plaintext key or private recipient
  material is included.

GitHub artifacts expire; after an actual approved run, retain the ciphertext and
manifest in durable owner-controlled storage. Creating ciphertext is not proof
that the owner still has the private recipient key or that actual-identity
cache-loss recovery has been tested.

### Owner public-recipient provisioning

On the owner's trusted computer, independently of this runner, create or reuse a
dedicated encrypted RSA recipient private key. This example prompts for the
private-key password locally; do not send that password or private file to chat,
GitHub, or the runner:

```sh
umask 077
openssl genpkey -algorithm RSA -aes-256-cbc -pkeyopt rsa_keygen_bits:4096 -out OWNER_ONLY_ENGINEERING_BACKUP_PRIVATE.pem
openssl req -new -x509 -key OWNER_ONLY_ENGINEERING_BACKUP_PRIVATE.pem -sha256 -days 3650 -subj '/CN=Makeup House Engineering Backup Recipient' -out ENGINEERING_BACKUP_PUBLIC.pem
openssl x509 -in ENGINEERING_BACKUP_PUBLIC.pem -outform DER | openssl dgst -sha256
```

Keep the encrypted private key and its password in independent safe custody.
Provide only `ENGINEERING_BACKUP_PUBLIC.pem` and its public SHA-256. The public
certificate is not the APK signing certificate. A self-signed public recipient
certificate is acceptable because the owner explicitly selects its encryption
key; no public CA identity claim is made.

Set repository Actions variables (public values):

- `ENGINEERING_DEBUG_BACKUP_RECIPIENT_PEM`: complete public PEM certificate.
- `ENGINEERING_DEBUG_BACKUP_RECIPIENT_SHA256`: its lowercase64-character DER
  certificate SHA-256.

Then manually dispatch the backup workflow on
`work-v32-unified-scientific-core`. The dispatch input can explicitly supply the
public certificate and optional fingerprint instead of the variables. If the
workflow is not selectable because it is not on the default branch, create a
reviewed **public** `.github/engineering-debug-backup-request.json` with exactly:

```json
{
  "purpose": "engineering-debug-encrypted-backup",
  "expected_engineering_certificate_sha256": "COPY_CURRENT_REPOSITORY_PUBLIC_PIN",
  "recipient_certificate_sha256": "COPY_VERIFIED_OWNER_PUBLIC_RECIPIENT_SHA256"
}
```

The placeholders must be replaced with verified public fingerprints. This push
route requires the public-recipient variable, the dedicated branch and matching
request/pinned certificates; adding the workflow itself does not trigger backup.

### Owner-local decrypt and dedicated secret restore

Verify the ciphertext checksum against the retained manifest, then decrypt only
on the owner's trusted computer. OpenSSL asks locally for the recipient private
key's password. Use a private temporary destination; a failed GCM authentication
can leave temporary output, which must never be installed or uploaded:

```sh
umask 077
mkdir -p private-engineering-restore
openssl cms -decrypt -binary -inform DER -in MAKEUP_HOUSE_ENGINEERING_DEBUG_BACKUP.cms -recip ENGINEERING_BACKUP_PUBLIC.pem -inkey OWNER_ONLY_ENGINEERING_BACKUP_PRIVATE.pem -out private-engineering-restore/debug.keystore.tmp
```

Only after decryption succeeds, verify the decrypted file's SHA-256 against the
manifest and its certificate against the **independently trusted repository
pin**, not merely a value in a supplied manifest:

```sh
set -euo pipefail
expected="$(cat android/engineering-debug-certificate.sha256)"
actual="$(keytool -exportcert -alias androiddebugkey -storepass android -keystore private-engineering-restore/debug.keystore.tmp | openssl dgst -sha256 | awk '{print $NF}')"
test "$actual" = "$expected"
```

After owner authentication with GitHub CLI on that trusted computer, transport
the existing engineering key directly through stdin to its dedicated secret;
do not print Base64 or place it in shell arguments, a variable file or Git:

```sh
python3 -c 'import base64,sys;from pathlib import Path;sys.stdout.write(base64.b64encode(Path(sys.argv[1]).read_bytes()).decode("ascii"))' private-engineering-restore/debug.keystore.tmp | gh secret set ENGINEERING_DEBUG_KEYSTORE_BASE64 --repo najeebhtamy3w-dev/makeup-house-ai-advisor
```

`gh secret set` reads stdin and encrypts before transport. The existing
`restore-engineering-debug.py` still checks the same pin before an absent cached
key can be installed. No private material is requested in chat; no production
signing or owner-app deletion is involved. Dispose only of the newly created
temporary plaintext copy after successful secure provisioning; preserve the
encrypted backup and the owner's independent encrypted private recipient key.

Focused tests use temporary Debug and recipient keys and prove byte-identical
crypto roundtrip, GCM tamper rejection, pin/recipient mismatch rejection and
ciphertext-only output. They do **not** prove a backup of the actual current
engineering key or restoration of that identity after real cache eviction.

### Restore-side private-key proof hardening (CI helper only)

The dedicated-secret restore helper now proves private-key possession **before**
atomic installation or a successful restored-key report. It signs a temporary
public CSR with the candidate engineering key, verifies that signature using
OpenSSL, and checks that the CSR public key matches the pinned certificate's
public key. A certificate-only keystore matching the public fingerprint is
rejected and never installed. Temporary candidate/proof files are removed on
failure. The existing-cache path remains unchanged and performs no new scan or
secret fallback. This helper-only change does not require a new APK or establish
actual-secret availability, real cache-loss recovery or Samsung update acceptance.
