package gg.hcfr.revival.perf.util;

/** JVM flags, read once when the class loads. Leaf's names with {@code revival.} in place of {@code Leaf.}. */
public final class LeafConstants {

    private LeafConstants() {
    }

    public static final boolean ENABLE_FMA = Boolean.getBoolean("revival.enable-fma");
    /** Minecraft's own profiler ({@code /debug}, {@code /perf}) costs a little on every tick section even when idle. */
    public static final boolean DISABLE_VANILLA_PROFILER = Boolean.getBoolean("revival.disable-vanilla-profiler");
    /** The debug subscriptions of 26.x clients (F3 overlays for operators); off saves their per-tick bookkeeping. */
    public static final boolean DISABLE_VANILLA_DEBUG_FEATURE = Boolean.getBoolean("revival.disable-vanilla-debug-feature");
    public static final String DISABLE_VANILLA_PROFILER_DOCS_URL = "https://github.com/hcfrevival/RevivalPaper#performance";
}
