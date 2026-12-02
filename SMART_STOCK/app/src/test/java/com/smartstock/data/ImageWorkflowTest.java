package com.smartstock.data;

import android.content.Context;
import androidx.test.core.app.ApplicationProvider;
import com.smartstock.core.*;
import com.smartstock.images.WorkbookImages;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import java.io.*;
import java.math.BigDecimal;
import java.util.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ImageWorkflowTest {
    Context ctx;Repository repo;
    @Before public void setup(){ctx=ApplicationProvider.getApplicationContext();Db.reset();ctx.deleteDatabase(Db.NAME);repo=new Repository(Db.get(ctx));}
    @After public void close(){Db.reset();}
    String token(){return UUID.randomUUID().toString();}
    File fixture(String name)throws Exception {
        InputStream in=getClass().getResourceAsStream("/"+name);assertNotNull("Run tools/image-tests/fixtures.py before Android tests",in);
        File file=File.createTempFile("imgtest_",name.substring(name.lastIndexOf('.')),ctx.getCacheDir());try(InputStream s=in;OutputStream out=new FileOutputStream(file)){s.transferTo(out);}return file;
    }
    XlsxImporter.Result read(File f)throws Exception {
        try(XlsxPackage p=new XlsxPackage(f,Workflows.PARSER)){XlsxPackage.SheetRef sheet=p.defaultSheet();XlsxImporter.HeaderScan h=XlsxImporter.scanHeader(p,sheet);XlsxImporter.Result r=XlsxImporter.read(p,sheet,h.headerRow,h.match.map,h.headers,null);
            r.images=WorkbookImages.extract(f,r.sheetPath,ProductImages.column(r.headers),ProductImages.rows(r),ProductImages.store(ctx),ProductImages.VALIDATOR,null);return r;}
    }
    long session()throws Exception { return session("plus.xlsx"); }
    long session(String plusName)throws Exception {
        File photos=fixture("partial.xlsx"),plus=fixture(plusName);XlsxImporter.Result r=read(photos);
        Repository.SessionDraft d=new Repository.SessionDraft();d.name="صور تجريبية";d.fileName="partial.xlsx";d.countDate="2026-12-02";d.partnerStaged=plus;d.partnerResult=read(plus);
        return Workflows.createSession(ctx,photos,r,d,null);
    }
    @Test public void mandatory100ProductRoundTripThroughExistingCountingEngine()throws Exception {
        long sid=session();List<Models.Item> items=new ArrayList<>();repo.forEach(sid,null,null,items::add);assertEquals(100,items.size());
        for(int i=0;i<100;i++){
            Models.Item it=items.get(i);ProductImages.Record old=ProductImages.current(repo,it.id);
            if(i<60){assertNotNull(old);assertTrue(old.valid());assertEquals("IMPORTED_FROM_EXCEL",old.origin);assertNotNull(ProductImages.preview(ctx,old));assertFalse(it.counted);}else assertNull(old);
            ProductImages.Record newImage=i>=60&&i<80?ProductImages.prepareCamera(ctx,fixture("p"+i+".png"),it.id,sid):null;
            assertEquals(Models.SaveResult.Kind.OK,ProductImages.save(repo,it.id,BigDecimal.ONE,token(),newImage).kind);
        }
        for(int i=0;i<5;i++){
            Models.Item it=items.get(i);ProductImages.Record image=ProductImages.prepareCamera(ctx,fixture("p"+(100+i)+".png"),it.id,sid);
            assertEquals(Models.SaveResult.Kind.OK,ProductImages.save(repo,it.id,BigDecimal.ONE,token(),image).kind);
        }
        assertEquals(100,repo.stats(sid).counted);assertEquals(0,repo.stats(sid).sumQty.compareTo(new BigDecimal("105")));
        Workflows.DualExportReport out=Workflows.exportDualVerified(ctx,sid);
        XlsxImporter.Result exported=read(out.images.file);assertEquals(80,exported.images.valid.size());assertTrue(exported.images.complete());
        XlsxImporter.Result plus=read(out.plus.file);assertEquals(-1,ProductImages.column(plus.headers));assertTrue(plus.images.images.isEmpty());assertEquals(out.images.sumQty,out.plus.sumQty);assertEquals(out.images.sumValue,out.plus.sumValue);
        Repository.SessionDraft draft=new Repository.SessionDraft();draft.name="roundtrip";draft.fileName="output.xlsx";draft.countDate="2026-12-02";
        long second=Workflows.createSession(ctx,out.images.file,exported,draft,null);
        XlsxImporter.Result again=read(Workflows.exportVerified(ctx,second).file);assertEquals(80,again.images.valid.size());
        for(int row:exported.images.valid.keySet())assertEquals(exported.images.valid.get(row).sha256,again.images.valid.get(row).sha256);
        File backup=File.createTempFile("backup_",".zip",ctx.getCacheDir());try(OutputStream os=new FileOutputStream(backup)){Backup.create(ctx,os,"1.4.0-dev");}
        Backup.Plan plan=Backup.validate(ctx,backup);
        // Only the disposable Robolectric app data is cleared; the validated restore plan is separate.
        Db.reset();ctx.deleteDatabase(Db.NAME);Backup.deleteTree(ProductImages.store(ctx));
        Backup.apply(ctx,plan,"1.4.0-dev");repo=new Repository(Db.get(ctx));
        ProductImages.Record restored=ProductImages.current(repo,items.get(0).id);assertNotNull(restored);assertNotNull(ProductImages.preview(ctx,restored));assertTrue(DualWorkbook.exists(repo,sid));assertTrue(new File(ctx.getFilesDir(),restored.local).exists());assertEquals(restored.sha,Backup.sha256(new File(ctx.getFilesDir(),restored.local)));
    }
    @Test public void replacementUndoDuplicateAndCorrectionPreserveOriginal()throws Exception {
        long sid=session();List<Models.Item> items=new ArrayList<>();repo.forEach(sid,null,null,items::add);Models.Item it=items.get(0);ProductImages.Record old=ProductImages.current(repo,it.id);
        ProductImages.Record photo=ProductImages.prepareCamera(ctx,fixture("p109.png"),it.id,sid);String t=token();Models.SaveResult saved=ProductImages.save(repo,it.id,new BigDecimal("2"),t,photo);assertEquals(Models.SaveResult.Kind.OK,saved.kind);
        assertEquals(Models.SaveResult.Kind.DUPLICATE,ProductImages.save(repo,it.id,new BigDecimal("2"),t,photo).kind);assertEquals(0,repo.item(it.id).qty.compareTo(new BigDecimal("2")));
        assertEquals(Models.SaveResult.Kind.OK,repo.undo(saved.op.id,token()).kind);assertEquals(old.sha,ProductImages.current(repo,it.id).sha);
        repo.correct(it.id,BigDecimal.ZERO,"اختبار",token());assertEquals(old.sha,ProductImages.current(repo,it.id).sha);
        Db.reset();repo=new Repository(Db.get(ctx));assertEquals(old.sha,ProductImages.current(repo,it.id).sha);
    }
    void sameSharedFields(Workflows.DualExportReport pair, String productName, String quantity) throws Exception {
        XlsxImporter.Result images=read(pair.images.file),plus=read(pair.plus.file);
        Map<Integer,Integer> mapping=DualWorkbook.validate(images,plus);
        Map<Integer,XlsxImporter.Row> byRow=new HashMap<>();for(XlsxImporter.Row r:plus.rows)byRow.put(r.rowNum,r);
        for(XlsxImporter.Row a:images.rows){
            XlsxImporter.Row b=byRow.get(mapping.get(a.rowNum));assertNotNull(b);
            assertEquals(a.group,b.group);assertEquals(a.name,b.name);assertEquals(a.unit,b.unit);assertEquals(a.pack,b.pack);
            assertEquals(a.barcode,b.barcode);assertEquals(a.expiry,b.expiry);assertEquals(0,a.cost.compareTo(b.cost));assertEquals(0,a.fileQty.compareTo(b.fileQty));
            BigDecimal imageTotal=exportedTotal(pair.images.file,images,a.rowNum),plusTotal=exportedTotal(pair.plus.file,plus,b.rowNum);
            assertEquals(0,imageTotal.compareTo(plusTotal));assertEquals(0,imageTotal.compareTo(a.cost.multiply(a.fileQty)));
            if(a.name.equals(productName))assertEquals(0,a.fileQty.compareTo(new BigDecimal(quantity)));
        }
        WorkbookImages.requireImageFree(pair.plus.file);assertEquals(-1,ProductImages.column(plus.headers));
    }
    BigDecimal exportedTotal(File file,XlsxImporter.Result sheet,int row)throws Exception {
        String ref=ColumnMap.colLetters(sheet.map.get(Field.TOTAL))+row;
        try(XlsxPackage pkg=new XlsxPackage(file,Workflows.PARSER);InputStream in=pkg.open(sheet.sheetPath)){
            org.xmlpull.v1.XmlPullParser parser=Workflows.PARSER.newParser();parser.setInput(in,"UTF-8");boolean target=false;
            for(int event=parser.getEventType();event!=org.xmlpull.v1.XmlPullParser.END_DOCUMENT;event=parser.next()){
                if(event==org.xmlpull.v1.XmlPullParser.START_TAG&&"c".equals(parser.getName()))target=ref.equals(parser.getAttributeValue(null,"r"));
                if(target&&event==org.xmlpull.v1.XmlPullParser.START_TAG&&"v".equals(parser.getName()))return new BigDecimal(parser.nextText());
            }
        }throw new AssertionError("Missing exported total "+ref);
    }
    @Test public void owner24Then6AndImageOnlyReplacementWithReorderedPlus()throws Exception {
        long sid=session("plus_reordered.xlsx");List<Models.Item> items=new ArrayList<>();repo.forEach(sid,null,null,items::add);Models.Item it=items.get(60);
        ProductImages.Record photo=ProductImages.prepareCamera(ctx,fixture("p90.png"),it.id,sid);
        assertEquals(Models.SaveResult.Kind.OK,ProductImages.save(repo,it.id,new BigDecimal("24"),token(),photo).kind);
        sameSharedFields(Workflows.exportDualVerified(ctx,sid),it.name,"24");
        assertEquals(Models.SaveResult.Kind.OK,ProductImages.save(repo,it.id,new BigDecimal("6"),token(),null).kind);
        String original=ProductImages.current(repo,it.id).sha;
        sameSharedFields(Workflows.exportDualVerified(ctx,sid),it.name,"30");assertEquals(original,ProductImages.current(repo,it.id).sha);
        ProductImages.Record replacement=ProductImages.prepareCamera(ctx,fixture("p99.png"),it.id,sid);
        Models.SaveResult changed=ProductImages.savePhotoOnly(repo,it.id,token(),replacement);assertEquals(Models.SaveResult.Kind.OK,changed.kind);
        assertEquals(0,repo.item(it.id).qty.compareTo(new BigDecimal("30")));assertNotEquals(original,ProductImages.current(repo,it.id).sha);
        assertEquals(Models.SaveResult.Kind.OK,repo.undo(changed.op.id,token()).kind);assertEquals(original,ProductImages.current(repo,it.id).sha);assertEquals(0,repo.item(it.id).qty.compareTo(new BigDecimal("30")));
        Models.Item without=items.get(81);ProductImages.save(repo,without.id,new BigDecimal("4"),token(),null);assertNull(ProductImages.current(repo,without.id));
        Models.Item imported=items.get(0);String importedSha=ProductImages.current(repo,imported.id).sha;ProductImages.save(repo,imported.id,BigDecimal.ONE,token(),null);assertEquals(importedSha,ProductImages.current(repo,imported.id).sha);
        Workflows.DualExportReport out=Workflows.exportDualVerified(ctx,sid);sameSharedFields(out,it.name,"30");
        assertEquals(original,read(out.images.file).images.valid.get(it.rowNum).sha256);assertFalse(read(out.images.file).images.valid.containsKey(without.rowNum));
        String directory=System.getProperty("smartstock.out","");if(!directory.isEmpty()){
            File evidence=new File(directory,"v18_samples");evidence.mkdirs();Backup.copyFile(out.plus.file,new File(evidence,"SMART_STOCK_WITHOUT_IMAGES.xlsx"));Backup.copyFile(out.images.file,new File(evidence,"SMART_STOCK_WITH_IMAGES.xlsx"));
        }
    }
    @Test public void photoOnlyDoesNotCountAnUncountedProduct()throws Exception {
        long sid=session();List<Models.Item> items=new ArrayList<>();repo.forEach(sid,null,null,items::add);Models.Item item=items.get(81);
        Models.SaveResult r=ProductImages.savePhotoOnly(repo,item.id,token(),ProductImages.prepareCamera(ctx,fixture("p105.png"),item.id,sid));
        assertEquals(Models.SaveResult.Kind.OK,r.kind);assertFalse(repo.item(item.id).counted);assertEquals(0,repo.item(item.id).qty.signum());
        repo.undo(r.op.id,token());assertNull(ProductImages.current(repo,item.id));assertFalse(repo.item(item.id).counted);
    }
}
