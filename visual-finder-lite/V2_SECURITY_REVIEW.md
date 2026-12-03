# V2 security and privacy review

Scope: visual-finder-lite and its dedicated GitHub Actions workflow only. No deployment, main merge,
paid service, external workbook upload, keystore publication or cross-project change is authorized here.

## Implemented controls

- Private files storage and SQLite; backup disabled in the original manifest.
- Read-only SAF source import, bounded private copy and immutable-source SHA-256 gate.
- ZIP entry count/part/total/expansion limits; path traversal and duplicate entry rejection.
- Namespace-aware XML parsing with DOCTYPE/entities/external expansion disabled; no formula/macro execution.
- Drawing relationship resolution stays inside package; external image links are not fetched implicitly.
- Image magic bytes + actual decoder validation + size/pixel bounds; no HTML/non-image acceptance.
- Original quality retained for JPEG/PNG approval; display and provider copies are separate.
- Explicit search action; only selected image or edited product identity query leaves the phone.
- No analytics, AI service, subscription or cloud session database added.
- Original WebView TLS cancellation, mixed-content denial, no file/content access or JS bridge retained.
- Candidate association uses durable immutable request tokens; approval and undo use SQLite transactions.
- File fsync/rename/directory sync precede DB reference; no success before the transaction completes.
- Staged export is reopened and checked, then copied to a new SAF document and hash-checked again.
- Session deletion requires a second explicit confirmation; unexported progress is described before deletion.
- The FileProvider grants individual requested image URIs. The source workbook is never granted to search.

## Dependencies and signature

Original Kotlin/AndroidX/coroutines/AGP dependencies retained. ZXing Core 3.5.3 is the only runtime
addition (offline barcode decoder). No network barcode/AI SDK is introduced. CI resolves and compiles
the declared artifacts; this is not a comprehensive third-party CVE audit.
Original signing environment/properties interface remains unchanged; no secret values are logged.
V2.4 explicitly authorizes an isolated .v2debug application with Android Debug signing. The original key is not required and is no longer being searched for. This package is not an update-compatible signature for the original application.

## Evidence boundaries

Host adversarial tests cover path traversal, external XML entities, ZIP expansion and unsupported
in-cell image packages. Image rejection, transactional approval, session isolation and late association
have Android host tests. Real-provider availability and physical phone storage behavior require their
separate results; a green compiler or mocked provider does not establish them.

Google Images text results were observed in a real cloud browser on 2026-12-03. Yandex Images initially
rendered text results, then explicitly flagged automated traffic and displayed CAPTCHA; no challenge
was attempted or bypassed. Phone WebView/provider acceptance remains separate from that browser check.
