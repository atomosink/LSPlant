package io.github.atomosink.lsplant.bridge;

import java.lang.reflect.Member;

/** Per-invocation state. Never shared between concurrent or recursive calls. */
public final class MethodHookParam {
    public final Member method;
    public final Object thisObject;
    public Object[] args;
    private Object result;
    private Throwable throwable;
    private boolean returnEarly;

    MethodHookParam(Member method, Object thisObject, Object[] args) {
        this.method = method;
        this.thisObject = thisObject;
        this.args = args;
    }

    public Object getResult() { return result; }
    public Throwable getThrowable() { return throwable; }
    public boolean hasThrowable() { return throwable != null; }

    /** In before, skips the original method and remaining before callbacks. */
    public void setResult(Object value) {
        result = value;
        throwable = null;
        returnEarly = true;
    }

    public void setThrowable(Throwable value) {
        if (value == null) throw new NullPointerException("throwable");
        throwable = value;
        result = null;
        returnEarly = true;
    }

    public Object getResultOrThrowable() throws Throwable {
        if (throwable != null) throw throwable;
        return result;
    }

    boolean returnsEarly() { return returnEarly; }

    void restore(Object value, Throwable error, boolean early) {
        result = value;
        throwable = error;
        returnEarly = early;
    }
}
