package gg.hcfr.revival.combat;

import gg.hcfr.revival.Revival;
import gg.hcfr.revival.config.DamageWindowSettings;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;

/**
 * Separate damage windows for melee, projectile, mob and other damage (patch 1010), so a sword combo no longer
 * swallows fire ticks, poison, arrows or mob hits, and those don't swallow sword hits.
 * <p>
 * Melee keeps the entity's real {@code damageCooldownTime} (26.4's name for the damage window; {@code Entity}'s
 * {@code invulnerableTime} is a different timer), {@code lastHurt} and {@code invulnerableDuration}, so the
 * Bukkit no-damage-ticks API and plugins that edit it between hits keep working. Every other channel has its own
 * slot (lastHurt and the server tick its window ends), which {@link #enter} swaps into those fields for the length of
 * {@code LivingEntity.hurtServer} and {@link #exit} swaps back, so the vanilla window rule, Paper's invulnerability
 * reduction and the damage event run unchanged against the channel's own window.
 */
public final class DamageWindows {

    public static final int MELEE = 0;
    public static final int PROJECTILE = 1;
    public static final int MOB = 2;
    public static final int OTHER = 3;

    /** Returned by {@link #enter} when the fields already hold the right window. */
    public static final int NONE = -1;

    private final float[] lastHurt = new float[4];
    private final long[] expiry = new long[4];
    private final int[] duration = new int[4];
    private int active = MELEE;
    private long now;

    /** {@code LivingEntity.aiStep} zeroes motion under this. */
    static final double SETTLED = 0.003;
    /** The slowest a push fades: one tick of air friction. */
    static final double PUSH_FADE = 0.91;

    private double unsentPush;
    private long unsentPushTick;

    /**
     * An overflow hit pushed this player without sending it, as 1.7.10 did ({@link LegacyKnockback#targetMovement}).
     * The push waits in the server's motion for them, and the next fire or poison tick that sends that motion would
     * deliver it: a tick that knocks. Until the push has faded, {@code environment-velocity: legacy} keeps those
     * ticks silent.
     */
    static void unsentPush(final ServerPlayer victim, final double horizontalSpeed) {
        if (horizontalSpeed <= SETTLED || !enabled(victim)) {
            return;
        }
        final DamageWindows windows = victim.revivalDamageWindows != null ? victim.revivalDamageWindows : (victim.revivalDamageWindows = new DamageWindows());
        windows.push(horizontalSpeed, net.minecraft.server.MinecraftServer.currentTick);
    }

    void push(final double horizontalSpeed, final long tick) {
        this.unsentPush = this.pushLeft(tick) + horizontalSpeed;
        this.unsentPushTick = tick;
    }

    // The most that can be left of the unsent pushes
    private double pushLeft(final long tick) {
        return this.unsentPush * Math.pow(PUSH_FADE, tick - this.unsentPushTick);
    }

    /** Swaps the window for this damage into the victim's fields; returns the channel {@link #exit} restores, or {@link #NONE}. */
    public static int enter(final LivingEntity victim, final DamageSource source) {
        final DamageWindowSettings settings = Revival.settings().legacyCombat(victim.level().getWorld().getName()).damageWindows();
        if (!settings.enabled()) {
            return NONE;
        }
        final int channel = channel(source, settings);
        final DamageWindows windows = victim.revivalDamageWindows;
        final int current = windows == null ? MELEE : windows.active;
        if (channel == current) {
            return NONE;
        }
        final DamageWindows slots = windows != null ? windows : (victim.revivalDamageWindows = new DamageWindows());
        slots.switchTo(victim, channel, slots.duration(victim, channel, settings), net.minecraft.server.MinecraftServer.currentTick);
        return current;
    }

    /** Puts back the window {@link #enter} swapped out. */
    public static void exit(final LivingEntity victim, final int previous) {
        if (previous != NONE) {
            final DamageWindows windows = victim.revivalDamageWindows;
            windows.switchTo(victim, previous, windows.duration[previous], windows.now);
        }
    }

    /** Whether this entity's damage windows are split; vanilla's "could this be hurt" shortcuts only see the melee window then. */
    public static boolean enabled(final LivingEntity entity) {
        return Revival.settings().legacyCombat(entity.level().getWorld().getName()).damageWindows().enabled();
    }

