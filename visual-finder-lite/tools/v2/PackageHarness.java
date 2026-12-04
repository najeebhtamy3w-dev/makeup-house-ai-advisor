import com.makeuphouse.visualfinderlite.excel.XlsxPackage;
import java.io.*;
import java.util.*;

/** Runs production Java OOXML code; Python openpyxl independently validates outputs. */
public class PackageHarness {
    public static void main(String[] args)throws Exception {
        File source=new File(args[0]);long start=System.nanoTime();String hash=XlsxPackage.sha256(source);
        try(XlsxPackage pkg=new XlsxPackage(source)){
            XlsxPackage.Table table=pkg.table(0,0);
            if(args[1].equals("reject"))throw new AssertionError("Unsafe file accepted");
            int photo=Integer.parseInt(args[2]);boolean added=Boolean.parseBoolean(args[3]);
            List<XlsxPackage.Replacement> replacements=new ArrayList<>();
            for(int i=4;i<args.length;i+=2)replacements.add(new XlsxPackage.Replacement(Integer.parseInt(args[i]),new File(args[i+1]),"png"));
            pkg.export(new File(args[1]),table,photo,added,replacements);
            System.out.println("rows="+table.products.size()+" ms="+(System.nanoTime()-start)/1000000+" maxHeap="+Runtime.getRuntime().maxMemory());
        }catch(Exception e){if(args[1].equals("reject")){System.out.println("Rejected: "+e.getMessage());return;}throw e;}
        if(!hash.equals(XlsxPackage.sha256(source)))throw new AssertionError("Source modified");
    }
}
