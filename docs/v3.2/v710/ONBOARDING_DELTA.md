# Safe continuation of confirmed product intake

The existing preview, authenticated manager confirmation, protected image upload and audit routes were preserved. No new model-callable write or registry-only agent was added.

Two concrete gaps were reproduced: the chat sheet retained a prior savedProduct/uploaded flag after a new image, and the confirm route accepted a reused client_ref even when supplied fields changed. The first could bind a new intake to the old product or skip its photo; the second could return the wrong record ID for altered input.

Completed-product intake now resets to a fresh editable identity and unchecked confirmation; an explicit «إضافة منتج آخر» action is available. If product creation succeeded but its photo upload failed, replacing the photo retains the created ID and locked identity, requires new preview+human confirmation, and does not populate identity from a newly decoded barcode. A successful retry uploads once without creating another product.

The existing confirmation audit stores a deterministic content fingerprint. It uses the already supported Node/Android HMAC-SHA256 primitive with a public domain separator, strictly for content identity, not authentication or secrecy. Same-ref changed contents reject409; identical retries remain idempotent. Legacy records without this fingerprint compare existing stored fields and original audit origin, so valid unchanged retries remain supported. No schema migration or existing data rewrite.

Verification:19/19 focused software tests PASS, including an actual chat workflow through HTTP and SQLite: two separately confirmed products, exact image ownership, interrupted/replaced upload, no duplicate product, and two audit records. Image processing and DOM are adapters with synthetic PNG header fixtures; these are not real-camera/OCR/VLM or intelligence acceptance. Typecheck/mobile build logs are preserved. Root integration owns full regression/remote checkpoint.
