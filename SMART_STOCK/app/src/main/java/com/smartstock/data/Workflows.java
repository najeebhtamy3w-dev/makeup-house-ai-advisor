package com.smartstock.data;

import android.content.Context;

import com.smartstock.core.ColumnMap;
import com.smartstock.core.ExportVerifier;
import com.smartstock.core.Field;
import com.smartstock.core.Num;
import com.smartstock.core.XlsxExporter;
import com.smartstock.core.XlsxImporter;
import com.smartstock.core.XlsxPackage;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Import-to-session and verified export, shared by the UI and the automated tests. */
public final class Workflows {
    private Workflows() {}

    public static final XlsxPackage.ParserFactory PARSER = android.util.Xml::newPullParser;

    public static File sourcesDir(Context c) {
        File d = new File(c.getFilesDir(), "sources");
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return d;
    }

    /** Copies an incoming stream to a private staging file (the original document is never modified). */
    public static File stage(Context c, InputStream in) throws IOException {
        File f = new File(c.getCacheDir(), "incoming_" + UUID.randomUUID() + ".xlsx");
        try (InputStream s = in; OutputStream o = new FileOutputStream(f)) {
            byte[] b = new byte[1 << 16]; int n;
            while ((n = s.read(b)) > 0) o.write(b, 0, n);
        }
        return f;
    }

    public static String summaryText(XlsxImporter.Result r, String fileName) {
        StringBuilder b = new StringBuilder();
        b.append("اسم الملف: ").append(fileName).append('\n');
        b.append("اسم الورقة: ").append(r.sheetName).append('\n');
        b.append("صف العناوين: ").append(r.headerRow).append('\n');
        b.append("عدد الأصناف: ").append(r.rows.size()).append('\n');
        b.append("الصفوف الفارغة بين الأصناف: ").append(r.emptyRowsInside).append('\n');
        if (r.trailingEmptyRows > 0) b.append("صفوف مجهزة فارغة في نهاية الورقة (تم تجاهلها): ").append(r.trailingEmptyRows).append('\n');
        b.append("الباركودات المكررة: ").append(r.duplicateBarcodeValues).append(" باركود في ").append(r.duplicateBarcodeRows).append(" صف\n");
        b.append("أصناف بدون باركود: ").append(r.noBarcode).append('\n');
        b.append("تكاليف غير صالحة: ").append(r.invalidCost).append('\n');
        b.append("كميات غير صالحة: ").append(r.invalidQty).append('\n');
        if (r.formulaCosts > 0) b.append("تكاليف من معادلات (استُخدمت قيمها المحسوبة): ").append(r.formulaCosts).append('\n');
        if (r.skippedErrorRows > 0) b.append("صفوف أخطاء معادلات بدون بيانات (تم تجاهلها): ").append(r.skippedErrorRows).append('\n');
        if (r.skippedIncompleteRows > 0) b.append("صفوف بدون اسم وباركود (تم تجاهلها): ").append(r.skippedIncompleteRows).append('\n');
        b.append("عمود الإجمالي: ").append(r.map.has(Field.TOTAL) ? "موجود (" + ColumnMap.colLetters(r.map.get(Field.TOTAL)) + ")" : "سيُنشأ في العمود " + ColumnMap.colLetters(r.maxColumn + 1));
        if (r.images != null) {
            b.append('\n').append(r.images.summary(r.rows.size()));
            if (!r.images.complete()) b.append("\nتنبيه: تصدير الصور الكامل معلق حتى معالجة الصور التالفة/غير المدعومة/غير المحسومة. الملف الأصلي محفوظ.");
        }
        return b.toString();
    }

    /** Moves the staged workbook into private storage and creates the session (single transaction). */
    public static long createSession(Context c, File staged, XlsxImporter.Result r, Repository.SessionDraft d, Repository.Progress p) throws IOException {
        String rel = "sources/" + UUID.randomUUID() + ".xlsx";
        File dest = new File(c.getFilesDir(), rel);
        Backup.copyFile(staged, dest);
        d.sourceFile = rel;
        android.database.sqlite.SQLiteDatabase db = Db.get(c).getWritableDatabase();
        db.beginTransaction();
        try {
            Repository repo = new Repository(Db.get(c));
            long sid = repo.createSession(d, r, summaryText(r, d.fileName), p);
            if (r.images != null) ProductImages.importIndex(c, repo, sid, r.images);
            if (d.partnerStaged != null && d.partnerResult != null) {
                com.smartstock.images.WorkbookImages.requireImageFree(d.partnerStaged);
                DualWorkbook.attach(c, repo, sid, d.partnerStaged, d.partnerResult, DualWorkbook.validate(r, d.partnerResult));
            }
            db.setTransactionSuccessful();
            return sid;
        } catch (Exception e) {
            //noinspection ResultOfMethodCallIgnored
            dest.delete();
            throw new IOException("تعذر حفظ جلسة الجرد وصورها", e);
        } finally { db.endTransaction(); }
    }

