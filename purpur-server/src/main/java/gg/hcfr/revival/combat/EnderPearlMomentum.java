package gg.hcfr.revival.combat;

import gg.hcfr.revival.Revival;
import java.util.Set;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.phys.Vec3;

/**
 * Whether an ender pearl's owner keeps their velocity through the teleport ({@code legacy-combat.ender-pearl.keep-momentum}).
 * Minecraft 26.3 made the teleport reset it; before that the owner kept it. The world is the one the pearl lands in.
 */
public final class EnderPearlMomentum {

    // 26.2 ThrownEnderpearl.onHit: Relative.union(Relative.ROTATION, Relative.DELTA)
    static final Set<Relative> KEEP = Set.copyOf(Relative.union(Relative.ROTATION, Relative.DELTA));

    private EnderPearlMomentum() {
    }

    /**
     * Teleport flags for a pearl thrown by a player. The teleport's velocity is zero: with the DELTA flags it is added to
     * the player's own instead of replacing it. The flags go out in the teleport packet, so the client keeps its
     * velocity, and the server's motion for the player becomes the movement their client last reported
     * (PositionMoveRotation.of), which is what the pearl damage's velocity packet then carries instead of zero.
     */
    public static Set<Relative> relatives(final ServerLevel level) {
        return relatives(keeps(level));
    }

    static Set<Relative> relatives(final boolean keep) {
        return keep ? KEEP : Relative.ROTATION; // 26.4 ThrownEnderpearl.onHit: Relative.ROTATION
    }

    /** Teleport velocity for an owner that isn't a player: its own as 26.2 passed it, or 26.4's zero. */
    public static Vec3 velocity(final ServerLevel level, final Entity owner) {
        return keeps(level) ? owner.getDeltaMovement() : Vec3.ZERO;
    }

    private static boolean keeps(final ServerLevel level) {
        return Revival.settings().legacyCombat(level.getWorld().getName()).keepPearlMomentum();
    }
}
