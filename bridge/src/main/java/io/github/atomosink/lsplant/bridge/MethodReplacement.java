package io.github.atomosink.lsplant.bridge;

/** A replacement's exception becomes the target invocation's exception. */
public abstract class MethodReplacement extends MethodHook {
    protected MethodReplacement() {}
    protected MethodReplacement(int priority) { super(priority); }

    protected abstract Object replaceHookedMethod(MethodHookParam param) throws Throwable;

    @Override
    protected final void beforeHookedMethod(MethodHookParam param) {
        try {
            param.setResult(replaceHookedMethod(param));
        } catch (Throwable error) {
            param.setThrowable(error);
        }
    }

    @Override
    protected final void afterHookedMethod(MethodHookParam param) {}

    public static MethodReplacement returnConstant(Object value) {
        return new MethodReplacement() {
            @Override protected Object replaceHookedMethod(MethodHookParam param) {
                return value;
            }
        };
    }
}
