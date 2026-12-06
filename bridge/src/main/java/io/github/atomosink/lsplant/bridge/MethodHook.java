package io.github.atomosink.lsplant.bridge;

/** Higher priorities run first in before and last in after. Ties use registration order. */
public abstract class MethodHook {
    public static final int PRIORITY_DEFAULT = 50;
    private final int priority;

    protected MethodHook() { this(PRIORITY_DEFAULT); }
    protected MethodHook(int priority) { this.priority = priority; }
    public final int getPriority() { return priority; }

    protected void beforeHookedMethod(MethodHookParam param) throws Throwable {}
    protected void afterHookedMethod(MethodHookParam param) throws Throwable {}
}
