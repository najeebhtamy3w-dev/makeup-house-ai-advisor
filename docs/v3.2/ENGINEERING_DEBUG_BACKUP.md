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
