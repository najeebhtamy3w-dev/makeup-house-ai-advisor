package com.smartstock.images;

import org.w3c.dom.*;
import org.xml.sax.InputSource;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.*;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;

/** Offline OOXML image boundary. No network, filename-based row inference or whole-media buffering. */
public final class WorkbookImages {
    private WorkbookImages() {}
    public static final String REL="http://schemas.openxmlformats.org/package/2006/relationships";
    public static final String DOCREL="http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    public static final String DRAW="http://schemas.openxmlformats.org/drawingml/2006/spreadsheetDrawing";
    public static final String ART="http://schemas.openxmlformats.org/drawingml/2006/main";
    public static final String SHEET="http://schemas.openxmlformats.org/spreadsheetml/2006/main";
    public static final long MAX_IMAGE=20L*1024*1024, MAX_PACKAGE=2L*1024*1024*1024;
    public enum Status { NO_IMAGE, IMPORTED_VALID, IMPORTED_INVALID, IMPORTED_UNSUPPORTED, MAPPING_UNRESOLVED, CAPTURE_PENDING, CAPTURED_VALID, REPLACED_VALID }
    public interface Validator { Dimensions validate(File file) throws IOException; }
    public interface Progress { void image(int processed); }
    public static final class Dimensions {
        public final int width,height; public final String mime;
        public Dimensions(int w,int h,String m) { width=w;height=h;mime=m; }
    }
    public static final class Image {
        public int row,column,width,height; public String id,relationship,anchor,media,sha256,mime;
        public String workbook,worksheet,origin="IMPORTED_FROM_EXCEL";
        public Status status; public File file; public long importedAt=System.currentTimeMillis();
    }
    public static final class Index {
        public final Map<Integer,Image> valid=new LinkedHashMap<>();
        public final List<Image> images=new ArrayList<>();
        public final List<String> warnings=new ArrayList<>();
        public int invalid,unsupported,unresolved;
        public boolean complete() { return invalid==0 && unsupported==0 && unresolved==0 && warnings.isEmpty(); }
        public String summary(int products) {
            return "صور صالحة: "+valid.size()+"\nأصناف دون صور صالحة: "+(products-valid.size())+
                "\nصور تالفة: "+invalid+"\nصور غير مدعومة: "+unsupported+"\nربط غير محسوم: "+unresolved+
                "\nاكتمال الصور: "+(products==0?0:100L*valid.size()/products)+"%";
        }
    }
    static final class Relation { String id,type,path; boolean external; }
    static final class Package implements AutoCloseable {
        final ZipFile zip; long used;
        Package(File f) throws IOException {
            zip=new ZipFile(f); long total=0; Set<String> names=new HashSet<>();
            try {
                Enumeration<? extends ZipEntry> es=zip.entries(); int entries=0;
                while(es.hasMoreElements()) {
                    ZipEntry e=es.nextElement(); String n=e.getName();
                    if(++entries>200000 || !names.add(n) || n.startsWith("/") || n.contains("\\") || Arrays.asList(n.split("/")).contains("..")) throw new IOException("Unsafe ZIP entries");
                    if(e.getSize()<0 || e.getSize()>MAX_PACKAGE || total>MAX_PACKAGE-e.getSize()) throw new IOException("ZIP size limit");
                    total+=e.getSize();
                    if(e.getSize()>1024*1024 && e.getCompressedSize()>0 && e.getSize()/e.getCompressedSize()>500) throw new IOException("ZIP compression limit");
                }
            } catch(IOException e) { zip.close();throw e; }
        }
        InputStream open(String path,long max) throws IOException {
            ZipEntry e=zip.getEntry(path); if(e==null) throw new FileNotFoundException(path);
            if(e.getSize()>max) throw new IOException("Part size limit: "+path);
            return new FilterInputStream(zip.getInputStream(e)) {
                long count;
                void count(int n)throws IOException { if(n>0 && ((count+=n)>max || (used+=n)>MAX_PACKAGE)) throw new IOException("Decompression limit"); }
                @Override public int read()throws IOException { int n=super.read();count(n<0?0:1);return n; }
                @Override public int read(byte[] b,int off,int len)throws IOException { int n=in.read(b,off,len);count(n);return n; }
            };
        }
        Document xml(String path)throws Exception { try(InputStream in=open(path,path.contains("/worksheets/")&&!path.endsWith(".rels")?64L*1024*1024:8L*1024*1024)) { return parse(in); } }
        Map<String,Relation> rels(String owner)throws Exception {
            Map<String,Relation> out=new LinkedHashMap<>();String path=relsPath(owner);
            if(zip.getEntry(path)==null)return out;
            for(Element e:elements(xml(path),"Relationship")) {
                Relation r=new Relation();r.id=e.getAttribute("Id");r.type=e.getAttribute("Type");
                String target=e.getAttribute("Target");r.external="External".equalsIgnoreCase(e.getAttribute("TargetMode"));
                if(!r.external)r.path=resolve(owner,target);
                if(out.put(r.id,r)!=null)throw new IOException("Duplicate relationship ID");
            }return out;
        }
        public void close()throws IOException { zip.close(); }
    }
    static final class SheetInfo {
        final List<String> drawingIds=new ArrayList<>();
        final Map<Integer,Double> heights=new HashMap<>();
        double defaultHeight=15;
    }
    static SheetInfo sheetInfo(Package p,String path)throws Exception {
        SheetInfo info=new SheetInfo();javax.xml.parsers.SAXParserFactory factory=javax.xml.parsers.SAXParserFactory.newInstance();factory.setNamespaceAware(true);
        org.xml.sax.XMLReader reader=factory.newSAXParser().getXMLReader();
        try{reader.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);}catch(Exception ignored){}
        try{reader.setFeature("http://xml.org/sax/features/external-general-entities",false);}catch(Exception ignored){}
        try{reader.setFeature("http://xml.org/sax/features/external-parameter-entities",false);}catch(Exception ignored){}
        org.xml.sax.ext.DefaultHandler2 handler=new org.xml.sax.ext.DefaultHandler2(){
            @Override public void startDTD(String name,String publicId,String systemId)throws org.xml.sax.SAXException{throw new org.xml.sax.SAXException("DOCTYPE disabled");}
            @Override public InputSource resolveEntity(String publicId,String systemId)throws org.xml.sax.SAXException{throw new org.xml.sax.SAXException("External XML disabled");}
            @Override public void startElement(String uri,String local,String q,org.xml.sax.Attributes a)throws org.xml.sax.SAXException{
                try {
                    if(SHEET.equals(uri)&&local.equals("drawing"))info.drawingIds.add(a.getValue(DOCREL,"id"));
                    if(SHEET.equals(uri)&&local.equals("sheetFormatPr")&&a.getValue("defaultRowHeight")!=null)info.defaultHeight=Double.parseDouble(a.getValue("defaultRowHeight"));
                    if(SHEET.equals(uri)&&local.equals("row")&&a.getValue("ht")!=null)info.heights.put(Integer.parseInt(a.getValue("r")),Double.parseDouble(a.getValue("ht")));
                }catch(RuntimeException e){throw new org.xml.sax.SAXException("Invalid sheet geometry",e);}
            }
        };
        reader.setContentHandler(handler);reader.setEntityResolver(handler);
        reader.setProperty("http://xml.org/sax/properties/lexical-handler",handler);
        try(InputStream in=p.open(path,64L*1024*1024)){reader.parse(new InputSource(in));}
        return info;
    }
    static Document parse(InputStream in)throws Exception {
        DocumentBuilderFactory f=DocumentBuilderFactory.newInstance();f.setNamespaceAware(true);
        // Android and host parsers differ: fail closed through resolver plus DOCTYPE rejection.
        try { f.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true); }catch(Exception ignored){}
        try { f.setFeature("http://xml.org/sax/features/external-general-entities",false); }catch(Exception ignored){}
        try { f.setFeature("http://xml.org/sax/features/external-parameter-entities",false); }catch(Exception ignored){}
        f.setExpandEntityReferences(false);
        javax.xml.parsers.DocumentBuilder b=f.newDocumentBuilder();
        b.setEntityResolver((p,s)->{ throw new org.xml.sax.SAXException("External XML disabled"); });
        Document d=b.parse(new InputSource(in));if(d.getDoctype()!=null)throw new IOException("DOCTYPE disabled");return d;
    }
    static List<Element> elements(Node n,String local) {
        NodeList ns=n instanceof Document?((Document)n).getElementsByTagNameNS("*",local):((Element)n).getElementsByTagNameNS("*",local);
        List<Element> out=new ArrayList<>();for(int i=0;i<ns.getLength();i++)out.add((Element)ns.item(i));return out;
    }
    static Element first(Node n,String name)throws IOException { List<Element> es=elements(n,name);if(es.isEmpty())throw new IOException("Missing "+name);return es.get(0); }
    static int number(Element e,String name)throws IOException { try{return Integer.parseInt(first(e,name).getTextContent());}catch(NumberFormatException x){throw new IOException("Invalid anchor",x);} }
    static String dir(String p) { int i=p.lastIndexOf('/');return i<0?"":p.substring(0,i+1); }
    static String relsPath(String p) { return dir(p)+"_rels/"+p.substring(p.lastIndexOf('/')+1)+".rels"; }
    static String resolve(String owner,String target)throws IOException {
        if(target.isEmpty() || target.contains(":") || target.contains("\\") || target.contains("?") || target.contains("#") || target.contains("%"))throw new IOException("Unsafe internal relationship");
        String s=target.startsWith("/")?target.substring(1):dir(owner)+target;Deque<String> parts=new ArrayDeque<>();
        for(String p:s.split("/")) { if(p.equals("..")){if(parts.isEmpty())throw new IOException("Relationship traversal");parts.removeLast();}else if(!p.equals(".")&&!p.isEmpty())parts.add(p); }
        return String.join("/",parts);
    }
    public static String sha256(File f)throws IOException {
        try { MessageDigest md=MessageDigest.getInstance("SHA-256");try(InputStream in=new FileInputStream(f)){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)md.update(b,0,n);}
            StringBuilder s=new StringBuilder();for(byte v:md.digest())s.append(String.format(Locale.ROOT,"%02x",v&255));return s.toString();
        }catch(java.security.NoSuchAlgorithmException e){throw new AssertionError(e);}
    }
    public static Dimensions validate(File f,Validator validator)throws IOException {
        byte[] h=new byte[12];try(InputStream in=new FileInputStream(f)){if(in.read(h)<8)throw new IOException("Truncated image");}
        boolean png=(h[0]&255)==137&&h[1]==80&&h[2]==78&&h[3]==71&&h[4]==13&&h[5]==10&&h[6]==26&&h[7]==10;
        boolean jpeg=(h[0]&255)==255&&(h[1]&255)==216&&(h[2]&255)==255;
        if(!png&&!jpeg)throw new UnsupportedImageException();
        if(f.length()>MAX_IMAGE)throw new IOException("Image size limit");
        Dimensions d=validator.validate(f);
        if(d==null||d.width<1||d.height<1||d.width>16384||d.height>16384||(long)d.width*d.height>40_000_000L)throw new IOException("Image dimension limit");
        String mime=png?"image/png":"image/jpeg";if(!mime.equals(d.mime))throw new IOException("Image type mismatch");return d;
    }
    static final class UnsupportedImageException extends IOException {}

    /** Plus workbook boundary: no image parts, image types or image relationships in any sheet. */
    public static void requireImageFree(File workbook)throws Exception {
        try(Package p=new Package(workbook)) {
            for(Element type:elements(p.xml("[Content_Types].xml"),"Default"))if(type.getAttribute("ContentType").startsWith("image/"))throw new IOException("Plus template declares image content");
            for(Element type:elements(p.xml("[Content_Types].xml"),"Override"))if(type.getAttribute("ContentType").startsWith("image/"))throw new IOException("Plus template declares image content");
            Enumeration<? extends ZipEntry> entries=p.zip.entries();while(entries.hasMoreElements()) {
                ZipEntry entry=entries.nextElement();String name=entry.getName();String lower=name.toLowerCase(Locale.ROOT);
                if(!entry.isDirectory()&&(lower.startsWith("xl/media/")||lower.contains("richdata/")||lower.endsWith("cellimages.xml")))throw new IOException("Plus template contains image structures");
                if(lower.endsWith(".rels"))for(Element rel:elements(p.xml(name),"Relationship"))if(rel.getAttribute("Type").endsWith("/image"))throw new IOException("Plus template contains image references");
            }
        }
    }

    /** row/column are Excel one-based/zero-based respectively; only approved product rows are eligible. */
    public static Index extract(File workbook,String sheet,int column,Set<Integer> rows,File store,Validator validator,Progress progress)throws Exception {
        if(!store.isDirectory()&&!store.mkdirs())throw new IOException("Image storage unavailable");
        Index out=new Index();String wb=sha256(workbook);
        try(Package p=new Package(workbook)) {
            // Detect modern image mechanisms explicitly; they are retained in original but not claimed supported.
            Enumeration<? extends ZipEntry> entries=p.zip.entries();
            while(entries.hasMoreElements()) { String n=entries.nextElement().getName().toLowerCase(Locale.ROOT);
                if(n.contains("richdata/")||n.endsWith("cellimages.xml")) {out.unsupported++;out.warnings.add("Unsupported in-cell image structure: "+n);}
            }
            SheetInfo ws=sheetInfo(p,sheet);Map<String,Relation> wr=p.rels(sheet);
            Document ct=p.xml("[Content_Types].xml");
            Map<String,String> defaults=new HashMap<>(),overrides=new HashMap<>();
            for(Element e:elements(ct,"Default"))defaults.put(e.getAttribute("Extension").toLowerCase(Locale.ROOT),e.getAttribute("ContentType"));
            for(Element e:elements(ct,"Override"))overrides.put(e.getAttribute("PartName").replaceFirst("^/",""),e.getAttribute("ContentType"));
            Map<Integer,Double> heights=ws.heights;double defaultHeight=ws.defaultHeight;

            Set<String> drawingPaths=new HashSet<>();int processed=0;
            for(String drawingId:ws.drawingIds) {
                Relation dr=wr.get(drawingId);
                if(dr==null||dr.external||!dr.type.endsWith("/drawing")) {out.unresolved++;out.warnings.add("Missing/external drawing relationship");continue;}
                if(!drawingPaths.add(dr.path)){out.unresolved++;out.warnings.add("Repeated drawing relationship");continue;}
                Document doc;
                try{doc=p.xml(dr.path);}catch(Exception e){out.unresolved++;out.warnings.add("Unreadable drawing: "+dr.path);continue;}
                Map<String,Relation> rels;
                try{rels=p.rels(dr.path);}catch(Exception e){out.unresolved++;out.warnings.add("Unreadable drawing relationships");continue;}
                NodeList anchors=doc.getDocumentElement().getChildNodes();int ai=0;
                for(int a=0;a<anchors.getLength();a++) {
                    if(!(anchors.item(a) instanceof Element))continue;Element anchor=(Element)anchors.item(a);ai++;
                    List<Element> pics=elements(anchor,"pic");if(pics.isEmpty())continue;
                    Image im=new Image();im.workbook=wb;im.worksheet=sheet;im.anchor=dr.path+"#"+ai;im.id=UUID.randomUUID().toString();im.column=-1;im.status=Status.MAPPING_UNRESOLVED;
                    out.images.add(im);
                    try {
                        String kind=anchor.getLocalName();if(!kind.equals("oneCellAnchor")&&!kind.equals("twoCellAnchor"))throw new IOException("Unsupported image anchor");
                        Element from=first(anchor,"from");im.row=number(from,"row")+1;im.column=number(from,"col");
                        if(!rows.contains(im.row)||im.column!=column||pics.size()!=1)throw new IOException("Image outside product photo cell / ambiguous picture");
                        if(kind.equals("oneCellAnchor")) {
                            Element extent=first(anchor,"ext");long cy=Long.parseLong(extent.getAttribute("cy"));
                            long offset=number(from,"rowOff");
                            if(cy<1||offset<0||cy+offset>Math.round(heights.getOrDefault(im.row,defaultHeight)*12700))throw new IOException("Image spans rows / invalid extent");
                        }
                        if(kind.equals("twoCellAnchor")) {
                            Element to=first(anchor,"to");int last=number(to,"row")+1;
                            if(last!=im.row && !(last==im.row+1 && number(to,"rowOff")==0))throw new IOException("Image spans rows");
                            int lastCol=number(to,"col");if(lastCol!=column&&!(lastCol==column+1&&number(to,"colOff")==0))throw new IOException("Image spans columns");
                        }
                        Element blip=first(pics.get(0),"blip");im.relationship=blip.getAttributeNS(DOCREL,"embed");
                        Relation r=rels.get(im.relationship);if(r==null||r.external||!r.type.endsWith("/image"))throw new IOException("Missing/external image relationship");
                        im.media=r.path;
                        File tmp=File.createTempFile("import_",".part",store);
                        try {
                            if(store.getUsableSpace()<Math.min(MAX_IMAGE*2,Math.max(MAX_IMAGE,p.zip.getEntry(r.path)==null?0:p.zip.getEntry(r.path).getSize()*2)))throw new IOException("Insufficient image storage");
                            try(InputStream in=p.open(r.path,MAX_IMAGE);OutputStream os=new FileOutputStream(tmp)){copy(in,os);}
                            Dimensions dims;
                            try { dims=validate(tmp,validator); }catch(UnsupportedImageException e){im.status=Status.IMPORTED_UNSUPPORTED;continue;}catch(IOException e){im.status=Status.IMPORTED_INVALID;continue;}
                            String ext=r.path.substring(r.path.lastIndexOf('.')+1).toLowerCase(Locale.ROOT);
                            String declared=overrides.containsKey(r.path)?overrides.get(r.path):defaults.get(ext);
                            if(!dims.mime.equals(declared)){im.status=Status.IMPORTED_INVALID;continue;}
                            im.sha256=sha256(tmp);im.mime=dims.mime;im.width=dims.width;im.height=dims.height;
                            File dst=new File(store,im.sha256+(dims.mime.equals("image/png")?".png":".jpg"));
                            if(!dst.exists()&&!tmp.renameTo(dst))throw new IOException("Image commit failed");
                            if(!sha256(dst).equals(im.sha256))throw new IOException("Image storage checksum mismatch");
                            im.file=dst;im.status=Status.IMPORTED_VALID;
                        } finally { if(tmp.exists()&&!tmp.delete())tmp.deleteOnExit(); }
                    } catch(IOException | NumberFormatException e) {out.warnings.add(im.anchor+": "+e.getMessage());}
                    finally {if(progress!=null)progress.image(++processed);}
                }
            }
        }
        Map<Integer,List<Image>> grouped=new HashMap<>();
        for(Image im:out.images)if(im.row>0&&im.column==column&&rows.contains(im.row))grouped.computeIfAbsent(im.row,k->new ArrayList<>()).add(im);
        for(List<Image> list:grouped.values())if(list.size()>1)for(Image im:list)im.status=Status.MAPPING_UNRESOLVED;
        for(Image im:out.images)switch(im.status){case IMPORTED_VALID:out.valid.put(im.row,im);break;case IMPORTED_INVALID:out.invalid++;break;case IMPORTED_UNSUPPORTED:out.unsupported++;break;default:out.unresolved++;}
        return out;
    }
    static void copy(InputStream in,OutputStream out)throws IOException {byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)out.write(b,0,n);}
    static byte[] bytes(Document d)throws Exception {ByteArrayOutputStream out=new ByteArrayOutputStream();TransformerFactory tf=TransformerFactory.newInstance();try{tf.setFeature(javax.xml.XMLConstants.FEATURE_SECURE_PROCESSING,true);}catch(Exception ignored){}Transformer t=tf.newTransformer();t.transform(new DOMSource(d),new StreamResult(out));return out.toByteArray();}
    static Document empty(String ns,String name)throws Exception {return parse(new ByteArrayInputStream(("<"+name+(name.contains(":")?" xmlns:"+name.substring(0,name.indexOf(':')):" xmlns")+"=\""+ns+"\"/>").getBytes(StandardCharsets.UTF_8)));}
    static Element child(Document d,Node parent,String ns,String name,String text) {Element e=d.createElementNS(ns,name);if(text!=null)e.setTextContent(text);parent.appendChild(e);return e;}

    /** Patch only explicit rows. Original images are left byte-identical; all unrelated ZIP parts survive. */
    public static void write(File source,File destination,String sheet,int column,Set<Integer> rows,Map<Integer,File> replacements,File scratch,Validator validator)throws Exception {
        if(source.getCanonicalFile().equals(destination.getCanonicalFile()))throw new IOException("Cannot overwrite original");
        Index original=extract(source,sheet,column,rows,scratch,validator,null);
        boolean replaceableInvalid = original.unsupported == 0 && original.unresolved == 0 && original.warnings.isEmpty();
        for(Image im:original.images) if(im.status==Status.IMPORTED_INVALID && !replacements.containsKey(im.row))replaceableInvalid=false;
        if(!original.complete() && !replaceableInvalid)throw new IOException("Image export blocked: resolve original image warnings first: "+original.warnings);
        for(Map.Entry<Integer,File> e:replacements.entrySet()){if(!rows.contains(e.getKey()))throw new IOException("Unknown product row");validate(e.getValue(),validator);}
        Map<String,byte[]> changed=new HashMap<>();Map<String,File> media=new HashMap<>();
        File temp=File.createTempFile("images_export_",".xlsx",destination.getAbsoluteFile().getParentFile());
        try(Package p=new Package(source)) {
            SheetInfo ws=sheetInfo(p,sheet);Document types=p.xml("[Content_Types].xml");
            Document wr=p.zip.getEntry(relsPath(sheet))==null?empty(REL,"Relationships"):p.xml(relsPath(sheet));
            Map<String,Relation> rels=p.rels(sheet);
            Map<String,Document> docs=new HashMap<>(),drrels=new HashMap<>();
            String target=null;
            for(String drawingId:ws.drawingIds) {Relation r=rels.get(drawingId);if(r!=null&&!r.external){if(target==null)target=r.path;docs.put(r.path,p.xml(r.path));drrels.put(r.path,p.xml(relsPath(r.path)));}}
            if(!replacements.isEmpty() && target==null) {
                target="xl/drawings/ss_"+UUID.randomUUID().toString().replace("-","")+".xml";
                docs.put(target,empty(DRAW,"xdr:wsDr"));drrels.put(target,empty(REL,"Relationships"));
                String rid="ss"+UUID.randomUUID().toString().replace("-","");
                Element r=child(wr,wr.getDocumentElement(),REL,"Relationship",null);r.setAttribute("Id",rid);r.setAttribute("Type",DOCREL+"/drawing");r.setAttribute("Target","/"+target);
                File worksheet=File.createTempFile("worksheet_",".xml",destination.getAbsoluteFile().getParentFile());
                try(InputStream in=p.open(sheet,64L*1024*1024);OutputStream out=new FileOutputStream(worksheet)) {com.smartstock.core.WorksheetDrawing.insert(in,out,rid);}
                media.put(sheet,worksheet);
                Element ov=child(types,types.getDocumentElement(),types.getDocumentElement().getNamespaceURI(),"Override",null);ov.setAttribute("PartName","/"+target);ov.setAttribute("ContentType","application/vnd.openxmlformats-officedocument.drawing+xml");
                changed.put(relsPath(sheet),bytes(wr));
            }
            Map<String,Node> anchorsByCell=new HashMap<>();Map<String,Integer> nextIds=new HashMap<>();
            for(Map.Entry<String,Document> doc:docs.entrySet()) {
                for(Element from:elements(doc.getValue(),"from"))anchorsByCell.put(doc.getKey()+"#"+(number(from,"row")+1)+":"+number(from,"col"),from.getParentNode());
                int maxId=0;for(Element ep:elements(doc.getValue(),"cNvPr"))try{maxId=Math.max(maxId,Integer.parseInt(ep.getAttribute("id")));}catch(NumberFormatException ignored){}
                nextIds.put(doc.getKey(),maxId+1);
            }
            Map<Integer,Long> outputHeights=new HashMap<>();for(Map.Entry<Integer,Double> height:ws.heights.entrySet())outputHeights.put(height.getKey(),Math.round(height.getValue()*12700));
            Set<String> dirty=new HashSet<>();
            for(Map.Entry<Integer,File> e:replacements.entrySet()) {
                int row=e.getKey();Image old=original.valid.get(row);
                if(old!=null&&old.sha256.equals(sha256(e.getValue())))continue;
                if(old==null)for(Image candidate:original.images)if(candidate.row==row && candidate.status==Status.IMPORTED_INVALID){old=candidate;break;}
                if(old!=null) {
                    String path=old.anchor.substring(0,old.anchor.lastIndexOf('#'));
                    // Locate by original row, not positional indexes that shift after removals.
                    Node originalAnchor=anchorsByCell.get(path+"#"+row+":"+column);
                    if(originalAnchor==null)throw new IOException("Original image anchor missing");
                    originalAnchor.getParentNode().removeChild(originalAnchor);
                    dirty.add(path);
                }
                Document d=docs.get(target),rs=drrels.get(target);Dimensions dim=validate(e.getValue(),validator);
                String key=UUID.randomUUID().toString().replace("-","");String rid="ss"+key;
                String part="xl/media/ss_"+key+(dim.mime.equals("image/png")?".png":".jpg");media.put(part,e.getValue());
                Element r=child(rs,rs.getDocumentElement(),REL,"Relationship",null);r.setAttribute("Id",rid);r.setAttribute("Type",DOCREL+"/image");r.setAttribute("Target","/"+part);
                Element ov=child(types,types.getDocumentElement(),types.getDocumentElement().getNamespaceURI(),"Override",null);ov.setAttribute("PartName","/"+part);ov.setAttribute("ContentType",dim.mime);
                Element a=child(d,d.getDocumentElement(),DRAW,"xdr:oneCellAnchor",null),f=child(d,a,DRAW,"xdr:from",null);
                child(d,f,DRAW,"xdr:col",""+column);child(d,f,DRAW,"xdr:colOff","0");child(d,f,DRAW,"xdr:row",""+(row-1));child(d,f,DRAW,"xdr:rowOff","0");
                Element ext=child(d,a,DRAW,"xdr:ext",null);ext.setAttribute("cx","762000");long height=outputHeights.getOrDefault(row,Math.round(ws.defaultHeight*12700));
                ext.setAttribute("cy",""+Math.max(1,Math.min(762000,height)));
                Element pic=child(d,a,DRAW,"xdr:pic",null),nv=child(d,pic,DRAW,"xdr:nvPicPr",null),pr=child(d,nv,DRAW,"xdr:cNvPr",null);
                int nextId=nextIds.get(target);nextIds.put(target,nextId+1);
                pr.setAttribute("id",""+nextId);pr.setAttribute("name","Product row "+row);child(d,nv,DRAW,"xdr:cNvPicPr",null);
                Element fill=child(d,pic,DRAW,"xdr:blipFill",null),blip=child(d,fill,ART,"a:blip",null);blip.setAttributeNS(DOCREL,"r:embed",rid);
                child(d,child(d,fill,ART,"a:stretch",null),ART,"a:fillRect",null);
                Element shape=child(d,pic,DRAW,"xdr:spPr",null),geom=child(d,shape,ART,"a:prstGeom",null);geom.setAttribute("prst","rect");child(d,geom,ART,"a:avLst",null);child(d,a,DRAW,"xdr:clientData",null);dirty.add(target);
            }
            for(String path:dirty){changed.put(path,bytes(docs.get(path)));changed.put(relsPath(path),bytes(drrels.get(path)));}
            if(!media.isEmpty())changed.put("[Content_Types].xml",bytes(types));
            // New empty drawing is also needed when the first photo is added.
            if(target!=null&&p.zip.getEntry(target)==null){changed.put(target,bytes(docs.get(target)));changed.put(relsPath(target),bytes(drrels.get(target)));}
            try(ZipOutputStream out=new ZipOutputStream(new FileOutputStream(temp))) {
                Enumeration<? extends ZipEntry> es=p.zip.entries();while(es.hasMoreElements()){ZipEntry z=es.nextElement();String name=z.getName();if(changed.containsKey(name)||media.containsKey(name))continue;out.putNextEntry(new ZipEntry(name));try(InputStream in=p.open(name,MAX_PACKAGE)){copy(in,out);}out.closeEntry();}
                for(Map.Entry<String,byte[]> e:changed.entrySet()){out.putNextEntry(new ZipEntry(e.getKey()));out.write(e.getValue());out.closeEntry();}
                for(Map.Entry<String,File> e:media.entrySet()){out.putNextEntry(new ZipEntry(e.getKey()));try(InputStream in=new FileInputStream(e.getValue())){copy(in,out);}out.closeEntry();}
            }
            // Re-import validates final row ownership and checks unmodified bytes as well as replacements.
            Index check=extract(temp,sheet,column,rows,scratch,validator,null);
            Map<Integer,String> expected=new HashMap<>();for(Image im:original.valid.values())expected.put(im.row,im.sha256);
            for(Map.Entry<Integer,File> e:replacements.entrySet())expected.put(e.getKey(),sha256(e.getValue()));
            if(!check.complete()||check.valid.size()!=expected.size())throw new IOException("Image round-trip count/mapping failure");
            for(Map.Entry<Integer,String> e:expected.entrySet())if(!e.getValue().equals(check.valid.get(e.getKey()).sha256))throw new IOException("Image round-trip checksum failure");
        } catch(Exception e) {temp.delete();throw e;}
        finally { File worksheet=media.get(sheet);if(worksheet!=null)worksheet.delete(); }
        if(destination.exists()&&!destination.delete()){temp.delete();throw new IOException("Cannot replace export");}
        if(!temp.renameTo(destination)){temp.delete();throw new IOException("Cannot commit export");}
    }
}
