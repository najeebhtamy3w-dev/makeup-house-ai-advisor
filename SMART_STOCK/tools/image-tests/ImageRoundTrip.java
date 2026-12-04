import com.smartstock.images.WorkbookImages;
import java.io.*;
import java.util.*;
import javax.imageio.ImageIO;

public final class ImageRoundTrip {
    static int checks;
    static void check(boolean yes,String label){if(!yes)throw new AssertionError(label);checks++;}
    static final WorkbookImages.Validator VALIDATOR=f->{
        try(javax.imageio.stream.ImageInputStream in=ImageIO.createImageInputStream(f)) {
            java.util.Iterator<javax.imageio.ImageReader> readers=ImageIO.getImageReaders(in);if(!readers.hasNext())throw new IOException("Invalid image");
            javax.imageio.ImageReader reader=readers.next();try {reader.setInput(in);int w=reader.getWidth(0),h=reader.getHeight(0);if((long)w*h>40_000_000L)throw new IOException("dimensions");
                if(reader.read(0)==null)throw new IOException("Invalid image");
                return new WorkbookImages.Dimensions(w,h,reader.getFormatName().equalsIgnoreCase("JPEG")?"image/jpeg":"image/png");
            }finally{reader.dispose();}
        }
    };
    public static void main(String[] args)throws Exception {
        File root=new File(args[0]),store=new File(root,"store");Set<Integer> rows=new LinkedHashSet<>();for(int i=2;i<102;i++)rows.add(i);
        WorkbookImages.requireImageFree(new File(root,"plus.xlsx"));check(true,"Plus package has no images anywhere");
        boolean imageFreeRejected=false;try{WorkbookImages.requireImageFree(new File(root,"partial.xlsx"));}catch(IOException e){imageFreeRejected=true;}check(imageFreeRejected,"image-bearing Plus rejected");
        WorkbookImages.Index initial=read(root,"partial.xlsx",rows,store);
        check(initial.valid.size()==60&&initial.complete(),"60 existing");
        check(read(root,"empty.xlsx",rows,store).valid.isEmpty(),"empty");
        check(read(root,"full.xlsx",rows,store).valid.size()==100,"full");
        check(read(root,"two.xlsx",rows,store).valid.size()==60,"two-cell next boundary");
        check(read(root,"outside.xlsx",rows,store).unresolved==1,"outside photo column");
        check(read(root,"duplicate.xlsx",rows,store).unresolved==2,"duplicate row rejected");
        check(read(root,"corrupt.xlsx",rows,store).invalid==1,"corrupt invalid");
        check(read(root,"missing.xlsx",rows,store).unresolved==1,"missing image");
        check(read(root,"external.xlsx",rows,store).unresolved==1,"external blocked");
        check(!read(root,"rich.xlsx",rows,store).complete(),"rich data unsupported");
        check(read(root,"one_span.xlsx",rows,store).unresolved==1,"one-cell spans rows");
        check(read(root,"two_span.xlsx",rows,store).unresolved==1,"two-cell spans rows");
        check(read(root,"gif.xlsx",rows,store).unsupported==1,"GIF unsupported");
        check(read(root,"wrong_type.xlsx",rows,store).invalid==60,"actual versus declared MIME");
        check(read(root,"jpeg.xlsx",rows,store).valid.size()==60,"JPEG actual type supported");
        boolean xmlBlocked=false;try{read(root,"doctype.xlsx",rows,store);}catch(Exception e){xmlBlocked=true;}check(xmlBlocked,"DOCTYPE/external entity blocked");
        Map<Integer,File> edits=new LinkedHashMap<>();for(int r=62;r<82;r++)edits.put(r,new File(root,"p"+(r+10)+".png"));for(int r=2;r<7;r++)edits.put(r,new File(root,"p"+(r+100)+".png"));
        File output=new File(root,"output.xlsx"),again=new File(root,"again.xlsx");String before=WorkbookImages.sha256(new File(root,"partial.xlsx"));
        WorkbookImages.write(new File(root,"partial.xlsx"),output,"xl/worksheets/sheet1.xml",9,rows,edits,store,VALIDATOR);
        WorkbookImages.Index finalIndex=read(root,"output.xlsx",rows,store);check(finalIndex.valid.size()==80&&finalIndex.complete(),"80 final");
        for(int r=7;r<62;r++)check(initial.valid.get(r).sha256.equals(finalIndex.valid.get(r).sha256),"unchanged row "+r);
        for(Map.Entry<Integer,File> e:edits.entrySet())check(WorkbookImages.sha256(e.getValue()).equals(finalIndex.valid.get(e.getKey()).sha256),"new/replaced row "+e.getKey());
        WorkbookImages.write(output,again,"xl/worksheets/sheet1.xml",9,rows,Collections.emptyMap(),store,VALIDATOR);
        WorkbookImages.Index last=read(root,"again.xlsx",rows,store);check(last.valid.size()==80&&last.complete(),"roundtrip 80");
        for(int r:last.valid.keySet())check(last.valid.get(r).sha256.equals(finalIndex.valid.get(r).sha256),"second export checksum");
        check(before.equals(WorkbookImages.sha256(new File(root,"partial.xlsx"))),"original unchanged");
        File first=new File(root,"first.xlsx");WorkbookImages.write(new File(root,"empty.xlsx"),first,"xl/worksheets/sheet1.xml",9,rows,Collections.singletonMap(2,new File(root,"p1.png")),store,VALIDATOR);check(read(root,"first.xlsx",rows,store).valid.size()==1,"first photo new drawing");
        boolean blocked=false;try{WorkbookImages.write(new File(root,"rich.xlsx"),new File(root,"blocked.xlsx"),"xl/worksheets/sheet1.xml",9,rows,edits,store,VALIDATOR);}catch(IOException e){blocked=true;}check(blocked,"unsupported export blocked");
        File repaired=new File(root,"repaired.xlsx");WorkbookImages.write(new File(root,"corrupt.xlsx"),repaired,"xl/worksheets/sheet1.xml",9,rows,Collections.singletonMap(2,new File(root,"p109.png")),store,VALIDATOR);check(read(root,"repaired.xlsx",rows,store).valid.size()==60,"replace damaged image safely");
        System.out.println("PASS "+checks+" image boundary assertions; Android UI/camera/counting not exercised");
    }
    static WorkbookImages.Index read(File root,String name,Set<Integer> rows,File store)throws Exception{return WorkbookImages.extract(new File(root,name),"xl/worksheets/sheet1.xml",9,rows,store,VALIDATOR,null);}
}
