package com.webapp.crazyshit;

import android.app.Application;
import android.content.ComponentName;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class TransportManifestTest {
    private static final String JOBS = "com.google.android.datatransport.runtime.scheduling.jobscheduling.";

    @Test public void supportedDevicesKeepTheJobServiceWithoutTheLegacyAlarmReceiver() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        assertTrue(app.getApplicationInfo().minSdkVersion >= 21);
        PackageManager packages = app.getPackageManager();
        ServiceInfo service = packages.getServiceInfo(new ComponentName(app, JOBS + "JobInfoSchedulerService"), 0);
        assertTrue(service.enabled);
        assertFalse(service.exported);
        assertEquals("android.permission.BIND_JOB_SERVICE", service.permission);
        ComponentName legacy = new ComponentName(app, JOBS + "AlarmManagerSchedulerBroadcastReceiver");
        assertThrows(PackageManager.NameNotFoundException.class, () -> packages.getReceiverInfo(legacy, 0));
    }
}
