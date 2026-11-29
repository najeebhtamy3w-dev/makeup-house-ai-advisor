package com.makeuphouse.advisor;

import android.content.ContentResolver;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.system.Os;
import android.system.OsConstants;
import java.io.*;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONObject;

/** Read-only source ownership: never copies, writes or deletes the selected document. */
public final class DirectAssetLease implements AutoCloseable {
    private final ParcelFileDescriptor descriptor;
    public final String path;
    private DirectAssetLease(ParcelFileDescriptor descriptor) {
        this.descriptor=descriptor;path="/proc/self/fd/"+descriptor.getFd();
    }
    public static DirectAssetLease open(ContentResolver resolver,Uri uri,JSONObject spec,AtomicBoolean cancelled) throws Exception {
        ParcelFileDescriptor fd;
        try {fd=resolver.openFileDescriptor(uri,"r");} catch(Exception e){throw new IOException("DIRECT_SOURCE_RECONNECT_REQUIRED",e);}
        if(fd==null)throw new IOException("DIRECT_SOURCE_RECONNECT_REQUIRED");
        try {DirectAssetLease lease=new DirectAssetLease(fd);lease.verify(spec,cancelled);return lease;}
        catch(Exception failure){try{fd.close();}catch(IOException closeFailure){failure.addSuppressed(closeFailure);}throw failure;}
    }
    public void verify(JSONObject spec,AtomicBoolean cancelled) throws Exception {
        try {Os.lseek(descriptor.getFileDescriptor(),0,OsConstants.SEEK_SET);}catch(Exception e){throw new IOException("DIRECT_SOURCE_NOT_SEEKABLE",e);}
        long size=spec.getLong("size");
        if(descriptor.getStatSize()!=size)throw new IOException("DIRECT_SOURCE_SIZE_MISMATCH");
        MessageDigest digest=MessageDigest.getInstance("SHA-256");long count=0;byte[] buffer=new byte[1024*1024];byte[] magic=new byte[4];int magicCount=0;
        // Opening proc duplicates access to the same held inode without taking ownership of the lease FD.
        try(InputStream input=new FileInputStream(path)) {int n;while((n=input.read(buffer))!=-1){if(cancelled.get())throw new IOException("CANCELLED");if(count+n>size)throw new IOException("DIRECT_SOURCE_SIZE_MISMATCH");for(int i=0;i<n&&magicCount<4;i++)magic[magicCount++]=buffer[i];digest.update(buffer,0,n);count+=n;}}
        if(count!=size||descriptor.getStatSize()!=size)throw new IOException("DIRECT_SOURCE_SIZE_MISMATCH");
        if(magicCount!=4||magic[0]!='G'||magic[1]!='G'||magic[2]!='U'||magic[3]!='F')throw new IOException("DIRECT_SOURCE_NOT_GGUF");
        StringBuilder hash=new StringBuilder();for(byte b:digest.digest())hash.append(String.format(Locale.ROOT,"%02x",b));
        if(!hash.toString().equals(spec.getString("sha256")))throw new IOException("DIRECT_SOURCE_HASH_MISMATCH");
    }
    @Override public void close() throws IOException {descriptor.close();}
}
