package gg.hcfr.revival.perf.util;

/** JVM flags, read once when the class loads. Leaf's names with {@code revival.} in place of {@code Leaf.}. */
public final class LeafConstants {

    private LeafConstants() {
    }

    public static final boolean ENABLE_FMA = Boolean.getBoolean("revival.enable-fma");
}
