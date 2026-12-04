package com.makeuphouse.visualfinderlite.excel;

import org.w3c.dom.*;
import javax.xml.parsers.*;
import javax.xml.transform.*;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;

/** Surgical OOXML editor: untouched parts are copied verbatim; source is read-only.
 * No formula evaluation, external relationship resolution, or workbook reconstruction.
 * Unsupported in-cell images and signed packages fail closed instead of silently losing data.
 */
public final class XlsxPackage implements Closeable {
    public static final String SS="http://schemas.openxmlformats.org/spreadsheetml/2006/main";
    public static final String REL="http://schemas.openxmlformats.org/package/2006/relationships";
    public static final String R="http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    public static final String XDR="http://schemas.openxmlformats.org/drawingml/2006/spreadsheetDrawing";
    public static final String A="http://schemas.openxmlformats.org/drawingml/2006/main";
    public static final long MAX_PART=64L*1024*1024, MAX_TOTAL=1024L*1024*1024;
    private final ZipFile zip;
    private final Map<String,ZipEntry> entries=new LinkedHashMap<>();
    public final List<Sheet> sheets=new ArrayList<>();
    private final List<String> strings=new ArrayList<>();
    public static final class Sheet {
        public final String name,path; public final int index;
        Sheet(String n,String p,int i){name=n;path=p;index=i;}
        public String toString(){return name;}
    }
    public static final class Product {
        public final int row; public final Map<Integer,String> cells;
        public final List<Picture> pictures=new ArrayList<>();
        Product(int r,Map<Integer,String> c){row=r;cells=c;}
    }
    public static final class Picture {
        public final int row,column; public final String media,drawing;
        Picture(int r,int c,String m,String d){row=r;column=c;media=m;drawing=d;}
    }
    public static final class Table {
        public final Sheet sheet; public final int headerRow; public final Map<Integer,String> headers;
        public final List<Product> products;
        Table(Sheet s,int h,Map<Integer,String> cols,List<Product> p){sheet=s;headerRow=h;headers=cols;products=p;}
    }
    public static final class Replacement {
        public final int row; public final File file; public final String extension;
        public Replacement(int r,File f,String ext){row=r;file=f;extension=ext;}
    }
    public XlsxPackage(File f) throws Exception {
        zip=new ZipFile(f);
        try {
            long total=0; Enumeration<? extends ZipEntry> it=zip.entries();
            while(it.hasMoreElements()){
                ZipEntry e=it.nextElement();String n=e.getName();
                if(n.startsWith("/")||n.contains("\\")||Arrays.asList(n.split("/")).contains("..")||entries.containsKey(n))throw new IOException("Unsafe ZIP path");
                if(e.getSize()<0||e.getSize()>MAX_PART)throw new IOException("ZIP part exceeds limit");
                total+=e.getSize();if(total>MAX_TOTAL||entries.size()>30000)throw new IOException("Workbook exceeds safe limits");
                if(e.getSize()>1024*1024 && e.getCompressedSize()>0 && e.getSize()/e.getCompressedSize()>250)throw new IOException("ZIP expansion ratio exceeds limit");
                if(n.startsWith("_xmlsignatures/")||n.contains("cellimages")||n.startsWith("xl/richData/"))throw new IOException("Signed / in-cell image workbook is not supported safely yet");
                entries.put(n,e);
            }
            Document book=xml("xl/workbook.xml");Map<String,String> rels=relationships("xl/_rels/workbook.xml.rels","xl/workbook.xml");
            for(Element e:elements(book,"sheet")){
                String target=rels.get(e.getAttributeNS(R,"id"));
                if(target!=null && target.startsWith("xl/worksheets/"))sheets.add(new Sheet(e.getAttribute("name"),target,sheets.size()));
            }
            if(sheets.isEmpty())throw new IOException("No supported worksheets");
            if(entries.containsKey("xl/sharedStrings.xml"))for(Element si:elements(xml("xl/sharedStrings.xml"),"si"))strings.add(textRuns(si));
        }catch(Exception e){zip.close();throw e;}
    }
    public byte[] read(String path)throws Exception{
        ZipEntry e=entries.get(path);if(e==null)throw new IOException("Missing package part: "+path);
        try(InputStream in=zip.getInputStream(e)){return bounded(in,MAX_PART);}
    }
    private Document xml(String p)throws Exception{return parse(read(p));}
    public static Document parse(byte[] b)throws Exception{return parse(b,DocumentBuilderFactory.newInstance());}
    /** Android Harmony does not implement Xerces feature URIs. The encoding/DTD gate and
     * rejecting resolver enforce security even when those optional feature switches are absent. */
    public static Document parse(byte[] b,DocumentBuilderFactory f)throws Exception{
        if(b.length>MAX_PART)throw new IOException("XML too large");
        java.nio.charset.Charset charset=StandardCharsets.UTF_8;
        if(b.length>=2){int a=b[0]&255,c=b[1]&255;
            if((a==255&&c==254)||(a==60&&c==0))charset=StandardCharsets.UTF_16LE;
            else if((a==254&&c==255)||(a==0&&c==60))charset=StandardCharsets.UTF_16BE;
        }
        String text=charset.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
            .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(b)).toString();
        if(text.startsWith("\uFEFF"))text=text.substring(1);
        java.util.regex.Matcher encoding=java.util.regex.Pattern.compile("(?is)^\\s*<\\?xml\\s+[^?]*encoding\\s*=\\s*['\"]([^'\"]+)").matcher(text);
        if(encoding.find()&&!Arrays.asList("UTF-8","UTF8","UTF-16","UTF-16LE","UTF-16BE").contains(encoding.group(1).toUpperCase(Locale.ROOT)))throw new IOException("Unsupported XML encoding");
        if(java.util.regex.Pattern.compile("<!\\s*(DOCTYPE|ENTITY)",java.util.regex.Pattern.CASE_INSENSITIVE).matcher(text).find())throw new IOException("DOCTYPE/entities are forbidden");
        f.setNamespaceAware(true);f.setValidating(false);f.setExpandEntityReferences(false);
        try{f.setXIncludeAware(false);}catch(UnsupportedOperationException ignored){}
        String[] features={"http://apache.org/xml/features/disallow-doctype-decl","http://xml.org/sax/features/external-general-entities","http://xml.org/sax/features/external-parameter-entities"};
        for(int i=0;i<features.length;i++)try{f.setFeature(features[i],i==0);}catch(ParserConfigurationException ignored){}
        DocumentBuilder builder=f.newDocumentBuilder();
        builder.setEntityResolver((publicId,systemId)->{throw new org.xml.sax.SAXException("External XML resolution forbidden");});
        return builder.parse(new org.xml.sax.InputSource(new StringReader(text)));
    }
    private static String textRuns(Element e){StringBuilder s=new StringBuilder();for(Element t:elements(e,"t"))s.append(t.getTextContent());return s.toString();}
    public static List<Element> elements(Node n,String local){
        NodeList list=n instanceof Document?((Document)n).getElementsByTagNameNS("*",local):((Element)n).getElementsByTagNameNS("*",local);
        List<Element> out=new ArrayList<>();for(int i=0;i<list.getLength();i++)out.add((Element)list.item(i));return out;
    }
    private static Element first(Node n,String local){List<Element> all=elements(n,local);return all.isEmpty()?null:all.get(0);}
    private static String value(Element e,String tag){Element c=first(e,tag);return c==null?"":c.getTextContent();}
    public static int column(String ref){int n=0;for(char c:ref.toCharArray()){if(c<'A'||c>'Z')break;n=n*26+c-'A'+1;}return n-1;}
    public static String columnName(int zero){String s="";for(int n=zero+1;n>0;n=(n-1)/26)s=(char)('A'+(n-1)%26)+s;return s;}
    private String cellValue(Element c){
        String t=c.getAttribute("t"),v=value(c,"v");
        if(t.equals("inlineStr"))return textRuns(c);
        if(t.equals("s")){try{return strings.get(Integer.parseInt(v));}catch(Exception ignored){return "";}}
        return v;
    }
    public Table table(int sheetIndex,int requestedHeader)throws Exception{
        Sheet s=sheets.get(sheetIndex);Document doc=xml(s.path);List<Element> rows=elements(doc,"row");
        int header=requestedHeader;
        if(header<=0){
            for(Element r:rows){
                Map<Integer,String> cs=cells(r);
                if(cs.values().stream().anyMatch(v->isName(v)||isCode(v)||isInternalCode(v))){header=Integer.parseInt(r.getAttribute("r"));break;}
            }
            if(header<=0 && !rows.isEmpty())header=Integer.parseInt(rows.get(0).getAttribute("r"));
        }
        Map<Integer,String> headers=new LinkedHashMap<>();List<Product> products=new ArrayList<>();Map<Integer,Product> byRow=new HashMap<>();
        for(Element r:rows){int num=Integer.parseInt(r.getAttribute("r"));Map<Integer,String> cs=cells(r);
            if(num==header)headers.putAll(cs);
            else if(num>header && cs.values().stream().anyMatch(v->!v.isEmpty())){Product p=new Product(num,cs);products.add(p);byRow.put(num,p);}
        }
        for(Picture p:pictures(s)){Product row=byRow.get(p.row);if(row!=null)row.pictures.add(p);}
        return new Table(s,header,headers,products);
    }
    private Map<Integer,String> cells(Element row){Map<Integer,String> m=new LinkedHashMap<>();for(Element c:elements(row,"c"))m.put(column(c.getAttribute("r")),cellValue(c));return m;}
    public static String normalize(String s){return s.toLowerCase(Locale.ROOT).replace("أ","ا").replace("إ","ا").replace("آ","ا").replace("ة","ه").replace("ى","ي").replaceAll("[\\s_ /\\-ـ]+","");}
    public static boolean isName(String s){String n=normalize(s);return n.equals("اسمالصنف")||n.equals("اسمالمنتج")||n.equals("itemname")||n.equals("productname");}
    public static boolean isCode(String s){String n=normalize(s);return n.contains("باركود")||n.equals("الكود")||n.equals("barcode")||n.equals("code");}
    public static boolean isInternalCode(String s){
        String n=normalize(s);
        return n.equals("الكود")||n.equals("كود")||n.equals("الكودالداخلي")||n.equals("كودداخلي")
            ||n.equals("كودالصنف")||n.equals("كودالمنتج")||n.equals("رقمالصنف")
            ||n.equals("sku")||n.equals("internalcode")||n.equals("itemcode")||n.equals("productcode")||n.equals("code");
    }
    public static boolean isPhoto(String s){String n=normalize(s);return n.contains("تصويرالمنتج")||n.equals("صورهالمنتج")||n.equals("photo")||n.equals("productimage");}
    public List<Picture> pictures(Sheet sheet)throws Exception{
        List<Picture> out=new ArrayList<>();
        for(String drawing:drawingPaths(sheet)){
            Map<String,String> rels=relationships(relPath(drawing),drawing);
            for(Element anchor:childElements(xml(drawing).getDocumentElement())){
                Element from=first(anchor,"from");if(from==null)continue;
                int row=Integer.parseInt(value(from,"row"))+1,col=Integer.parseInt(value(from,"col"));
                Element blip=first(anchor,"blip");if(blip==null)continue;
                String media=rels.get(blip.getAttributeNS(R,"embed"));
                if(media!=null && entries.containsKey(media))out.add(new Picture(row,col,media,drawing));
            }
        }return out;
    }
    private List<String> drawingPaths(Sheet sheet)throws Exception{
        Map<String,String> rel=relationships(relPath(sheet.path),sheet.path);List<String> out=new ArrayList<>();
        for(Element d:elements(xml(sheet.path),"drawing")){String p=rel.get(d.getAttributeNS(R,"id"));if(p!=null)out.add(p);}
        return out;
    }
    private Map<String,String> relationships(String path,String owner)throws Exception{
        Map<String,String> m=new LinkedHashMap<>();if(!entries.containsKey(path))return m;
        for(Element r:elements(xml(path),"Relationship")){
            if(!"External".equals(r.getAttribute("TargetMode")))m.put(r.getAttribute("Id"),resolve(owner,r.getAttribute("Target")));
        }return m;
    }
    private static String resolve(String owner,String target)throws Exception{
        if(target.contains(":")||target.contains("\\"))throw new IOException("Unsafe relationship");
        String p=target.startsWith("/")?target.substring(1):owner.substring(0,owner.lastIndexOf('/')+1)+target;
        Deque<String> parts=new ArrayDeque<>();for(String bit:p.split("/")){if(bit.equals("..")){if(parts.isEmpty())throw new IOException("Escaping relationship");parts.removeLast();}else if(!bit.equals(".")&&!bit.isEmpty())parts.add(bit);}
        return String.join("/",parts);
    }
    private static String relPath(String owner){int i=owner.lastIndexOf('/');return owner.substring(0,i+1)+"_rels/"+owner.substring(i+1)+".rels";}
    public void extract(String part,File target)throws Exception{try(InputStream in=zip.getInputStream(entries.get(part));OutputStream out=new FileOutputStream(target)){copy(in,out,MAX_PART);}}
    /** Approved replacements only. Photo column creation is a separate explicit decision. */
    public void export(File output,Table table,int photoColumn,boolean addColumn,List<Replacement> approved)throws Exception{
        if(output.getCanonicalFile().equals(new File(zip.getName()).getCanonicalFile()))throw new IOException("Source is immutable");
        if(photoColumn<0||photoColumn>=16384)throw new IOException("Invalid photo column");
        Set<Integer> rows=new HashSet<>();for(Product p:table.products)rows.add(p.row);
        Set<Integer> changed=new HashSet<>();for(Replacement r:approved){
            if(!rows.contains(r.row)||!changed.add(r.row)||!r.file.isFile()||r.file.length()>MAX_PART)throw new IOException("Invalid replacement");
            if(!Arrays.asList("png","jpg","jpeg","webp").contains(r.extension))throw new IOException("Unsupported image format");
        }
        Map<String,byte[]> edits=new LinkedHashMap<>();Map<String,File> media=new LinkedHashMap<>();
        if(addColumn){
            if(table.headers.containsKey(photoColumn))throw new IOException("Photo column would overwrite a cell");
            Document sheet=xml(table.sheet.path);Element data=first(sheet,"sheetData"),head=null;
            for(Element r:elements(data,"row"))if(Integer.toString(table.headerRow).equals(r.getAttribute("r")))head=r;
            if(head==null)throw new IOException("Missing header");
            Element c=sheet.createElementNS(SS,"c");c.setAttribute("r",columnName(photoColumn)+table.headerRow);c.setAttribute("t","inlineStr");
            Element is=sheet.createElementNS(SS,"is"),t=sheet.createElementNS(SS,"t");t.setTextContent("تصوير المنتج");is.appendChild(t);c.appendChild(is);head.appendChild(c);
            Element dim=first(sheet,"dimension");if(dim!=null){
                String[] range=dim.getAttribute("ref").split(":");String end=range[range.length-1];
                int lastRow=table.headerRow;for(Element r:elements(sheet,"row"))lastRow=Math.max(lastRow,Integer.parseInt(r.getAttribute("r")));
                try{lastRow=Math.max(lastRow,Integer.parseInt(end.replaceAll("[^0-9]","")));}catch(NumberFormatException ignored){}
                int lastCol=Math.max(photoColumn,column(end));
                String begin=range.length>1?range[0]:"A1";
                dim.setAttribute("ref",begin+":"+columnName(lastCol)+lastRow);
            }
            edits.put(table.sheet.path,serialize(sheet));
        }
        if(!approved.isEmpty()){
            Map<Integer,Element> geometry=new HashMap<>();
            // Remove only image anchors in the selected column/rows, leaving charts and other rows intact.
            for(String path:drawingPaths(table.sheet)){
                Document d=xml(path);boolean dirty=false;
                for(Element anchor:childElements(d.getDocumentElement())){Element from=first(anchor,"from");
                    if(from!=null && first(anchor,"pic")!=null && changed.contains(Integer.parseInt(value(from,"row"))+1)&&Integer.parseInt(value(from,"col"))==photoColumn){geometry.putIfAbsent(Integer.parseInt(value(from,"row"))+1,anchor);anchor.getParentNode().removeChild(anchor);dirty=true;}
                }if(dirty)edits.put(path,serialize(d));
            }
            List<String> paths=drawingPaths(table.sheet);String drawing;
            Document draw,rels;
            if(paths.isEmpty()){
                int n=1;while(entries.containsKey("xl/drawings/drawing"+n+".xml"))n++;
                drawing="xl/drawings/drawing"+n+".xml";
                draw=parse(("<xdr:wsDr xmlns:xdr=\""+XDR+"\" xmlns:a=\""+A+"\" xmlns:r=\""+R+"\"/>").getBytes(StandardCharsets.UTF_8));
                rels=emptyRelationships();
                Document sheet=edits.containsKey(table.sheet.path)?parse(edits.get(table.sheet.path)):xml(table.sheet.path);
                Document sr=entries.containsKey(relPath(table.sheet.path))?xml(relPath(table.sheet.path)):emptyRelationships();
                String id=nextId(sr);addRel(sr,id,R+"/drawing","../drawings/"+drawing.substring(drawing.lastIndexOf('/')+1));
                Element node=sheet.createElementNS(SS,"drawing");node.setAttributeNS(R,"r:id",id);
                // drawing precedes legacyDrawing, controls, extLst etc. per CT_Worksheet.
                Set<String> after=new HashSet<>(Arrays.asList("legacyDrawing","legacyDrawingHF","picture","oleObjects","controls","webPublishItems","tableParts","extLst"));
                Node before=null;for(Element e:childElements(sheet.getDocumentElement()))if(after.contains(e.getLocalName())){before=e;break;}
                sheet.getDocumentElement().insertBefore(node,before);
                edits.put(table.sheet.path,serialize(sheet));edits.put(relPath(table.sheet.path),serialize(sr));
            }else{
                drawing=paths.get(0);draw=edits.containsKey(drawing)?parse(edits.get(drawing)):xml(drawing);
                rels=entries.containsKey(relPath(drawing))?xml(relPath(drawing)):emptyRelationships();
            }
            Set<Long> ids=new HashSet<>();for(Element e:elements(draw,"cNvPr"))try{ids.add(Long.parseLong(e.getAttribute("id")));}catch(NumberFormatException ignored){}
            long picId=1;
            for(Replacement r:approved){
                String name="xl/media/vfl_"+UUID.randomUUID().toString().replace("-","")+"."+r.extension;
                media.put(name,r.file);String id=nextId(rels);addRel(rels,id,R+"/image","../media/"+name.substring(name.lastIndexOf('/')+1));
                while(ids.contains(picId))picId++;ids.add(picId);
                String anchor="<xdr:twoCellAnchor xmlns:xdr=\""+XDR+"\" xmlns:a=\""+A+"\" xmlns:r=\""+R+"\" editAs=\"oneCell\">"+
                    marker("from",photoColumn,r.row-1)+marker("to",photoColumn+1,r.row)+
                    "<xdr:pic><xdr:nvPicPr><xdr:cNvPr id=\""+(picId++)+"\" name=\"VFL approved image\"/><xdr:cNvPicPr><a:picLocks noChangeAspect=\"1\"/></xdr:cNvPicPr></xdr:nvPicPr>"+
                    "<xdr:blipFill><a:blip r:embed=\""+id+"\"/><a:stretch><a:fillRect/></a:stretch></xdr:blipFill><xdr:spPr><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></xdr:spPr></xdr:pic><xdr:clientData/></xdr:twoCellAnchor>";
                Element fresh=(Element)draw.importNode(parse(anchor.getBytes(StandardCharsets.UTF_8)).getDocumentElement(),true);
                Element old=geometry.get(r.row);
                if(old!=null){
                    Element positioned=draw.createElementNS(XDR,"xdr:"+old.getLocalName());
                    if(old.hasAttribute("editAs"))positioned.setAttribute("editAs",old.getAttribute("editAs"));
                    for(Element e:childElements(old))if(Arrays.asList("from","to","ext").contains(e.getLocalName()))positioned.appendChild(draw.importNode(e,true));
                    positioned.appendChild(first(fresh,"pic"));positioned.appendChild(first(fresh,"clientData"));fresh=positioned;
                }
                draw.getDocumentElement().appendChild(fresh);
            }
            edits.put(drawing,serialize(draw));edits.put(relPath(drawing),serialize(rels));
            Document ct=xml("[Content_Types].xml");String ns=ct.getDocumentElement().getNamespaceURI();
            boolean has=false;for(Element e:elements(ct,"Override"))if(e.getAttribute("PartName").equals("/"+drawing))has=true;
            if(!has){Element e=ct.createElementNS(ns,"Override");e.setAttribute("PartName","/"+drawing);e.setAttribute("ContentType","application/vnd.openxmlformats-officedocument.drawing+xml");ct.getDocumentElement().appendChild(e);}
            for(Replacement r:approved){boolean found=false;for(Element e:elements(ct,"Default"))if(e.getAttribute("Extension").equalsIgnoreCase(r.extension))found=true;
                if(!found){Element e=ct.createElementNS(ns,"Default");e.setAttribute("Extension",r.extension);e.setAttribute("ContentType",r.extension.equals("png")?"image/png":r.extension.equals("webp")?"image/webp":"image/jpeg");ct.getDocumentElement().appendChild(e);}
            }edits.put("[Content_Types].xml",serialize(ct));
        }
        boolean complete=false;
        try(ZipOutputStream out=new ZipOutputStream(new FileOutputStream(output))){
            for(Map.Entry<String,ZipEntry> en:entries.entrySet()){
                checkCancelled();out.putNextEntry(new ZipEntry(en.getKey()));byte[] edit=edits.remove(en.getKey());
                if(edit!=null)out.write(edit);else try(InputStream in=zip.getInputStream(en.getValue())){copy(in,out,MAX_PART);}out.closeEntry();
            }
            for(Map.Entry<String,byte[]> en:edits.entrySet()){out.putNextEntry(new ZipEntry(en.getKey()));out.write(en.getValue());out.closeEntry();}
            for(Map.Entry<String,File> en:media.entrySet()){out.putNextEntry(new ZipEntry(en.getKey()));try(InputStream in=new FileInputStream(en.getValue())){copy(in,out,MAX_PART);}out.closeEntry();}
            complete=true;
        }finally{if(!complete)output.delete();}
        // Independent package read plus semantic cell integrity gate before output can be shared.
        try(XlsxPackage result=new XlsxPackage(output)){
            if(sheets.size()!=result.sheets.size())throw new IOException("Sheet count changed");
            for(int i=0;i<sheets.size();i++){
                if(!sheets.get(i).name.equals(result.sheets.get(i).name))throw new IOException("Sheet identity changed");
                Document before=xml(sheets.get(i).path),after=result.xml(result.sheets.get(i).path);
                if(addColumn && i==table.sheet.index){for(Element c:elements(after,"c"))if(c.getAttribute("r").equals(columnName(photoColumn)+table.headerRow)){c.getParentNode().removeChild(c);break;}}
                if(!cellSignatures(before).equals(cellSignatures(after)))throw new IOException("Cell integrity gate failed");
            }
            Set<Integer> expected=new HashSet<>(changed);for(Picture p:result.pictures(result.sheets.get(table.sheet.index)))if(p.column==photoColumn)expected.remove(p.row);
            if(!expected.isEmpty())throw new IOException("Missing embedded images");
        }catch(Exception e){output.delete();throw e;}
    }
    private static List<String> cellSignatures(Document d){List<String> out=new ArrayList<>();for(Element c:elements(d,"c"))out.add(signature(c));return out;}
    private static String signature(Node n){StringBuilder s=new StringBuilder();if(n instanceof Element){Element e=(Element)n;s.append('{').append(e.getNamespaceURI()).append('}').append(e.getLocalName());
        List<String> attrs=new ArrayList<>();NamedNodeMap m=e.getAttributes();for(int i=0;i<m.getLength();i++){Node a=m.item(i);if(!a.getNodeName().startsWith("xmlns"))attrs.add(a.getNodeName()+"="+a.getNodeValue());}Collections.sort(attrs);s.append(attrs);
    }else s.append(n.getNodeValue());for(Node c=n.getFirstChild();c!=null;c=c.getNextSibling())s.append(signature(c));return s.toString();}
    private static String marker(String tag,int col,int row){return "<xdr:"+tag+"><xdr:col>"+col+"</xdr:col><xdr:colOff>0</xdr:colOff><xdr:row>"+row+"</xdr:row><xdr:rowOff>0</xdr:rowOff></xdr:"+tag+">";}
    private static List<Element> childElements(Element e){List<Element> out=new ArrayList<>();for(Node c=e.getFirstChild();c!=null;c=c.getNextSibling())if(c instanceof Element)out.add((Element)c);return out;}
    private static Document emptyRelationships()throws Exception{return parse(("<Relationships xmlns=\""+REL+"\"/>").getBytes(StandardCharsets.UTF_8));}
    private static String nextId(Document d){Set<String> ids=new HashSet<>();for(Element e:elements(d,"Relationship"))ids.add(e.getAttribute("Id"));int n=1;while(ids.contains("vfl"+n))n++;return "vfl"+n;}
    private static void addRel(Document d,String id,String type,String target){Element e=d.createElementNS(REL,"Relationship");e.setAttribute("Id",id);e.setAttribute("Type",type);e.setAttribute("Target",target);d.getDocumentElement().appendChild(e);}
    private static byte[] serialize(Document d)throws Exception{TransformerFactory f=TransformerFactory.newInstance();Transformer t=f.newTransformer();t.setOutputProperty(OutputKeys.ENCODING,"UTF-8");ByteArrayOutputStream out=new ByteArrayOutputStream();t.transform(new DOMSource(d),new StreamResult(out));return out.toByteArray();}
    public static byte[] bounded(InputStream in,long max)throws Exception{ByteArrayOutputStream out=new ByteArrayOutputStream();copy(in,out,max);return out.toByteArray();}
    private static void copy(InputStream in,OutputStream out,long max)throws Exception{byte[] b=new byte[65536];long n=0;int r;while((r=in.read(b))!=-1){checkCancelled();n+=r;if(n>max)throw new IOException("Stream exceeds limit");out.write(b,0,r);}}
    private static void checkCancelled()throws IOException{if(Thread.currentThread().isInterrupted())throw new IOException("Cancelled");}
    public static String sha256(File f)throws Exception{MessageDigest md=MessageDigest.getInstance("SHA-256");try(InputStream in=new FileInputStream(f)){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)md.update(b,0,n);}StringBuilder s=new StringBuilder();for(byte b:md.digest())s.append(String.format(Locale.ROOT,"%02x",b&255));return s.toString();}
    public void close()throws IOException{zip.close();}
}
