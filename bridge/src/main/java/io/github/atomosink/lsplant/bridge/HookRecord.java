package io.github.atomosink.lsplant.bridge;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Member;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;

/** Public only because generated DEX must be able to invoke callback. Not a user API. */
public final class HookRecord {
    interface OriginalCall {
        Object invoke(Object receiver, Object[] args) throws Throwable;
    }

    static final class Registration {
        final MethodHook callback;
        Registration(MethodHook callback) { this.callback = callback; }
    }

    private final Member target;
    private final boolean isStatic;
    private final Class<?> returnType;
    private final Thread installer;
    private final CountDownLatch ready = new CountDownLatch(1);
    private volatile OriginalCall original;
    private volatile Throwable installationFailure;
    private volatile Registration[] callbacks = new Registration[0];

    HookRecord(Member target) {
        this.target = target;
        isStatic = target instanceof Method && Modifier.isStatic(target.getModifiers());
        returnType = target instanceof Method ? ((Method) target).getReturnType() : void.class;
        installer = Thread.currentThread();
    }

    void complete(Method backup) {
        complete((receiver, args) -> {
            try {
                return backup.invoke(receiver, args);
            } catch (InvocationTargetException error) {
                throw error.getCause();
            }
        });
    }

    void complete(OriginalCall call) {
        original = call;
        ready.countDown();
    }

    void fail(Throwable error) {
        installationFailure = error;
        ready.countDown();
    }

    private OriginalCall awaitOriginal() {
        if (ready.getCount() != 0 && Thread.currentThread() == installer) {
            throw new IllegalStateException("Target reentered on the installing thread before backup publication: " + target);
        }
        boolean interrupted = false;
        try {
            while (true) {
                try {
                    ready.await();
                    break;
                } catch (InterruptedException ignored) {
                    interrupted = true;
                }
            }
        } finally {
            if (interrupted) Thread.currentThread().interrupt();
        }
        if (installationFailure != null) {
            throw new IllegalStateException("Hook installation failed: " + target, installationFailure);
        }
        return original;
    }

    synchronized Registration add(MethodHook callback) {
        // Stable sort preserves registration order for equal priorities.
        Registration registration = new Registration(callback);
        Registration[] updated = Arrays.copyOf(callbacks, callbacks.length + 1);
        updated[updated.length - 1] = registration;
        Arrays.sort(updated, (a, b) -> Integer.compare(b.callback.getPriority(), a.callback.getPriority()));
        callbacks = updated;
        return registration;
    }

    synchronized void remove(Registration registration) {
        Registration[] old = callbacks;
        for (int i = 0; i < old.length; i++) {
            if (old[i] == registration) {
                Registration[] updated = new Registration[old.length - 1];
                System.arraycopy(old, 0, updated, 0, i);
                System.arraycopy(old, i + 1, updated, i, old.length - i - 1);
                callbacks = updated;
                return;
            }
        }
    }

    boolean hasCallbacks() { return callbacks.length != 0; }

    Object invokeOriginal(Object receiver, Object[] args) throws Throwable {
        return awaitOriginal().invoke(receiver, args);
    }

    /** Required LSPlant callback signature. Instance methods include this at args[0]. */
    public Object callback(Object[] rawArgs) throws Throwable {
        OriginalCall call = awaitOriginal();
        Object receiver = isStatic ? null : rawArgs[0];
        Object[] args = isStatic ? rawArgs : Arrays.copyOfRange(rawArgs, 1, rawArgs.length);
        Registration[] snapshot = callbacks;
        if (snapshot.length == 0) return checkedResult(call.invoke(receiver, args));

        MethodHookParam param = new MethodHookParam(target, receiver, args);
        int entered = 0;
        for (Registration registration : snapshot) {
            Object previousResult = param.getResult();
            Throwable previousError = param.getThrowable();
            boolean previousEarly = param.returnsEarly();
            entered++;
            try {
                registration.callback.beforeHookedMethod(param);
            } catch (Throwable error) {
                reportCallbackFailure(error);
                param.restore(previousResult, previousError, previousEarly);
            }
            if (param.returnsEarly()) break;
        }
        if (!param.returnsEarly()) {
            try {
                param.setResult(call.invoke(param.thisObject, param.args));
            } catch (Throwable error) {
                param.setThrowable(error);
            }
        }
        for (int i = entered - 1; i >= 0; i--) {
            Object previousResult = param.getResult();
            Throwable previousError = param.getThrowable();
            boolean previousEarly = param.returnsEarly();
            try {
                snapshot[i].callback.afterHookedMethod(param);
            } catch (Throwable error) {
                reportCallbackFailure(error);
                param.restore(previousResult, previousError, previousEarly);
            }
        }
        return checkedResult(param.getResultOrThrowable());
    }

    private Object checkedResult(Object result) {
        if (returnType == void.class) return null;
        // Primitive result validation/unboxing is performed by LSPlant's generated DEX.
        return returnType.isPrimitive() ? result : returnType.cast(result);
    }

    private static void reportCallbackFailure(Throwable error) {
        System.err.println("LSPlant bridge: callback threw; restoring result/exception state");
        error.printStackTrace(System.err);
    }
}
