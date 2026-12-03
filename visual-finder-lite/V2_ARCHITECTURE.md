# V2 architecture and compatibility contract

The existing Kotlin/Android Views application is extended, not migrated. AGP 8.13.2,
Kotlin 2.2.21, Gradle 8.14.3, compile/target SDK 36, min SDK 29, application ID
`com.makeuphouse.visualfinderlite`, original signing configuration, camera intents,
Photo Picker, Google Lens adapter, Yandex uploader and hardened WebView remain.
ZXing Core 3.5.3 is added for offline barcode decoding of a camera photograph.

## Data path

1. SAF opens XLSX read-only. A bounded private durable copy is created under app files.
2. XlsxPackage indexes the selected worksheet and reads DrawingML relationships. Shared media
   and one/two-cell anchors are mapped by original row and selected photo column.
3. Manual header/sheet/column mapping precedes session creation. Missing photo columns require
   explicit consent; creation occurs at export beyond populated cells/drawing columns.
4. SQLite products have primary key (session UUID, original row); the session retains sheet identity.
   Barcode is indexed for lookup, never used as a unique row identifier.
5. A durable request token fixes (session,row) BEFORE camera/picker/provider launch. A downloaded
   file is validated and fsynced, then renamed and its directory synced before a DB transaction
   references it. No current-row lookup is used to associate an asynchronous result.
6. Candidates are separate from approved images. Approval records undo history in a transaction.
   Files used by history are retained. The immutable source retains every original image.
7. Export runs off the main thread into a staging file. Unedited ZIP parts are copied as bytes;
   affected drawing XML/relationships/content types are patched. An approved addition is embedded
   as media, never a URL. Other cell values/types/formulas remain unchanged.
8. The result is reopened and semantic signatures of every cell are compared across all sheets.
   Source SHA-256 must match before and after. Only the consented photo header may be added.
9. Only a verified staged export is offered through SAF. After copying, SHA-256 of the SAF copy
   is compared to staging. Interrupted destination copies may be partial, but the verified internal
   export remains available through “استكمال نسخ التصدير السابق”. A new timestamped name is used.

## Search and image policy

Row navigation performs no internet request. Missing/corrupt photos expose a prepared text query;
name, barcode, name+barcode and edited brand/size/English queries are available. GTIN checksum
recognition prioritizes real retail barcodes without treating internal codes as authoritative.
Only a tapped image/query is sent to Google/Yandex. Costs, quantities and workbooks are never sent.
Yandex reverse search reuses the original uploader with manual WebView fallback. Google Lens
supports the original Google-app share adapter and file-attachment web path. External applications
can return through gallery selection when they do not supply a result callback.

Candidates retain original bytes. Only display thumbnails and provider search copies are resized.
Technical checks: file signature, decoder, 32 MB bound, 150 MP / 32768 dimension bounds, hash,
duplicate candidates, sampled validation; previews use ImageDecoder for EXIF orientation.
Source URL and acquisition timestamp are stored when known. Approval is always manual.

## Compatibility limits that are enforced, not hidden

- XLSX with normal DrawingML embedded pictures is supported. SMART STOCK V18 evidence includes
  61 oneCellAnchor pictures and a second file with reversed column order; both were tested privately.
- XLS (BIFF8), signed OOXML and newer rich-data/image-in-cell extensions are not yet supported.
  Unsupported image-in-cell/signed workbooks are rejected instead of silently rewritten.
- GIF/HEIF/AVIF input to the Excel candidate path is rejected with a readable message. The independent
  V1 camera/search path keeps its original decoder formats. Excel compatibility for WebP requires
  a desktop/mobile Excel field check; prefer JPEG/PNG until that check is complete.
- Search/provider availability, CAPTCHA and native Google-app behavior depend on the provider/device.
  No official provider API is claimed; no protection, TLS error or CAPTCHA is bypassed.
- Import uses bounded XML DOM metadata parsing rather than loading image bitmaps. 6000-row host
  tests do not establish peak RAM/ANR or latency on a physical S22 Ultra.
- No signing keystore is committed. A build without the original engineering key cannot be claimed
  compatible with the installed V1.2.0 signature.
