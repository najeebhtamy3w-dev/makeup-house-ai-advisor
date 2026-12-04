import com.smartstock.images.WorkbookImages;
import java.io.*;
import java.util.*;
import javax.imageio.ImageIO;
public final class ImagePerformance {
    public static void main(String[] args)throws Exception {
        File root=new File(args[0]);
        WorkbookImages.Validator validator=f->{java.awt.image.BufferedImage b=ImageIO.read(f);if(b==null)throw new IOException("invalid image");return new WorkbookImages.Dimensions(b.getWidth(),b.getHeight(),"image/png");};
        for(int count:new int[]{100,1000,4328,10000,50000}){
            File source=new File(root,"perf_"+count+".xlsx"),store=new File(root,"perf_store_"+count);Set<Integer> rows=new HashSet<>();for(int r=2;r<count+2;r++)rows.add(r);
            long start=System.nanoTime();WorkbookImages.Index index=WorkbookImages.extract(source,"xl/worksheets/sheet1.xml",9,rows,store,validator,null);long imported=System.nanoTime();
            File out=new File(root,"perf_out_"+count+".xlsx");WorkbookImages.write(source,out,"xl/worksheets/sheet1.xml",9,rows,Collections.emptyMap(),store,validator);long exported=System.nanoTime();
            if(!index.complete())throw new AssertionError("incomplete "+count);
            long storage=0;for(File f:store.listFiles())storage+=f.length();
            System.out.println("{\"products\":"+count+",\"images\":"+index.valid.size()+",\"image_scan_ms\":"+(imported-start)/1000000+",\"image_export_verify_ms\":"+(exported-imported)/1000000+",\"source_bytes\":"+source.length()+",\"output_bytes\":"+out.length()+",\"extracted_unique_bytes\":"+storage+",\"host_heap_used_bytes\":"+(Runtime.getRuntime().totalMemory()-Runtime.getRuntime().freeMemory())+"}");
        }
    }
}
