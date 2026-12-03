package gg.hcfrevival.revival.obfuscator;

import it.unimi.dsi.fastutil.ints.Int2ByteMap;
import it.unimi.dsi.fastutil.ints.Int2ByteMaps;
import it.unimi.dsi.fastutil.ints.Int2ByteOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import java.util.Arrays;
import net.minecraft.server.level.ServerPlayer;
import org.jspecify.annotations.Nullable;

/**
 * One gated entity's pairing state. The per-viewer flags are owned by the entity's world thread; the published sorted
 * arrays are the only thing the entity tracker reads, on any thread.
 */
public final class GatedEntity {

    static final int THROWN_POTION = 0;
    static final int DROPPED_ITEM = 1;

    /** Flags of a viewer with no entry: not tested yet. */
    static final byte ABSENT = -1;
    static final byte PAIRED = 1;
    /** The viewer may see who threw it. */
    static final byte OWNER = 2;
    /** A paired item's last test found no line of sight. */
    static final byte FAILED = 4;
    /** A test was due but the budget had run out: tested on the next tick whatever the interval. */
    static final byte PENDING = 8;

    private static final int[] NONE = new int[0];

    final int kind;
    /** A thrown potion's thrower, when a player. */
    final @Nullable ServerPlayer thrower;
    final double rangeSq;
    final Int2ByteOpenHashMap viewers = new Int2ByteOpenHashMap();
    boolean dirty;

    private volatile boolean open;
    private volatile int[] owners = NONE;
    private volatile int[] paired = NONE;
    private int[] scratch = NONE;

    GatedEntity(final int kind, final @Nullable ServerPlayer thrower, final double rangeSq) {
        this.kind = kind;
        this.thrower = thrower;
        this.rangeSq = rangeSq;
        this.viewers.defaultReturnValue(ABSENT);
    }

    /** Whether the tracker may pair the viewer with this entity. Any thread. */
    public boolean pairs(final int viewerId) {
        if (this.open) {
            return true;
        }
        final int[] paired = this.paired;
        return paired.length != 0 && Arrays.binarySearch(paired, viewerId) >= 0;
    }

    /** Whether the viewer's spawn packet may name the thrower. Any thread. */
    boolean showsOwner(final int viewerId) {
        if (this.open) {
            return true;
        }
        final int[] owners = this.owners;
        return owners.length != 0 && Arrays.binarySearch(owners, viewerId) >= 0;
    }

    /** Records a viewer's new flags; a change to what is published marks it for {@link #publish}. */
    void set(final int viewerId, final byte before, final byte after) {
        if (before == after) {
            return;
        }
        this.viewers.put(viewerId, after);
        if (published(before) != published(after)) {
            this.dirty = true;
        }
    }

    /** Forgets a viewer. */
    void forget(final byte flags) {
        if (published(flags) != 0) {
            this.dirty = true;
        }
    }

    private static int published(final byte flags) {
        return flags == ABSENT ? 0 : flags & (PAIRED | OWNER);
    }

    /** Pairs everyone, as if ungated; a no-op when already so. */
    void open() {
        if (!this.viewers.isEmpty()) {
            this.viewers.clear();
        }
        this.dirty = false;
        if (!this.open) {
            this.open = true;
        }
    }

    /** Publishes the paired viewers and the viewers who see the owner, when they changed or the state was open. */
    void publish() {
        if (!this.dirty && !this.open) {
            return;
        }
        this.dirty = false;
        if (this.scratch.length < this.viewers.size()) {
            this.scratch = new int[Math.max(16, this.viewers.size() * 2)];
        }
        // Owners first: the tracker reads them only after it has seen a viewer in the paired array
        this.owners = this.collect(OWNER, this.owners);
        this.paired = this.collect(PAIRED, this.paired);
        if (this.open) {
            this.open = false;
        }
    }

    private int[] collect(final byte flag, final int[] current) {
        int n = 0;
        for (final ObjectIterator<Int2ByteMap.Entry> it = Int2ByteMaps.fastIterator(this.viewers); it.hasNext(); ) {
            final Int2ByteMap.Entry entry = it.next();
            if ((entry.getByteValue() & flag) != 0) {
                this.scratch[n++] = entry.getIntKey();
            }
        }
        Arrays.sort(this.scratch, 0, n);
        if (n == current.length && Arrays.equals(current, 0, n, this.scratch, 0, n)) {
            return current;
        }
        return n == 0 ? NONE : Arrays.copyOf(this.scratch, n);
    }
}
