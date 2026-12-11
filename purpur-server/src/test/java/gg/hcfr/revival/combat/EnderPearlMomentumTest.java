package gg.hcfr.revival.combat;

import static org.junit.jupiter.api.Assertions.assertEquals;

import gg.hcfr.revival.RevivalTest;
import java.util.Set;
import net.minecraft.world.entity.Relative;
import org.junit.jupiter.api.Test;

@RevivalTest
class EnderPearlMomentumTest {

    @Test
    void keepingMomentumSendsTheVelocityAsRelative() {
        // 26.2 ThrownEnderpearl.onHit: new TeleportTransition(level, teleportPos, Vec3.ZERO, 0.0F, 0.0F, Relative.union(Relative.ROTATION, Relative.DELTA), ...)
        assertEquals(Set.of(Relative.Y_ROT, Relative.X_ROT, Relative.DELTA_X, Relative.DELTA_Y, Relative.DELTA_Z, Relative.ROTATE_DELTA), EnderPearlMomentum.relatives(true));
    }

    @Test
    void offIsVanilla() {
        // 26.4 ThrownEnderpearl.onHit: new TeleportTransition(level, teleportPos, Vec3.ZERO, 0.0F, 0.0F, Relative.ROTATION, ...)
        assertEquals(Set.of(Relative.Y_ROT, Relative.X_ROT), EnderPearlMomentum.relatives(false));
    }
}
