# V2.4 resume state

Baseline 29c1952. Working branch: development/visual-finder-lite-v2-excel-workflow.
Do not recreate the branch, rebuild the application, or search for the old signing key.

Core source f380a398a815fc1c1e8bbb88ff07e06c0c08af27 passed CI run 47034187597:
30 Android/JVM tests passed, 4 opt-in tests skipped, separate real Yandex upload PASS,
11 OOXML checks PASS, lint and internal build PASS. Real SMART STOCK V18 exports privately verified.
6000 products / 302 original images passed; retain results unless affected code changes.

V2.3 was not executed before recovery. V2.4 adds the fieldDebug build type in
53de4720d2326b9106424e7472eadac36694a49b: Android Debug signature, .v2debug suffix,
original namespace/application ID/signing configuration preserved for the original channel.
Delivery pipeline: visual-finder-field-debug.yml. It runs isolated-variant tests, lint, package/signature
verification, emulator install/launch and archives the actual APK plus metadata.

V2.4 delivery COMPLETE: field CI run 47070903621 succeeded, 31 tests passed / 4 ignored,
lint PASS, Debug signature PASS, package isolation PASS, emulator install/launch PASS.
Core CI on the same source 53de4720d2326b9106424e7472eadac36694a49b also PASS (47070903214).
APK: MAKEUP-HOUSE-VISUAL-FINDER-LITE-V2.0-DEBUG.apk
Bytes: 7814293; SHA-256: effdb9f993459e50d9bcae17876010c62d3068b55ba26be82bc497a01b33ed90
Artifact: GitHub Actions artifact 15700668725, run 47070903621.
DO NOT rebuild this matching APK or repeat V2.3. Reuse the verified artifact for delivery/recovery.

Next only: owner field testing on SM-S908E and Microsoft Excel, as listed in T01–T60.
No physical phone/desktop Excel tests were performed; do not claim otherwise.
No main merge or production deployment performed. Original signing-key search is closed.
