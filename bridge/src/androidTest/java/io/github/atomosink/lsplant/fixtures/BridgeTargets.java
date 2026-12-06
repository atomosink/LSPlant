package io.github.atomosink.lsplant.fixtures;

public class BridgeTargets {
    public String value;
    public BridgeTargets(String value) { this.value = value; }
    public static double mix(int i, long l, double d, boolean b) {
        return i + l + d + (b ? 1 : 0);
    }
    public String message(String input) {
        if (input == null) throw new IllegalArgumentException("null input");
        return value + ":" + input;
    }
}
