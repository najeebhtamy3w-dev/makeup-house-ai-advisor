package com.smartstock.data;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.*;
import android.util.LruCache;
import com.smartstock.images.WorkbookImages;
import java.io.*;
import java.math.BigDecimal;
import java.util.*;

/** Image references extend the existing repository transaction and its operation log. */
public final class ProductImages {
    private ProductImages() {}
    public static final WorkbookImages.Validator VALIDATOR=file->{
        BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;BitmapFactory.decodeFile(file.getPath(),o);
        if(o.outWidth<1||o.outHeight<1||(long)o.outWidth*o.outHeight>40_000_000L||o.outWidth>16384||o.outHeight>16384)throw new IOException("أبعاد الصورة غير صالحة");
        int w=o.outWidth,h=o.outHeight;String mime=o.outMimeType;
        o.inJustDecodeBounds=false;o.inSampleSize=1;while(Math.max(w,h)/o.inSampleSize>512)o.inSampleSize*=2;
        Bitmap b=BitmapFactory.decodeFile(file.getPath(),o);if(b==null)throw new IOException("الصورة تالفة");b.recycle();
        return new WorkbookImages.Dimensions(w,h,mime);
    };
    public static final class Record {
        public String id,origin,status,local,thumbnail,sha,mime,workbook,sheet,anchor,relationship;
        public long itemId,sessionId,createdAt;public int width,height,row;
        public boolean valid(){return status!=null&&(status.equals("IMPORTED_VALID")||status.equals("CAPTURED_VALID")||status.equals("REPLACED_VALID"));}
    }
    public static int column(List<String> headers) {
        for(int i=0;i<headers.size();i++){String s=com.smartstock.core.ArabicText.header(headers.get(i));if(s.equals("تصوير المنتج")||s.equals("تصوير المنتجات"))return i;}return -1;
    }
    public static File store(Context c){File d=new File(c.getFilesDir(),"images");if(!d.isDirectory())d.mkdirs();return d;}
    public static Set<Integer> rows(com.smartstock.core.XlsxImporter.Result result){Set<Integer> s=new HashSet<>();for(com.smartstock.core.XlsxImporter.Row r:result.rows)s.add(r.rowNum);return s;}
    static void migrate(SQLiteDatabase db){
        db.execSQL("CREATE TABLE product_images(id TEXT PRIMARY KEY,item_id INTEGER NOT NULL REFERENCES items(id) ON DELETE CASCADE,session_id INTEGER NOT NULL REFERENCES sessions(id) ON DELETE CASCADE,origin TEXT NOT NULL,status TEXT NOT NULL,local TEXT,thumbnail TEXT,sha TEXT,mime TEXT,width INTEGER,height INTEGER,workbook TEXT,sheet TEXT,row_num INTEGER,anchor TEXT,relationship TEXT,created_at INTEGER NOT NULL)");
        db.execSQL("CREATE INDEX ix_product_images_item ON product_images(item_id)");
        db.execSQL("CREATE TABLE current_images(item_id INTEGER PRIMARY KEY REFERENCES items(id) ON DELETE CASCADE,image_id TEXT NOT NULL REFERENCES product_images(id))");
        db.execSQL("CREATE TABLE image_operations(op_id INTEGER PRIMARY KEY REFERENCES ops(id) ON DELETE CASCADE,previous_id TEXT,next_id TEXT NOT NULL REFERENCES product_images(id))");
    }
    public static Record current(Repository repo,long itemId){
        try(Cursor c=repo.db().rawQuery("SELECT p.* FROM product_images p JOIN current_images x ON x.image_id=p.id WHERE x.item_id=?",new String[]{""+itemId})){return c.moveToFirst()?read(c):null;}
    }
    static String text(Cursor c,String name){return c.getString(c.getColumnIndexOrThrow(name));}
    static Record read(Cursor c){Record r=new Record();r.id=text(c,"id");r.itemId=c.getLong(c.getColumnIndexOrThrow("item_id"));r.sessionId=c.getLong(c.getColumnIndexOrThrow("session_id"));r.origin=text(c,"origin");r.status=text(c,"status");r.local=text(c,"local");r.thumbnail=text(c,"thumbnail");r.sha=text(c,"sha");r.mime=text(c,"mime");r.width=c.getInt(c.getColumnIndexOrThrow("width"));r.height=c.getInt(c.getColumnIndexOrThrow("height"));r.workbook=text(c,"workbook");r.sheet=text(c,"sheet");r.row=c.getInt(c.getColumnIndexOrThrow("row_num"));r.anchor=text(c,"anchor");r.relationship=text(c,"relationship");r.createdAt=c.getLong(c.getColumnIndexOrThrow("created_at"));return r;}
    static void insert(SQLiteDatabase db,Record r){
        ContentValues v=new ContentValues();v.put("id",r.id);v.put("item_id",r.itemId);v.put("session_id",r.sessionId);v.put("origin",r.origin);v.put("status",r.status);v.put("local",r.local);v.put("thumbnail",r.thumbnail);v.put("sha",r.sha);v.put("mime",r.mime);v.put("width",r.width);v.put("height",r.height);v.put("workbook",r.workbook);v.put("sheet",r.sheet);v.put("row_num",r.row);v.put("anchor",r.anchor);v.put("relationship",r.relationship);v.put("created_at",r.createdAt);db.insertOrThrow("product_images",null,v);
        point(db,r.itemId,r.id);
    }
    static void point(SQLiteDatabase db,long itemId,String id){
        if(id==null){db.delete("current_images","item_id=?",new String[]{""+itemId});return;}
        ContentValues v=new ContentValues();v.put("item_id",itemId);v.put("image_id",id);db.insertWithOnConflict("current_images",null,v,SQLiteDatabase.CONFLICT_REPLACE);
    }
    static void importIndex(Context c,Repository repo,long sid,WorkbookImages.Index index)throws Exception {
        Map<Integer,Long> ids=new HashMap<>();repo.forEach(sid,null,null,it->ids.put(it.rowNum,it.id));Set<Integer> pointed=new HashSet<>();
        for(WorkbookImages.Image im:index.images){Long id=ids.get(im.row);if(id==null)continue;
            Record r=new Record();r.id=im.id;r.itemId=id;r.sessionId=sid;r.origin=im.origin;r.status=im.status.name();r.sha=im.sha256;r.mime=im.mime;r.width=im.width;r.height=im.height;r.workbook=im.workbook;r.sheet=im.worksheet;r.row=im.row;r.anchor=im.anchor;r.relationship=im.relationship;r.createdAt=im.importedAt;
            if(im.file!=null){r.local="images/"+im.file.getName();}
            // Retain conflict metadata without choosing a valid photo arbitrarily.
            if(pointed.add(im.row))insert(repo.db(),r);
        }
    }
    public static Record prepareCamera(Context c,File pending,long itemId,long sid)throws Exception {
        WorkbookImages.Dimensions d=WorkbookImages.validate(pending,VALIDATOR);String sha=WorkbookImages.sha256(pending);
        File out=new File(store(c),sha+(d.mime.equals("image/png")?".png":".jpg"));
        if(!out.exists()){File tmp=File.createTempFile("capture_",".part",store(c));try{Backup.copyFile(pending,tmp);if(!WorkbookImages.sha256(tmp).equals(sha)||!tmp.renameTo(out))throw new IOException("تعذر حفظ الصورة؛ أعد المحاولة");}finally{tmp.delete();}}
        Record r=new Record();r.id=UUID.randomUUID().toString();r.itemId=itemId;r.sessionId=sid;r.origin="CAPTURED_BY_CAMERA";r.status="CAPTURED_VALID";r.sha=sha;r.mime=d.mime;r.width=d.width;r.height=d.height;r.local="images/"+out.getName();r.thumbnail=thumbnail(c,out,sha);r.createdAt=System.currentTimeMillis();return r;
    }
    static String thumbnail(Context c,File file,String sha)throws IOException {
        File out=new File(store(c),sha+"_thumb.jpg");if(!out.exists()){
            Bitmap b=decodePreview(file,256);
            File tmp=File.createTempFile("thumb_",".part",store(c));try(FileOutputStream s=new FileOutputStream(tmp)){if(!b.compress(Bitmap.CompressFormat.JPEG,85,s))throw new IOException("فشل حفظ المعاينة");s.getFD().sync();}finally{b.recycle();}
            if(!tmp.renameTo(out)){tmp.delete();throw new IOException("فشل اعتماد المعاينة");}
        }return "images/"+out.getName();
    }
    public static Bitmap decodePreview(File file,int limit)throws IOException {
        BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;BitmapFactory.decodeFile(file.getPath(),o);
        if(o.outWidth<1||o.outHeight<1||(long)o.outWidth*o.outHeight>40_000_000L)throw new IOException("الصورة غير صالحة");
        int size=Math.max(o.outWidth,o.outHeight);o.inJustDecodeBounds=false;o.inSampleSize=1;while(size/o.inSampleSize>limit)o.inSampleSize*=2;
        Bitmap b=BitmapFactory.decodeFile(file.getPath(),o);if(b==null)throw new IOException("تعذر إنشاء معاينة الصورة");
        int orientation=1;try{orientation=new android.media.ExifInterface(file.getPath()).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION,1);}catch(IOException ignored){}
        Matrix matrix=new Matrix();switch(orientation){case 2:matrix.setScale(-1,1);break;case 3:matrix.setRotate(180);break;case 4:matrix.setScale(1,-1);break;case 5:matrix.setRotate(90);matrix.postScale(-1,1);break;case 6:matrix.setRotate(90);break;case 7:matrix.setRotate(-90);matrix.postScale(-1,1);break;case 8:matrix.setRotate(-90);break;default:return b;}
        Bitmap rotated=Bitmap.createBitmap(b,0,0,b.getWidth(),b.getHeight(),matrix,true);if(rotated!=b)b.recycle();return rotated;
    }
    public static Models.SaveResult save(Repository repo,long itemId,BigDecimal qty,String token,Record photo){
        if(photo==null)return repo.addCount(itemId,qty,token);
        SQLiteDatabase db=repo.db();db.beginTransaction();try{
            Models.Item it=repo.item(itemId);if(it==null||photo.itemId!=itemId||photo.sessionId!=it.sessionId)throw new IllegalArgumentException("مرجع الصورة لا يخص الصنف");
            Record old=current(repo,itemId);Models.SaveResult r=repo.addCount(itemId,qty,token);
            if(r.kind!=Models.SaveResult.Kind.OK)return r;
            photo.status=old!=null&&old.valid()?"REPLACED_VALID":"CAPTURED_VALID";insert(db,photo);
            ContentValues v=new ContentValues();v.put("op_id",r.op.id);if(old!=null)v.put("previous_id",old.id);v.put("next_id",photo.id);db.insertOrThrow("image_operations",null,v);
            db.setTransactionSuccessful();return r;
        }finally{db.endTransaction();}
    }
    /** Reuses the same transactional image/count coordinator without changing quantity or counted state. */
    public static Models.SaveResult savePhotoOnly(Repository repo,long itemId,String token,Record photo) {
        if (photo == null) throw new IllegalArgumentException("الصورة الجديدة مطلوبة");
        SQLiteDatabase db=repo.db();db.beginTransaction();try {
            Models.Item before=repo.item(itemId);
            if (before == null) throw new IllegalArgumentException("الصنف غير موجود");
            Models.SaveResult result=save(repo,itemId,BigDecimal.ZERO,token,photo);
            if(result.kind!=Models.SaveResult.Kind.OK)return result;
            ContentValues item=new ContentValues();item.put("counted",before.counted?1:0);
            db.update("items",item,"id=?",new String[]{""+itemId});
            ContentValues op=new ContentValues();op.put("type","PHOTO");
            db.update("ops",op,"id=?",new String[]{""+result.op.id});
            result.item.counted=before.counted;result.op.type="PHOTO";
            db.setTransactionSuccessful();return result;
        }finally{db.endTransaction();}
    }
    static void undo(SQLiteDatabase db,long opId,long itemId){try(Cursor c=db.rawQuery("SELECT previous_id FROM image_operations WHERE op_id=?",new String[]{""+opId})){if(c.moveToFirst())point(db,itemId,c.isNull(0)?null:c.getString(0));}}
    public static final String VALID_SQL = "EXISTS(SELECT 1 FROM current_images x JOIN product_images p ON p.id=x.image_id WHERE x.item_id=items.id AND p.status IN ('IMPORTED_VALID','CAPTURED_VALID','REPLACED_VALID'))";
    public static String report(Repository repo,long sid) {
        int total=0,valid=0,countedMissing=0,invalid=0,imported=0,captured=0,replaced=0,newMissing=0;
        try(Cursor c=repo.db().rawQuery("SELECT i.id,i.counted,p.status,EXISTS(SELECT 1 FROM product_images ip WHERE ip.item_id=i.id AND ip.status='IMPORTED_VALID'),EXISTS(SELECT 1 FROM product_images cp WHERE cp.item_id=i.id AND cp.origin='CAPTURED_BY_CAMERA'),EXISTS(SELECT 1 FROM product_images rp WHERE rp.item_id=i.id AND rp.status='REPLACED_VALID') FROM items i LEFT JOIN current_images x ON x.item_id=i.id LEFT JOIN product_images p ON p.id=x.image_id WHERE i.session_id=?",new String[]{""+sid})) {
            while(c.moveToNext()){total++;String status=c.getString(2);boolean has="IMPORTED_VALID".equals(status)||"CAPTURED_VALID".equals(status)||"REPLACED_VALID".equals(status);if(has)valid++;else if(c.getInt(1)==1)countedMissing++;
                if(status!=null&&!has)invalid++;if(c.getInt(3)==1)imported++;if(c.getInt(4)==1){captured++;if(c.getInt(3)==0&&has)newMissing++;}if(c.getInt(5)==1)replaced++;
            }
        }
        return "صور موجودة عند الاستيراد: "+imported+"\nأصناف صُورت خلال الجلسة: "+captured+"\nأصناف استُبدلت صورها: "+replaced+"\nأصناف بصور صالحة حاليًا: "+valid+"\nأصناف دون صور صالحة: "+(total-valid)+"\nمجرودة دون صور: "+countedMissing+"\nصور غير صالحة/غير محسومة: "+invalid+"\nاكتمال مكتبة الصور: "+(total==0?0:100L*valid/total)+"%\nاستكمال الصور الناقصة: "+(total==imported?0:100L*newMissing/(total-imported))+"%";
    }
    private static final LruCache<String,Bitmap> CACHE=new LruCache<String,Bitmap>(8*1024*1024){protected int sizeOf(String k,Bitmap b){return b.getAllocationByteCount();}};
    public static Bitmap preview(Context c,Record r)throws IOException {
        if(r==null||!r.valid()||r.local==null)return null;
        String thumb=r.thumbnail==null?"images/"+r.sha+"_thumb.jpg":r.thumbnail;
        Bitmap b=CACHE.get(thumb);if(b!=null)return b;
        File f=new File(c.getFilesDir(),thumb);
        if(!f.exists())f=new File(c.getFilesDir(),thumbnail(c,new File(c.getFilesDir(),r.local),r.sha));
        BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;BitmapFactory.decodeFile(f.getPath(),o);if(o.outWidth>512||o.outHeight>512)throw new IOException("معاينة غير صالحة");
        b=BitmapFactory.decodeFile(f.getPath());if(b==null)throw new IOException("الصورة غير صالحة");CACHE.put(thumb,b);return b;
    }
}
