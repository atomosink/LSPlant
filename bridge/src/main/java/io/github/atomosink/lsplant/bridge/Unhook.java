package io.github.atomosink.lsplant.bridge;

import java.lang.reflect.Member;

/** Removes one registration. Does not restore the native entry point. */
public final class Unhook implements AutoCloseable {
    private final Member target;
    private final HookRecord record;
    private final HookRecord.Registration registration;

    Unhook(Member target, HookRecord record, HookRecord.Registration registration) {
        this.target = target;
        this.record = record;
        this.registration = registration;
    }

    public Member getHookedMethod() { return target; }
    public MethodHook getCallback() { return registration.callback; }
    public void unhook() { record.remove(registration); }
    @Override public void close() { unhook(); }
}
