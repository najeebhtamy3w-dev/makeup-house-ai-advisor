package com.makeuphouse.advisor;

import android.content.ContentResolver;
import android.content.pm.ProviderInfo;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.system.ErrnoException;
import android.system.OsConstants;
import java.nio.channels.FileChannel;
import java.io.*;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.Implementation;
import org.robolectric.shadows.ShadowLinux;
import static org.junit.Assert.*;

/** Real host descriptor/file bytes through Android provider dispatch; no native inference or USB acceptance. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,manifest=Config.NONE,shadows=DirectAssetLeaseTest.SeekLinuxShadow.class)
public class DirectAssetLeaseTest {
    private ContentResolver resolver;
    private PersistentModelStoreProviderTest.FixtureProvider provider;
    private File source;private Uri uri;private byte[] bytes;private JSONObject spec;
    @Before public void setup()throws Exception{
        resolver=RuntimeEnvironment.getApplication().getContentResolver();
        ProviderInfo info=new ProviderInfo();info.authority="direct.fixture";info.exported=true;info.grantUriPermissions=true;info.readPermission="android.permission.MANAGE_DOCUMENTS";info.writePermission="android.permission.MANAGE_DOCUMENTS";
        provider=Robolectric.buildContentProvider(PersistentModelStoreProviderTest.FixtureProvider.class).create(info).get();
        bytes=new byte[65536];new Random(715).nextBytes(bytes);System.arraycopy(new byte[]{'G','G','U','F'},0,bytes,0,4);
        source=provider.add("source.gguf",bytes);uri=DocumentsContract.buildDocumentUri(info.authority,"source.gguf");
        StringBuilder sha=new StringBuilder();for(byte b:MessageDigest.getInstance("SHA-256").digest(bytes))sha.append(String.format(Locale.ROOT,"%02x",b));
        spec=new JSONObject().put("size",bytes.length).put("sha256",sha.toString());
    }
    @After public void noSourceMutations()throws Exception{SeekLinuxShadow.closeBorrowed();if(provider==null)return;assertEquals(0,provider.writeOpens);assertEquals(0,provider.deletes);assertEquals(0,provider.creates);assertEquals(0,provider.renames);}
    private interface Work{void run()throws Exception;}
    private void fails(String code,Work work)throws Exception{try{work.run();fail(code);}catch(IOException e){assertEquals(code,e.getMessage());}}
    @Test public void heldDescriptorSurvivesProviderPathRemovalAndClosesOnlyOnLeaseClose()throws Exception{
        DirectAssetLease lease=DirectAssetLease.open(resolver,uri,spec,new AtomicBoolean());String path=lease.path;
        assertArrayEquals(bytes,Files.readAllBytes(new File(path).toPath()));
        assertTrue(source.delete());provider.files.clear();
        lease.verify(spec,new AtomicBoolean()); // Open descriptor still owns original inode, no source copy.
        lease.close();assertFalse(new File(path).exists());
        fails("DIRECT_SOURCE_RECONNECT_REQUIRED",()->DirectAssetLease.open(resolver,uri,spec,new AtomicBoolean()));
    }
    @Test public void changedSourceCannotPassPostLoadVerification()throws Exception{
        try(DirectAssetLease lease=DirectAssetLease.open(resolver,uri,spec,new AtomicBoolean())){
            byte[] changed=bytes.clone();changed[100]^=1;Files.write(source.toPath(),changed);
            fails("DIRECT_SOURCE_HASH_MISMATCH",()->lease.verify(spec,new AtomicBoolean()));
        }
    }
    @Test public void wrongSizeAndCancellationNeverActivateOrAlterSource()throws Exception{
        fails("DIRECT_SOURCE_SIZE_MISMATCH",()->DirectAssetLease.open(resolver,uri,new JSONObject(spec.toString()).put("size",bytes.length+1),new AtomicBoolean()));
        fails("CANCELLED",()->DirectAssetLease.open(resolver,uri,spec,new AtomicBoolean(true)));
        assertArrayEquals(bytes,Files.readAllBytes(source.toPath()));
    }
    @Test public void reopenRequiresAnewVerifiedDescriptor()throws Exception{
        try(DirectAssetLease lease=DirectAssetLease.open(resolver,uri,spec,new AtomicBoolean())){lease.verify(spec,new AtomicBoolean());}
        byte[] changed=bytes.clone();changed[5]^=1;Files.write(source.toPath(),changed);
        fails("DIRECT_SOURCE_HASH_MISMATCH",()->DirectAssetLease.open(resolver,uri,spec,new AtomicBoolean()));
    }
    /** Robolectric 4.14.1 has no Linux.lseek implementation. Delegate only that OS boundary
     * to the actual host FileChannel for the exact owned descriptor, without a source copy. */
    @Implements(className="libcore.io.Linux",isInAndroidSdk=false)
    public static class SeekLinuxShadow extends ShadowLinux {
        // Borrowed streams must stay alive until owner close: premature GC could close the PFD.
        private static final List<FileInputStream> borrowed=new ArrayList<>();
        @Implementation protected long lseek(FileDescriptor fd,long offset,int whence)throws ErrnoException{
            FileInputStream stream=new FileInputStream(fd);borrowed.add(stream);
            try{
                FileChannel channel=stream.getChannel();long base;
                if(whence==OsConstants.SEEK_SET)base=0;
                else if(whence==OsConstants.SEEK_CUR)base=channel.position();
                else if(whence==OsConstants.SEEK_END)base=channel.size();
                else throw new ErrnoException("lseek",OsConstants.EINVAL);
                channel.position(Math.addExact(base,offset));return channel.position();
            }catch(IOException|ArithmeticException|IllegalArgumentException failure){throw new ErrnoException("lseek",OsConstants.ESPIPE,failure);}
        }
        static void closeBorrowed()throws IOException{
            try{for(FileInputStream stream:borrowed)stream.close();}finally{borrowed.clear();}
        }
    }

}
