package com.smartstock.ui;

import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import androidx.test.core.app.ApplicationProvider;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

/** Checks the installed package contract that changed for the field-test build. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class TestIsolationTest {
    @Test public void independentIdentityStorageAndProvider() throws Exception {
        Context ctx = ApplicationProvider.getApplicationContext();
        assertEquals("com.smartstock.dev.test", ctx.getPackageName());
        assertTrue(ctx.getDatabasePath("inventory.db").getPath().contains("com.smartstock.dev.test"));
        assertTrue(ctx.getFilesDir().getPath().contains("com.smartstock.dev.test"));
        PackageManager pm = ctx.getPackageManager();
        ProviderInfo provider = pm.resolveContentProvider("com.smartstock.dev.test.files", 0);
        assertNotNull(provider);
        assertEquals(ctx.getPackageName(), provider.packageName);
        assertFalse(provider.exported);
        assertTrue(provider.grantUriPermissions);
        assertNull(pm.resolveContentProvider("com.smartstock.dev.files", 0));
        assertEquals(PackageManager.PERMISSION_DENIED, pm.checkPermission("android.permission.INTERNET", ctx.getPackageName()));
        assertEquals("SMART STOCK DEV TEST — الجرد الذكي", pm.getApplicationLabel(ctx.getApplicationInfo()).toString());
    }
}
