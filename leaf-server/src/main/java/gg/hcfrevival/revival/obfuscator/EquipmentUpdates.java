package gg.hcfrevival.revival.obfuscator;

import gg.hcfrevival.revival.Revival;
import gg.hcfrevival.revival.config.EquipmentSettings;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import io.papermc.paper.configuration.GlobalConfiguration;
import io.papermc.paper.util.sanitizer.ItemObfuscationSession;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

/**
 * Leaves out a player's equipment update when other players would receive exactly the bytes they already have.
 * <p>
 * With Paper's item obfuscation on, durability and (usually) stack count are stripped from equipment sent to other
 * players, but the update itself was still sent on every change, so its timing told a client what the bytes hid.
 * The server's own copy of the equipment is unaffected; only the redundant broadcast is dropped.
 */
public final class EquipmentUpdates {

    private static final ThreadLocal<Scratch> SCRATCH = ThreadLocal.withInitial(Scratch::new);

    private EquipmentUpdates() {
    }

    /**
     * Whether the change from {@code previous} to {@code current} in one of the entity's equipment slots is invisible
     * to other players, so it needn't be broadcast. Entity tick thread.
     */
    public static boolean sameToOthers(final LivingEntity entity, final ItemStack previous, final ItemStack current) {
        return entity instanceof ServerPlayer && skips(Revival.settings().equipment(),
            GlobalConfiguration.get().anticheat.obfuscation.items.binding.level, entity.registryAccess(), previous, current);
    }

    static boolean skips(final EquipmentSettings settings, final ItemObfuscationSession.ObfuscationLevel level, final RegistryAccess registries,
                         final ItemStack previous, final ItemStack current) {
        if (!settings.skipIdenticalObfuscatedUpdates() || level != ItemObfuscationSession.ObfuscationLevel.ALL
            || previous.isEmpty() || current.isEmpty() || previous.getItem() != current.getItem()) {
            return false; // a different item, the common hotbar swap, never pays for encoding
        }
        return sameBytes(registries, previous, current);
    }

    /** Whether both stacks encode to the same bytes as ClientboundSetEquipmentPacket writes them with full obfuscation. */
    static boolean sameBytes(final RegistryAccess registries, final ItemStack previous, final ItemStack current) {
        final Scratch scratch = SCRATCH.get();
        final RegistryFriendlyByteBuf a = scratch.a(registries);
        final RegistryFriendlyByteBuf b = scratch.b;
        final ItemObfuscationSession session = ItemObfuscationSession.currentSession();
        final ItemObfuscationSession.ObfuscationContext outer = session.context();
        ItemObfuscationSession.start(ItemObfuscationSession.ObfuscationLevel.ALL);
        try {
            ItemStack.OPTIONAL_STREAM_CODEC.encode(a, previous);
            ItemStack.OPTIONAL_STREAM_CODEC.encode(b, current);
            return ByteBufUtil.equals(a, b);
        } catch (final RuntimeException unencodable) {
            return false; // let the packet go out as it always did
        } finally {
            session.switchContext(outer);
            a.clear();
            b.clear();
        }
    }

    /** Two reusable heap buffers per thread, rewrapped only when the registries change. */
    private static final class Scratch {

        private final ByteBuf rawA = Unpooled.buffer(256);
        private final ByteBuf rawB = Unpooled.buffer(256);
        private RegistryAccess registries;
        private RegistryFriendlyByteBuf a;
        RegistryFriendlyByteBuf b;

        RegistryFriendlyByteBuf a(final RegistryAccess registries) {
            if (registries != this.registries) {
                this.registries = registries;
                this.a = new RegistryFriendlyByteBuf(this.rawA, registries);
                this.b = new RegistryFriendlyByteBuf(this.rawB, registries);
            }
            return this.a;
        }
    }
}
