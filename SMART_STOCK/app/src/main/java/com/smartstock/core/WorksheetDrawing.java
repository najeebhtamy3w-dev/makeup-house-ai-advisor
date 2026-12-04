package com.smartstock.core;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Reuses the exporter's lossless tokenizer to insert a drawing without a worksheet DOM. */
public final class WorksheetDrawing {
    private WorksheetDrawing() {}
    public static void insert(InputStream in,OutputStream out,String relationship)throws IOException {
        try(Reader reader=XmlTokens.cleanReader(in);Writer writer=new BufferedWriter(new OutputStreamWriter(out,StandardCharsets.UTF_8))) {
            XmlTokens tokens=new XmlTokens(reader);boolean added=false;int depth=0;String prefix="",token;
            String drawing="<drawing xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" r:id=\""+XmlTokens.escape(relationship)+"\"/>";
            while((token=tokens.next())!=null) {
                if(tokens.isTag){String name=XmlTokens.localName(token);
                    if(name.equals("worksheet")&&!token.startsWith("</"))prefix=XmlTokens.prefix(token);
                    boolean next=depth==1&&Arrays.asList("legacyDrawing","legacyDrawingHF","picture","oleObjects","controls","webPublishItems","tableParts","extLst").contains(name)&&!token.startsWith("</");
                    if(!added&&(next||(depth==1&&token.startsWith("</"+prefix+"worksheet")))){writer.write(drawing);added=true;}
                    if(token.startsWith("<?xml"))token=token.replaceAll("encoding\\s*=\\s*['\"][^'\"]+['\"]","encoding=\"UTF-8\"");
                }
                writer.write(token);
                if(tokens.isTag && !token.startsWith("<?") && !token.startsWith("<!")) {
                    if(token.startsWith("</"))depth--;else if(!token.endsWith("/>"))depth++;
                }
            }
            if(!added)throw new IOException("Worksheet drawing insertion failed");
        }
    }
}
