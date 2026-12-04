package com.smartstock.data;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import com.smartstock.core.*;
import org.json.JSONArray;
import java.io.*;
import java.util.*;

/** Second workbook is a template plus a row map, never a second inventory. */
public final class DualWorkbook {
    private DualWorkbook() {}
    static void migrate(SQLiteDatabase db){
        db.execSQL("CREATE TABLE dual_workbooks(session_id INTEGER PRIMARY KEY REFERENCES sessions(id) ON DELETE CASCADE,source_file TEXT NOT NULL,sheet_path TEXT NOT NULL,sheet_name TEXT NOT NULL,header_row INTEGER NOT NULL,col_map TEXT NOT NULL,headers TEXT NOT NULL,total_col INTEGER NOT NULL,total_created INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE dual_rows(item_id INTEGER PRIMARY KEY REFERENCES items(id) ON DELETE CASCADE,partner_row INTEGER NOT NULL)");
    }
    static List<ProductRowMapping.Identity> identities(XlsxImporter.Result r){List<ProductRowMapping.Identity> out=new ArrayList<>();for(XlsxImporter.Row it:r.rows)out.add(new ProductRowMapping.Identity(it.rowNum,it.barcode,it.name,it.expiry,it.group,it.unit,it.pack,it.cost));return out;}
    public static Map<Integer,Integer> validate(XlsxImporter.Result photos,XlsxImporter.Result plus)throws Exception {
        if(ProductImages.column(photos.headers)<0)throw new IOException("ملف الصور لا يحتوي على عمود تصوير المنتج");
        if(ProductImages.column(plus.headers)>=0)throw new IOException("ملف المتكامل بلاس يجب ألا يحتوي على عمود الصور");
        com.smartstock.images.WorkbookImages.Index check=plus.images;
        if(check!=null&&(!check.images.isEmpty()||!check.complete()))throw new IOException("ملف المتكامل بلاس يحتوي على صور أو بنية صور غير محسومة");
        return ProductRowMapping.match(identities(photos),identities(plus));
    }
    static void attach(Context c,Repository repo,long sid,File staged,XlsxImporter.Result plus,Map<Integer,Integer> map)throws Exception {
        String rel="sources/"+UUID.randomUUID()+".xlsx";File file=new File(c.getFilesDir(),rel);Backup.copyFile(staged,file);
        try{
            ContentValues v=new ContentValues();v.put("session_id",sid);v.put("source_file",rel);v.put("sheet_path",plus.sheetPath);v.put("sheet_name",plus.sheetName);v.put("header_row",plus.headerRow);v.put("col_map",plus.map.serialize());
            JSONArray headers=new JSONArray();for(String h:plus.headers)headers.put(h);v.put("headers",headers.toString());boolean created=!plus.map.has(Field.TOTAL);v.put("total_col",created?plus.maxColumn+1:plus.map.get(Field.TOTAL));v.put("total_created",created?1:0);repo.db().insertOrThrow("dual_workbooks",null,v);
            repo.forEach(sid,null,null,it->{Integer row=map.get(it.rowNum);if(row==null)throw new IOException("صف غير مربوط");ContentValues rowValue=new ContentValues();rowValue.put("item_id",it.id);rowValue.put("partner_row",row);repo.db().insertOrThrow("dual_rows",null,rowValue);});
        }catch(Exception e){file.delete();throw e;}
    }
    public static boolean exists(Repository repo,long sid){try(Cursor c=repo.db().rawQuery("SELECT 1 FROM dual_workbooks WHERE session_id=?",new String[]{""+sid})){return c.moveToFirst();}}
    static Models.Session template(Repository repo,Models.Session primary)throws Exception {
        try(Cursor c=repo.db().rawQuery("SELECT * FROM dual_workbooks WHERE session_id=?",new String[]{""+primary.id})){if(!c.moveToFirst())return null;
            Models.Session s=new Models.Session();s.id=primary.id;s.sourceFile=c.getString(c.getColumnIndexOrThrow("source_file"));s.sheetPath=c.getString(c.getColumnIndexOrThrow("sheet_path"));s.sheetName=c.getString(c.getColumnIndexOrThrow("sheet_name"));s.headerRow=c.getInt(c.getColumnIndexOrThrow("header_row"));s.colMap=ColumnMap.parse(c.getString(c.getColumnIndexOrThrow("col_map")));s.totalCol=c.getInt(c.getColumnIndexOrThrow("total_col"));s.totalCreated=c.getInt(c.getColumnIndexOrThrow("total_created"))!=0;
            JSONArray hs=new JSONArray(c.getString(c.getColumnIndexOrThrow("headers")));for(int i=0;i<hs.length();i++)s.headers.add(hs.optString(i));return s;
        }
    }
    static Map<Long,Integer> rows(Repository repo,long sid){Map<Long,Integer> out=new HashMap<>();try(Cursor c=repo.db().rawQuery("SELECT d.item_id,d.partner_row FROM dual_rows d JOIN items i ON i.id=d.item_id WHERE i.session_id=?",new String[]{""+sid})){while(c.moveToNext())out.put(c.getLong(0),c.getInt(1));}return out;}
}
