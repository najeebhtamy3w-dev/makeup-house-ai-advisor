# Visual Finder Lite V3.6 — isolated acquisition lab
No Android, Excel, main or development branch changes. Do not merge.
Base: 58eac27afb271df357313f0ba17f086aa90a35d1; Android subtree: 808ab12e7e1be1edc72f0a62657f8b4c098957b7.

This lab tests standard same-element HTML extraction (controlled pages), and public Open Beauty Facts selected-front-image variants as the measured field corpus. The current app already prefers the explicit Google imgurl/mediaurl; the experiment addresses the remaining thumbnail-only case. Browser checks are separate from the 40 source cases.

Requirements: Python 3, Pillow, NumPy, DejaVu Sans (contact sheets only). Place files in root/lab; create root/media and root/out. Put the five frozen metadata JSON files from the evidence ZIP in root, or use lab/fetch_metadata.py for a new sample. Run:
1. python lab/run.py
2. python lab/controls.py
3. python lab/contact.py

Public photos remain credited to Open Beauty Facts contributors, CC BY-SA. Record links and photo hashes in observed-results.json. APK or Excel generation is intentionally excluded. Byte/budget guards are experiment controls and not an approved Android feature. Measurements are desktop cloud, not physical phone or live Google/Yandex capture.
