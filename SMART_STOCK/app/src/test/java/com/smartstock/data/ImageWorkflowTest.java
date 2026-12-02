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
    long session()throws Exception {
        File photos=fixture("partial.xlsx"),plus=fixture("plus.xlsx");XlsxImporter.Result r=read(photos);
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
}
