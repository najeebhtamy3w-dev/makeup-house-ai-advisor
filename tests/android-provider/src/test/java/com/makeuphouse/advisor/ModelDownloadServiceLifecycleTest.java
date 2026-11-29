package com.makeuphouse.advisor;

import android.Manifest;
import android.app.Application;
import android.app.Notification;
import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.os.Looper;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import static org.junit.Assert.*;

/** Executes the real service; Android scheduling and foreground policy remain simulated. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35, manifest=Config.NONE)
@LooperMode(LooperMode.Mode.PAUSED)
public class ModelDownloadServiceLifecycleTest {
    private Application app;
    private final List<ServiceController<ModelDownloadService>> controllers=new ArrayList<>();
    @Before public void prepare() throws Exception {
        app=RuntimeEnvironment.getApplication();
        for(String name:new String[]{"owner","instance"}) {Field f=ModelDownloadService.class.getDeclaredField(name);f.setAccessible(true);f.set(null,null);}
        while(Shadows.shadowOf(app).getNextStartedService()!=null) {}
    }
    @After public void cleanup() {
        ModelDownloadService.end(app);
        for(ServiceController<ModelDownloadService> c:controllers)try {c.destroy();}catch(RuntimeException ignored) {}
    }
    private Intent begin(AtomicInteger cancellations) {
        ModelDownloadService.begin(app,cancellations::incrementAndGet);
        Intent start=Shadows.shadowOf(app).getNextStartedService();assertNotNull(start);return start;
    }
    private ServiceController<ModelDownloadService> create(Intent start) {
        ServiceController<ModelDownloadService> c=Robolectric.buildService(ModelDownloadService.class,start).create();controllers.add(c);
        assertEquals(Service.START_NOT_STICKY,c.get().onStartCommand(start,0,1));return c;
    }
    private Notification notification(ModelDownloadService service) {
        return Shadows.shadowOf(service).getLastForegroundNotification();
    }
    @Test public void promotionProgressAndArabicPauseWorkWithoutNotificationPermission() {
        Shadows.shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS);
        AtomicInteger cancelled=new AtomicInteger();Intent start=begin(cancelled);
        assertFalse("queued intent is not foreground promotion",ModelDownloadService.running());
        ModelDownloadService service=create(start).get();assertTrue(ModelDownloadService.running());
        Notification n=notification(service);assertNotNull(n);assertEquals("تنزيل نموذج الذكاء المحلي",n.extras.getCharSequence(Notification.EXTRA_TITLE));
        assertEquals("إيقاف مؤقت",n.actions[0].title);
        ModelDownloadService.progress(25,100);Shadows.shadowOf(Looper.getMainLooper()).idle();
        Notification updated=Shadows.shadowOf(app.getSystemService(android.app.NotificationManager.class)).getNotification(3201);
        assertNotNull(updated);assertEquals(25,updated.extras.getInt(Notification.EXTRA_PROGRESS));assertEquals(0,cancelled.get());
    }
    @Test public void emittedPauseActionCancelsItsOwnerExactlyOnce() throws Exception {
        AtomicInteger cancelled=new AtomicInteger();ModelDownloadService service=create(begin(cancelled)).get();
        notification(service).actions[0].actionIntent.send();Intent pause=Shadows.shadowOf(app).getNextStartedService();assertNotNull(pause);
        assertEquals(Service.START_NOT_STICKY,service.onStartCommand(pause,0,2));assertFalse(ModelDownloadService.running());assertEquals(1,cancelled.get());
        service.onStartCommand(pause,0,3);assertEquals(1,cancelled.get());
    }
    @Test public void completionBeforeDestroyDoesNotCancelCompletedTransfer() {
        AtomicInteger cancelled=new AtomicInteger();ServiceController<ModelDownloadService> controller=create(begin(cancelled));
        ModelDownloadService.end(app);assertFalse(ModelDownloadService.running());controller.destroy();controllers.remove(controller);assertEquals(0,cancelled.get());
    }
    @Test public void stalePauseCannotCancelNewOwner() throws Exception {
        AtomicInteger first=new AtomicInteger(),second=new AtomicInteger();ServiceController<ModelDownloadService> old=create(begin(first));
        notification(old.get()).actions[0].actionIntent.send();Intent stale=Shadows.shadowOf(app).getNextStartedService();
        ModelDownloadService.end(app);old.destroy();controllers.remove(old);
        ModelDownloadService current=create(begin(second)).get();current.onStartCommand(stale,0,2);
        assertTrue(ModelDownloadService.running());assertEquals(0,first.get());assertEquals(0,second.get());
    }
    @Test public void delayedOldDestroyCannotCancelQueuedNewOwner() {
        AtomicInteger first=new AtomicInteger(),second=new AtomicInteger();ServiceController<ModelDownloadService> old=create(begin(first));
        ModelDownloadService.end(app);Intent newer=begin(second);old.destroy();controllers.remove(old);
        ModelDownloadService current=create(newer).get();assertTrue(ModelDownloadService.running());assertEquals(0,first.get());assertEquals(0,second.get());
    }
    @Test public void dataSyncTimeoutCallbackStopsAndCancelsOnce() {
        AtomicInteger cancelled=new AtomicInteger();ModelDownloadService service=create(begin(cancelled)).get();
        service.onTimeout(7,android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        assertFalse(ModelDownloadService.running());assertEquals(1,cancelled.get());service.onTimeout(7,1);assertEquals(1,cancelled.get());
    }
    @Test public void rejectedForegroundStartupClearsReservationForRetry() {
        Context rejected=new ContextWrapper(app) {
            @Override public Context getApplicationContext(){return this;}
            @Override public ComponentName startForegroundService(Intent intent){throw new IllegalStateException("fixture_start_denied");}
        };
        AtomicInteger cancelled=new AtomicInteger();try {ModelDownloadService.begin(rejected,cancelled::incrementAndGet);fail("rejection must propagate");}catch(IllegalStateException expected){assertEquals("fixture_start_denied",expected.getMessage());}
        assertFalse(ModelDownloadService.running());assertEquals(0,cancelled.get());create(begin(cancelled));assertTrue(ModelDownloadService.running());
    }
    @Test public void duplicateBeginKeepsOriginalOwnerAndCallback() {
        AtomicInteger first=new AtomicInteger(),second=new AtomicInteger();ModelDownloadService service=create(begin(first)).get();
        try {ModelDownloadService.begin(app,second::incrementAndGet);fail("duplicate must reject");}catch(IllegalStateException expected){assertEquals("MODEL_DOWNLOAD_SERVICE_BUSY",expected.getMessage());}
        assertTrue(ModelDownloadService.running());service.onTimeout(1,1);assertEquals(1,first.get());assertEquals(0,second.get());
    }
}