    public static final class ExportReport {
        public File file; public int rows; public BigDecimal sumQty, sumValue; public Models.Stats stats; public int formulasRemoved;
        public Map<Long,Integer> outputRows = new HashMap<>();
    }

    /**
     * Writes the export to a private temp file, re-opens it and verifies every item row against the
     * database, checks that the file totals equal the database totals, and only then returns it.
     */
    public static ExportReport exportVerified(Context c, long sid) throws Exception {
        Repository repo = new Repository(Db.get(c));
        List<Models.Item> items = new ArrayList<>();
        Models.Session s;
        android.database.sqlite.SQLiteDatabase db = repo.db();
        db.beginTransaction();
        try { s = repo.session(sid); repo.forEach(sid, null, null, items::add); db.setTransactionSuccessful(); }
        finally { db.endTransaction(); }
        ExportReport report = exportSnapshot(c, s, items, null, "export_" + sid);
        applyImages(c, repo, s, items, report);
        return report;
    }

    static ExportReport exportSnapshot(Context c, Models.Session s, List<Models.Item> items, Map<Long,Integer> rowMap, String label) throws Exception {
        long sid = s.id;
        File src = new File(c.getFilesDir(), s.sourceFile);
        if (!src.exists()) throw new IOException("الملف الأصلي المحفوظ للجلسة مفقود");
        XlsxExporter.Spec spec = new XlsxExporter.Spec();
        spec.sheetPath = s.sheetPath;
        spec.headerRow = s.headerRow;
        spec.qtyCol = s.colMap.get(Field.QTY);
        spec.costCol = s.colMap.get(Field.COST);
        spec.totalCol = s.totalCol;
        spec.totalColCreated = s.totalCreated;
        spec.values = new HashMap<>();
        List<ExportVerifier.Expected> expected = new ArrayList<>();
        Map<Long, ExportVerifier.Expected> addedExpected = new HashMap<>();
        try (XlsxPackage pkg = new XlsxPackage(src, PARSER)) { spec.dateStyles = pkg.dateStyles(); }
        for (Models.Item it : items) {
            int targetRow = rowMap == null || it.added ? it.rowNum : rowMap.getOrDefault(it.id, -1);
            if (!it.added && targetRow < 1) throw new IOException("صنف غير مربوط بملف المتكامل بلاس");
            BigDecimal total = it.total();
            ExportVerifier.Expected e = new ExportVerifier.Expected();
            e.rowNum = targetRow; e.name = it.name; e.barcode = it.barcode; e.cost = it.cost; e.qty = it.qty; e.total = total;
            expected.add(e);
            if (it.added) {
                // item found during counting: written as a new row in the same column order as the file
                XlsxExporter.NewRow nr = new XlsxExporter.NewRow();
                nr.key = it.id;
                putIf(nr, s.colMap.get(Field.GROUP), it.group);
                putIf(nr, s.colMap.get(Field.NAME), it.name);
                putIf(nr, s.colMap.get(Field.UNIT), it.unit);
                putIf(nr, s.colMap.get(Field.PACK), it.pack);
                putIf(nr, s.colMap.get(Field.BARCODE), it.barcode);      // text: keeps leading zeros
                if (s.colMap.has(Field.EXPIRY)) nr.cells.put(s.colMap.get(Field.EXPIRY), new XlsxExporter.DateValue(it.expiry));
                nr.cells.put(s.colMap.get(Field.QTY), it.qty);
                nr.cells.put(s.colMap.get(Field.COST), it.cost);
                if (total != null) nr.cells.put(s.totalCol, total);
                spec.appended.add(nr);
                addedExpected.put(it.id, e);
            } else {
                spec.values.put(targetRow, new XlsxExporter.RowValues(it.qty, total));
                spec.lastItemRow = Math.max(spec.lastItemRow, targetRow);
            }
        }
        File out = new File(c.getCacheDir(), label + ".xlsx");
        XlsxExporter.Stats st;
        try (OutputStream o = new FileOutputStream(out)) { st = XlsxExporter.export(src, spec, o); }
        for (Map.Entry<Long, ExportVerifier.Expected> e : addedExpected.entrySet()) {
            Integer row = st.appendedRows.get(e.getKey());
            if (row == null) throw new IOException("تعذر كتابة صنف مضاف في الملف");
            e.getValue().rowNum = row;
        }
        ColumnMap mapWithTotal = new ColumnMap(s.colMap);
        ExportVerifier.Report rep = ExportVerifier.verify(out, PARSER, s.sheetPath, s.headerRow, mapWithTotal, s.totalCol, s.headers, expected);
        if (rep.error != null) throw new IOException("فشل التحقق من الملف المصدّر: " + rep.error);
        Models.Stats stats = new Models.Stats();
        for (Models.Item it : items) { stats.items++; if (it.counted) stats.counted++;
            stats.sumQty = stats.sumQty.add(it.qty); if (it.total() != null) stats.sumValue = stats.sumValue.add(it.total()); }

        if (rep.sumQty.compareTo(stats.sumQty) != 0 || rep.sumTotal.compareTo(stats.sumValue) != 0)
            throw new IOException("إجماليات الملف لا تطابق قاعدة البيانات");
        ExportReport r = new ExportReport();
        r.file = out; r.rows = rep.checkedRows; r.sumQty = Num.strip(rep.sumQty); r.sumValue = Num.strip(rep.sumTotal); r.stats = stats;
        r.formulasRemoved = st.formulasRemoved;
        for (Models.Item it : items) r.outputRows.put(it.id, it.added ? st.appendedRows.get(it.id) : (rowMap == null ? it.rowNum : rowMap.get(it.id)));
        return r;
    }

