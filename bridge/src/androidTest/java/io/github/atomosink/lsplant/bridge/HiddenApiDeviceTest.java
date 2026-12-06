package io.github.atomosink.lsplant.bridge;

import android.os.Build;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Assume;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.lang.reflect.Method;
import static org.junit.Assert.*;

/** Run in an isolated test process: exemptions persist and can affect other tests. */
@RunWith(AndroidJUnit4.class)
public class HiddenApiDeviceTest {
    @Test public void explicitExemptionAllowsRuntimeLookup() throws Exception {
        boolean completed = HookBridge.disableHiddenApiRestrictions();
        if (Build.VERSION.SDK_INT < 28) {
            assertTrue(completed);
            return;
        }
        // Unsupported ROMs are skipped, not reported as verified compatible.
        Assume.assumeTrue("Private exemption interface unavailable on this ROM", completed);
        Class<?> runtimeClass = Class.forName("dalvik.system.VMRuntime");
        Method getRuntime = runtimeClass.getDeclaredMethod("getRuntime");
        getRuntime.setAccessible(true);
        assertNotNull(getRuntime.invoke(null));
        assertNotNull(runtimeClass.getDeclaredMethod("setHiddenApiExemptions", String[].class));
        assertTrue(HookBridge.disableHiddenApiRestrictions());
    }
}
