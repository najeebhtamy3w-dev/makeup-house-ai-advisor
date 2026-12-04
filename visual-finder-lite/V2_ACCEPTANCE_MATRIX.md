# مصفوفة اختبارات القبول V2 — T01–T60

PASS أدناه يحدد طبقة الاختبار المذكورة فقط؛ لا يعني اختبار هاتف حقيقي. PARTIAL لا يُعد قبولًا نهائيًا.

| ID | الاختبار | الحالة | الدليل أو القيد |
|---|---|---|---|
| T01 | الرجوع من الشاشة الثانية | PARTIAL | WebView controls retained; real navigation field test pending |
| T02 | العودة إلى الرئيسية | PARTIAL | Android host navigation test passed in CI run 47034187597 (host only) |
| T03 | التصوير المباشر | PARTIAL | Original camera path preserved; physical camera pending |
| T04 | اختيار صورة من المعرض | PARTIAL | Original picker/prepare host tests; system picker field test pending |
| T05 | Google Lens Reverse Search | PARTIAL | Original Intent/web attachment contracts; real Google app pending |
| T06 | Yandex Reverse Search | BLOCKED | Real Yandex upload PASS in CI 47034187597; browser CAPTCHA; phone not available |
| T07 | استيراد Excel يحتوي على صور | PARTIAL | Real SMART STOCK ZIP import passed; Android SAF picker field test pending |
| T08 | استيراد Excel بصفوف دون صور | PARTIAL | Real no-image file and synthetic import passed; device UI pending |
| T09 | البحث باسم الصنف | PASS | SQLite name/substring tests passed in CI run 47034187597 (host only) |
| T10 | البحث بالباركود | PASS | SQLite code lookup passed in CI run 47034187597 (host only) |
| T11 | البحث بالاسم والباركود | PASS | Query variants unit test passed in CI run 47034187597 (host only) |
| T12 | التنقل المتسلسل | PASS | Actual Activity navigation host test passed in CI run 47034187597 (host only) |
| T13 | الوصول إلى صف دون صورة | PASS | Actual Activity missing-image row test passed in CI run 47034187597 (host only) |
| T14 | التحول إلى البحث النصي | PARTIAL | Workspace routing in code; device and provider cycle pending |
| T15 | Google Images Text Search | PARTIAL | Real browser returned images; Android WebView field test pending |
| T16 | Yandex Images Text Search | BLOCKED | Initial real browser results then CAPTCHA; not a full pass |
| T17 | تنزيل صورة من نتائج البحث | PARTIAL | Original gallery downloader and private product path; real download-to-product cycle pending |
| T18 | ربط الصورة بالصنف الصحيح | PASS | Durable late-request association host test passed in CI run 47034187597 (host only) |
| T19 | عرض الأصل والمرشح | PARTIAL | Comparison/zoom implementation; device review pending |
| T20 | استبدال صورة موجودة | PASS | JVM: replacement and anchor/media oracle |
| T21 | إضافة صورة لخانة فارغة | PASS | JVM: insertion with embedded bytes |
| T22 | حفظ والانتقال إلى التالي | PARTIAL | Approval transaction + sequential controls; exact UI action field test pending |
| T23 | التراجع عن الاستبدال | PASS | Undo integration host tests passed in CI run 47034187597 (host only) |
| T24 | التراجع عن الإضافة | PASS | Undo integration host tests passed in CI run 47034187597 (host only) |
| T25 | استعادة الجلسة بعد الإغلاق | PARTIAL | Close/reopen SQLite helper + Activity recreation; force-stop field test pending |
| T26 | استعادة الجلسة بعد إعادة الهاتف | BLOCKED | Physical phone unavailable |
| T27 | تصدير جزئي | PASS | JVM: subset approval export |
| T28 | تصدير نهائي | PARTIAL | Data export gate passed; final release/device validation pending |
| T29 | المحافظة على الأعمدة والصفوف | PASS | JVM: rows/columns/order/styles |
| T30 | مقارنة قيم الخلايا | PASS | JVM: every cell/type/formula |
| T31 | المحافظة على الملف الأصلي | PASS | JVM: unchanged source hashes |
| T32 | الباركود المكرر | PASS | Duplicate code row isolation host tests passed in CI run 47034187597 (host only) |
| T33 | ملف بآلاف المنتجات | PASS | JVM: 6000 rows + 302 original pictures |
| T34 | انقطاع الإنترنت | PARTIAL | Local workflow has no network dependency; interrupted provider phone test pending |
| T35 | انقطاع التطبيق أثناء الحفظ | NOT TESTED | Transactions/file-sync implemented; process-kill/power interruption not exercised |
| T36 | فتح الناتج في Microsoft Excel | BLOCKED | Microsoft Excel desktop unavailable |
| T37 | توافق SMART STOCK | PARTIAL | Real V18 exports privately tested; physical workflow pending |
| T38 | اختبار Samsung Galaxy S22 Ultra | BLOCKED | SM-S908E not connected to Work |
| T39 | التحديث فوق الإصدار السابق | BLOCKED | V2.4: isolated Debug is authorized; original-signature update is out of this field-test delivery |
| T40 | انحدار الوظائف القديمة | PARTIAL | Original Android host regression tests passed in CI run 47034187597 (host only) |
| T41 | صورة تالفة | PARTIAL | Corrupt/non-image decode rejection test passed in CI run 47034187597 (host only); corrupt-original UI field test pending |
| T42 | اسم دون باركود | PARTIAL | Query variant tested in latest suite; physical route pending |
| T43 | باركود دون اسم واضح | PARTIAL | Query variant tested in latest suite; physical route pending |
| T44 | منع الخلط عند التنقل السريع | PASS | Changed selected row during pending token host test passed in CI run 47034187597 (host only) |
| T45 | استقبال صورة بعد تطبيق خارجي | PARTIAL | Persisted camera/picker token; real external-app return pending |
| T46 | جلسات متعددة | PASS | SQLite independent sessions test passed in CI run 47034187597 (host only) |
| T47 | التصدير دون إنترنت | PASS | Offline local store/export test passed in CI run 47034187597 (host only) |
| T48 | الاستعادة بعد انقطاع التصدير | NOT TESTED | Verified staged export retained; interrupted destination-copy field test pending |
| T49 | تضمين الصور فعليًا | PASS | JVM + openpyxl: independent embedded images |
| T50 | عدم تسريب البيانات التجارية | PARTIAL | Static outbound field review and query unit test; no device packet capture |
| T51 | Excel متعدد الأوراق | PASS | JVM: multi-sheet names/parts retained |
| T52 | الأصفار الأولية | PASS | JVM: text barcodes with leading zeros |
| T53 | الصيغ وأنواع البيانات | PASS | JVM: types/formulas/styles/empty cells |
| T54 | صورة مشتركة في مواضع متعددة | PASS | JVM: shared media target isolation |
| T55 | منع اعتماد ملف غير صوري | PASS | Non-image rejection host test passed in CI run 47034187597 (host only) |
| T56 | استعادة الأصل بعد التراجع | PASS | Undo + source isolation host test passed in CI run 47034187597 (host only) |
| T57 | إضافة عمود صورة بعد الموافقة | PARTIAL | Consent dialog implemented; export column oracle passed; consent UI field test pending |
| T58 | سلامة الأصل بالـHash | PASS | JVM: source SHA-256 before/after |
| T59 | ملف ممثل لـ6000 منتج | PASS | JVM: measured 6000-row host workload |
| T60 | دورة العمل الكاملة | PARTIAL | JVM/SQLite portions exercised; provider + device + desktop Excel cycle remains blocked |


V2.4: isolated fieldDebug variant passed 31 Android host tests (4 opt-in ignored), APK signature and identity checks, and actual emulator install/launch (API 35), CI 47070903621; this does not upgrade physical S22/Excel or process-interruption tests to PASS.
