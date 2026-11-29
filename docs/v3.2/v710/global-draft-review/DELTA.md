# Manager draft review and correction

The catalogue could create drafts but returned only reviewed records, and had no correction endpoint. Two actual HTTP/SQLite regressions failed before implementation.

Managers can now filter reviewed/draft/rejected records. Staff still see only reviewed records; requests for draft/rejected lists and all writes are denied. PUT requires explicit confirmed:true and the current expected_version with the validated full product. The transaction preserves the ID, increments version and records before/after in audit. Stale versions return409 without changing data or audit; audit failure rolls back the correction. No schema migration.

The manager UI can select a record, preview current corrected data and confirm it before saving. Any edit invalidates preview/confirmation. A stale-write error preserves the manager’s unsaved text. Old manufacturer labels default to unknown when edited rather than becoming verified merely by loading them. Global availability remains unknown, and all source review remains administrative transcription review rather than scientific approval.

16/16 focused testsPASS, TypeScriptPASS, mobile bundlePASS. UI tests execute the actual view with DOM adapters and real authenticated HTTP/SQLite for the review/collision workflows; they are not physical-device acceptance. This slice is newer source than the dev10 APK and has not triggered another APK build.

## Pending-write follow-up

Integration review found fields remained editable while POST/PUT awaited, allowing a successful reset to discard newly typed input. A deferred actual-HTTP UI regression reproduced the gap. The view now disables editable form controls, the new-draft action and confirmation throughout a pending write. It restores controls on success/error; failure preserves input and requires a fresh preview/confirmation.

Final focused17/17PASS, TypeScriptPASS and mobilebundlePASS. The added test covers POST/PUT success/error using the actual view with DOM adapters and deferred real HTTP/SQLite. Root's377-test integrated checkpoint before this small follow-up is preserved; no full-suite rerun by this child.
