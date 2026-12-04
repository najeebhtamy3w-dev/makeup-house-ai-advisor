package com.smartstock.core;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.*;

/** Exact immutable product identity across two independent workbooks; ambiguity fails closed. */
public final class ProductRowMapping {
    private ProductRowMapping() {}
    public static final class Identity {
        public final int row;public final String key;
        public Identity(int row,String barcode,String name,String expiry,String group,String unit,String pack,BigDecimal cost) {
            this.row=row;StringBuilder b=new StringBuilder();
            for(String s:new String[]{barcode,name,expiry,group,unit,pack,cost==null?null:cost.stripTrailingZeros().toPlainString()}){
                if(s==null)b.append("-1:");else b.append(s.length()).append(':').append(s);
            }key=b.toString();
        }
    }
    public static Map<Integer,Integer> match(List<Identity> photos,List<Identity> plus)throws IOException {
        if(photos.size()!=plus.size())throw new IOException("عدد الأصناف مختلف بين الملفين");
        Map<String,Integer> target=new HashMap<>();Set<Integer> targetRows=new HashSet<>();
        for(Identity id:plus){if(!targetRows.add(id.row)||target.put(id.key,id.row)!=null)throw new IOException("أصناف متطابقة تمامًا؛ ربط الصفوف غير محسوم");}
        Map<Integer,Integer> out=new LinkedHashMap<>();
        for(Identity id:photos){Integer row=target.remove(id.key);if(row==null||out.put(id.row,row)!=null)throw new IOException("لا يوجد تطابق موثوق وفريد بين الملفين");}
        if(!target.isEmpty())throw new IOException("أصناف غير متطابقة");return out;
    }
}
