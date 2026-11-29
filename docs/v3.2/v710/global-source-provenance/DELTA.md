# Global product source provenance

A retailer URL supplied by the manager was automatically stored and returned as manufacturer_information. The new actual HTTP/SQLite regression failed before the fix.

The API now accepts a narrow explicit source category and defaults missing input to unverified_external_information. Manufacturer, retailer and crowdsourced categories are declarations, not independent verification. All responses identify source-transcription-only review and never assert local stock or scientific approval. The audit stores the declared category.

Existing data and reviews are not rewritten. Old labels without the new declaration provenance remain visible with legacy_label_not_verified, even if their stored category is manufacturer_information. The Arabic catalogue now includes a source selector and displays these limitations on cards.

Verification:8/8 focused testsPASS; TypeScriptPASS; mobile bundlePASS. Tests cover actual authenticated HTTP/SQLite, audit/transaction rollback, category validation, unchanged legacy records and DOM/API adapters for the actual view. This does not prove source authenticity, clinical efficacy, model comprehension or Samsung acceptance.

No schema migration, model calls, Native changes, prices or stock inference. This slice is newer source than the dev10 APK source frozen before the change; do not claim that earlier APK contains it.
