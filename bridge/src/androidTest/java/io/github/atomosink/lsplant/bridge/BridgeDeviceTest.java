package io.github.atomosink.lsplant.bridge;

import io.github.atomosink.lsplant.fixtures.BridgeTargets;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.Assert.*;

/** ART integration tests. These require an Android device; JVM tests cannot verify them. */
@RunWith(AndroidJUnit4.class)
public class BridgeDeviceTest {
    @Test public void primitiveParametersAndLogicalUnhook() throws Throwable {
        Method target = BridgeTargets.class.getDeclaredMethod("mix", int.class, long.class, double.class, boolean.class);
        Unhook hook = HookBridge.hookMethod(target, new MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) { p.args[0] = 7; }
            @Override protected void afterHookedMethod(MethodHookParam p) { p.setResult((double) p.getResult() + 1); }
        });
        try {
            assertEquals(14.5, BridgeTargets.mix(1, 2L, 3.5, true), 0);
            assertEquals(7.5, (double) HookBridge.invokeOriginalMethod(target, null, 1, 2L, 3.5, true), 0);
        } finally { hook.unhook(); }
        assertFalse(HookBridge.isHooked(target));
        assertEquals(7.5, BridgeTargets.mix(1, 2L, 3.5, true), 0);
        try (Unhook replacement = HookBridge.hookMethod(target, MethodReplacement.returnConstant(42.0))) {
            assertEquals(42.0, BridgeTargets.mix(1, 2L, 3.5, true), 0);
        }
    }

    @Test public void instanceAndOriginalException() throws Throwable {
        Method target = BridgeTargets.class.getDeclaredMethod("message", String.class);
        BridgeTargets instance = new BridgeTargets("value");
        AtomicReference<Object> observedReceiver = new AtomicReference<>();
        Unhook hook = HookBridge.hookMethod(target, new MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                observedReceiver.set(p.thisObject);
                if (p.hasThrowable()) p.setResult("recovered");
            }
        });
        try {
            assertEquals("value:ok", instance.message("ok"));
            assertSame(instance, observedReceiver.get());
            assertEquals("recovered", instance.message(null));
            try {
                HookBridge.invokeOriginalMethod(target, instance, (Object) null);
                fail("Original exception missing");
            } catch (IllegalArgumentException expected) { assertEquals("null input", expected.getMessage()); }
        } finally { hook.unhook(); }
    }

    @Test public void constructorUsesExistingReceiver() throws Throwable {
        Constructor<BridgeTargets> target = BridgeTargets.class.getDeclaredConstructor(String.class);
        AtomicInteger calls = new AtomicInteger();
        AtomicReference<Object> observedReceiver = new AtomicReference<>();
        Unhook hook = HookBridge.hookMethod(target, new MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                observedReceiver.set(p.thisObject);
                p.args[0] = "changed";
                calls.incrementAndGet();
            }
        });
        try {
            BridgeTargets instance = new BridgeTargets("input");
            assertEquals("changed", instance.value);
            assertSame(instance, observedReceiver.get());
            assertEquals(1, calls.get());
            HookBridge.invokeOriginalMethod(target, instance, "original");
            assertEquals("original", instance.value);
            assertEquals(1, calls.get());
        } finally { hook.unhook(); }
    }
}

// Deliberately outside the bridge namespace: bridge internals must not be hooked.
