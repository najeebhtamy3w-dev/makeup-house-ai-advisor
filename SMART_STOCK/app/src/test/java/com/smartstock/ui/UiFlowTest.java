package com.smartstock.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.net.Uri;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ApplicationProvider;

import com.smartstock.core.TestUtil;
import com.smartstock.core.XlsxImporter;
import com.smartstock.core.XlsxPackage;
import com.smartstock.data.Db;
import com.smartstock.data.Models;
import com.smartstock.data.Repository;
import com.smartstock.data.Settings;
import com.smartstock.data.Workflows;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;

import java.io.File;
import java.io.FileOutputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

/** Drives the real screens end-to-end on the JVM (Robolectric) and saves screenshots for review. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "ar-w412dp-h915dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class UiFlowTest {
    Context ctx;
    Repository repo;
    long sid;

    @Before public void setUp() throws Exception {
        ctx = ApplicationProvider.getApplicationContext();
        // Each Robolectric test has a different cache directory; AndroidX's authority cache is static.
        java.util.Map<?, ?> providerPaths = org.robolectric.util.ReflectionHelpers.getStaticField(androidx.core.content.FileProvider.class, "sCache");
        providerPaths.clear();
        Db.reset();
        ctx.deleteDatabase(Db.NAME);
        ctx.getSharedPreferences(Settings.FILE, 0).edit().clear().commit();
        Settings.setSound(ctx, false);
        repo = new Repository(Db.get(ctx));
        File staged = TestUtil.fixture("f10_multisheet.xlsx");
        XlsxImporter.Result r;
        try (XlsxPackage pkg = new XlsxPackage(staged, Workflows.PARSER)) {
            XlsxImporter.HeaderScan h = XlsxImporter.scanHeader(pkg, pkg.defaultSheet());
            r = XlsxImporter.read(pkg, pkg.defaultSheet(), h.headerRow, h.match.map, h.headers, null);
        }
        Repository.SessionDraft d = new Repository.SessionDraft();
        d.name = "جرد نهاية الشهر"; d.shop = "محل النموذج"; d.countDate = "2026-11-25"; d.fileName = "f10_multisheet.xlsx"; d.currency = "ر.ي";
        sid = Workflows.createSession(ctx, staged, r, d, null);
        Settings.setActiveSession(ctx, sid);
    }

    @After public void tearDown() { Db.reset(); }

    /** Waits for background executors and runs posted UI callbacks until quiet. */
    static void flush() throws Exception {
        for (int i = 0; i < 6; i++) {
            Bg.DB.submit(() -> {}).get(30, TimeUnit.SECONDS);
            Bg.WORK.submit(() -> {}).get(60, TimeUnit.SECONDS);
            shadowOf(Looper.getMainLooper()).idle();
        }
    }

    static void shot(Activity a, String name) {
        String dir = System.getProperty("smartstock.out", "");
        if (dir.isEmpty()) return;
        File d = new File(dir, "ui_screens");
        d.mkdirs();
        View v = a.getWindow().getDecorView();
        int w = 1080, h = 2400;
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        v.layout(0, 0, w, h);
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        b.eraseColor(Color.WHITE);
        v.draw(new Canvas(b));
        try (FileOutputStream o = new FileOutputStream(new File(d, name + ".png"))) { b.compress(Bitmap.CompressFormat.PNG, 100, o); }
        catch (Exception e) { throw new RuntimeException(e); }
    }

    static List<View> all(View root) {
        List<View> out = new ArrayList<>();
        out.add(root);
        if (root instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) root).getChildCount(); i++) out.addAll(all(((ViewGroup) root).getChildAt(i)));
        return out;
    }

    static Button button(Activity a, String text) {
        for (View v : all(a.getWindow().getDecorView()))
            if (v instanceof Button && text.equals(((Button) v).getText().toString()) && v.isShown()) return (Button) v;
        throw new AssertionError("button not found: " + text);
    }

    static boolean hasText(Activity a, String fragment) {
        for (View v : all(a.getWindow().getDecorView()))
            if (v instanceof TextView && v.isShown() && ((TextView) v).getText().toString().contains(fragment)) return true;
        return false;
    }

    @Test public void homeShowsSessionStatsAndAllActions() throws Exception {
        ActivityController<MainActivity> c = Robolectric.buildActivity(MainActivity.class).setup();
        flush();
        MainActivity a = c.get();
        assertTrue(hasText(a, "جرد نهاية الشهر"));
        for (String s : new String[]{"استيراد Excel", "جرد الأصناف", "كشف الأصناف", "التقارير", "تصدير Excel", "الطباعة", "جلسات الجرد", "الإعدادات والنسخ الاحتياطي"})
            assertTrue(s, hasText(a, s));
        assertTrue(hasText(a, "نسبة الإنجاز"));
        shot(a, "01_home");
    }

    @Test public void countingScreenCumulativeSaveAndDoubleTapProtection() throws Exception {
        ActivityController<CountActivity> c = Robolectric.buildActivity(CountActivity.class).setup();
        flush();
        CountActivity a = c.get();
        shot(a, "02_count_empty");
        // scan / type barcode then ENTER (external scanner behaves the same way)
        a.code.setText("4600");
        a.code.onEditorAction(EditorInfo.IME_ACTION_SEARCH);
        flush();
        assertNotNull(a.current);
        assertEquals("عدسات فريش ليدي", a.current.name);
        assertFalse("scanning alone adds nothing", repo.item(a.current.id).counted);
        a.qty.setText("12");
        assertEquals("12", a.newV.getText().toString());
        assertEquals("12", a.afterV.getText().toString());
        assertTrue(a.totalV.getText().toString().startsWith("306.00"));
        shot(a, "03_count_item");
        Button save = button(a, "حفظ الكمية وجرد الصنف التالي");
        save.performClick();
        save.performClick();             // double tap
        flush();
        long id = repo.findByBarcode(sid, "4600").get(0).id;
        assertEquals(0, repo.item(id).qty.compareTo(new BigDecimal(12)));
        assertEquals(1, repo.opCount(sid));
        assertNull("ready for next item", a.current);
        // second count of the same item adds up
        a.code.setText("4600");
        a.code.onEditorAction(EditorInfo.IME_ACTION_SEARCH);
        flush();
        assertEquals("12", a.prevV.getText().toString());
        a.qty.setText("8");
        assertEquals("20", a.afterV.getText().toString());
        assertTrue(a.totalV.getText().toString().startsWith("510.00"));
        shot(a, "04_count_second");
        a.qty.onEditorAction(EditorInfo.IME_ACTION_DONE);
        flush();
        assertEquals(0, repo.item(id).qty.compareTo(new BigDecimal(20)));
        assertTrue(a.statusBar.getText().toString().contains("510.00"));
    }

    @Test public void unknownBarcodeDoesNotCreateItemAndDuplicateAsksToChoose() throws Exception {
        ActivityController<CountActivity> c = Robolectric.buildActivity(CountActivity.class).setup();
        flush();
        CountActivity a = c.get();
        a.code.setText("5555555555555");
        a.code.onEditorAction(EditorInfo.IME_ACTION_SEARCH);
        flush();
        assertNull(a.current);
        assertEquals(9, repo.stats(sid).items);
        androidx.appcompat.app.AlertDialog d = (androidx.appcompat.app.AlertDialog) org.robolectric.shadows.ShadowDialog.getLatestDialog();
        assertNotNull(d);
        assertTrue(d.isShowing());
        d.dismiss();
        a.code.setText("6281000000011");
        a.code.onEditorAction(EditorInfo.IME_ACTION_SEARCH);
        flush();
        assertNull("duplicate barcode must not auto-select", a.current);
        androidx.appcompat.app.AlertDialog chooser = (androidx.appcompat.app.AlertDialog) org.robolectric.shadows.ShadowDialog.getLatestDialog();
        assertEquals(2, chooser.getListView().getAdapter().getCount());
        shot(a, "05_duplicate_chooser");
    }

    @Test public void searchByNameFromCountScreen() throws Exception {
        ActivityController<CountActivity> c = Robolectric.buildActivity(CountActivity.class).setup();
        flush();
        CountActivity a = c.get();
        a.code.setText("بدون باركود");
        a.code.onEditorAction(EditorInfo.IME_ACTION_SEARCH);
        flush();
        assertNotNull(a.current);
        assertEquals("كريم بدون باركود", a.current.name);
    }

    @Test public void scannerBurstInQuantityFieldIsTreatedAsBarcode() throws Exception {
        ActivityController<CountActivity> c = Robolectric.buildActivity(CountActivity.class).setup();
        flush();
        CountActivity a = c.get();
        a.code.setText("4600");
        a.code.onEditorAction(EditorInfo.IME_ACTION_SEARCH);
        flush();
        a.qty.setText("");
        a.qty.setText("7000000000004"); // arrives "instantly" like a keyboard-wedge scanner
        a.qtyFirstKeyAt = android.os.SystemClock.uptimeMillis();
        a.qty.onEditorAction(EditorInfo.IME_ACTION_DONE);
        flush();
        assertEquals("عطر كبير", a.current.name);
        assertEquals(0, repo.opCount(sid)); // nothing saved for the previous item
    }

    @Test public void itemsListReportsSessionsSettingsRender() throws Exception {
        repo.addCount(repo.findByBarcode(sid, "4600").get(0).id, new BigDecimal(20), "t1");
        repo.addCount(repo.findByBarcode(sid, "7000000000002").get(0).id, BigDecimal.ZERO, "t2");
        ItemsActivity items = Robolectric.buildActivity(ItemsActivity.class).setup().get();
        flush();
        RecyclerView rv = null;
        for (View v : all(items.getWindow().getDecorView())) if (v instanceof RecyclerView) rv = (RecyclerView) v;
        assertNotNull(rv);
        assertEquals(9, rv.getAdapter().getItemCount());
        shot(items, "06_items");
        items.filter = Models.Filter.UNCOUNTED; items.reload(); flush();
        assertEquals(7, rv.getAdapter().getItemCount());

        ReportsActivity rep = Robolectric.buildActivity(ReportsActivity.class).setup().get();
        flush();
        assertTrue(hasText(rep, "510.00"));
        shot(rep, "07_reports");

        SessionsActivity ses = Robolectric.buildActivity(SessionsActivity.class).setup().get();
        flush();
        assertTrue(hasText(ses, "جرد نهاية الشهر"));
        shot(ses, "08_sessions");

        SettingsActivity set = Robolectric.buildActivity(SettingsActivity.class).setup().get();
        flush();
        assertTrue(hasText(set, "النسخ الاحتياطي"));
        shot(set, "09_settings");

        ExportActivity ex = Robolectric.buildActivity(ExportActivity.class).setup().get();
        flush();
        ex.prepare(() -> {});
        flush();
        assertNotNull(ex.last);
        assertEquals(9, ex.last.rows);
        assertTrue(ex.status.getText().toString().contains("مطابقة"));
        shot(ex, "10_export");

        PrintActivity pr = Robolectric.buildActivity(PrintActivity.class).setup().get();
        flush();
        assertTrue(hasText(pr, "جميع الأصناف (الافتراضي)"));
        shot(pr, "11_print_options");
    }

    @Test public void importWizardFromSharedFile() throws Exception {
        File f = TestUtil.fixture("f_single_reordered.xlsx");
        Intent i = new Intent(ctx, ImportActivity.class).setAction(Intent.ACTION_VIEW).setData(Uri.fromFile(f));
        ActivityController<ImportActivity> c = Robolectric.buildActivity(ImportActivity.class, i).setup();
        flush();
        ImportActivity a = c.get();
        assertNotNull("summary reached", a.result);
        assertEquals(20, a.result.rows.size());
        assertTrue(hasText(a, "ملخص الاستيراد"));
        shot(a, "12_import_summary");
        button(a, "بدء الجرد").performClick();
        flush();
        assertEquals(2, repo.sessions().size());
        long newSid = Settings.activeSession(ctx);
        assertNotEquals(sid, newSid);
        assertEquals(20, repo.stats(newSid).items);
        assertEquals(0, repo.stats(sid).counted); // previous session untouched
    }

    @Test public void importNeedsMappingForAmbiguousHeaders() throws Exception {
        File f = TestUtil.fixture("f_ambiguous.xlsx");
        Intent i = new Intent(ctx, ImportActivity.class).setAction(Intent.ACTION_VIEW).setData(Uri.fromFile(f));
        ActivityController<ImportActivity> c = Robolectric.buildActivity(ImportActivity.class, i).setup();
        flush();
        ImportActivity a = c.get();
        assertNull(a.result);
        androidx.appcompat.app.AlertDialog d = (androidx.appcompat.app.AlertDialog) org.robolectric.shadows.ShadowDialog.getLatestDialog();
        assertTrue(d.isShowing());
        d.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).performClick(); // accept suggested mapping
        flush();
        assertNotNull(a.result);
    }
    @Test public void quantityAndSaveTokenSurviveRecreationDuringPhotography() throws Exception {
        ActivityController<CountActivity> first = Robolectric.buildActivity(CountActivity.class).setup();
        flush();
        CountActivity a = first.get();
        Models.Item it = repo.query(sid, "", Models.Filter.ALL, null, Models.Sort.SEQ, 1, 0).get(0);
        a.show(it);a.qty.setText("7");a.cameraItemId = it.id;
        String token = a.pendingToken;
        android.os.Bundle state = new android.os.Bundle();
        first.saveInstanceState(state).pause().stop().destroy();
        ActivityController<CountActivity> second = Robolectric.buildActivity(CountActivity.class).create(state).start().resume().visible();
        flush();
        CountActivity restored = second.get();
        assertEquals("7", restored.qty.getText().toString());
        assertEquals(token, restored.pendingToken);
        assertEquals(it.id, restored.current.id);
        assertEquals(it.id, restored.cameraItemId);
        // Original single-workbook sessions without a photo column keep their original count UI.
        assertEquals(View.GONE, restored.productPhotoBox.getVisibility());
        assertFalse(repo.item(it.id).counted);
        second.pause().stop().destroy();
    }

    File imageResource(String name, boolean photo) throws Exception {
        File directory = new File(ctx.getCacheDir(), "share");directory.mkdirs();
        File file = photo ? File.createTempFile("product_capture_", ".jpg", ctx.getCacheDir()) : new File(directory, name);
        try (java.io.InputStream in = getClass().getResourceAsStream("/" + name); java.io.OutputStream out = new FileOutputStream(file)) {
            assertNotNull("Generate synthetic fixtures before Android tests", in);
            in.transferTo(out);
        }
        return file;
    }

    @Test public void integratedImagePreviewCaptureReplacementAndReports() throws Exception {
        File workbook = imageResource("partial.xlsx", false);
        XlsxImporter.Result result;
        try (XlsxPackage pkg = new XlsxPackage(workbook, Workflows.PARSER)) {
            XlsxImporter.HeaderScan h = XlsxImporter.scanHeader(pkg, pkg.defaultSheet());
            result = XlsxImporter.read(pkg, pkg.defaultSheet(), h.headerRow, h.match.map, h.headers, null);
        }
        result.images = com.smartstock.images.WorkbookImages.extract(workbook, result.sheetPath,
            com.smartstock.data.ProductImages.column(result.headers), com.smartstock.data.ProductImages.rows(result),
            com.smartstock.data.ProductImages.store(ctx), com.smartstock.data.ProductImages.VALIDATOR, null);
        Repository.SessionDraft draft = new Repository.SessionDraft();draft.name = "اختبار الصور";draft.countDate = "2026-12-02";draft.fileName = "partial.xlsx";
        long photos = Workflows.createSession(ctx, workbook, result, draft, null);
        Settings.setActiveSession(ctx, photos);
        List<Models.Item> items = repo.query(photos, "", Models.Filter.ALL, null, Models.Sort.SEQ, 100, 0);
        ActivityController<CountActivity> controller = Robolectric.buildActivity(CountActivity.class).setup();flush();
        CountActivity a = controller.get();a.show(items.get(0));flush();
        assertTrue(a.photoStatus.getText().toString().contains("Excel"));
        assertEquals(View.VISIBLE, a.productPhotoBox.getVisibility());
        shot(a, "15_imported_product_image");
        String original = com.smartstock.data.ProductImages.current(repo, items.get(0).id).sha;
        a.qty.setText("3");a.doSave(new BigDecimal("3"));flush();
        assertEquals(original, com.smartstock.data.ProductImages.current(repo, items.get(0).id).sha);
        a.show(items.get(80));flush();assertEquals("تصوير المنتج", a.photoStatus.getText().toString());
        shot(a, "16_missing_product_image");
        a.qty.setText("7");a.cameraItemId = a.current.id;
        // Synthetic bytes pass through the real capture-result processor, never a fake camera UI.
        a.receivePhoto(imageResource("p90.png", true).getName());flush();
        assertEquals("7", a.qty.getText().toString());
        shot(a, "17_new_product_image_pending_save");
        a.doSave(new BigDecimal("7"));flush();
        assertEquals("CAPTURED_VALID", com.smartstock.data.ProductImages.current(repo, items.get(80).id).status);
        a.show(items.get(0));flush();a.cameraItemId = a.current.id;
        a.receivePhoto(imageResource("p109.png", true).getName());flush();
        a.doSave(BigDecimal.ONE);flush();a.show(repo.item(items.get(0).id));flush();
        assertEquals("REPLACED_VALID", com.smartstock.data.ProductImages.current(repo, items.get(0).id).status);
        shot(a, "18_replaced_product_image");
        // Loading a different row must discard pending captures and show only that row's image state.
        a.show(items.get(81));flush();assertNull(a.pendingPhoto);assertEquals("تصوير المنتج", a.photoStatus.getText().toString());
        controller.pause().stop().destroy();
        ActivityController<ReportsActivity> reports = Robolectric.buildActivity(ReportsActivity.class).setup();flush();
        shot(reports.get(), "19_image_completion_report");reports.pause().stop().destroy();
        Uri uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.getPackageName() + ".files", workbook);
        ActivityController<ImportActivity> importer = Robolectric.buildActivity(ImportActivity.class,
            new Intent(Intent.ACTION_VIEW, uri)).setup();flush();
        assertNotNull(importer.get().result);assertEquals(60, importer.get().result.images.valid.size());
        shot(importer.get(), "20_image_import_summary");importer.pause().stop().destroy();
    }

    @Test public void dualImportIsAvailablePlusFirstAndOrdinaryExportUsesBothFiles() throws Exception {
        File first=imageResource("plus.xlsx",false),second=imageResource("partial.xlsx",false);
        Uri firstUri=androidx.core.content.FileProvider.getUriForFile(ctx,ctx.getPackageName()+".files",first);
        Uri secondUri=androidx.core.content.FileProvider.getUriForFile(ctx,ctx.getPackageName()+".files",second);
        ActivityController<ImportActivity> controller=Robolectric.buildActivity(ImportActivity.class,new Intent(Intent.ACTION_VIEW,firstUri).putExtra(ImportActivity.EXTRA_DUAL,true)).setup();flush();
        ImportActivity activity=controller.get();assertEquals(-1,com.smartstock.data.ProductImages.column(activity.result.headers));
        Button start=null;for(View view:all(activity.getWindow().getDecorView()))if(view instanceof Button&&((Button)view).getText().toString().equals("بدء الجرد"))start=(Button)view;
        assertNotNull(start);assertFalse(start.isEnabled());activity.attachPartner(secondUri);flush();
        assertNotNull(activity.partnerResult);assertTrue(com.smartstock.data.ProductImages.column(activity.result.headers)>=0);assertEquals(-1,com.smartstock.data.ProductImages.column(activity.partnerResult.headers));
        shot(activity,"21_dual_import_ready_plus_first");
        Repository.SessionDraft d=new Repository.SessionDraft();d.name="ملفان";d.countDate="2026-12-02";d.fileName=activity.fileName;d.partnerStaged=activity.partnerStaged;d.partnerResult=activity.partnerResult;
        long shared=Workflows.createSession(ctx,activity.staged,activity.result,d,null);assertTrue(com.smartstock.data.DualWorkbook.exists(repo,shared));
        Settings.setActiveSession(ctx,shared);controller.pause().stop().destroy();
        ActivityController<ExportActivity> exports=Robolectric.buildActivity(ExportActivity.class).setup();flush();ExportActivity export=exports.get();assertTrue(export.dualMode);
        java.util.List<String> labels=new ArrayList<>();for(View v:all(export.getWindow().getDecorView()))if(v instanceof Button)labels.add(((Button)v).getText().toString());
        assertTrue(labels.contains("حفظ الملفين في مجلد واحد"));assertTrue(labels.contains("مشاركة ملفي Excel معًا"));assertFalse(labels.contains("حفظ في ذاكرة الهاتف"));
        export.prepareDual(()->{});flush();assertNotNull(export.lastDual);export.shareDual();flush();
        Intent chooser=shadowOf(export).getNextStartedActivity();assertNotNull(chooser);
        Intent share=chooser.getParcelableExtra(Intent.EXTRA_INTENT);assertEquals(Intent.ACTION_SEND_MULTIPLE,share.getAction());assertEquals(2,share.getParcelableArrayListExtra(Intent.EXTRA_STREAM).size());
        PairedExportProvider provider = new PairedExportProvider();
        android.content.pm.ProviderInfo providerInfo = new android.content.pm.ProviderInfo();providerInfo.authority="com.smartstock.test.documents";providerInfo.exported=true;providerInfo.grantUriPermissions=true;providerInfo.readPermission="android.permission.MANAGE_DOCUMENTS";providerInfo.writePermission="android.permission.MANAGE_DOCUMENTS";
        provider.attachInfo(ctx,providerInfo);org.robolectric.shadows.ShadowContentResolver.registerProviderInternal(providerInfo.authority,provider);
        export.saveDualToFolder(android.provider.DocumentsContract.buildTreeDocumentUri(providerInfo.authority,"root"));flush();
        assertEquals(2,provider.files.size());
        for(File saved:provider.files.values()) {
            String expected=saved.getName().contains("المتكامل")?com.smartstock.data.Backup.sha256(export.lastDual.plus.file):com.smartstock.data.Backup.sha256(export.lastDual.images.file);
            assertEquals(expected,com.smartstock.data.Backup.sha256(saved));
        }
        shot(export,"22_dual_export_default_actions");exports.pause().stop().destroy();
    }
    @Test public void photoFirstImportAlsoPairsPlusWorkbook() throws Exception {
        File first=imageResource("partial.xlsx",false),second=imageResource("plus_reordered.xlsx",false);
        Uri uri=androidx.core.content.FileProvider.getUriForFile(ctx,ctx.getPackageName()+".files",first);
        ActivityController<ImportActivity> controller=Robolectric.buildActivity(ImportActivity.class,new Intent(Intent.ACTION_VIEW,uri).putExtra(ImportActivity.EXTRA_DUAL,true)).setup();flush();
        ImportActivity activity=controller.get();activity.attachPartner(androidx.core.content.FileProvider.getUriForFile(ctx,ctx.getPackageName()+".files",second));flush();assertNotNull(activity.partnerResult);assertTrue(activity.dualRequested);controller.pause().stop().destroy();
    }
    @Test public void captureFlashCancelArePhysicallyLeftToRightUnderArabicRtl() throws Exception {
        ActivityController<ProductCameraActivity> controller=Robolectric.buildActivity(ProductCameraActivity.class).create();ProductCameraActivity camera=controller.get();
        View root=camera.getWindow().getDecorView();root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.measure(View.MeasureSpec.makeMeasureSpec(1080,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(2400,View.MeasureSpec.EXACTLY));root.layout(0,0,1080,2400);
        assertTrue(camera.shutter.getLeft()<camera.flash.getLeft());assertTrue(camera.flash.getLeft()<camera.cancel.getLeft());assertTrue(camera.shutter.getMinHeight()>=Ui.dp(camera,72));
        shot(camera,"23_camera_left_hand_capture_rtl");controller.destroy();
    }
    public static class PairedExportProvider extends android.provider.DocumentsProvider {
        final java.util.Map<String,File> files=new java.util.LinkedHashMap<>();
        public boolean onCreate(){return true;}
        public android.database.Cursor queryRoots(String[] projection){
            android.database.MatrixCursor cursor=new android.database.MatrixCursor(new String[]{"root_id","document_id","title","flags"});cursor.addRow(new Object[]{"root","root","Test documents",android.provider.DocumentsContract.Root.FLAG_SUPPORTS_CREATE});return cursor;
        }
        public android.database.Cursor queryDocument(String id,String[] projection){
            android.database.MatrixCursor cursor=new android.database.MatrixCursor(new String[]{"document_id","_display_name","mime_type","flags","_size"});File file=files.get(id);
            cursor.addRow(new Object[]{id,file==null?"root":file.getName(),file==null?android.provider.DocumentsContract.Document.MIME_TYPE_DIR:ExportActivity.XLSX,
                file==null?android.provider.DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE:android.provider.DocumentsContract.Document.FLAG_SUPPORTS_WRITE|android.provider.DocumentsContract.Document.FLAG_SUPPORTS_DELETE,file==null?0:file.length()});return cursor;
        }
        public android.database.Cursor queryChildDocuments(String parent,String[] projection,String sort){return new android.database.MatrixCursor(new String[]{"document_id","_display_name","mime_type","flags","_size"});}
        public String createDocument(String parent,String mime,String name)throws java.io.FileNotFoundException {
            File dir=new File(getContext().getCacheDir(),"paired_saf");dir.mkdirs();String id=java.util.UUID.randomUUID().toString();files.put(id,new File(dir,name));return id;
        }
        public android.os.ParcelFileDescriptor openDocument(String id,String mode,android.os.CancellationSignal signal)throws java.io.FileNotFoundException {
            File file=files.get(id);if(file==null)throw new java.io.FileNotFoundException(id);
            return android.os.ParcelFileDescriptor.open(file,android.os.ParcelFileDescriptor.parseMode(mode));
        }
        public void deleteDocument(String id){File file=files.remove(id);if(file!=null)file.delete();}
        public boolean isChildDocument(String parent,String child){return "root".equals(parent)&&files.containsKey(child);}
    }
}
