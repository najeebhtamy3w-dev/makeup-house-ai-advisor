import com.smartstock.core.ProductRowMapping;
import java.util.*;
import java.math.BigDecimal;
import java.io.IOException;
public final class RowMappingTest {
    static ProductRowMapping.Identity row(int row,String code,String name,String expiry){return new ProductRowMapping.Identity(row,code,name,expiry,"group","unit","pack",new BigDecimal("12.50"));}
    public static void main(String[] args)throws Exception {
        List<ProductRowMapping.Identity> a=Arrays.asList(row(2,"same","A","2027"),row(3,"same","A","2028"),row(4,"","B",""));
        List<ProductRowMapping.Identity> b=Arrays.asList(row(8,"","B",""),row(9,"same","A","2028"),row(6,"same","A","2027"));
        Map<Integer,Integer> map=ProductRowMapping.match(a,b);
        if(map.get(2)!=6||map.get(3)!=9||map.get(4)!=8)throw new AssertionError("row identity");
        boolean rejected=false;try{ProductRowMapping.match(Arrays.asList(a.get(0),a.get(0)),Arrays.asList(b.get(2),row(7,"same","A","2027")));}catch(IOException e){rejected=true;}
        if(!rejected)throw new AssertionError("ambiguous duplicates");
        rejected=false;try{ProductRowMapping.match(a,Arrays.asList(b.get(0)));}catch(IOException e){rejected=true;}
        if(!rejected)throw new AssertionError("different products");
        System.out.println("PASS exact identities: reordered rows, duplicate barcodes/different expiry, missing barcode, ambiguous rejection, count mismatch");
    }
}
