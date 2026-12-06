package io.github.atomosink.lsplant.bridge;

import java.lang.reflect.Member;
import java.lang.reflect.Method;

final class NativeBridge {
    static { System.loadLibrary("lsplant_bridge"); }
    private NativeBridge() {}
    static void initialize() {} // Class initialization performs native initialization once.
    static native Method hook(Member target, HookRecord owner, Method callback);
    static native boolean deoptimize(Member target);
    static native boolean disableHiddenApiRestrictions();
}