    /**
     * Whether a hit that landed marks the victim hurt, which sends a player their server-side motion as a velocity
     * packet. 1.7.10 and 26.x send it for every fresh hit, but one shared window swallowed fire, poison and fall
     * damage for half a window after each hit, so it never reached a player in the middle of a knock. With split
     * windows that damage lands, and the server's motion for a player doesn't hold the knock they are flying on, so
     * the packet would replace it. It can also hold an overflow hit's push that was never sent, which the packet would
     * deliver as a second knock. Only damage with no attacker is held back; every other hit carries its own knock.
     */
    public static boolean sendsVelocity(final LivingEntity victim, final DamageSource source) {
        final DamageWindows windows = victim.revivalDamageWindows;
        if (windows == null || !(victim instanceof Player) || source.getEntity() != null || source.getDirectEntity() != null) {
            return true;
        }
        final DamageWindowSettings settings = Revival.settings().legacyCombat(victim.level().getWorld().getName()).damageWindows();
        return !settings.enabled() || windows.sendsVelocity(settings.environmentVelocity(), victim.getDeltaMovement().horizontalDistance());
    }

    boolean sendsVelocity(final DamageWindowSettings.EnvironmentVelocity mode, final double horizontalSpeed) {
        return switch (mode) {
            case ALWAYS -> true;
            case NEVER -> false;
            case LEGACY -> !this.heldElsewhere() && !this.holdsUnsentPush(horizontalSpeed);
        };
    }

    // Whether the server's motion for the player can still hold an unsent push: it still moves sideways, and the push,
    // fading at its slowest, hasn't run out. A player's own movement is not in that motion, only pushes and jumps are
    private boolean holdsUnsentPush(final double horizontalSpeed) {
        if (this.unsentPush != 0.0 && (horizontalSpeed <= SETTLED || this.pushLeft(this.now) <= SETTLED)) {
            this.unsentPush = 0.0;
        }
        return this.unsentPush != 0.0;
    }

    // Whether another channel's window is in its first half, where 1.7.10's single window dropped lesser damage
    private boolean heldElsewhere() {
        for (int channel = 0; channel < this.expiry.length; channel++) {
            if (channel != this.active && this.expiry[channel] - this.now > this.duration[channel] / 2.0F) {
                return true;
            }
        }
        return false;
    }

    /** The window this damage uses. */
    static int channel(final DamageSource source, final DamageWindowSettings settings) {
        final Entity direct = source.getDirectEntity();
        final Entity causing = source.getEntity();
        if (source.is(DamageTypes.PLAYER_ATTACK) && causing instanceof Player) {
            return MELEE;
        }
        if (direct instanceof Projectile && settings.meleeProjectiles().contains(BuiltInRegistries.ENTITY_TYPE.getKey(direct.getType()))) {
            return MELEE;
        }
        if (source.is(DamageTypeTags.IS_EXPLOSION) || source.is(DamageTypes.MAGIC) || source.is(DamageTypes.INDIRECT_MAGIC)) {
            return OTHER; // splash harming, evoker fangs, fireball and wither skull blasts
        }
        if (direct instanceof Projectile) {
            return PROJECTILE;
        }
        if (causing instanceof LivingEntity && !(causing instanceof Player) && direct == causing && !source.is(DamageTypes.THORNS)) {
            return MOB;
        }
        return OTHER;
    }

    // The window length to load: the channel's configured ticks, else the entity's own (melee) length
    private int duration(final LivingEntity victim, final int channel, final DamageWindowSettings settings) {
        final int melee = this.active == MELEE ? victim.invulnerableDuration : this.duration[MELEE];
        final int ticks = switch (channel) {
            case PROJECTILE -> settings.projectileTicks();
            case MOB -> settings.mobTicks();
            case OTHER -> settings.otherTicks();
            default -> DamageWindowSettings.INHERIT;
        };
        return ticks == DamageWindowSettings.INHERIT ? melee : ticks;
    }

    /** Saves the victim's fields into the active channel's slot and loads channel {@code to}'s. */
    void switchTo(final LivingEntity victim, final int to, final int duration, final long now) {
        final int from = this.active;
        this.lastHurt[from] = victim.lastHurt;
        this.expiry[from] = now + victim.damageCooldownTime;
        this.duration[from] = victim.invulnerableDuration;
        victim.lastHurt = this.lastHurt[to];
        victim.damageCooldownTime = (int) Math.max(0L, this.expiry[to] - now);
        victim.invulnerableDuration = duration;
        this.active = to;
        this.now = now;
    }
}