    public static final class DualExportReport { public ExportReport images, plus; }

    /** Both templates consume one immutable inventory snapshot. No counting rule is duplicated. */
    public static DualExportReport exportDualVerified(Context c, long sid) throws Exception {
        Repository repo = new Repository(Db.get(c));
        List<Models.Item> items = new ArrayList<>();
        Models.Session primary, partner;
        Map<Long,Integer> rowMap;
        Map<Long,File> edits;
        android.database.sqlite.SQLiteDatabase db = repo.db(); db.beginTransaction();
        try {
            primary = repo.session(sid); partner = DualWorkbook.template(repo, primary);
            if (partner == null) throw new IOException("لم يتم إرفاق ملف المتكامل بلاس لهذه الجلسة");
            repo.forEach(sid, null, null, items::add); rowMap = DualWorkbook.rows(repo, sid);
            edits = imageEdits(c, repo, items); db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
        String token = UUID.randomUUID().toString();
        DualExportReport out = new DualExportReport();
        out.images = exportSnapshot(c, primary, items, null, "images_" + token);
        applyImages(c, primary, items, out.images, edits);
        out.plus = exportSnapshot(c, partner, items, rowMap, "plus_" + token);
        // Explicitly reject image-bearing Plus templates rather than silently stripping foreign content.
        try (XlsxPackage pkg = new XlsxPackage(out.plus.file, PARSER)) {
            com.smartstock.images.WorkbookImages.Index check = com.smartstock.images.WorkbookImages.extract(out.plus.file, partner.sheetPath, -1,
                new java.util.HashSet<>(), ProductImages.store(c), ProductImages.VALIDATOR, null);
            if (!check.images.isEmpty() || !check.complete()) throw new IOException("ملف المتكامل بلاس يحتوي على صور");
        }
        com.smartstock.images.WorkbookImages.requireImageFree(out.plus.file);
        if (out.images.sumQty.compareTo(out.plus.sumQty) != 0 || out.images.sumValue.compareTo(out.plus.sumValue) != 0)
            throw new IOException("عدم تطابق إجماليات الملفين");
        return out;
    }

    static Map<Long,File> imageEdits(Context c, Repository repo, List<Models.Item> items) throws Exception {
        Map<Long,File> edits = new HashMap<>();
        for (Models.Item it : items) {
            ProductImages.Record im = ProductImages.current(repo, it.id);
            if (im != null && im.valid() && "CAPTURED_BY_CAMERA".equals(im.origin)) {
                File f = new File(c.getFilesDir(), im.local);
                if (!f.exists() || !com.smartstock.images.WorkbookImages.sha256(f).equals(im.sha)) throw new IOException("صورة مفقودة أو تالفة");
                edits.put(it.id, f);
            }
        } return edits;
    }
    static void applyImages(Context c, Repository repo, Models.Session s, List<Models.Item> items, ExportReport out) throws Exception {
        applyImages(c, s, items, out, imageEdits(c, repo, items));
    }
    static void applyImages(Context c, Models.Session s, List<Models.Item> items, ExportReport out, Map<Long,File> edits) throws Exception {
        int column = ProductImages.column(s.headers); if (column < 0 && edits.isEmpty()) return;
        if (column < 0) throw new IOException("ملف الجلسة لا يحتوي على عمود تصوير المنتج");
        java.util.Set<Integer> rows = new java.util.HashSet<>(out.outputRows.values());
        Map<Integer,File> rowEdits = new HashMap<>();
        for (Map.Entry<Long,File> edit : edits.entrySet()) { Integer row = out.outputRows.get(edit.getKey());
            if (row == null) throw new IOException("صف صورة مفقود بعد التصدير"); rowEdits.put(row, edit.getValue()); }
        File patched = new File(c.getCacheDir(), "photos_" + UUID.randomUUID() + ".xlsx");
        com.smartstock.images.WorkbookImages.write(out.file, patched, s.sheetPath, column, rows, rowEdits, ProductImages.store(c), ProductImages.VALIDATOR);
        out.file = patched;
    }

    // ------------------------------------------------------------------ multi-phone merge

    /** Reads one phone's exported workbook for merging. Quantities and costs come from the file. */
    public static Repository.MergeInput readForMerge(File staged, String fileName, List<Repository.MergeInput> already) throws Exception {
        String sha = Backup.sha256(staged);
        for (Repository.MergeInput m : already)
            if (m.sha256.equals(sha)) throw new IOException("الملف «" + fileName + "» مطابق لملف «" + m.fileName + "» المختار سابقًا — لن يُدمج مرتين.");
        try (XlsxPackage pkg = new XlsxPackage(staged, PARSER)) {
            XlsxPackage.SheetRef sheet = pkg.defaultSheet();
            XlsxImporter.HeaderScan h = null;
            if (sheet != null) h = XlsxImporter.scanHeader(pkg, sheet);
            if (sheet == null || h.match.needsManualMapping) {          // try every sheet
                for (XlsxPackage.SheetRef s : pkg.sheets) {
                    XlsxImporter.HeaderScan hs = XlsxImporter.scanHeader(pkg, s);
                    if (!hs.match.needsManualMapping) { sheet = s; h = hs; break; }
                }
            }
            if (sheet == null || h == null || h.match.needsManualMapping)
                throw new IOException("تعذر التعرف على أعمدة الملف «" + fileName + "». استخدم ملف Excel المصدَّر من التطبيق.");
            Repository.MergeInput in = new Repository.MergeInput();
            in.result = XlsxImporter.read(pkg, sheet, h.headerRow, h.match.map, h.headers, null);
            in.fileName = fileName;
            in.sha256 = sha;
            String base = fileName.replaceAll("(?i)\\.xlsx?$", "");
            String label = base; int k = 2;
            boolean clash = true;
            while (clash) {
                clash = false;
                for (Repository.MergeInput m : already) if (m.label.equals(label)) { clash = true; label = base + " (" + k++ + ")"; break; }
            }
            in.label = label;
            return in;
        }
    }

    /** Short Arabic description of one merge input, incl. warnings. */
    public static String mergeInfo(Repository.MergeInput in) {
        XlsxImporter.Result r = in.result;
        BigDecimal q = BigDecimal.ZERO, v = BigDecimal.ZERO; int withQty = 0;
        for (XlsxImporter.Row row : r.rows) {
            if (row.fileQty != null && row.fileQty.signum() > 0) {
                withQty++; q = q.add(row.fileQty);
                if (row.cost != null) v = v.add(row.fileQty.multiply(row.cost));
            }
        }
        StringBuilder b = new StringBuilder();
        b.append("الورقة: ").append(r.sheetName).append(" • الأصناف: ").append(r.rows.size())
         .append(" • بكمية: ").append(withQty).append("\nالكميات: ").append(Num.qty(q)).append(" • القيمة: ").append(Num.money(v));
        if (withQty == 0) b.append("\n⚠ لا توجد كميات في هذا الملف — هل هو ملف مصدَّر بعد الجرد؟");
        if (r.invalidCost > 0) b.append("\n⚠ تكاليف غير صالحة: ").append(r.invalidCost);
        if (r.invalidQty > 0) b.append("\n⚠ كميات غير صالحة (تُحسب صفرًا): ").append(r.invalidQty);
        return b.toString();
    }

    public static long createMerged(Context c, String name, String shop, String date, String currency,
                                    List<Repository.MergeInput> inputs, Repository.Progress p) throws Exception {
        if (inputs.size() < 2) throw new IOException("اختر ملفين على الأقل للدمج");
        return new Repository(Db.get(c)).createMergedSession(name, shop, date, currency, inputs, p);
    }

    static void putIf(XlsxExporter.NewRow nr, Integer col, String v) {
        if (col != null) nr.cells.put(col, v == null ? "" : v);
    }

    public static void copyTo(File f, OutputStream out) throws IOException {
        try (InputStream in = new FileInputStream(f); OutputStream o = out) {
            byte[] b = new byte[1 << 16]; int n;
            while ((n = in.read(b)) > 0) o.write(b, 0, n);
        }
    }

    public static String safeFileName(String s) {
        String t = s == null ? "" : s.replaceAll("[\\\\/:*?\"<>|\\n\\r\\t]+", "_").trim();
        return t.isEmpty() ? "جرد" : (t.length() > 60 ? t.substring(0, 60) : t);
    }

}
