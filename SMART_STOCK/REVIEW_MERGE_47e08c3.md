# مراجعة دمج SMART STOCK في main (الطلب #11، الدمج 47e08c3)

فرع المراجعة: `review/smart-stock`، مبني من main عند `b5a8b6b`. لا تعديل على main.

## المصادر المقارنة

| المرحلة | المرجع |
|---|---|
| نقطة ما قبل الدمج | `d33fc10` |
| الأصل الذي أسسته | `7f5bb6c` (نموذج V1 الأولي) ثم `d46063b`…`e8fd8ec` (1.0.0 → 1.3.0)، ومعه ملف `delivery/SMART_STOCK_V1.3.0_SOURCE_FINAL.zip` |
| تطوير Work | `88b57cc`…`799a04b` على `smart-stock/feature/dual-excel-product-photography` |
| الدمج | `47e08c3` (الأبوان: `d33fc10` و`799a04b`) |

## النتائج

1. **الدمج مطابق لنسخة Work التي جُرّبت.** `git diff 799a04b 47e08c3` فارغ تمامًا، ومجلد `SMART_STOCK/` على main (`b5a8b6b`) مطابق بايتًا ببايت لـ`799a04b`. دمج باحث الصور لم يمسّ أي ملف من ملفات SMART STOCK.
2. **وظائف الأصل باقية.** اختبارات طبقة البيانات الأصلية في ملف المصدر 1.3.0 (`AddItemTest` و`BomAndroidTest` و`MergeTest` و`WorkflowTest`) مطابقة بايتًا ببايت للموجودة على main، وكلها ناجحة. اختبارات `core` و`UiFlowTest` الأصلية لم يُحذف منها أي سطر. التغييرات في `Db` و`Models` و`Workflows` توسعات: رفع إصدار قاعدة البيانات، وإضافة قيم للتصفية، وتصدير الصور.
3. **خلل أُصلح في هذا الفرع — `.gitignore`.** النمط `data/` في `.gitignore` الجذري (المقصود به بيانات تشغيل الخادم) يطابق أيضًا `SMART_STOCK/app/src/{main,test}/java/com/smartstock/data/`.
   - **أثره على الأصل:** commits ‏1.0.0 إلى 1.3.0 في Git خلت من طبقة البيانات كلها (Repository وDb وBackup وغيرها) ومن اختباراتها. لم تكن قابلة للبناء من Git، وبقي المصدر الكامل في الملف المضغوط فقط.
   - **أثره على main الآن:** الملفات الحالية متتبعة لأنها أُضيفت قسرًا، لكن أي ملف جديد في هذه الحزمة سيُتجاهل بصمت عند `git add`.
   - **الإصلاح:** استثناء صريح في `SMART_STOCK/.gitignore` لهاتين الحزمتين فقط.
   - **التحقق:** قبل الإصلاح أعاد `git check-ignore` النمط `.gitignore:2:data/` لملفي `Db.java` و`MergeTest.java`. بعده لم يعُد يطابقهما، وظهر ملف تجريبي جديد في الحزمة في `git status`، وبقي `data/` و`server/data/` مُتجاهَلين.
   - **لا أثر وظيفي:** لا تغيير في الكود ولا في APK.
4. **ملاحظة CI (بلا تعديل):** `smart-stock-dev-validation.yml` يعمل فقط عند الدفع إلى فرع الميزة، فلا يتحقق من main بعد الدمج.

## الاختبارات (محليًا، JDK 21، Gradle 8.14.3، AGP 8.10.1، SDK 35)

- `python3 tools/image-tests/fixtures.py` ثم `./gradlew :app:testDebugUnitTest`: **76 اختبارًا، 0 إخفاق، 0 خطأ، 0 تخطٍّ** (14 مجموعة). هذه الـ75 المسجلة في V1.8 مضافًا إليها `TestIsolationTest`.
- `./gradlew :app:assembleDebug`: **BUILD SUCCESSFUL**.

## APK Debug

| البند | القيمة |
|---|---|
| المعرّف | `com.smartstock.dev.test` |
| الإصدار | 1.4.0-dev / 10401، minSdk 26، targetSdk 35 |
| الصلاحيات | CAMERA وVIBRATE فقط، دون INTERNET |
| التوقيع | APK Signature Scheme v2، والشهادة `CN=Android Debug` لمفتاح debug مولَّد في بيئة المراجعة |
| بصمة الشهادة SHA-256 | `9eb4c3e08c4b7e7534c95f33a68d8b0dfdd66f00e82105c44c98012fea0e52b4` |
| SHA-256 للملف | `0383f3379b66d45e535ad4ad65e63b2999fc38429128db465dc6b7a6de2ceddc` (16,448,052 بايت) |

**التوافق مع النسخة المثبتة:** النسخة التي جرّبها المالك (`SMART_STOCK_V1.4.0_DEV_TEST.apk`) موقعة بمفتاح DEV TEST الخاص، وبصمته `da4abe6a88162c2e721085f032e34e37377002f95c49fc2fd871789671c2ba33`. المعرّف واحد والشهادة مختلفة، لذلك:

- **لا يصلح كتحديث:** سيرفضه Android برسالة INSTALL_FAILED_UPDATE_INCOMPATIBLE.
- **ولا يصلح كتثبيت مستقل بجوارها:** لأن المعرّف نفسه.
- **يصلح للتثبيت المستقل** فقط على جهاز لا يحمل `com.smartstock.dev.test`. عندها يعيش بجوار `com.smartstock` و`com.smartstock.debug` و`com.smartstock.dev` دون مساس ببياناتها.

**ليصبح تحديثًا:** يعيد المالك توقيع هذا الملف نفسه بمفتاحه الخاص وفق الإجراء الموثق في `SMART_STOCK_EXECUTION_STATE.md` (‏`apksigner sign --ks-key-alias smartstock-dev-test` ثم `verify`)، ثم يقارن البصمة بـ`da4abe6a…`.

**ما لم يُتحقق منه:** المقارنة بايتًا ببايت مع APK الـCI (‏run 46968808034). تنزيل الـartifact محجوب بسياسة الشبكة في هذه الجلسة. المصدر نفسه مطابق.

## اقتراح الاعتماد

**اعتماد الدمج 47e08c3 كما هو.** المحتوى مطابق لما جرّبه المالك، ووظائف الأصل محفوظة، والاختبارات ناجحة. يُقترح كذلك دمج تصحيح `.gitignore` من `review/smart-stock` إلى main، بعد إذنك.
