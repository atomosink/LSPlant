package io.github.atomosink.lsplant.bridge;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Member;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/** Process-local Java method hooks backed by this repository's LSPlant. */
public final class HookBridge {
    private static final ConcurrentHashMap<Member, HookRecord> RECORDS = new ConcurrentHashMap<>();
    private static final Object INSTALL_LOCK = new Object();
    private static final Method CALLBACK;

    static {
        try {
            CALLBACK = HookRecord.class.getDeclaredMethod("callback", Object[].class);
        } catch (NoSuchMethodException error) {
            throw new ExceptionInInitializerError(error);
        }
    }

    private HookBridge() {}

    /** Optional eager initialization. Otherwise the first native operation initializes it. */
    public static void initialize() { NativeBridge.initialize(); }

    /**
     * Explicitly sets broad hidden API exemptions for this process. Not enabled
     * automatically. Call early, before looking up restricted system members.
     * Returns false if the private interface is unavailable; true means the
     * setter completed (or API < 28), not that all hidden APIs were verified.
     * Exceptions from the runtime are propagated. No restore operation is provided.
     */
    public static boolean disableHiddenApiRestrictions() {
        initialize();
        synchronized (INSTALL_LOCK) {
            return NativeBridge.disableHiddenApiRestrictions();
        }
    }

    public static Unhook hookMethod(Member target, MethodHook callback) {
        checkTarget(target);
        Objects.requireNonNull(callback, "callback");
        initialize();
        synchronized (INSTALL_LOCK) {
            HookRecord record = RECORDS.get(target);
            if (record == null) {
                record = new HookRecord(target);
                // Publish the pending record before exposing a patched method entry.
                RECORDS.put(target, record);
                try {
                    Method backup = NativeBridge.hook(target, record, CALLBACK);
                    if (backup == null) throw new IllegalStateException("LSPlant failed to hook " + target);
                    record.complete(backup);
                } catch (RuntimeException | Error error) {
                    record.fail(error);
                    RECORDS.remove(target, record);
                    throw error;
                }
            }
            return new Unhook(target, record, record.add(callback));
        }
    }

    /** True only when this bridge has registered callbacks, not merely a native trampoline. */
    public static boolean isHooked(Member target) {
        checkTarget(target);
        HookRecord record = RECORDS.get(target);
        return record != null && record.hasCallbacks();
    }

    /**
     * Invokes the original without callbacks. Throws the original cause, not an
     * InvocationTargetException. For hooked constructors, receiver must be the
     * existing instance; this API never allocates an object.
     * Unhooked constructors are deliberately unsupported.
     */
    public static Object invokeOriginalMethod(Member target, Object receiver, Object... args) throws Throwable {
        checkTarget(target);
        Object[] actualArgs = args == null ? new Object[0] : args;
        HookRecord record = RECORDS.get(target);
        if (record != null) return record.invokeOriginal(receiver, actualArgs);
        if (target instanceof Constructor<?>) {
            throw new IllegalArgumentException("An unhooked constructor cannot be invoked on an existing instance");
        }
        Method method = (Method) target;
        method.setAccessible(true);
        try {
            return method.invoke(receiver, actualArgs);
        } catch (InvocationTargetException error) {
            throw error.getCause();
        }
    }

    /** Deoptimize a caller when its hooked callee has been inlined into it. */
    public static boolean deoptimizeMethod(Member target) {
        checkTarget(target);
        initialize();
        synchronized (INSTALL_LOCK) {
            return NativeBridge.deoptimize(target);
        }
    }

    /**
     * Exact lookup in the specified class, not its superclasses. Parameters are
     * Class objects followed by a MethodHook. String-based class lookup is not supported.
     */
    public static Unhook findAndHookMethod(Class<?> owner, String name, Object... parameterTypesAndCallback)
            throws NoSuchMethodException {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(parameterTypesAndCallback, "parameterTypesAndCallback");
        int length = parameterTypesAndCallback.length;
        if (length == 0 || !(parameterTypesAndCallback[length - 1] instanceof MethodHook)) {
            throw new IllegalArgumentException("Last argument must be a MethodHook");
        }
        Class<?>[] types = new Class<?>[length - 1];
        for (int i = 0; i < types.length; i++) {
            if (!(parameterTypesAndCallback[i] instanceof Class<?>)) {
                throw new IllegalArgumentException("Parameter type at " + i + " must be a Class");
            }
            types[i] = (Class<?>) parameterTypesAndCallback[i];
        }
        return hookMethod(owner.getDeclaredMethod(name, types),
                (MethodHook) parameterTypesAndCallback[length - 1]);
    }

    private static void checkTarget(Member target) {
        Objects.requireNonNull(target, "target");
        if (!(target instanceof Method) && !(target instanceof Constructor<?>)) {
            throw new IllegalArgumentException("Target must be a Method or Constructor");
        }
        if (Modifier.isAbstract(target.getModifiers())) {
            throw new IllegalArgumentException("Abstract methods cannot be hooked: " + target);
        }
        String name = target.getDeclaringClass().getName();
        if (name.startsWith("io.github.atomosink.lsplant.bridge.")) {
            throw new IllegalArgumentException("Hooking bridge internals is unsupported");
        }
    }
}
