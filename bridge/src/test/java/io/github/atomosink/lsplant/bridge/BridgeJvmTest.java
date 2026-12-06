package io.github.atomosink.lsplant.bridge;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Dependency-free JVM tests: no Gradle, JNI loading, or LSPlant build. */
public final class BridgeJvmTest {
    public static int staticTarget(int value) { return value; }
    public String instanceTarget(String value) { return value; }

    private static Method staticMethod() throws Exception {
        return BridgeJvmTest.class.getDeclaredMethod("staticTarget", int.class);
    }

    private static void equal(Object expected, Object actual) {
        if (!java.util.Objects.equals(expected, actual)) {
            throw new AssertionError("Expected " + expected + ", got " + actual);
        }
    }

    private static HookRecord record(HookRecord.OriginalCall original) throws Exception {
        HookRecord record = new HookRecord(staticMethod());
        record.complete(original);
        return record;
    }

    private static void orderAndMutation() throws Throwable {
        List<String> events = new ArrayList<>();
        HookRecord record = record((receiver, args) -> {
            equal(null, receiver);
            events.add("original");
            return (int) args[0] * 2;
        });
        record.add(new MethodHook(10) {
            @Override protected void beforeHookedMethod(MethodHookParam p) { events.add("low-before"); }
            @Override protected void afterHookedMethod(MethodHookParam p) { events.add("low-after"); }
        });
        record.add(new MethodHook(100) {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                events.add("high-before");
                p.args[0] = 3;
                equal(staticMethodUnchecked(), p.method);
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                events.add("high-after");
                p.setResult((int) p.getResult() + 1);
            }
        });
        equal(7, record.callback(new Object[]{1}));
        equal(Arrays.asList("high-before", "low-before", "original", "low-after", "high-after"), events);
    }

    private static Method staticMethodUnchecked() {
        try { return staticMethod(); } catch (Exception e) { throw new AssertionError(e); }
    }

    private static void earlyReturnAndReplacement() throws Throwable {
        AtomicInteger originalCalls = new AtomicInteger();
        List<String> events = new ArrayList<>();
        HookRecord record = record((receiver, args) -> { originalCalls.incrementAndGet(); return 0; });
        record.add(new MethodHook(100) {
            @Override protected void beforeHookedMethod(MethodHookParam p) { events.add("before"); p.setResult(9); }
            @Override protected void afterHookedMethod(MethodHookParam p) { events.add("after"); }
        });
        record.add(new MethodHook(0) {
            @Override protected void beforeHookedMethod(MethodHookParam p) { throw new AssertionError("must not enter"); }
            @Override protected void afterHookedMethod(MethodHookParam p) { events.add("unexpected-after"); }
        });
        equal(9, record.callback(new Object[]{0}));
        equal(0, originalCalls.get());
        equal(Arrays.asList("before", "after"), events);

        IllegalStateException sentinel = new IllegalStateException("replacement");
        HookRecord replacement = record((receiver, args) -> 0);
        replacement.add(new MethodReplacement() {
            @Override protected Object replaceHookedMethod(MethodHookParam p) { throw sentinel; }
        });
        try { replacement.callback(new Object[]{0}); throw new AssertionError("exception missing"); }
        catch (IllegalStateException expected) { equal(sentinel, expected); }
    }

    private static void exceptionsAndReflection() throws Throwable {
        IllegalArgumentException sentinel = new IllegalArgumentException("original");
        HookRecord record = record((receiver, args) -> { throw sentinel; });
        record.add(new MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                equal(sentinel, p.getThrowable());
                p.setResult(4);
            }
        });
        equal(4, record.callback(new Object[]{0}));

        HookRecord reflected = new HookRecord(staticMethod());
        reflected.complete(staticMethod());
        equal(8, reflected.invokeOriginal(null, new Object[]{8}));

        Method instanceMethod = BridgeJvmTest.class.getDeclaredMethod("instanceTarget", String.class);
        HookRecord instance = new HookRecord(instanceMethod);
        BridgeJvmTest receiver = new BridgeJvmTest();
        instance.complete(instanceMethod);
        instance.add(new MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                equal(receiver, p.thisObject);
                equal(1, p.args.length);
                p.args[0] = "changed";
            }
        });
        equal("changed", instance.callback(new Object[]{receiver, "input"}));
        instance.add(MethodReplacement.returnConstant(42));
        try { instance.callback(new Object[]{receiver, "input"}); throw new AssertionError("type check missing"); }
        catch (ClassCastException expected) { /* reference return types are checked */ }
    }

    private static void snapshotAndDuplicateRemoval() throws Throwable {
        AtomicInteger calls = new AtomicInteger();
        HookRecord record = record((receiver, args) -> 1);
        MethodHook shared = new MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) { calls.incrementAndGet(); }
        };
        HookRecord.Registration first = record.add(shared);
        record.add(shared);
        record.remove(first);
        record.remove(first);
        equal(1, record.callback(new Object[]{0}));
        equal(1, calls.get());

        List<String> events = new ArrayList<>();
        HookRecord snapshot = record((receiver, args) -> 1);
        HookRecord.Registration[] second = new HookRecord.Registration[1];
        snapshot.add(new MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) { snapshot.remove(second[0]); }
        });
        second[0] = snapshot.add(new MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) { events.add("before"); }
            @Override protected void afterHookedMethod(MethodHookParam p) { events.add("after"); }
        });
        snapshot.callback(new Object[]{0});
        snapshot.callback(new Object[]{0});
        equal(Arrays.asList("before", "after"), events);
    }

    private static void recursionAndConcurrency() throws Throwable {
        HookRecord[] recursive = new HookRecord[1];
        recursive[0] = record((receiver, args) -> {
            int n = (int) args[0];
            return n == 0 ? 0 : 1 + (int) recursive[0].callback(new Object[]{n - 1});
        });
        recursive[0].add(new MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) { equal(p.args[0], p.getResult()); }
        });
        equal(5, recursive[0].callback(new Object[]{5}));

        ExecutorService executor = Executors.newFixedThreadPool(4);
        try {
            HookRecord concurrent = record((receiver, args) -> args[0]);
            concurrent.add(new MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) { equal(p.args[0], p.getResult()); }
            });
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < 100; i++) {
                final int value = i;
                results.add(executor.submit(() -> {
                    try { return (Integer) concurrent.callback(new Object[]{value}); }
                    catch (Throwable error) { throw new AssertionError(error); }
                }));
            }
            for (int i = 0; i < results.size(); i++) equal(i, results.get(i).get(5, TimeUnit.SECONDS));

            HookRecord pending = new HookRecord(staticMethod());
            CountDownLatch started = new CountDownLatch(1);
            Future<Object> waiting = executor.submit(() -> {
                started.countDown();
                try { return pending.callback(new Object[]{6}); }
                catch (Throwable error) { throw new AssertionError(error); }
            });
            if (!started.await(5, TimeUnit.SECONDS)) throw new AssertionError("worker not started");
            pending.complete((receiver, args) -> args[0]);
            equal(6, waiting.get(5, TimeUnit.SECONDS));
        } finally {
            executor.shutdownNow();
        }

        HookRecord pending = new HookRecord(staticMethod());
        try { pending.callback(new Object[]{0}); throw new AssertionError("reentry must fail instead of deadlock"); }
        catch (IllegalStateException expected) { /* installing-thread guard */ }
        IllegalStateException failure = new IllegalStateException("installation");
        pending.fail(failure);
        try { pending.callback(new Object[]{0}); throw new AssertionError("failure must propagate"); }
        catch (IllegalStateException expected) { equal(failure, expected.getCause()); }
    }

    private static void callbackFailureAndEmptyChain() throws Throwable {
        HookRecord record = record((receiver, args) -> 12);
        HookRecord.Registration registration = record.add(new MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                p.setResult(99);
                throw new IllegalStateException("expected before failure");
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                p.setThrowable(new IllegalArgumentException("must be restored"));
                throw new IllegalStateException("expected after failure");
            }
        });
        equal(12, record.callback(new Object[]{0}));
        record.remove(registration);
        equal(false, record.hasCallbacks());
        equal(12, record.callback(new Object[]{0}));

        HookRecord[] selfRemoving = new HookRecord[1];
        Unhook[] handle = new Unhook[1];
        selfRemoving[0] = record((receiver, args) -> 3);
        AtomicInteger after = new AtomicInteger();
        MethodHook callback = new MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) { handle[0].unhook(); }
            @Override protected void afterHookedMethod(MethodHookParam p) { after.incrementAndGet(); }
        };
        handle[0] = new Unhook(staticMethod(), selfRemoving[0], selfRemoving[0].add(callback));
        equal(3, selfRemoving[0].callback(new Object[]{0}));
        equal(3, selfRemoving[0].callback(new Object[]{0}));
        equal(1, after.get());
    }

    public static void main(String[] args) throws Throwable {
        orderAndMutation();
        earlyReturnAndReplacement();
        exceptionsAndReflection();
        snapshotAndDuplicateRemoval();
        recursionAndConcurrency();
        callbackFailureAndEmptyChain();
        System.out.println("PASS: 6 JVM test groups (dispatch only; no ART/JNI execution)");
    }
}
