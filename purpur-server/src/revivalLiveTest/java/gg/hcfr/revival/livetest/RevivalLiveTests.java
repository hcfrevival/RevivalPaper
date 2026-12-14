package gg.hcfr.revival.livetest;

import com.mojang.authlib.GameProfile;
import gg.hcfr.revival.api.Nameplate;
import gg.hcfr.revival.api.NameplateStyle;
import gg.hcfr.revival.api.RevivalNameplates;
import gg.hcfr.revival.api.event.RevivalKnockbackEvent;
import gg.hcfr.revival.combat.LegacyHitRegistration;
import gg.hcfr.revival.nameplate.NameMask;
import gg.hcfr.revival.nameplate.Nameplates;
import io.netty.buffer.Unpooled;
import io.papermc.paper.event.entity.EntityKnockbackEvent;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundLevelEventPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundTakeItemEntityPacket;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EntityEvent;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownSplashPotion;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.component.Consumable;
import net.minecraft.world.level.block.LevelEvent;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundCustomChatCompletionsPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket;
import net.minecraft.world.entity.Display.TextDisplay;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundAttackPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import gg.hcfr.revival.obfuscator.LineOfSight;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.entity.projectile.throwableitemprojectile.IceBall;
import net.minecraft.world.entity.projectile.throwableitemprojectile.Snowball;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.PlayerTeam;
import java.io.File;
import org.bukkit.Location;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerVelocityEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Live-server tests for RevivalPaper's combat layer, player obfuscator, equipment updates and perception gate. Two fake players on recording connections fight through the
 * server's real packet handlers (attack, sprint, use item), on real ticks, with the real event pipeline.
 * <p>
 * Nonce-gated: it only runs when {@code scripts/revival/live-tests.py} starts the server with
 * {@code -Drevival.livetest.nonce=<nonce>} in offline mode, and every result line carries that nonce, so a stray copy
 * on a real server does nothing and an old log can't pass a new run.
 */
public final class RevivalLiveTests extends JavaPlugin implements Listener {

    static final String NONCE_PROPERTY = "revival.livetest.nonce";
    /** {@code perf} runs the performance smoke test instead of the combat scenarios; {@code nameplates} runs only the nameplate and name mask ones. */
    static final String SUITE_PROPERTY = "revival.livetest.suite";
    /** Whether the run's revival.yml has every performance switch on; the smoke test checks the server agrees. */
    static final String PERF_ON_PROPERTY = "revival.livetest.perf-on";
    private static final double EPSILON = 1.0E-3;

    private final Deque<Step> steps = new ArrayDeque<>();
    private String nonce = "";
    private MinecraftServer server;
    private ServerLevel level;
    private Location spawn;
    private ServerPlayer attacker;
    private ServerPlayer victim;
    private RecordingConnection attackerConnection;
    private RecordingConnection victimConnection;
    private ServerPlayer bystander;
    private RecordingConnection bystanderConnection;
    private int checks;
    /** With -Drevival.livetest.keep-going=true a failed check is counted and the run goes on, to measure a port in progress. */
    private static final boolean KEEP_GOING = Boolean.getBoolean("revival.livetest.keep-going");
    private int misses;

    private int knockbacks;
    private int velocityEvents;
    private int revivalKnocks;
    private boolean cancelNextDamage;
    private float healthBefore;
    private int ticksUntilFresh;

    private record Step(int delay, String name, Runnable action) {
    }

    @Override
    public void onEnable() {
        final String property = System.getProperty(NONCE_PROPERTY);
        if (property == null || property.isBlank() || this.getServer().getOnlineMode()) {
            this.getLogger().warning("RevivalLiveTests only runs when started by scripts/revival/live-tests.py; doing nothing");
            return;
        }
        this.nonce = property;
        this.getServer().getPluginManager().registerEvents(this, this);
        this.getServer().getScheduler().runTask(this, this::start);
    }

    // Events -------------------------------------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDamage(final EntityDamageByEntityEvent event) {
        if (this.cancelNextDamage && event.getEntity().getUniqueId().equals(this.victim.getUUID())) {
            this.cancelNextDamage = false;
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onKnockback(final EntityKnockbackEvent event) {
        if (this.victim != null && event.getEntity().getUniqueId().equals(this.victim.getUUID())) {
            this.knockbacks++;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onVelocity(final PlayerVelocityEvent event) {
        if (this.victim != null && event.getPlayer().getUniqueId().equals(this.victim.getUUID())) {
            this.velocityEvents++;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRevivalKnock(final RevivalKnockbackEvent event) {
        this.revivalKnocks++;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCreatureSpawn(final org.bukkit.event.entity.CreatureSpawnEvent event) {
        if (event.getSpawnReason() == org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason.NATURAL) {
            this.naturalSpawns++;
        }
    }

    @EventHandler
    public void onShootBow(final org.bukkit.event.entity.EntityShootBowEvent event) {
        event.setCancelled(this.cancelShots);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onLaunch(final ProjectileLaunchEvent event) {
        if (this.gatedPotion != null && event.getEntity().getEntityId() == this.gatedPotion.getId()) {
            this.launchShooter = event.getEntity().getShooter();
        }
        if (this.attacker != null && event.getEntity().getShooter() instanceof org.bukkit.entity.Player shooter && shooter.getUniqueId().equals(this.attacker.getUUID())) {
            this.thrown = event.getEntity();
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onSplash(final PotionSplashEvent event) {
        if (this.gatedPotion != null && event.getEntity().getEntityId() == this.gatedPotion.getId()) {
            this.splashShooter = event.getEntity().getShooter();
        }
    }

    // Scenarios ----------------------------------------------------------------------------------------------------

    private void start() {
        try {
            this.server = ((CraftServer) this.getServer()).getServer();
            this.level = ((CraftWorld) this.getServer().getWorlds().getFirst()).getHandle();
            this.spawn = this.level.getWorld().getSpawnLocation();
            if ("perf".equals(System.getProperty(SUITE_PROPERTY))) {
                this.perfSuite();
                return;
            }
            // Slimes spawn at this height in a flat world's slime chunks, a different handful every run, then hop at the
            // players and shove them mid-scenario. server.properties can't stop them: 26.x has spawn_mobs as a game rule instead
            this.level.getGameRules().set(net.minecraft.world.level.gamerules.GameRules.SPAWN_MOBS, false, this.level);
            this.attackerConnection = new RecordingConnection();
            this.victimConnection = new RecordingConnection();
            this.attacker = this.fakePlayer("RevivalAttacker", this.attackerConnection);
            this.victim = this.fakePlayer("RevivalVictim", this.victimConnection);
            // Players tick their physics through their connection; these have none, so tick them here
            this.getServer().getScheduler().runTaskTimer(this, () -> {
                this.attacker.doTick();
                this.victim.doTick();
            }, 1L, 1L);
        } catch (final Throwable failure) {
            this.fail("setup", failure);
            return;
        }

        if ("nameplates".equals(System.getProperty(SUITE_PROPERTY))) {
            this.nameplateScenarios();
            this.next();
            return;
        }
        // Spawn protection and the join grace period have to run out first
        this.after(80, "one knock and one velocity packet per legacy hit", this::oneKnockPerHit);
        this.after(1, "non-legacy hits stay 26.x", this::axeStaysModern);
        this.after(30, "non-legacy hits stay 26.x (hit)", this::axeHit);
        this.after(25, "an axe marked with RevivalCombat.markLegacy is a legacy hit", this::markedAxeHit);
        this.after(1, "a cancelled hit has no side effects", this::cancelledHit);
        this.after(25, "sprint knock once per sprint start", this::sprintFirstHit);
        this.after(25, "held sprint gets no second sprint knock", this::sprintHeldHit);
        this.after(1, "w-tap re-arms the sprint knock", this::sprintWTap);
        this.after(25, "w-tap re-arms the sprint knock (hit)", this::sprintAfterWTap);
        this.windowScenarios();
        this.after(25, "overflow hit deals the excess with no knock", this::overflowFirst);
        this.after(3, "overflow hit deals the excess with no knock (stronger hit)", this::overflowSecond);
        this.after(25, "a w-tapped overflow hit on a falling player sends no velocity", this::wTapOverflowFirst);
        this.after(3, "a w-tapped overflow hit on a falling player sends no velocity (w-tap hit)", this::wTapOverflowSecond);
        this.after(25, "a hit on a levitating player lifts them", this::levitationStart);
        this.after(20, "a hit on a levitating player lifts them (hit)", this::levitationHit);
        this.after(25, "rod then sword in the window: full damage, no second knock", this::rodHit);
        this.after(3, "rod then sword in the window: full damage, no second knock (sword)", this::swordAfterRod);
        this.after(25, "snowball knocks away from the thrower", this::snowballHit);
        this.after(2, "snowball knocks away from the thrower (packet)", this::snowballPacket);
        this.after(25, "one decision for a 0-damage snowball: zero-damage-hits when it is legacy, 26.x's item tag when not", this::snowballDecision);
        this.after(25, "an ice ball knocks like a legacy snowball and keeps its damage", this::iceBallHit);
        this.after(25, "an ender pearl resets its owner's velocity, or keeps it with ender-pearl.keep-momentum on", this::pearlMomentum);
        this.after(25, "a thrown pearl or potion leaves like 1.7.10's, without the thrower's movement", this::legacyThrows);
        this.after(25, "a hit on a player who jumped has its push scaled by jump-horizontal", this::jumperHit);
        this.after(25, "a player knocked off the ground is not a jumper", this::knockedUpHit);
        this.after(1, "/revival reload asks before it drops unsaved /revival kb edits", this::reloadGuard);
        this.after(25, "sword-block items, packets and damage", this::swordBlock);
        this.after(25, "damage windows off: fire inside a sword window is dropped, as in 26.x", this::windowsOffFire);
        this.after(1, "damage windows on", () -> this.damageWindows(true));
        this.damageWindowScenarios();
        this.obfuscatorScenarios();
        this.equipmentScenarios();
        this.perceptionScenarios();
        this.gatedEntityScenarios();
        this.gateBudgetScenarios();
        this.frozenViewScenarios();
        this.facingScenarios();
        this.forgottenViewerScenario();
        this.nameplateScenarios();
        this.next();
    }

    private void oneKnockPerHit() {
        this.reset(Items.DIAMOND_SWORD, 20);
        this.hit();
        this.check(this.knockbacks == 1, "exactly one EntityKnockbackEvent (got " + this.knockbacks + ")");
        this.check(this.revivalKnocks == 1, "exactly one RevivalKnockbackEvent (got " + this.revivalKnocks + ")");
        this.check(this.velocityEvents == 1, "exactly one PlayerVelocityEvent (got " + this.velocityEvents + ")");
        final List<Vec3> motions = this.motionPackets();
        this.check(motions.size() == 1, "exactly one velocity packet to the victim (got " + motions.size() + ")");
        this.check(near(motions.getFirst(), 0.0, 0.3608, 0.4), "standing knock is (0, 0.3608, 0.4): " + motions.getFirst());
        this.check(this.victim.getHealth() == 12.0F, "diamond sword deals 8 (health " + this.victim.getHealth() + ")");
        this.check(this.attacker.getAttribute(Attributes.ATTACK_SPEED).hasModifier(LegacyHitRegistration.NO_COOLDOWN), "no-cooldown modifier while a sword is held");
    }

    private void axeStaysModern() {
        this.attacker.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_AXE));
    }

    private void axeHit() {
        this.reset(Items.IRON_AXE, 20);
        this.hit();
        this.check(this.revivalKnocks == 0, "an axe hit isn't a legacy hit");
        this.check(this.victim.getHealth() == 11.0F, "a charged iron axe deals 26.x's 9 (health " + this.victim.getHealth() + ")");
        this.check(!this.attacker.getAttribute(Attributes.ATTACK_SPEED).hasModifier(LegacyHitRegistration.NO_COOLDOWN), "no no-cooldown modifier with an axe");
    }

    private void markedAxeHit() {
        this.reset(Items.IRON_AXE, 20);
        final org.bukkit.inventory.ItemStack axe = new org.bukkit.inventory.ItemStack(org.bukkit.Material.IRON_AXE);
        gg.hcfr.revival.api.RevivalCombat.markLegacy(axe, 6.0F);
        this.attacker.setItemInHand(InteractionHand.MAIN_HAND, org.bukkit.craftbukkit.inventory.CraftItemStack.asNMSCopy(axe));
        this.hit();
        this.check(this.revivalKnocks == 1, "a marked axe hit is a legacy hit (knocks " + this.revivalKnocks + ")");
        this.check(this.victim.getHealth() == 14.0F, "a marked axe deals its own 6 (health " + this.victim.getHealth() + ")");
        this.check(this.attacker.getAttribute(Attributes.ATTACK_SPEED).hasModifier(LegacyHitRegistration.NO_COOLDOWN), "no-cooldown modifier while a marked axe is held");
    }

    private void cancelledHit() {
        this.reset(Items.DIAMOND_SWORD, 20);
        this.sprint(false);
        this.sprint(true);
        this.cancelNextDamage = true;
        this.hit();
        this.check(this.knockbacks == 0 && this.motionPackets().isEmpty() && this.velocityEvents == 0, "no knock, no velocity packet");
        this.check(this.victim.getHealth() == 20.0F, "no damage");
        this.check(this.attacker.revivalSprintLedger.armed(false), "the sprint knock is still armed");
        this.check(this.victim.damageCooldownTime == 0, "no damage window opened");
    }

    private void sprintFirstHit() {
        this.reset(Items.DIAMOND_SWORD, 20);
        this.hit();
        final List<Vec3> motions = this.motionPackets();
        this.check(motions.size() == 1 && near(motions.getFirst(), 0.0, 0.4608, 0.9), "armed sprint hit knocks (0, 0.4608, 0.9): " + motions);
        this.check(this.attacker.isSprinting(), "the attacker is still sprinting (sprint never cleared)");
    }

    private void sprintHeldHit() {
        this.reset(Items.DIAMOND_SWORD, 20);
        this.hit();
        final List<Vec3> motions = this.motionPackets();
        this.check(motions.size() == 1 && near(motions.getFirst(), 0.0, 0.3608, 0.4), "held sprint hit knocks like a standing hit: " + motions);
    }

    private void sprintWTap() {
        this.sprint(false);
        this.sprint(true);
    }

    private void sprintAfterWTap() {
        this.reset(Items.DIAMOND_SWORD, 20);
        this.hit();
        final List<Vec3> motions = this.motionPackets();
        this.check(motions.size() == 1 && near(motions.getFirst(), 0.0, 0.4608, 0.9), "re-armed sprint hit knocks (0, 0.4608, 0.9): " + motions);
        this.sprint(false);
    }

    // Retries a same-damage hit every tick until one lands fresh, so the window is measured on real ticks
    private void windowScenarios() {
        for (final int window : new int[] {20, 18, 0}) {
            this.after(25, "damage window follows the entity's " + window + " ticks", () -> {
                this.reset(Items.DIAMOND_SWORD, window);
                this.hit();
                this.healthBefore = this.victim.getHealth();
                this.ticksUntilFresh = 0;
            });
            for (int tick = 1; tick <= 15; tick++) {
                final int elapsed = tick;
                this.after(1, "damage window follows the entity's " + window + " ticks (tick " + tick + ")", () -> {
                    if (this.ticksUntilFresh == 0) {
                        this.hit();
                        if (this.victim.getHealth() < this.healthBefore) {
                            this.ticksUntilFresh = elapsed;
                        }
                    }
                });
            }
            this.after(1, "damage window follows the entity's " + window + " ticks (result)", () -> {
                // The first fresh hit lands once the window has fallen to half its length or below
                final int expected = window / 2 + (window == 0 ? 1 : 0);
                this.check(Math.abs(this.ticksUntilFresh - expected) <= 1, "window " + window + ": second hit landed after " + this.ticksUntilFresh + " ticks, expected about " + expected);
                this.windowFresh[window == 20 ? 0 : window == 18 ? 1 : 2] = this.ticksUntilFresh;
                if (window == 18) {
                    this.check(this.windowFresh[0] - this.windowFresh[1] == 1, "an 18-tick window reopens one tick before a 20-tick one");
                }
            });
        }
    }

    private final int[] windowFresh = new int[3];

    private void overflowFirst() {
        this.reset(Items.WOODEN_SWORD, 20);
        this.hit();
        this.check(this.victim.getHealth() == 15.0F, "wooden sword deals 5 (health " + this.victim.getHealth() + ")");
    }

    private void overflowSecond() {
        this.attacker.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_SWORD));
        final float before = this.victim.getHealth(); // natural regen may have healed since the first hit
        this.hit();
        this.check(this.victim.getHealth() == before - 3.0F, "diamond sword inside the window deals only the excess 3 (health " + before + " -> " + this.victim.getHealth() + ")");
        this.check(this.knockbacks == 1, "the overflow hit doesn't knock (knock events " + this.knockbacks + ")");
    }

    // John's floor pull: a sprint hit inside the window used to send the victim their falling 1.7 server motion
    private void wTapOverflowFirst() {
        this.reset(Items.WOODEN_SWORD, 20);
        this.sprint(false);
        this.sprint(true);
        this.hit();
        this.check(this.motionPackets().size() == 1, "the first sprint hit sends one velocity packet");
    }

    private void wTapOverflowSecond() {
        this.victim.revivalMotionShadow.set(new Vec3(0.0, -0.45, 0.0)); // a few ticks into the air on the victim's screen
        this.attacker.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_SWORD));
        this.sprint(false);
        this.sprint(true); // w-tap: re-arms the sprint knock
        this.hit();
        final List<Vec3> motions = this.motionPackets();
        this.check(motions.size() == 1, "the w-tapped overflow hit sends no velocity packet, as 1.7.10 never did (packets " + motions + ")");
        this.check(near(this.victim.revivalMotionShadow.motion(), 0.0, -0.35, 0.5), "its sprint push lands in the victim's 1.7 server motion: " + this.victim.revivalMotionShadow.motion()
            + " (health " + this.victim.getHealth() + ", knock events " + this.knockbacks + ", sprinting " + this.attacker.isSprinting() + ", armed " + this.attacker.revivalSprintLedger.armed(false) + ")");
        this.sprint(false);
    }

    private void jumperHit() {
        this.getServer().dispatchCommand(this.getServer().getConsoleSender(), "revival kb set legacy-1.7 jump-horizontal 0.5");
        this.leaveGround(0.41999998688697815); // EntityLivingBase.jump: motionY = 0.42F
        this.check(this.victim.revivalMotionShadow.jumped(), "leaving the ground at jump speed marks a jump");
        this.hit();
        final List<Vec3> motions = this.motionPackets();
        this.check(motions.size() == 1 && near(motions.getFirst(), 0.0, 0.3608, 0.2), "a jumper's knock is (0, 0.3608, 0.2), half the push: " + motions);
    }

    private void knockedUpHit() {
        this.check(!this.victim.revivalMotionShadow.jumped(), "landing clears the jump");
        this.leaveGround(0.3608); // the first tick of a standing knock
        this.check(!this.victim.revivalMotionShadow.jumped(), "leaving the ground at a knock's lift is not a jump");
        this.hit();
        final List<Vec3> motions = this.motionPackets();
        this.check(motions.size() == 1 && near(motions.getFirst(), 0.0, 0.3608, 0.4), "a knocked-up player's knock is the full (0, 0.3608, 0.4): " + motions);
        this.getServer().dispatchCommand(this.getServer().getConsoleSender(), "revival kb set legacy-1.7 jump-horizontal 1");
    }

    // The two scenarios above left /revival kb edits unsaved
    private void reloadGuard() {
        final var console = this.getServer().getConsoleSender();
        this.check(gg.hcfr.revival.config.RevivalConfig.loadInfo().unsavedKnockbackSinceMillis() != 0L, "the kb edits are unsaved");
        final long loadedAt = gg.hcfr.revival.config.RevivalConfig.loadInfo().loadedAtMillis();
        this.getServer().dispatchCommand(console, "revival reload");
        this.check(gg.hcfr.revival.config.RevivalConfig.loadInfo().unsavedKnockbackSinceMillis() != 0L
            && gg.hcfr.revival.config.RevivalConfig.loadInfo().loadedAtMillis() == loadedAt, "/revival reload is refused while they are unsaved");
        this.getServer().dispatchCommand(console, "revival reload force");
        this.check(gg.hcfr.revival.config.RevivalConfig.loadInfo().unsavedKnockbackSinceMillis() == 0L
            && gg.hcfr.revival.config.RevivalConfig.loadInfo().reloaded(), "/revival reload force reloads and drops them");
    }

    // The victim's client reports its first tick off the ground, rise blocks up
    private void leaveGround(final double rise) {
        this.reset(Items.DIAMOND_SWORD, 20);
        // The server ignores movement until the client confirms a teleport, and these clients never confirmed their spawn
        this.victim.connection.teleport(this.victim.getX(), this.victim.getY(), this.victim.getZ(), this.victim.getYRot(), this.victim.getXRot());
        // 26.4 checks the position in the confirmation like a move, against a last good position this connection never ticks to refresh
        this.victim.connection.resetPosition();
        for (final Packet<?> packet : List.copyOf(this.victimConnection.sent)) {
            if (packet instanceof final ClientboundPlayerPositionPacket position) {
                this.victim.connection.handleAcceptTeleportPacket(new ServerboundAcceptTeleportationPacket(position.id(), this.victim.getX(), this.victim.getY(), this.victim.getZ(), this.victim.getYRot(), this.victim.getXRot()));
            }
        }
        // 26.4: the confirmation reports the client off the ground, and a client may report one position a tick
        this.victim.connection.handleMovePlayer(new ServerboundMovePlayerPacket.StatusOnly(true, false));
        this.victim.connection.handleClientTickEnd(net.minecraft.network.protocol.game.ServerboundClientTickEndPacket.INSTANCE);
        this.check(this.victim.onGround(), "the victim stands on the ground");
        this.victim.connection.handleMovePlayer(new ServerboundMovePlayerPacket.Pos(this.victim.getX(), this.victim.getY() + rise, this.victim.getZ(), false, false));
        this.victim.connection.handleClientTickEnd(net.minecraft.network.protocol.game.ServerboundClientTickEndPacket.INSTANCE);
        this.check(!this.victim.onGround(), "the victim is off the ground");
        this.victimConnection.sent.clear();
    }

    // Levitation used to leave the victim's 1.7 server motion falling with air gravity, so a hit pushed them down
    private void levitationStart() {
        this.reset(Items.DIAMOND_SWORD, 20);
        this.victim.addEffect(new MobEffectInstance(MobEffects.LEVITATION, 200, 0));
    }

    private void levitationHit() {
        this.check(!this.victim.onGround(), "the levitating victim left the ground");
        this.hit();
        final List<Vec3> motions = this.motionPackets();
        this.check(motions.size() == 1 && near(motions.getFirst(), 0.0, 0.4, 0.4), "a hit after 20 ticks of levitation knocks (0, 0.4, 0.4): " + motions);
        this.victim.removeEffect(MobEffects.LEVITATION);
    }

    private void rodHit() {
        this.reset(Items.DIAMOND_SWORD, 20);
        final FishingHook hook = new FishingHook(this.attacker, this.level, 0, 0);
        final boolean landed = this.victim.hurtServer(this.level, this.level.damageSources().thrown(hook, this.attacker), 0.0F);
        this.check(landed, "a 0-damage rod hit lands on a player");
        this.check(this.knockbacks == 1, "the rod knocks the victim");
        this.check(this.victim.getHealth() == 20.0F && this.victim.lastHurt == 0.0F, "the rod deals 0 and opens the window with lastHurt 0");
        this.check(this.victim.damageCooldownTime == 20, "the rod opened the damage window");
    }

    private void swordAfterRod() {
        this.hit();
        this.check(this.victim.getHealth() == 12.0F, "the sword inside the rod's window deals its full 8 (health " + this.victim.getHealth() + ")");
        this.check(this.knockbacks == 1, "the sword inside the rod's window doesn't knock again (knock events " + this.knockbacks + ")");
    }

    private void snowballHit() {
        this.reset(Items.DIAMOND_SWORD, 20);
        final Snowball snowball = new Snowball(this.level, this.attacker, new ItemStack(Items.SNOWBALL));
        snowball.setDeltaMovement(1.5, 0.0, 0.0); // flying sideways; 1.7 knocks away from the thrower anyway
        final boolean landed = this.victim.hurtServer(this.level, this.level.damageSources().thrown(snowball, this.attacker), 0.0F);
        this.check(landed && this.knockbacks == 1, "a 0-damage snowball lands and knocks");
        this.check(near(this.victim.getDeltaMovement(), 0.0, 0.3608, 0.4), "the snowball knocks away from the thrower, not along its flight: " + this.victim.getDeltaMovement());
    }

    private void snowballPacket() {
        final List<Vec3> motions = this.motionPackets();
        // The tracker sends it at the end of the tick, after the victim's own physics tick, so check the direction only
        this.check(motions.size() == 1, "one velocity packet for the snowball knock, from the tracker (got " + motions.size() + ")");
        this.check(!motions.isEmpty() && motions.getFirst().z > 0.2 && Math.abs(motions.getFirst().x) < 0.05, "the velocity packet pushes away from the thrower: " + motions);
    }

    // 26.x lets a 0-damage snowball knock a player (item tag knocks_back_players_even_with_zero_damage). A legacy snowball
    // ignores the tag: zero-damage-hits decides, and the engine supplies the one knock.
    private void snowballDecision() {
        final String projectiles = "world-settings.default.legacy-combat.projectiles.";
        this.revivalYml(projectiles + "zero-damage-hits", false);
        this.reset(Items.DIAMOND_SWORD, 20);
        boolean landed = this.victim.hurtServer(this.level, this.level.damageSources().thrown(this.sideways(new Snowball(this.level, this.attacker, new ItemStack(Items.SNOWBALL))), this.attacker), 0.0F);
        this.check(!landed && this.knockbacks == 0, "with zero-damage-hits off a legacy snowball is dropped, whatever 26.x's item tag says (knock events " + this.knockbacks + ")");
        this.revivalYml(projectiles + "zero-damage-hits", true);

        this.revivalYml(projectiles + "snowball.enabled", false);
        this.reset(Items.DIAMOND_SWORD, 20);
        landed = this.victim.hurtServer(this.level, this.level.damageSources().thrown(this.sideways(new Snowball(this.level, this.attacker, new ItemStack(Items.SNOWBALL))), this.attacker), 0.0F);
        this.check(landed && this.knockbacks == 1, "with legacy snowballs off 26.x's item tag still lets a snowball knock a player, once (knock events " + this.knockbacks + ")");
        this.check(this.victim.getDeltaMovement().x > 0.2 && Math.abs(this.victim.getDeltaMovement().z) < 0.05, "and along its flight, as 26.x does: " + this.victim.getDeltaMovement());
        this.revivalYml(projectiles + "snowball.enabled", true);
    }

    private void iceBallHit() {
        this.reset(Items.DIAMOND_SWORD, 20);
        boolean landed = this.victim.hurtServer(this.level, this.level.damageSources().thrown(this.sideways(new IceBall(this.level, this.attacker, new ItemStack(Items.ICE_BALL))), this.attacker), 2.0F);
        this.check(landed && this.knockbacks == 1 && this.victim.getHealth() == 18.0F, "an ice ball lands, knocks once and deals its 2 (health " + this.victim.getHealth() + ", knock events " + this.knockbacks + ")");
        this.check(near(this.victim.getDeltaMovement(), 0.0, 0.3608, 0.4), "the ice ball knocks away from the thrower, like a legacy snowball: " + this.victim.getDeltaMovement());

        this.revivalYml("world-settings.default.legacy-combat.projectiles.ice-ball.enabled", false);
        this.reset(Items.DIAMOND_SWORD, 20);
        landed = this.victim.hurtServer(this.level, this.level.damageSources().thrown(this.sideways(new IceBall(this.level, this.attacker, new ItemStack(Items.ICE_BALL))), this.attacker), 2.0F);
        this.check(landed && this.victim.getDeltaMovement().x > 0.2 && Math.abs(this.victim.getDeltaMovement().z) < 0.05, "with ice-ball.enabled off it knocks along its flight, as 26.x does: " + this.victim.getDeltaMovement());
        this.revivalYml("world-settings.default.legacy-combat.projectiles.ice-ball.enabled", true);
    }

    // Flying sideways past the victim: 1.7 knocks away from the thrower, 26.x along the flight
    private <T extends net.minecraft.world.entity.projectile.Projectile> T sideways(final T projectile) {
        projectile.setDeltaMovement(1.5, 0.0, 0.0);
        return projectile;
    }

    // Ender pearl momentum (legacy-combat.ender-pearl.keep-momentum): 26.3 made the teleport reset the owner's velocity

    private void pearlMomentum() {
        final String key = "world-settings.default.legacy-combat.ender-pearl.keep-momentum";
        final Vec3 moving = new Vec3(0.0, 0.42, 0.28); // a sprint jump
        final Vec3 shadow = new Vec3(0.0, 0.3, 0.2);
        for (final boolean keep : new boolean[] {true, false}) {
            final String with = "keep-momentum " + (keep ? "on" : "off") + ": ";
            this.revivalYml(key, keep);
            this.reset(Items.DIAMOND_SWORD, 20);
            this.victim.setKnownMovement(moving); // what the player's movement packets last told the server
            this.victim.revivalMotionShadow.set(shadow);
            Vec3 landing = this.landPearl(this.victim);
            final Vec3 velocity = this.victim.getDeltaMovement();
            this.check(this.victim.position().distanceTo(landing) < 1.0, with + "the pearl takes the player who threw it to where it landed");
            this.check(keep ? near(velocity, moving.x, moving.y, moving.z) : near(velocity, 0.0, 0.0, 0.0),
                with + "the server's motion for the player is " + (keep ? "the movement their client reported" : "zero, as in 26.4") + ": " + velocity);
            final List<ClientboundPlayerPositionPacket> teleports = this.victimConnection.sent.stream()
                .filter(ClientboundPlayerPositionPacket.class::isInstance).map(ClientboundPlayerPositionPacket.class::cast).toList();
            this.check(teleports.size() == 1 && teleports.getFirst().relatives().containsAll(Relative.ROTATION)
                    && teleports.getFirst().relatives().containsAll(Relative.DELTA) == keep && near(teleports.getFirst().change().deltaMovement(), 0.0, 0.0, 0.0),
                with + "the teleport packet's zero velocity is " + (keep ? "relative, so the client keeps its own" : "absolute, so the client stops") + ": " + teleports);
            this.check(near(this.victim.revivalMotionShadow.motion(), shadow.x, shadow.y, shadow.z),
                with + "the pearl leaves the player's 1.7 server motion alone: " + this.victim.revivalMotionShadow.motion());

            final Zombie zombie = new Zombie(this.level);
            zombie.setNoAi(true);
            zombie.snapTo(this.spawn.getX() + 4.0, this.spawn.getY(), this.spawn.getZ());
            this.level.addFreshEntity(zombie);
            zombie.setDeltaMovement(moving);
            landing = this.landPearl(zombie);
            final Vec3 mobVelocity = zombie.getDeltaMovement();
            this.check(zombie.position().distanceTo(landing) < 1.0 && (keep ? near(mobVelocity, moving.x, moving.y, moving.z) : near(mobVelocity, 0.0, 0.0, 0.0)),
                with + "a mob's pearl takes it there with its velocity " + (keep ? "kept" : "reset") + ": " + mobVelocity);
            zombie.discard();
        }
        this.victim.setKnownMovement(Vec3.ZERO);
    }

    // Legacy throws (projectiles.ender-pearl / splash-potion): 1.7.10's speed and aim, none of the thrower's movement.
    // The thrower strafes sideways (x) while facing +z; 26.x adds that strafe to the throw
    private void legacyThrows() {
        final double strafe = 0.28;
        final String projectiles = "world-settings.default.legacy-combat.projectiles.";
        final double climb = Math.sin(Math.toRadians(20.0)) / Math.sqrt(1.0 + Math.sin(Math.toRadians(20.0)) * Math.sin(Math.toRadians(20.0)));
        for (final boolean legacy : new boolean[] {true, false}) {
            this.revivalYml(projectiles + "ender-pearl.enabled", legacy);
            this.revivalYml(projectiles + "splash-potion.enabled", legacy);
            final Vec3 pearl = this.throwItem(new ItemStack(Items.ENDER_PEARL), strafe);
            final Vec3 potion = this.throwItem(PotionContents.createItemStack(Items.SPLASH_POTION, Potions.HEALING), strafe);
            if (legacy) {
                this.check(Math.abs(pearl.x) < 0.06 && Math.abs(pearl.length() - 1.5) < 0.06,
                    "a legacy pearl leaves along the look at 1.5, without the thrower's strafe: " + pearl);
                this.check(Math.abs(potion.x) < 0.06 && Math.abs(potion.length() - 0.5) < 0.03 && Math.abs(potion.y - 0.5 * climb) < 0.03,
                    "a legacy potion leaves at 0.5, 20 degrees above the look, without the thrower's strafe: " + potion);
            } else {
                this.check(Math.abs(pearl.x - strafe) < 0.06 && Math.abs(potion.x - strafe) < 0.06,
                    "with the throws off, 26.x adds the thrower's strafe to both: " + pearl + ", " + potion);
            }
        }
        this.revivalYml(projectiles + "ender-pearl.enabled", true);
        this.revivalYml(projectiles + "splash-potion.enabled", true);
        this.attacker.setKnownMovement(Vec3.ZERO);
    }

    // The attacker throws this item through the item's own use, moving at strafe along x; returns the velocity
    // ProjectileLaunchEvent saw, and removes the projectile before it lands
    private Vec3 throwItem(final ItemStack item, final double strafe) {
        this.reset(Items.DIAMOND_SWORD, 20);
        this.attacker.setItemInHand(InteractionHand.MAIN_HAND, item);
        this.attacker.setKnownMovement(new Vec3(strafe, 0.0, 0.0)); // what the player's movement packets last told the server
        this.thrown = null;
        item.use(this.level, this.attacker, InteractionHand.MAIN_HAND);
        if (this.thrown == null) {
            this.check(false, "throwing " + item + " launched a projectile");
            return Vec3.ZERO;
        }
        final org.bukkit.util.Vector velocity = this.thrown.getVelocity();
        this.thrown.remove();
        return new Vec3(velocity.getX(), velocity.getY(), velocity.getZ());
    }

    // A pearl of this owner's lands in this call, six blocks from them; returns the spot it fell from
    private Vec3 landPearl(final net.minecraft.world.entity.LivingEntity owner) {
        final ThrownEnderpearl pearl = new ThrownEnderpearl(this.level, owner, new ItemStack(Items.ENDER_PEARL));
        final Vec3 above = new Vec3(owner.getX(), this.spawn.getY() + 0.5, owner.getZ() + 6.0);
        pearl.snapTo(above);
        pearl.setDeltaMovement(0.0, -1.0, 0.0);
        pearl.tick();
        return above;
    }

    private void swordBlock() {
        this.reset(Items.DIAMOND_SWORD, 20);
        final ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        final DataComponentPatch clientPatch = this.encodedPatch(sword);
        final var edible = clientPatch.get(DataComponentMap.EMPTY, DataComponents.CONSUMABLE);
        this.check(edible != null && edible.animation() == net.minecraft.world.item.ItemUseAnimation.BLOCK, "clients get an edible sword with the block animation");
        this.check(!sword.has(DataComponents.CONSUMABLE) && !sword.has(DataComponents.BLOCKS_ATTACKS), "the server's sword is neither edible nor a shield");
        this.check(!this.roundTrip(sword).has(DataComponents.CONSUMABLE), "a sword a client sends back loses the decoration");

        this.victim.setItemInHand(InteractionHand.MAIN_HAND, sword);
        this.victim.connection.handleUseItem(new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, 0, 180.0F, 0.0F));
        this.check(this.victim.isBlocking() && this.victim.getBukkitEntity().isBlocking(), "right click with a sword blocks; Bukkit isBlocking() is true");
        this.hit();
        this.check(this.victim.getHealth() == 15.5F, "a blocked 8 takes (8 + 1) x 0.5 = 4.5 (health " + this.victim.getHealth() + ")");
        final List<Vec3> motions = this.motionPackets();
        this.check(this.knockbacks == 1 && motions.size() == 1 && near(motions.getFirst(), 0.0, 0.3608, 0.4), "a blocked hit still knocks fully: " + motions);
        this.victim.stopUsingItem();
    }

    // Damage windows (legacy-combat.damage-windows), with an 18-tick window like core's ---------------------------

    private void windowsOffFire() {
        this.reset(Items.DIAMOND_SWORD, 18);
        this.hit();
        this.check(!this.hurt(this.level.damageSources().onFire(), 1.0F) && this.victim.getHealth() == 12.0F, "a fire tick inside the sword window is dropped (health " + this.victim.getHealth() + ")");
    }

    private void damageWindowScenarios() {
        this.after(25, "windows on: ticking damage lands inside a sword window", () -> {
            final DamageSource[] ticking = {this.level.damageSources().onFire(), this.level.damageSources().magic(), this.level.damageSources().drown()};
            final float[] amounts = {1.0F, 1.0F, 2.0F};
            for (int i = 0; i < ticking.length; i++) {
                this.reset(Items.DIAMOND_SWORD, 18);
                this.hit();
                final boolean landed = this.hurt(ticking[i], amounts[i]);
                this.check(landed && this.victim.getHealth() == 12.0F - amounts[i], ticking[i].getMsgId() + " " + amounts[i] + " lands after a sword hit (health " + this.victim.getHealth() + ")");
            }
        });
        this.after(1, "windows on: an arrow lands with knockback inside a sword window", () -> {
            this.reset(Items.DIAMOND_SWORD, 18);
            this.hit();
            this.check(this.arrow(3.0F) && this.victim.getHealth() == 9.0F, "the arrow deals its 3 (health " + this.victim.getHealth() + ")");
            this.check(this.knockbacks == 2, "the arrow knocks too (knock events " + this.knockbacks + ")");
        });
        this.after(1, "windows on: a zombie hit lands inside a sword window", () -> {
            this.reset(Items.DIAMOND_SWORD, 18);
            this.hit();
            final Zombie zombie = new Zombie(this.level);
            this.check(this.hurt(this.level.damageSources().mobAttack(zombie), 3.0F) && this.victim.getHealth() < 12.0F, "the zombie hit lands (health " + this.victim.getHealth() + ")");
        });
        this.after(1, "windows on: fire doesn't eat the next sword hit", () -> {
            this.reset(Items.DIAMOND_SWORD, 18);
            this.check(this.hurt(this.level.damageSources().onFire(), 1.0F), "the fire tick lands");
        });
        this.after(1, "windows on: fire doesn't eat the next sword hit (sword)", () -> {
            this.hit();
            this.check(this.victim.getHealth() == 11.0F, "the sword deals its full 8 after the fire tick (health " + this.victim.getHealth() + ")");
            this.check(this.knockbacks == 1, "and knocks (knock events " + this.knockbacks + ")");
        });
        this.after(1, "windows on: lava keeps 26.x's rate", () -> {
            this.reset(Items.DIAMOND_SWORD, 18);
            this.check(this.hurt(this.level.damageSources().lava(), 4.0F), "lava lands");
        });
        this.after(5, "windows on: lava keeps 26.x's rate (5 ticks)", () -> {
            this.check(!this.hurt(this.level.damageSources().lava(), 4.0F), "lava 5 ticks later is dropped");
            this.check(!this.hurt(this.level.damageSources().onFire(), 1.0F), "burning shares lava's window");
            this.check(this.victim.getHealth() == 16.0F, "one lava hit so far (health " + this.victim.getHealth() + ")");
        });
        this.after(5, "windows on: lava keeps 26.x's rate (10 ticks)", () -> {
            this.check(this.hurt(this.level.damageSources().lava(), 4.0F) && this.victim.getHealth() == 12.0F, "lava 10 ticks later lands (health " + this.victim.getHealth() + ")");
        });
        this.after(1, "windows on: two arrows within 9 ticks don't both land", () -> {
            this.reset(Items.DIAMOND_SWORD, 18);
            this.check(this.arrow(3.0F), "the first arrow lands");
        });
        this.after(5, "windows on: two arrows within 9 ticks don't both land (5 ticks)", () -> {
            this.check(!this.arrow(3.0F) && this.victim.getHealth() == 17.0F, "a second arrow 5 ticks later is dropped (health " + this.victim.getHealth() + ")");
        });
        this.after(5, "windows on: arrows 10 ticks apart both land", () -> {
            this.check(this.arrow(3.0F) && this.victim.getHealth() == 14.0F, "an arrow 10 ticks after the first lands (health " + this.victim.getHealth() + ")");
            this.check(this.knockbacks == 2, "with knockback (knock events " + this.knockbacks + ")");
        });
        this.after(25, "windows on: a fire tick during a knock sends no velocity", () -> {
            this.reset(Items.DIAMOND_SWORD, 20);
            this.hit();
            this.check(this.hurt(this.level.damageSources().onFire(), 1.0F), "the fire tick lands inside the sword window");
        });
        this.after(2, "windows on: a fire tick during a knock sends no velocity (packets)", () -> {
            final List<Vec3> motions = this.motionPackets();
            this.check(motions.size() == 1 && this.velocityEvents == 1, "only the sword's knock reached the victim: " + motions);
        });
        this.after(25, "windows on: a fire tick outside every window sends the victim's motion, as 1.7.10 did", () -> {
            this.reset(Items.DIAMOND_SWORD, 20);
            this.check(this.hurt(this.level.damageSources().onFire(), 1.0F), "the fire tick lands");
        });
        this.after(2, "windows on: a fire tick outside every window sends the victim's motion, as 1.7.10 did (packets)", () -> {
            this.check(this.motionPackets().size() == 1, "one velocity packet from the tracker (got " + this.motionPackets().size() + ")");
            this.revivalYml("world-settings.default.legacy-combat.damage-windows.environment-velocity", "never");
        });
        this.after(25, "windows on: environment-velocity never", () -> {
            this.reset(Items.DIAMOND_SWORD, 20);
            this.check(this.hurt(this.level.damageSources().onFire(), 1.0F), "the fire tick lands");
        });
        this.after(2, "windows on: environment-velocity never (packets)", () -> {
            this.check(this.motionPackets().isEmpty() && this.velocityEvents == 0, "no velocity packet (got " + this.motionPackets().size() + ")");
            this.revivalYml("world-settings.default.legacy-combat.damage-windows.environment-velocity", "legacy");
        });
        // An overflow hit's sprint push is never sent (1.7.10 never did), so it waits in the victim's server motion. A fire
        // or poison tick past the first half of the sword's window used to send that motion: a tick that knocks
        for (final boolean fire : new boolean[] {true, false}) {
            final String tick = fire ? "fire" : "poison";
            final String name = "windows on: a " + tick + " tick doesn't deliver an overflow hit's unsent push";
            this.after(25, name, () -> {
                this.revivalYml("world-settings.default.legacy-combat.knockback-profile", "hcfr"); // knocks from 26.x's server motion, where the push lasts
                this.leaveGround(0.3608); // knocked up, so the push fades with air friction only
                this.attacker.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WOODEN_SWORD));
                this.sprint(false);
                this.sprint(true);
                this.hit();
            });
            this.after(3, name + " (overflow hit)", () -> {
                this.attacker.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_SWORD));
                this.sprint(false);
                this.sprint(true);
                this.hit();
                this.check(this.motionPackets().size() == 1 && this.victim.getDeltaMovement().horizontalDistance() > 0.3,
                    "a w-tapped overflow hit's push sits in the victim's server motion, unsent: " + this.victim.getDeltaMovement());
            });
            this.after(8, name + " (tick)", () -> {
                this.check(this.victim.getDeltaMovement().horizontalDistance() > 0.1, "eight ticks on, past the first half of the sword's window, it is still there: " + this.victim.getDeltaMovement());
                this.check(this.hurt(fire ? this.level.damageSources().onFire() : this.level.damageSources().magic(), 1.0F), "the " + tick + " tick lands");
            });
            this.after(2, name + " (packets)", () -> {
                this.check(this.motionPackets().size() == 1 && this.velocityEvents == 1, "the " + tick + " tick sent the victim no velocity, so it didn't knock them a second time: " + this.motionPackets());
                this.sprint(false);
                this.revivalYml("world-settings.default.legacy-combat.knockback-profile", "legacy-1.7");
            });
        }
        this.after(25, "windows on: rod then sword is unchanged", this::rodHit);
        this.after(3, "windows on: rod then sword is unchanged (sword)", this::swordAfterRod);
        this.after(1, "damage windows off", () -> this.damageWindows(false));
    }

    // Flips legacy-combat.damage-windows.enabled in revival.yml and reloads it, as an owner would
    private void damageWindows(final boolean enabled) {
        try {
            final File file = new File("revival.yml");
            final YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
            yaml.set("world-settings.default.legacy-combat.damage-windows.enabled", enabled);
            yaml.save(file);
        } catch (final java.io.IOException failure) {
            throw new IllegalStateException(failure);
        }
        gg.hcfr.revival.config.RevivalConfig.reload();
        this.check(gg.hcfr.revival.Revival.settings().legacyCombat(this.level.getWorld().getName()).damageWindows().enabled() == enabled, "damage-windows.enabled is " + enabled + " after /revival reload");
    }

    // Player obfuscator (player-obfuscator.enabled): a sneaking or invisible victim the attacker can't see is withheld --

    private static final int HIDE_DELAY = 10;
    // A hide takes at most 21 ticks: 1 for the pose, 8 for a clear pair's next test, the delay, 2 for the tracker
    private static final int HIDE_WAIT = HIDE_DELAY + 14;
    private int hideTick;
    private int strafeSpawnTick;
    private int strafeClearTick;

    private void obfuscatorScenarios() {
        this.after(1, "obfuscator on", () -> this.obfuscator(true));
        this.after(1, "obfuscator: a standing player behind a wall stays sent", () -> {
            this.obfuscatorReset();
            this.wall(true);
        });
        this.after(HIDE_DELAY + 14, "obfuscator: a standing player behind a wall stays sent (check)", () ->
            this.check(!removed(this.attackerConnection, this.victim), "no remove packet for a standing victim behind a wall"));
        this.after(1, "obfuscator: a sneaking player behind a wall is withheld", () -> this.sneak(true));
        this.after(2, "obfuscator: a sneaking player behind a wall is withheld (pose)", () -> {
            this.check(this.victim.isCrouching(), "the victim is crouching");
            this.attackerConnection.sent.clear();
            this.victimConnection.sent.clear();
        });
        this.hidden("obfuscator: a sneaking player behind a wall is withheld (check)", "the attacker got a remove packet for the sneaking victim", () -> {
            this.check(this.attackerConnection.sent.stream().noneMatch(packet -> packet instanceof ClientboundPlayerInfoRemovePacket), "the tab list entry stays");
            this.check(!removed(this.victimConnection, this.attacker), "the standing attacker is still sent to the victim");
            this.check(this.victim.revivalObfuscator.hides(this.attacker.getId()), "the victim's state withholds the attacker");
        });
        this.after(1, "obfuscator: removing the wall re-sends the player", () -> {
            this.attackerConnection.sent.clear();
            this.wall(false);
        });
        this.after(4, "obfuscator: removing the wall re-sends the player (check)", () ->
            this.check(spawned(this.attackerConnection, this.victim), "the attacker got a spawn packet once the wall was gone"));
        this.after(1, "obfuscator: hidden again behind the rebuilt wall", () -> {
            this.wall(true);
            this.attackerConnection.sent.clear();
        });
        this.hidden("obfuscator: hidden again behind the rebuilt wall (check)", "withheld again behind the rebuilt wall", () -> {
            this.attackerConnection.sent.clear();
            this.strafeSpawnTick = -1;
            this.strafeClearTick = -1;
        });
        for (int tick = 1; tick <= 40; tick++) {
            final int elapsed = tick;
            this.after(1, "obfuscator: strafing out is spawned before the eye line clears (tick " + tick + ")", () -> {
                if (this.strafeSpawnTick < 0 && spawned(this.attackerConnection, this.victim)) {
                    this.strafeSpawnTick = elapsed;
                }
                if (this.strafeClearTick < 0 && this.eyeLineClear()) {
                    this.strafeClearTick = elapsed;
                }
                this.victim.snapTo(this.victim.getX() + 0.2, this.victim.getY(), this.victim.getZ(), 180.0F, 0.0F);
            });
        }
        this.after(1, "obfuscator: strafing out is spawned before the eye line clears (result)", () -> {
            this.check(this.strafeSpawnTick > 0 && this.strafeClearTick > 0, "the victim was spawned (tick " + this.strafeSpawnTick + ") and the eye line cleared (tick " + this.strafeClearTick + ")");
            this.check(this.strafeSpawnTick + 2 <= this.strafeClearTick, "spawned at tick " + this.strafeSpawnTick + ", at least 2 ticks before the eye line cleared at " + this.strafeClearTick);
            this.check(!removed(this.attackerConnection, this.victim), "no remove packet after the reveal (no flicker)");
        });
        this.after(1, "obfuscator: un-sneaking behind the wall restores vanilla", () -> {
            this.victim.snapTo(this.spawn.getX(), this.spawn.getY(), this.spawn.getZ() + 4.5, 180.0F, 0.0F);
            this.attackerConnection.sent.clear();
        });
        this.hidden("obfuscator: un-sneaking behind the wall restores vanilla (hidden)", "withheld behind the wall again", () -> {
            this.attackerConnection.sent.clear();
            this.sneak(false);
        });
        this.after(4, "obfuscator: un-sneaking behind the wall restores vanilla (check)", () ->
            this.check(spawned(this.attackerConnection, this.victim), "re-sent once standing, as vanilla shows the nametag through the wall"));
        this.after(1, "obfuscator: an invisible player behind a wall is withheld", () -> {
            this.attackerConnection.sent.clear();
            this.victim.setInvisible(true);
        });
        this.hidden("obfuscator: an invisible player behind a wall is withheld (check)", "the attacker got a remove packet for the invisible victim", () -> {
            this.attackerConnection.sent.clear();
            this.victim.setInvisible(false);
        });
        this.after(4, "obfuscator: an invisible player behind a wall is withheld (visible again)", () ->
            this.check(spawned(this.attackerConnection, this.victim), "re-sent once the potion wears off"));
        this.after(1, "obfuscator: an invisible teammate stays sent", () -> {
            final PlayerTeam team = this.level.getScoreboard().addPlayerTeam("revivalLive"); // see-friendly-invisibles is on by default
            this.level.getScoreboard().addPlayerToTeam(this.attacker.getScoreboardName(), team);
            this.level.getScoreboard().addPlayerToTeam(this.victim.getScoreboardName(), team);
            this.attackerConnection.sent.clear();
            this.victim.setInvisible(true);
        });
        this.after(HIDE_DELAY + 14, "obfuscator: an invisible teammate stays sent (check)", () -> {
            this.check(!removed(this.attackerConnection, this.victim), "no remove packet: vanilla draws a friendly invisible through walls");
            this.level.getScoreboard().removePlayerTeam(this.level.getScoreboard().getPlayerTeam("revivalLive"));
            this.victim.setInvisible(false);
        });
        this.after(1, "obfuscator: spectators see everyone", () -> {
            this.sneak(true);
            this.attackerConnection.sent.clear();
        });
        this.hidden("obfuscator: spectators see everyone (hidden)", "withheld from the surviving attacker", () -> {
            this.attackerConnection.sent.clear();
            this.attacker.setGameMode(GameType.SPECTATOR);
        });
        this.after(4, "obfuscator: spectators see everyone (check)", () -> {
            this.check(spawned(this.attackerConnection, this.victim), "re-sent to the spectating attacker");
            this.attacker.setGameMode(GameType.SURVIVAL);
            this.attackerConnection.sent.clear();
        });
        this.hidden("obfuscator: creative sees everyone (hidden)", "withheld again once the attacker is back in survival", () -> {
            this.attackerConnection.sent.clear();
            this.attacker.setGameMode(GameType.CREATIVE);
        });
        this.after(4, "obfuscator: creative sees everyone (check)", () -> {
            this.check(spawned(this.attackerConnection, this.victim), "re-sent to the creative attacker");
            this.attacker.setGameMode(GameType.SURVIVAL);
            // A second viewer on the attacker's side of the wall, two blocks along it. It only watches, so it needs no physics tick
            this.bystanderConnection = new RecordingConnection();
            this.bystander = this.fakePlayer("RevivalBystander", this.bystanderConnection);
            this.bystander.snapTo(this.spawn.getX() + 2.0, this.spawn.getY(), this.spawn.getZ(), 0.0F, 0.0F);
        });
        // Longer than the others: the new viewer's chunks have to be sent before the tracker could pair it
        this.after(HIDE_DELAY + 30, "obfuscator: a viewer past the budget is sent the player", () -> {
            this.check(this.victim.revivalObfuscator.hides(this.attacker.getId()) && this.victim.revivalObfuscator.hides(this.bystander.getId()), "withheld from both viewers behind the wall");
            this.attackerConnection.sent.clear();
            this.bystanderConnection.sent.clear();
            // One lookup a tick tests one viewer, and a teleport makes both due at once, so the other is past the budget
            this.revivalYml("player-obfuscator.block-checks-per-tick", 1);
            this.victim.snapTo(this.spawn.getX() + 1.5, this.spawn.getY(), this.spawn.getZ() + 4.5, 180.0F, 0.0F);
        });
        this.after(3, "obfuscator: a viewer past the budget is sent the player (check)", () -> {
            this.check(spawned(this.attackerConnection, this.victim) || spawned(this.bystanderConnection, this.victim), "the viewer past the budget was re-sent the victim behind the wall, not left on its old answer");
            this.revivalYml("player-obfuscator.block-checks-per-tick", 8000);
            this.sneak(false);
            this.wall(false);
            this.obfuscator(false);
        });
    }

    // Watches every tick for the victim's remove packet, then checks it on a fixed tick, so the schedule doesn't depend on how long the hide took
    private void hidden(final String name, final String detail, final Runnable then) {
        for (int tick = 1; tick <= HIDE_WAIT; tick++) {
            final int elapsed = tick;
            this.after(1, name + (tick < HIDE_WAIT ? " (tick " + tick + ")" : ""), () -> {
                if (elapsed == 1) {
                    this.hideTick = -1;
                }
                if (this.hideTick < 0 && removed(this.attackerConnection, this.victim)) {
                    this.hideTick = elapsed;
                }
                if (elapsed == HIDE_WAIT) {
                    this.check(this.hideTick > 0, detail + (this.hideTick > 0 ? " (after " + this.hideTick + " ticks)" : ": no remove packet in " + HIDE_WAIT
                        + " ticks (server tick " + net.minecraft.server.MinecraftServer.currentTick + ", attacker id " + this.attacker.getId()
                        + ", crouching " + this.victim.isCrouching() + ", invisible " + this.victim.isInvisible()
                        + ", state hides " + this.victim.revivalObfuscator.hides(this.attacker.getId()) + ", attacker mode " + this.attacker.gameMode() + ")"));
                    then.run();
                }
            });
        }
    }

    private void obfuscatorReset() {
        this.reset(Items.DIAMOND_SWORD, 20);
        this.victim.snapTo(this.spawn.getX(), this.spawn.getY(), this.spawn.getZ() + 4.5, 180.0F, 0.0F);
        this.victim.setInvisible(false);
        this.sneak(false);
        this.attackerConnection.sent.clear();
    }

    // A 7-wide, 4-high stone wall 3 blocks in front of the attacker, between the two players
    private void wall(final boolean build) {
        final BlockPos base = BlockPos.containing(this.spawn.getX(), this.spawn.getY(), this.spawn.getZ() + 3.0);
        for (int x = -3; x <= 3; x++) {
            for (int y = 0; y < 4; y++) {
                this.level.setBlock(base.offset(x, y, 0), (build ? Blocks.STONE : Blocks.AIR).defaultBlockState(), 3);
            }
        }
    }

    private void sneak(final boolean shift) {
        this.victim.connection.handlePlayerInput(new ServerboundPlayerInputPacket(new Input(false, false, false, false, false, shift, false)));
    }

    // A thin ray from the victim's centre to the attacker's eye, with no lead: the line the obfuscator must beat
    private boolean eyeLineClear() {
        final var box = this.victim.getBoundingBox();
        return LineOfSight.blockedAt(new LineOfSight.LevelOccluder().reset(this.level),
            (box.minX + box.maxX) * 0.5, (box.minY + box.maxY) * 0.5, (box.minZ + box.maxZ) * 0.5,
            this.attacker.getX(), this.attacker.getEyeY(), this.attacker.getZ()) < 0;
    }

    private static boolean removed(final RecordingConnection connection, final ServerPlayer player) {
        return connection.sent.stream().anyMatch(packet -> packet instanceof final ClientboundRemoveEntitiesPacket remove && remove.entityIds().contains(player.getId()));
    }

    private static boolean spawned(final RecordingConnection connection, final ServerPlayer player) {
        for (final Packet<?> packet : connection.sent) {
            if (packet instanceof final ClientboundAddEntityPacket add && add.getId() == player.getId()) {
                return true;
            }
            if (packet instanceof final ClientboundBundlePacket bundle) {
                for (final Packet<?> sub : bundle.subPackets()) {
                    if (sub instanceof final ClientboundAddEntityPacket add && add.getId() == player.getId()) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    // Flips player-obfuscator.enabled in revival.yml and reloads it, as an owner would
    private void obfuscator(final boolean enabled) {
        this.revivalYml("player-obfuscator.enabled", enabled);
        this.check(gg.hcfr.revival.Revival.settings().playerObfuscator().enabled() == enabled, "player-obfuscator.enabled is " + enabled + " after /revival reload");
    }

    // Sets one key in revival.yml and reloads it, as an owner would
    private void revivalYml(final String key, final Object value) {
        try {
            final File file = new File("revival.yml");
            final YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
            yaml.set(key, value);
            yaml.save(file);
        } catch (final java.io.IOException failure) {
            throw new IllegalStateException(failure);
        }
        gg.hcfr.revival.config.RevivalConfig.reload();
    }

    // Quiet equipment updates (equipment.skip-identical-obfuscated-updates) under Paper's item obfuscation --------

    private int armorDamage;

    private void equipmentScenarios() {
        this.after(25, "equipment: armor hits with item obfuscation off are broadcast", () -> {
            this.itemObfuscation(false);
            this.wearChestplate(Items.DIAMOND_CHESTPLATE);
        });
        this.armorHits("equipment: armor hits with item obfuscation off are broadcast");
        this.after(2, "equipment: armor hits with item obfuscation off are broadcast (check)", () ->
            this.check(this.victim.getItemBySlot(EquipmentSlot.CHEST).getDamageValue() > this.armorDamage
                && equipmentPackets(this.attackerConnection, this.victim, EquipmentSlot.CHEST) > 0,
                "without obfuscation each durability loss reaches the attacker (packets " + equipmentPackets(this.attackerConnection, this.victim, EquipmentSlot.CHEST) + ")"));
        this.after(1, "equipment: armor hits with item obfuscation on send nothing", () -> {
            this.itemObfuscation(true);
            this.wearChestplate(Items.DIAMOND_CHESTPLATE);
        });
        this.armorHits("equipment: armor hits with item obfuscation on send nothing");
        this.after(2, "equipment: armor hits with item obfuscation on send nothing (check)", () -> {
            final int damage = this.victim.getItemBySlot(EquipmentSlot.CHEST).getDamageValue();
            this.check(damage >= this.armorDamage + 3, "three hits wore the chestplate (damage " + this.armorDamage + " -> " + damage + ")");
            this.check(equipmentPackets(this.attackerConnection, this.victim, EquipmentSlot.CHEST) == 0,
                "no equipment packet for the chestplate reached the attacker (got " + equipmentPackets(this.attackerConnection, this.victim, EquipmentSlot.CHEST) + ")");
            this.victim.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
        });
        this.after(2, "equipment: a real armor swap is still broadcast", () -> {
            this.check(equipmentPackets(this.attackerConnection, this.victim, EquipmentSlot.CHEST) == 1, "the swap to iron reached the attacker once (got "
                + equipmentPackets(this.attackerConnection, this.victim, EquipmentSlot.CHEST) + ")");
            this.victim.setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY);
            this.itemObfuscation(false);
        });
    }

    // Three sword hits on the chestplate, a few ticks apart so the tick after each one runs the equipment check
    private void armorHits(final String name) {
        for (int i = 1; i <= 3; i++) {
            this.after(3, name + " (hit " + i + ")", () -> {
                this.victim.damageCooldownTime = 0;
                this.victim.setHealth(20.0F);
                this.hit();
            });
        }
    }

    private void wearChestplate(final Item chestplate) {
        this.reset(Items.DIAMOND_SWORD, 20);
        this.victim.setItemSlot(EquipmentSlot.CHEST, new ItemStack(chestplate));
        this.victim.detectEquipmentUpdates();
        this.armorDamage = this.victim.getItemBySlot(EquipmentSlot.CHEST).getDamageValue();
        this.attackerConnection.sent.clear();
    }

    // Paper reads anticheat.obfuscation.items at startup; set it and rebind as a restart would
    private void itemObfuscation(final boolean enabled) {
        final io.papermc.paper.configuration.GlobalConfiguration.Anticheat.Obfuscation.Items items = io.papermc.paper.configuration.GlobalConfiguration.get().anticheat.obfuscation.items;
        items.enableItemObfuscation = enabled;
        items.binding = new io.papermc.paper.util.sanitizer.ItemObfuscationBinding(items, this.server.registryAccess());
    }

    private static int equipmentPackets(final RecordingConnection connection, final ServerPlayer player, final EquipmentSlot slot) {
        int count = 0;
        for (final Packet<?> packet : connection.sent) {
            if (packet instanceof final ClientboundBundlePacket bundle) {
                for (final Packet<?> sub : bundle.subPackets()) {
                    count += equipmentSlots(sub, player, slot);
                }
            } else {
                count += equipmentSlots(packet, player, slot);
            }
        }
        return count;
    }

    private static int equipmentSlots(final Packet<?> packet, final ServerPlayer player, final EquipmentSlot slot) {
        if (packet instanceof final ClientboundSetEquipmentPacket equipment && equipment.getEntity() == player.getId()) {
            return (int) equipment.getSlots().stream().filter(pair -> pair.getFirst() == slot).count();
        }
        return 0;
    }

    // Perception gate (perception-gate.*): one-off events reach only players who could see them ---------------------

    private ItemEntity perceptionItem;

    private void perceptionScenarios() {
        // The victim 6 blocks away, past a 2-block near-radius and close enough that every blurred point is in earshot
        // (6.3 + a 6x6x3 cell < 16); the bystander 2 blocks beside the attacker; the wall between them
        this.perceptionCase("perception: gate off, behind a wall, sends today's packets", () -> {
            this.revivalYml("perception-gate.near-radius", 2.0);
            this.revivalYml("perception-gate.enabled", false);
            this.wall(true);
        }, () -> {
            this.expectExact(this.attackerConnection, "attacker");
            this.expectExact(this.bystanderConnection, "bystander");
        });
        this.perceptionCase("perception: behind a wall, events are withheld and sounds blurred", () -> {
            this.revivalYml("perception-gate.enabled", true);
            this.check(gg.hcfr.revival.Revival.settings().perceptionGate().enabled(), "perception-gate.enabled is true after /revival reload");
        }, () -> {
            this.expectBlurred(this.attackerConnection, "attacker");
            this.expectBlurred(this.bystanderConnection, "bystander");
        });
        this.perceptionCase("perception: in the open, everyone who can see gets today's packets", () -> this.wall(false), () -> {
            this.expectExact(this.attackerConnection, "attacker");
            this.expectExact(this.bystanderConnection, "bystander");
        });
        this.perceptionCase("perception: a spectator behind the wall sees everything", () -> {
            this.wall(true);
            this.attacker.setGameMode(GameType.SPECTATOR);
        }, () -> {
            this.expectExact(this.attackerConnection, "spectating attacker");
            this.expectBlurred(this.bystanderConnection, "bystander");
        });
        this.after(1, "perception: cleanup", () -> {
            final gg.hcfr.revival.obfuscator.PerceptionGate.Stats stats = gg.hcfr.revival.obfuscator.PerceptionGate.stats();
            this.check(gg.hcfr.revival.Revival.settings().perceptionGate().enabled() && stats.decisions() > 0 && stats.hidden() > 0 && stats.hidden() <= stats.decisions(),
                "/revival status counts the gate's viewer decisions: " + stats);
            this.attacker.setGameMode(GameType.SURVIVAL);
            this.wall(false);
            this.revivalYml("perception-gate.enabled", false);
            this.revivalYml("perception-gate.near-radius", 8.0);
        });
    }

    // Gated entities (perception-gate.entities.*): thrown potions and listed dropped items are sent only to who could see them

    private ThrownSplashPotion gatedPotion;
    private org.bukkit.projectiles.ProjectileSource launchShooter;
    private org.bukkit.entity.Projectile thrown; // the attacker's last launched projectile, as ProjectileLaunchEvent saw it
    private org.bukkit.projectiles.ProjectileSource splashShooter;
    private ItemEntity gatedItem;
    // Tick (from the spawn, 0 = the same tick) each viewer first got the spawn packet, and its owner field; -1 = not yet
    private final int[] potionSpawnTick = new int[3];
    private final int[] potionOwner = new int[3];
    private int potionClearTick;
    private int potionGoneTick;
    private int bystanderControlTick;

    private void gatedEntityScenarios() {
        // The attacker behind the wall, the thrower (victim) 6 blocks away past it, the bystander out in the open beside it
        this.after(25, "gated entities: setup", () -> {
            this.reset(Items.DIAMOND_SWORD, 20);
            this.revivalYml("perception-gate.near-radius", 2.0);
            this.victim.snapTo(this.spawn.getX(), this.spawn.getY(), this.spawn.getZ() + 6.0, 180.0F, 0.0F);
            this.bystander.snapTo(this.spawn.getX() + 6.0, this.spawn.getY(), this.spawn.getZ() + 6.0, 90.0F, 0.0F);
            this.wall(true);
        });
        this.potionThrow("gate off", false, 1.2);
        this.after(1, "gated entities: thrown potion, gate off (check)", () -> {
            this.check(this.potionSpawnTick[0] == 0 && this.potionOwner[0] == this.victim.getId(), "gate off: the attacker behind the wall gets the potion at once, naming the thrower (" + this.potionResult() + ")");
            this.check(this.potionSpawnTick[2] == 0 && this.potionOwner[2] == this.victim.getId(), "gate off: the bystander gets it at once, naming the thrower");
            this.bystanderControlTick = this.potionSpawnTick[2];
        });
        this.potionThrow("gate on, low", true, 0.3);
        this.after(1, "gated entities: thrown potion, gate on, low (check)", () -> {
            this.check(this.potionGoneTick > 0 && this.potionClearTick < 0, "the low potion never cleared the wall and splashed (" + this.potionResult() + ")");
            this.check(this.potionSpawnTick[0] < 0, "the attacker behind the wall never gets a potion it could not see");
            this.check(this.potionSpawnTick[1] == 0 && this.potionOwner[1] == this.victim.getId(), "the thrower gets its own potion at once, naming itself");
            this.check(this.potionSpawnTick[2] == this.bystanderControlTick && this.potionOwner[2] == this.victim.getId(),
                "the bystander in the open gets it on the same tick as with the gate off, naming the thrower");
        });
        this.potionThrow("gate on, over the wall", true, 1.2);
        this.after(1, "gated entities: thrown potion, gate on, over the wall (check)", () -> {
            this.check(this.potionSpawnTick[1] == 0 && this.potionOwner[1] == this.victim.getId(), "the thrower gets its own potion at once, naming itself (" + this.potionResult() + ")");
            this.check(this.potionSpawnTick[2] == this.bystanderControlTick && this.potionOwner[2] == this.victim.getId(),
                "the bystander in the open gets it on the same tick as with the gate off, naming the thrower");
            this.check(this.potionClearTick > 0, "the potion rose into the attacker's eye line over the wall (tick " + this.potionClearTick + ")");
            this.check(this.potionSpawnTick[0] >= 0 && this.potionSpawnTick[0] < this.potionClearTick,
                "the attacker behind the wall gets it at tick " + this.potionSpawnTick[0] + ", before it clears the wall at tick " + this.potionClearTick);
            this.check(this.potionOwner[0] == 0, "the attacker, who can't see the thrower, gets the spawn with no thrower");
            this.check(this.gatedPotion.getOwner() == this.victim, "the server keeps the thrower");
            this.check(this.launchShooter == this.victim.getBukkitEntity(), "ProjectileLaunchEvent names the thrower");
            this.check(this.potionGoneTick > 0 && this.splashShooter == this.victim.getBukkitEntity(), "PotionSplashEvent names the thrower");
        });
        // A potion dropped behind the wall: the bystander now 25 blocks out in the open
        this.after(1, "gated entities: a dropped potion behind the wall", () -> {
            this.bystander.snapTo(this.spawn.getX() + 25.0, this.spawn.getY(), this.spawn.getZ() + 6.0, 90.0F, 0.0F);
            this.clearConnections();
            this.gatedItem = this.dropItem(Items.POTION);
            this.check(addPacket(this.victimConnection, this.gatedItem.getId()) != null, "the player who dropped it gets it at once");
            this.check(addPacket(this.bystanderConnection, this.gatedItem.getId()) != null, "the bystander in the open 25 blocks away gets it at once");
            this.check(addPacket(this.attackerConnection, this.gatedItem.getId()) == null, "the attacker behind the wall does not");
        });
        this.after(12, "gated entities: a dropped potion behind the wall (still hidden)", () -> {
            this.check(addPacket(this.attackerConnection, this.gatedItem.getId()) == null, "still not sent to the attacker behind the wall");
            this.wall(false);
        });
        this.after(5, "gated entities: a dropped potion behind the wall (wall gone)", () -> {
            this.check(addPacket(this.attackerConnection, this.gatedItem.getId()) != null, "sent within 5 ticks of the wall coming down");
            this.attackerConnection.sent.clear();
            this.wall(true);
        });
        this.after(9, "gated entities: a dropped potion behind the wall (rebuilt, brief)", () ->
            this.check(!removedId(this.attackerConnection, this.gatedItem.getId()), "not taken away within 9 ticks of losing sight"));
        this.after(16, "gated entities: a dropped potion behind the wall (rebuilt)", () -> {
            this.check(removedId(this.attackerConnection, this.gatedItem.getId()), "taken away after two failed tests in a row");
            this.attackerConnection.sent.clear();
            this.wall(false);
        });
        this.after(5, "gated entities: a dropped potion behind the wall (back in sight)", () -> {
            this.check(addPacket(this.attackerConnection, this.gatedItem.getId()) != null, "sent again within 5 ticks of a line clearing");
            this.check(!removedId(this.bystanderConnection, this.gatedItem.getId()), "never taken away from the bystander in the open");
            this.gatedItem.discard();
            this.wall(true);
        });
        this.after(1, "gated entities: an item not in the list is untouched", () -> {
            this.clearConnections();
            final ItemEntity bread = this.dropItem(Items.BREAD);
            this.check(addPacket(this.attackerConnection, bread.getId()) != null && bread.revivalGate == null, "bread behind the wall is sent to the attacker at once");
            bread.discard();
        });
        this.after(1, "gated entities: gate off sends a dropped potion as before", () -> {
            this.revivalYml("perception-gate.enabled", false);
            this.clearConnections();
            final ItemEntity potion = this.dropItem(Items.POTION);
            this.check(addPacket(this.attackerConnection, potion.getId()) != null && potion.revivalGate == null, "gate off: the potion behind the wall is sent to the attacker at once");
            potion.discard();
        });
        this.after(1, "gated entities: cleanup", () -> {
            this.check(!gg.hcfr.revival.Revival.settings().perceptionGate().enabled(), "/revival status: the gate is off");
            this.wall(false);
            this.revivalYml("perception-gate.near-radius", 8.0);
            this.bystander.snapTo(this.spawn.getX() + 2.0, this.spawn.getY(), this.spawn.getZ(), 0.0F, 0.0F);
        });
    }

    // A viewer who leaves a gated entity's range is forgotten once a second, not on every tick. Runs last of all: the
    // bystander's chunks would have to be sent again before another scenario could use it
    private void forgottenViewerScenario() {
        this.after(25, "gated entities: a viewer who leaves (setup)", () -> {
            this.revivalYml("perception-gate.enabled", true);
            this.wall(false);
            this.attacker.snapTo(this.spawn.getX(), this.spawn.getY(), this.spawn.getZ(), 0.0F, 0.0F);
            this.victim.snapTo(this.spawn.getX(), this.spawn.getY(), this.spawn.getZ() + 6.0, 180.0F, 0.0F);
            this.bystander.snapTo(this.spawn.getX() + 2.0, this.spawn.getY(), this.spawn.getZ(), 0.0F, 0.0F);
            this.gatedItem = this.dropItem(Items.POTION);
        });
        this.after(4, "gated entities: a viewer who leaves (gone)", () -> {
            this.check(this.gatedItem.revivalGate.pairs(this.bystander.getId()), "the bystander near a dropped potion is paired with it");
            this.bystander.snapTo(this.spawn.getX() + 120.0, this.spawn.getY(), this.spawn.getZ(), 0.0F, 0.0F);
        });
        // One tick more than the second between two forgetting passes
        this.after(21, "gated entities: a viewer who leaves (check)", () -> {
            this.check(!this.gatedItem.revivalGate.pairs(this.bystander.getId()), "120 blocks away, past the potion's tracking range, the bystander is forgotten within a second");
            this.check(this.gatedItem.revivalGate.pairs(this.attacker.getId()), "the attacker still in range stays paired");
            this.gatedItem.discard();
            this.revivalYml("perception-gate.enabled", false);
        });
    }

    // A death pile: 30 potions in one block behind the wall cost a test per viewer, not one per potion, and leave the events their budget
    private final java.util.List<ItemEntity> pile = new java.util.ArrayList<>();
    private int pileMaxTests;

    private void gateBudgetScenarios() {
        this.after(25, "gate budget: setup", () -> {
            this.reset(Items.DIAMOND_SWORD, 20);
            this.revivalYml("perception-gate.near-radius", 2.0);
            this.revivalYml("perception-gate.enabled", true);
            this.victim.snapTo(this.spawn.getX(), this.spawn.getY(), this.spawn.getZ() + 6.0, 180.0F, 0.0F);
            this.bystander.snapTo(this.spawn.getX() + 6.0, this.spawn.getY(), this.spawn.getZ() + 6.0, 90.0F, 0.0F);
            this.wall(true);
        });
        this.after(1, "gate budget: 30 potions dropped in one spot behind the wall, and a totem pop in the open", () -> {
            this.clearConnections();
            this.pileMaxTests = 0;
            for (int i = 0; i < 30; i++) {
                final ItemEntity item = new ItemEntity(this.level, this.victim.getX(), this.victim.getY(), this.victim.getZ(), new ItemStack(Items.POTION));
                item.setPickUpDelay(32767);
                item.setDeltaMovement(Vec3.ZERO);
                this.level.addFreshEntity(item);
                this.pile.add(item);
            }
            this.victim.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.TOTEM_OF_UNDYING));
            this.victim.setHealth(1.0F);
            this.victim.damageCooldownTime = 0;
            this.hurt(this.level.damageSources().magic(), 5.0F);
            this.check(this.victim.isAlive() && this.victim.getOffhandItem().isEmpty(), "the totem saved the victim");
            this.check(this.totemEvents(this.bystanderConnection) == 1, "the bystander in the open gets the totem pop in the same tick as the pile");
            this.check(this.totemEvents(this.attackerConnection) == 0 && this.sounds(this.attackerConnection, SoundEvents.TOTEM_USE).size() == 1,
                "the attacker behind the wall gets only the blurred totem sound");
            this.check(this.pile.stream().noneMatch(item -> addPacket(this.attackerConnection, item.getId()) != null), "no potion of the pile reaches the attacker behind the wall");
            this.check(this.pile.stream().allMatch(item -> addPacket(this.bystanderConnection, item.getId()) != null), "every potion of the pile reaches the bystander in the open at once");
        });
        for (int tick = 1; tick <= 12; tick++) {
            this.after(1, "gate budget: pile tests (tick " + tick + ")", () -> this.pileMaxTests = Math.max(this.pileMaxTests, this.entityTestsLastTick()));
        }
        this.after(1, "gate budget: pile tests (result)", () -> {
            this.check(this.pileMaxTests >= 1 && this.pileMaxTests <= 6, "at most " + this.pileMaxTests + " gated-entity tests a tick for 30 potions and 2 viewers (one per potion would be 60)");
            this.check(this.pile.stream().noneMatch(item -> addPacket(this.attackerConnection, item.getId()) != null), "still none reaches the attacker");
            this.pile.forEach(net.minecraft.world.entity.Entity::discard);
            this.pile.clear();
            this.victim.setHealth(20.0F);
            this.wall(false);
            this.revivalYml("perception-gate.enabled", false);
            this.revivalYml("perception-gate.near-radius", 8.0);
            this.bystander.snapTo(this.spawn.getX() + 2.0, this.spawn.getY(), this.spawn.getZ(), 0.0F, 0.0F);
        });
    }

    // Frozen view (perception-gate.frozen-view.*): what a viewer who can't see a player stops being sent ------------

    private final java.util.Map<String, List<String>> handRuns = new java.util.HashMap<>();
    private int walkCatchUp;
    private int walkClear;

    private void frozenViewScenarios() {
        this.after(25, "frozen view: setup", () -> {
            this.reset(Items.DIAMOND_SWORD, 20);
            this.revivalYml("perception-gate.near-radius", 2.0);
            this.victim.snapTo(this.spawn.getX(), this.spawn.getY(), this.spawn.getZ() + 6.0, 180.0F, 0.0F);
            this.bystander.snapTo(this.spawn.getX() + 6.0, this.spawn.getY(), this.spawn.getZ() + 6.0, 90.0F, 0.0F);
            this.victim.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_SWORD));
            this.victim.removeAllEffects(); // the last totem pop's
            this.victim.setAbsorptionAmount(0.0F);
        });
        // Select a potion, throw it, back to the sword: the same sequence under each setting
        this.handRun("gate off, open", false, false, false);
        this.handRun("gate off, wall", false, false, true);
        this.handRun("frozen view off, wall", true, false, true);
        this.handRun("frozen view, open", true, true, false);
        this.handRun("frozen view, wall", true, true, true);
        this.after(1, "frozen view: hand items", () -> {
            final List<String> today = this.handRuns.get("gate off, open");
            this.check(today.size() == 3, "today the attacker gets all three hand changes " + today);
            this.check(this.handRuns.get("frozen view, open").equals(today), "in the open with frozen view on, identical to gate off " + this.handRuns.get("frozen view, open"));
            this.check(this.handRuns.get("frozen view off, wall").equals(this.handRuns.get("gate off, wall")), "frozen view off: identical to today behind the wall");
            this.check(this.handRuns.get("frozen view, wall").isEmpty(), "behind the wall the attacker gets no equipment packet " + this.handRuns.get("frozen view, wall"));
            this.check(this.handRuns.get("frozen view, wall bystander").equals(today), "the bystander in the open still gets all three " + this.handRuns.get("frozen view, wall bystander"));
        });
        // Totem: equipping is sent, losing it on a pop is not
        this.after(1, "frozen view: totem equip", () -> {
            this.clearConnections();
            this.victim.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.TOTEM_OF_UNDYING));
        });
        this.after(2, "frozen view: totem pop", () -> {
            this.check(this.equipment(this.attackerConnection).equals(List.of("offhand=minecraft:totem_of_undying")), "the totem equip reaches the attacker behind the wall " + this.equipment(this.attackerConnection));
            this.clearConnections();
            this.victim.setHealth(1.0F);
            this.victim.damageCooldownTime = 0;
            this.victim.lastHurt = 0.0F;
            this.victim.revivalDamageWindows = null;
            final boolean hurt = this.hurt(this.level.damageSources().magic(), 5.0F);
            this.check(this.victim.isAlive() && this.victim.getOffhandItem().isEmpty(), "the totem saved the victim (hurt " + hurt + ", health " + this.victim.getHealth()
                + ", off hand " + this.victim.getOffhandItem() + ", alive " + this.victim.isAlive() + ", absorption " + this.victim.getAbsorptionAmount()
                + ", effects " + this.victim.getActiveEffects() + ", mode " + this.victim.gameMode() + ", invulnerable " + this.victim.isInvulnerable() + ")");
        });
        this.after(2, "frozen view: totem pop (check)", () -> {
            this.check(this.equipment(this.attackerConnection).isEmpty(), "its loss doesn't reach the attacker behind the wall " + this.equipment(this.attackerConnection));
            this.check(this.equipment(this.bystanderConnection).equals(List.of("offhand=minecraft:air")), "the bystander sees it go " + this.equipment(this.bystanderConnection));
            this.check(this.particleValues(this.attackerConnection) == 0 && this.particleValues(this.bystanderConnection) > 0, "the pop's effect particles reach only the bystander");
            this.check(this.frozenPairs() >= 1, "/revival status counts the frozen pair");
        });
        // Eating behind the wall: no using flag, no particles
        this.eat("golden apple", Items.GOLDEN_APPLE, true);
        this.eat("bread", Items.BREAD, false);
        this.useStartWithNewHand();
        this.freezing();
        this.after(1, "frozen view: catch-up once the wall goes", () -> {
            this.victim.removeAllEffects();
            this.victim.setHealth(20.0F);
            this.victim.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_SWORD));
            this.clearConnections();
            this.wall(false);
        });
        this.after(12, "frozen view: catch-up once the wall goes (check)", () -> {
            this.check(this.equipment(this.attackerConnection).contains("offhand=minecraft:air"), "the attacker is caught up on the popped totem " + this.equipment(this.attackerConnection));
            this.check(this.frozenPairs() == 0, "nothing stays frozen in the open");
        });
        this.walkIntoView();
        this.pairing();
        this.scrollRun("in the open", false);
        this.scrollRun("behind the wall", true);
        this.frozenScroll();
        this.damagedSword(true);
        this.damagedSword(false);
        this.useStartWithWornHand();
        this.twoSnapshots();
        this.handSwap();
        this.switchedOff();
        this.after(1, "frozen view: teardown", () -> {
            this.victim.stopUsingItem();
            this.victim.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            this.victim.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
            this.victim.removeAllEffects();
            this.wall(false);
            this.revivalYml("perception-gate.frozen-view.enabled", false);
            this.revivalYml("perception-gate.enabled", false);
            this.revivalYml("perception-gate.near-radius", 8.0);
            this.bystander.snapTo(this.spawn.getX() + 2.0, this.spawn.getY(), this.spawn.getZ(), 0.0F, 0.0F);
        });
    }

    // The facing rule (perception-gate.view-angle): in the open, a viewer turned away gets what one behind a wall gets ---

    private void facingScenarios() {
        // The victim 6 blocks in front of the attacker's spawn, past a 2-block near-radius, and no wall anywhere; the
        // bystander beside the attacker keeps facing the victim
        this.perceptionCase("facing: in the open, a viewer turned away gets the hidden versions", () -> {
            this.revivalYml("perception-gate.near-radius", 2.0);
            this.revivalYml("perception-gate.enabled", true);
            this.check(gg.hcfr.revival.Revival.settings().perceptionGate().viewAngle() == 120.0, "perception-gate.view-angle defaults to 120");
            this.wall(false);
            this.turnAttacker(180.0F);
        }, () -> {
            this.expectBlurred(this.attackerConnection, "attacker turned away");
            this.expectExact(this.bystanderConnection, "bystander facing");
        });
        // The bystander's test for the totem pop spends the 1-lookup budget; the splash has its own answer, so the
        // attacker's is decided after the budget ran out
        this.perceptionCase("facing: out of budget, a viewer turned away still gets the hidden versions", () -> {
            this.revivalYml("perception-gate.block-checks-per-tick", 1);
            this.turnAttacker(180.0F);
        }, () -> this.expectBlurred(this.attackerConnection, "attacker turned away, budget spent"));
        this.perceptionCase("facing: view-angle 0 leaves only the line of sight", () -> {
            this.revivalYml("perception-gate.block-checks-per-tick", 24000);
            this.revivalYml("perception-gate.view-angle", 0.0);
            this.turnAttacker(180.0F);
        }, () -> {
            this.expectExact(this.attackerConnection, "attacker turned away, no facing rule");
            this.expectExact(this.bystanderConnection, "bystander");
        });
        // Frozen view: hands and the eating flag are held back from the attacker turned away, and sent once it turns back
        this.after(25, "facing: frozen view, turned away (setup)", () -> {
            this.reset(Items.DIAMOND_SWORD, 20);
            this.revivalYml("perception-gate.view-angle", 120.0);
            this.revivalYml("perception-gate.frozen-view.enabled", true);
            this.victim.snapTo(this.spawn.getX(), this.spawn.getY(), this.spawn.getZ() + 6.0, 180.0F, 0.0F);
            this.victim.getFoodData().setFoodLevel(10);
            this.victim.removeAllEffects();
            this.victim.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_SWORD));
            this.victim.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
            this.turnAttacker(180.0F);
        });
        this.after(4, "facing: frozen view, turned away (hands)", () -> {
            this.clearConnections();
            this.victim.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.GOLDEN_APPLE));
            this.victim.setItemInHand(InteractionHand.OFF_HAND, PotionContents.createItemStack(Items.SPLASH_POTION, Potions.HEALING));
        });
        this.after(3, "facing: frozen view, turned away (eat)", () -> {
            this.check(this.equipment(this.attackerConnection).isEmpty(), "no hand change reaches the attacker turned away " + this.equipment(this.attackerConnection));
            this.check(this.equipment(this.bystanderConnection).contains("mainhand=minecraft:golden_apple") && this.equipment(this.bystanderConnection).contains("offhand=minecraft:splash_potion"),
                "the bystander facing the victim gets both hands " + this.equipment(this.bystanderConnection));
            this.victim.startUsingItem(InteractionHand.MAIN_HAND);
        });
        this.after(3, "facing: frozen view, turned away (check)", () -> {
            this.check(this.victim.isUsingItem(), "the victim is eating");
            this.check(this.usingFlags(this.attackerConnection).isEmpty(), "no using flag reaches the attacker turned away " + this.usingFlags(this.attackerConnection));
            this.check(this.usingFlags(this.bystanderConnection).contains(true), "the bystander sees the eating start");
            this.check(this.frozenPairs() >= 1, "/revival status counts the frozen pair");
            this.clearConnections();
            this.turnAttacker(0.0F);
        });
        this.after(4, "facing: frozen view, turned back", () -> {
            this.check(this.equipment(this.attackerConnection).contains("mainhand=minecraft:golden_apple") && this.equipment(this.attackerConnection).contains("offhand=minecraft:splash_potion")
                && this.usingFlags(this.attackerConnection).contains(true), "the attacker has the hands and the eating flag within 4 ticks of turning back "
                + this.equipment(this.attackerConnection) + " " + this.usingFlags(this.attackerConnection));
            this.check(this.frozenPairs() == 0, "nothing stays frozen once it faces the victim");
            this.victim.stopUsingItem();
            this.victim.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_SWORD));
            this.victim.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
        });
        // Gated entities: a potion thrown almost straight up, and one dropped, where the attacker isn't looking
        this.after(3, "facing: a potion thrown where the attacker isn't looking", () -> {
            this.turnAttacker(180.0F);
            this.clearConnections();
            this.gatedPotion = new ThrownSplashPotion(this.level, this.victim, PotionContents.createItemStack(Items.SPLASH_POTION, Potions.HEALING));
            this.gatedPotion.setDeltaMovement(0.0, 1.2, 0.02);
            this.level.addFreshEntity(this.gatedPotion);
        });
        this.after(6, "facing: a potion thrown where the attacker isn't looking (in the air)", () -> {
            final ClientboundAddEntityPacket seen = addPacket(this.bystanderConnection, this.gatedPotion.getId());
            this.check(seen != null && seen.getData() == this.victim.getId(), "the bystander facing the thrower gets the potion, naming the thrower");
            this.check(!this.gatedPotion.isRemoved() && addPacket(this.attackerConnection, this.gatedPotion.getId()) == null, "the attacker turned away gets no potion while it flies");
            this.turnAttacker(0.0F);
        });
        this.after(3, "facing: a potion thrown where the attacker isn't looking (turned toward it)", () -> {
            this.check(!this.gatedPotion.isRemoved() && addPacket(this.attackerConnection, this.gatedPotion.getId()) != null, "the attacker gets it within 3 ticks of turning toward it");
            this.gatedPotion.discard();
        });
        this.after(1, "facing: a potion dropped where the attacker isn't looking", () -> {
            this.turnAttacker(180.0F);
            this.clearConnections();
            this.gatedItem = this.dropItem(Items.POTION);
            this.check(addPacket(this.bystanderConnection, this.gatedItem.getId()) != null, "the bystander facing it gets it at once");
            this.check(addPacket(this.attackerConnection, this.gatedItem.getId()) == null, "the attacker turned away does not");
        });
        this.after(12, "facing: a potion dropped where the attacker isn't looking (still turned away)", () -> {
            this.check(addPacket(this.attackerConnection, this.gatedItem.getId()) == null, "still not sent to the attacker turned away");
            this.turnAttacker(0.0F);
        });
        this.after(5, "facing: a potion dropped where the attacker isn't looking (turned toward it)", () -> {
            this.check(addPacket(this.attackerConnection, this.gatedItem.getId()) != null, "sent within 5 ticks of the attacker turning toward it");
            this.attackerConnection.sent.clear();
            this.turnAttacker(180.0F);
        });
        this.after(9, "facing: a potion dropped where the attacker isn't looking (turned away again, brief)", () ->
            this.check(!removedId(this.attackerConnection, this.gatedItem.getId()), "not taken away within 9 ticks of turning away"));
        this.after(16, "facing: a potion dropped where the attacker isn't looking (turned away again)", () -> {
            this.check(removedId(this.attackerConnection, this.gatedItem.getId()), "taken away after two failed tests in a row");
            this.check(!removedId(this.bystanderConnection, this.gatedItem.getId()), "never taken away from the bystander facing it");
            this.gatedItem.discard();
        });
        this.after(1, "facing: teardown", () -> {
            this.turnAttacker(0.0F);
            this.revivalYml("perception-gate.frozen-view.enabled", false);
            this.revivalYml("perception-gate.enabled", false);
            this.revivalYml("perception-gate.near-radius", 8.0);
        });
    }

    // The attacker at its spawn: yaw 0 faces the victim at +z, yaw 180 turns its back
    private void turnAttacker(final float yaw) {
        this.attacker.snapTo(this.spawn.getX(), this.spawn.getY(), this.spawn.getZ(), yaw, 0.0F);
    }

    private void handRun(final String name, final boolean gate, final boolean frozen, final boolean wall) {
        this.after(1, "frozen view: hands, " + name, () -> {
            this.revivalYml("perception-gate.enabled", gate);
            this.revivalYml("perception-gate.frozen-view.enabled", frozen);
            this.wall(wall);
            this.victim.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_SWORD));
        });
        this.after(4, "frozen view: hands, " + name + " (potion)", () -> {
            this.clearConnections();
            this.victim.setItemInHand(InteractionHand.MAIN_HAND, PotionContents.createItemStack(Items.SPLASH_POTION, Potions.HEALING));
        });
        this.after(2, "frozen view: hands, " + name + " (thrown)", () -> this.victim.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY));
        this.after(2, "frozen view: hands, " + name + " (sword)", () -> this.victim.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_SWORD)));
        this.after(2, "frozen view: hands, " + name + " (record)", () -> {
            this.handRuns.put(name, this.equipment(this.attackerConnection));
            this.handRuns.put(name + " bystander", this.equipment(this.bystanderConnection));
        });
    }

    private void eat(final String name, final Item food, final boolean particles) {
        this.after(1, "frozen view: eating " + name + " behind the wall", () -> {
            this.victim.getFoodData().setFoodLevel(10);
            this.victim.removeAllEffects(); // the pop's, so the apple's are new
            this.victim.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(food));
        });
        this.after(2, "frozen view: eating " + name + " behind the wall (start)", () -> {
            this.clearConnections();
            this.victim.startUsingItem(InteractionHand.MAIN_HAND);
            this.check(this.victim.isUsingItem(), "the victim eats");
            // 26.x sends the hand again when use starts; unchanged, it would only tell the attacker when the meal began
            this.check(this.equipment(this.attackerConnection).isEmpty() && this.equipment(this.bystanderConnection).isEmpty(),
                "the use start sends an unchanged hand to nobody " + this.equipment(this.attackerConnection) + " " + this.equipment(this.bystanderConnection));
        });
        this.after(45, "frozen view: eating " + name + " behind the wall (check)", () -> {
            this.check(!this.victim.isUsingItem(), "the victim finished eating");
            this.check(this.usingFlags(this.attackerConnection).isEmpty(), "no using-flag change reaches the attacker " + this.usingFlags(this.attackerConnection));
            this.check(this.particleValues(this.attackerConnection) == 0, "no effect particles reach the attacker");
            this.check(this.usingFlags(this.bystanderConnection).contains(true) && this.usingFlags(this.bystanderConnection).contains(false), "the bystander sees the eating start and stop");
            this.check(this.usingFlags(this.victimConnection).contains(true), "the victim's own client still gets its flags");
            if (particles) {
                this.check(this.particleValues(this.bystanderConnection) > 0, "the bystander gets the new particles");
            }
        });
    }

    // 26.x sends the hand's item again when use starts, so a client reads the use from the right item. Under frozen
    // view a hand that changed in that tick goes out at once, as the hand change it is
    private void useStartWithNewHand() {
        final String name = "frozen view: use start in the tick the hand changed";
        this.after(2, name, () -> {
            this.victim.getFoodData().setFoodLevel(10);
            this.clearConnections();
            this.victim.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.GOLDEN_APPLE));
            this.victim.startUsingItem(InteractionHand.MAIN_HAND);
            this.check(this.equipment(this.bystanderConnection).equals(List.of("mainhand=minecraft:golden_apple")),
                "the bystander has the new hand before the using flag " + this.equipment(this.bystanderConnection));
            this.check(this.equipment(this.attackerConnection).isEmpty(), "the attacker behind the wall gets nothing " + this.equipment(this.attackerConnection));
        });
        this.after(2, name + " (stop)", () -> {
            this.victim.stopUsingItem();
            this.victim.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        });
    }

    // With item obfuscation a durability loss is never sent, so the hand on record is a step behind the real one.
    // To other players it is the same hand: sending it at use start would only tell the attacker when the bow was drawn.
    // The hands are set in the open first, so the attacker's hand isn't frozen and nothing else holds the packet back
    private void useStartWithWornHand() {
        final String name = "frozen view: use start with a hand whose wear was never sent";
        this.handsThenWall(name, true, () -> {
            this.itemObfuscation(true);
            this.victim.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BOW));
        });
        this.after(2, name + " (wear)", () -> {
            this.check(this.equipment(this.attackerConnection).equals(List.of("mainhand=minecraft:bow")), name + ": an unlisted hand reaches the attacker behind the wall " + this.equipment(this.attackerConnection));
            this.clearConnections();
            this.victim.getMainHandItem().setDamageValue(3);
        });
        this.after(2, name + " (use)", () -> {
            this.check(this.equipment(this.attackerConnection).isEmpty() && this.equipment(this.bystanderConnection).isEmpty(),
                name + ": the bow's wear reaches nobody " + this.equipment(this.attackerConnection) + " " + this.equipment(this.bystanderConnection));
            this.victim.startUsingItem(InteractionHand.MAIN_HAND);
            this.check(this.victim.isUsingItem(), name + ": the victim draws the bow");
            this.check(this.equipment(this.attackerConnection).isEmpty() && this.equipment(this.bystanderConnection).isEmpty(),
                name + ": the use start sends the worn bow to nobody " + this.equipment(this.attackerConnection) + " " + this.equipment(this.bystanderConnection));
        });
        this.after(3, name + " (stop)", () -> {
            this.check(this.usingFlags(this.attackerConnection).isEmpty() && this.usingFlags(this.bystanderConnection).contains(true),
                name + ": the draw shows to the bystander only " + this.usingFlags(this.attackerConnection) + " " + this.usingFlags(this.bystanderConnection));
            this.victim.stopUsingItem();
            this.itemObfuscation(false);
        });
    }

    // 26.x's Freezing effect: its particles ride with the other effects', its shake on the frozen ticks
    private void freezing() {
        final String name = "frozen view: Freezing behind the wall";
        this.after(2, name, () -> {
            this.victim.removeAllEffects();
            this.clearConnections();
            this.victim.setTicksFrozen(this.victim.getTicksRequiredToFreeze() - 6);
            this.victim.addEffect(new MobEffectInstance(MobEffects.FREEZING, 600));
        });
        this.after(12, name + " (check)", () -> {
            final int full = this.victim.getTicksRequiredToFreeze();
            final List<Integer> seen = this.frozenTicks(this.bystanderConnection);
            this.check(this.victim.isFullyFrozen(), "the victim is fully frozen (" + this.victim.getTicksFrozen() + " of " + full + ")");
            this.check(this.frozenTicks(this.attackerConnection).isEmpty() && this.particleValues(this.attackerConnection) == 0,
                "neither the Freezing particles nor the frozen ticks reach the attacker " + this.frozenTicks(this.attackerConnection));
            this.check(!seen.isEmpty() && seen.getLast() == full && seen.size() <= 2, "the bystander gets the shake, and not a value a tick while it builds " + seen);
            this.check(this.frozenTicks(this.victimConnection).size() >= 5, "the victim's own client gets every value " + this.frozenTicks(this.victimConnection));
            this.clearConnections();
            this.victim.removeAllEffects();
        });
        this.after(4, name + " (thaw)", () -> {
            final List<Integer> seen = this.frozenTicks(this.bystanderConnection);
            this.check(!seen.isEmpty() && seen.getLast() < this.victim.getTicksRequiredToFreeze() && seen.size() <= 2, "the bystander sees the shake stop " + seen);
            this.check(this.frozenTicks(this.attackerConnection).isEmpty(), "the thaw doesn't reach the attacker either " + this.frozenTicks(this.attackerConnection));
            this.victim.setTicksFrozen(0);
        });
    }

    // The victim walks out from behind the wall, eating with a potion in its off hand; the catch-up must not lag the line
    private void walkIntoView() {
        this.after(1, "frozen view: walking into view", () -> {
            this.wall(true);
            this.bystander.snapTo(this.spawn.getX() - 6.0, this.spawn.getY(), this.spawn.getZ() + 6.0, 270.0F, 0.0F);
            this.victim.getFoodData().setFoodLevel(10);
            this.victim.snapTo(this.spawn.getX(), this.spawn.getY(), this.spawn.getZ() + 6.0, 180.0F, 0.0F);
            this.victim.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.GOLDEN_APPLE));
            this.victim.setItemInHand(InteractionHand.OFF_HAND, PotionContents.createItemStack(Items.SPLASH_POTION, Potions.HEALING));
        });
        this.after(4, "frozen view: walking into view (eat)", () -> {
            this.check(this.equipment(this.attackerConnection).isEmpty() || !this.equipment(this.attackerConnection).contains("offhand=minecraft:splash_potion"), "the off-hand potion is withheld behind the wall");
            this.clearConnections();
            this.victim.startUsingItem(InteractionHand.MAIN_HAND);
            this.walkCatchUp = -1;
            this.walkClear = -1;
        });
        for (int tick = 1; tick <= 20; tick++) {
            final int elapsed = tick;
            this.after(1, "frozen view: walking into view (tick " + tick + ")", () -> {
                // Packets from the last tick and the position they were sent for, before this tick's step
                if (this.walkCatchUp < 0 && this.equipment(this.attackerConnection).contains("offhand=minecraft:splash_potion")
                    && this.equipment(this.attackerConnection).contains("mainhand=minecraft:golden_apple") && this.usingFlags(this.attackerConnection).contains(true)) {
                    this.walkCatchUp = elapsed;
                }
                if (this.walkClear < 0 && this.eyeLineClear()) {
                    this.walkClear = elapsed;
                }
                this.victim.snapTo(this.victim.getX() + 0.5, this.victim.getY(), this.victim.getZ(), 180.0F, 0.0F);
            });
        }
        this.after(1, "frozen view: walking into view (check)", () -> {
            this.check(this.victim.isUsingItem(), "still eating when it came into view");
            this.check(this.walkClear > 0, "the line cleared on tick " + this.walkClear);
            this.check(this.walkCatchUp > 0 && this.walkCatchUp <= this.walkClear, "the attacker had the hands and using flag by tick " + this.walkCatchUp + ", the line cleared on tick " + this.walkClear);
            this.victim.stopUsingItem();
            this.victim.snapTo(this.spawn.getX(), this.spawn.getY(), this.spawn.getZ() + 6.0, 180.0F, 0.0F);
        });
    }

    // Unpairs the victim from the attacker and pairs it again, holding a potion, eating and with effects
    private void pairing() {
        for (final boolean wall : new boolean[] {false, true}) {
            final String name = wall ? "behind the wall" : "in the open";
            this.after(4, "frozen view: a new viewer " + name, () -> {
                this.wall(wall);
                this.victim.getFoodData().setFoodLevel(10);
                this.victim.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.GOLDEN_APPLE));
                this.victim.setItemInHand(InteractionHand.OFF_HAND, PotionContents.createItemStack(Items.SPLASH_POTION, Potions.HEALING));
                this.victim.addEffect(new MobEffectInstance(MobEffects.SPEED, 600));
                this.victim.startUsingItem(InteractionHand.MAIN_HAND);
                this.attacker.getBukkitEntity().hidePlayer(this, this.victim.getBukkitEntity());
            });
            this.after(2, "frozen view: a new viewer " + name + " (pair)", () -> {
                this.check(removed(this.attackerConnection, this.victim), "unpaired");
                this.clearConnections();
                this.attacker.getBukkitEntity().showPlayer(this, this.victim.getBukkitEntity());
            });
            this.after(1, "frozen view: a new viewer " + name + " (check)", () -> {
                this.check(spawned(this.attackerConnection, this.victim), "paired again");
                final List<String> hands = this.equipment(this.attackerConnection);
                if (wall) {
                    this.check(!hands.contains("offhand=minecraft:splash_potion") && !hands.contains("mainhand=minecraft:golden_apple"), "neutral hands behind the wall " + hands);
                    this.check(!this.usingFlags(this.attackerConnection).contains(true) && this.particleValues(this.attackerConnection) == this.emptyParticleValues(this.attackerConnection),
                        "no using flag and no particles behind the wall");
                } else {
                    this.check(hands.contains("offhand=minecraft:splash_potion") && hands.contains("mainhand=minecraft:golden_apple"), "the real hands within a tick in the open " + hands);
                    this.check(this.usingFlags(this.attackerConnection).contains(true) && this.particleValues(this.attackerConnection) > this.emptyParticleValues(this.attackerConnection),
                        "the real using flag and particles within a tick in the open");
                }
                this.victim.stopUsingItem();
                this.victim.removeAllEffects();
            });
        }
        this.after(1, "frozen view: a new viewer behind the wall is caught up in the open", () -> {
            this.clearConnections();
            this.wall(false);
        });
        this.after(6, "frozen view: a new viewer behind the wall is caught up in the open (check)", () -> {
            final List<String> hands = this.equipment(this.attackerConnection);
            this.check(hands.contains("offhand=minecraft:splash_potion") && hands.contains("mainhand=minecraft:golden_apple"), "caught up on the hands " + hands);
            this.check(this.frozenPairs() == 0, "nothing stays frozen");
        });
    }

    private int scrollTests;

    // Hands set in the open, then the wall (or not), so nothing is frozen when the scrolling starts
    private void handsThenWall(final String name, final boolean wall, final Runnable then) {
        this.after(1, name + " (hands)", () -> {
            this.victim.stopUsingItem();
            this.victim.removeAllEffects();
            this.wall(false);
            this.victim.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_SWORD));
            this.victim.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
        });
        this.after(8, name + " (wall)", () -> this.wall(wall));
        this.after(4, name + " (start)", () -> {
            this.check(this.frozenPairs() == 0, name + ": nothing frozen to start with");
            this.clearConnections();
            this.scrollTests = 0;
            then.run();
        });
    }

    // Scrolling between two unlisted items: every change is sent, and frozen view runs no test
    private void scrollRun(final String where, final boolean wall) {
        final String name = "frozen view: scrolling unlisted items " + where;
        this.handsThenWall(name, wall, () -> { });
        for (int i = 1; i <= 20; i++) {
            final boolean axe = i % 2 == 1;
            this.after(1, name + " (scroll " + i + ")", () -> {
                this.scrollTests += this.frozenTestsLastTick();
                this.victim.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(axe ? Items.STONE_AXE : Items.DIAMOND_SWORD));
            });
        }
        this.after(2, name + " (check)", () -> {
            this.scrollTests += this.frozenTestsLastTick();
            final long sent = this.equipment(this.attackerConnection).stream().filter(slot -> slot.startsWith("mainhand=")).count();
            this.check(sent == 20, name + ": the attacker gets all 20 changes (got " + sent + ")");
            this.check(this.scrollTests == 0, name + ": frozen view ran no test (ran " + this.scrollTests + ")");
        });
    }

    // Once a hand is frozen, more changes to it cost no test beyond the cadence retests (every 2 ticks at this distance)
    private void frozenScroll() {
        final String name = "frozen view: scrolling a frozen hand";
        this.handsThenWall(name, true, () -> this.victim.setItemInHand(InteractionHand.MAIN_HAND, PotionContents.createItemStack(Items.SPLASH_POTION, Potions.HEALING)));
        this.after(2, name + " (frozen)", () -> {
            this.check(this.frozenPairs() >= 1, name + ": the potion froze the hand");
            this.scrollTests = 0;
        });
        for (int i = 1; i <= 20; i++) {
            final boolean axe = i % 2 == 1;
            final boolean first = i == 1;
            this.after(1, name + " (scroll " + i + ")", () -> {
                if (!first) {
                    this.scrollTests += this.frozenTestsLastTick();
                }
                // Neither is the sword the attacker has, which would unfreeze the hand silently
                this.victim.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(axe ? Items.STONE_AXE : Items.BOW));
            });
        }
        this.after(1, name + " (check)", () -> {
            this.scrollTests += this.frozenTestsLastTick();
            this.check(this.equipment(this.attackerConnection).stream().noneMatch(slot -> slot.startsWith("mainhand=")),
                name + ": nothing reaches the attacker " + this.equipment(this.attackerConnection));
            this.check(this.scrollTests >= 5 && this.scrollTests <= 12, name + ": " + this.scrollTests + " tests over 20 changes in 20 ticks, only the cadence retests (every 2 ticks), not one per change");
            this.check(this.frozenPairs() >= 1, name + ": still frozen behind the wall");
        });
    }

    private long comparedBefore;

    // Sword, potion, then the same sword damaged: with item obfuscation the viewer can't tell, so the hand unfreezes silently
    private void damagedSword(final boolean obfuscation) {
        final String name = "frozen view: sword, potion, damaged sword, item obfuscation " + (obfuscation ? "on" : "off");
        // The bystander behind the wall too: two viewers frozen by the same change share one comparison
        this.after(1, name + " (bystander behind the wall)", () -> this.bystander.snapTo(this.spawn.getX() + 2.0, this.spawn.getY(), this.spawn.getZ(), 0.0F, 0.0F));
        this.handsThenWall(name, true, () -> {
            this.itemObfuscation(obfuscation);
            this.victim.setItemInHand(InteractionHand.MAIN_HAND, PotionContents.createItemStack(Items.SPLASH_POTION, Potions.HEALING));
        });
        this.after(2, name + " (damaged sword)", () -> {
            final ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
            sword.setDamageValue(100);
            this.comparedBefore = gg.hcfr.revival.obfuscator.EquipmentUpdates.compared();
            this.victim.setItemInHand(InteractionHand.MAIN_HAND, sword);
        });
        this.after(2, name + " (check)", () -> {
            this.check(this.equipment(this.attackerConnection).isEmpty(), name + ": nothing reaches the attacker " + this.equipment(this.attackerConnection));
            final long compares = gg.hcfr.revival.obfuscator.EquipmentUpdates.compared() - this.comparedBefore;
            this.check(compares == (obfuscation ? 1 : 0), name + ": " + (obfuscation ? "one byte compare for the two viewers behind the wall, not one each" : "no byte compare") + " (" + compares + ")");
            if (obfuscation) {
                this.check(this.frozenPairs() == 0, name + ": back to what the attacker has, unfrozen");
            } else {
                this.check(this.frozenPairs() >= 1, name + ": the durability shows, so it stays frozen");
            }
            this.clearConnections();
            this.wall(false);
        });
        this.after(8, name + " (open)", () -> {
            final List<String> hands = this.equipment(this.attackerConnection);
            this.check(obfuscation ? hands.isEmpty() : hands.equals(List.of("mainhand=minecraft:diamond_sword")), name + ": in the open, " + (obfuscation ? "nothing to catch up " : "caught up ") + hands);
            this.check(this.frozenPairs() == 0, name + ": nothing stays frozen");
            this.itemObfuscation(false);
            this.bystander.snapTo(this.spawn.getX() + 6.0, this.spawn.getY(), this.spawn.getZ() + 6.0, 90.0F, 0.0F);
        });
    }

    // Two viewers frozen on the same hand at different times, each on another potion: an answer worked out for one
    // viewer's snapshot must not be reused for the other's
    private void twoSnapshots() {
        final String name = "frozen view: two viewers, two snapshots";
        this.handsThenWall(name, false, () -> this.victim.setItemInHand(InteractionHand.MAIN_HAND, PotionContents.createItemStack(Items.SPLASH_POTION, Potions.HEALING)));
        this.after(4, name + " (wall)", () -> this.wall(true));
        // Only the attacker is behind the wall: it is frozen on the healing potion
        this.after(4, name + " (second potion)", () -> this.victim.setItemInHand(InteractionHand.MAIN_HAND, PotionContents.createItemStack(Items.SPLASH_POTION, Potions.HARMING)));
        this.after(2, name + " (bystander behind the wall)", () -> this.bystander.snapTo(this.spawn.getX() + 2.0, this.spawn.getY(), this.spawn.getZ(), 0.0F, 0.0F));
        // Now the bystander too: it is frozen on the harming potion
        this.after(2, name + " (sword)", () -> this.victim.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_SWORD)));
        this.after(2, name + " (back to the first potion)", () -> {
            this.check(this.frozenPairs() == 2, name + ": both viewers are frozen (" + this.frozenPairs() + ")");
            this.clearConnections();
            this.victim.setItemInHand(InteractionHand.MAIN_HAND, PotionContents.createItemStack(Items.SPLASH_POTION, Potions.HEALING));
        });
        this.after(2, name + " (check)", () -> {
            this.check(this.equipment(this.attackerConnection).isEmpty() && this.equipment(this.bystanderConnection).isEmpty(),
                name + ": nothing reaches either viewer behind the wall " + this.equipment(this.attackerConnection) + " " + this.equipment(this.bystanderConnection));
            this.check(this.frozenPairs() == 1, name + ": the attacker has that potion and is unfrozen, the bystander has the other and stays frozen (" + this.frozenPairs() + ")");
            this.clearConnections();
            this.wall(false);
        });
        this.after(8, name + " (open)", () -> {
            this.check(this.equipment(this.attackerConnection).isEmpty(), name + ": the attacker has nothing to catch up " + this.equipment(this.attackerConnection));
            this.check(this.equipment(this.bystanderConnection).equals(List.of("mainhand=minecraft:splash_potion")),
                name + ": the bystander is caught up on the hand " + this.equipment(this.bystanderConnection));
            this.check(this.frozenPairs() == 0, name + ": nothing stays frozen");
            this.bystander.snapTo(this.spawn.getX() + 6.0, this.spawn.getY(), this.spawn.getZ() + 6.0, 90.0F, 0.0F);
        });
    }

    // A hand swap (F) behind the wall: vanilla's swap event would reach every tracker and leave frozen view's record of the hands the wrong way round
    private void handSwap() {
        final String apple = "frozen view: a golden apple swapped to the off hand";
        this.handsThenWall(apple, true, () -> this.victim.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.GOLDEN_APPLE)));
        this.after(2, apple + " (swap)", () -> {
            this.clearConnections();
            this.swapHands();
        });
        this.after(2, apple + " (check)", () -> {
            this.check(this.equipment(this.attackerConnection).isEmpty() && this.entityEvents(this.attackerConnection, EntityEvent.SWAP_HANDS) == 0,
                apple + ": nothing reaches the attacker behind the wall " + this.equipment(this.attackerConnection));
            this.check(this.equipment(this.bystanderConnection).equals(List.of("mainhand=minecraft:air", "offhand=minecraft:golden_apple")),
                apple + ": the bystander in the open gets both hands " + this.equipment(this.bystanderConnection));
            this.clearConnections();
            this.wall(false);
        });
        this.after(8, apple + " (open)", () -> {
            final List<String> hands = this.equipment(this.attackerConnection);
            this.check(hands.contains("mainhand=minecraft:air") && hands.contains("offhand=minecraft:golden_apple") && !hands.contains("mainhand=minecraft:golden_apple"),
                apple + ": the attacker is caught up on the hands as they are " + hands);
            this.check(this.frozenPairs() == 0, apple + ": nothing stays frozen");
        });
        final String totem = "frozen view: a totem swapped to the off hand";
        this.handsThenWall(totem, true, () -> this.victim.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.TOTEM_OF_UNDYING)));
        this.after(2, totem + " (swap)", () -> {
            this.clearConnections();
            this.swapHands();
        });
        this.after(2, totem + " (lost)", () -> {
            this.check(this.equipment(this.attackerConnection).equals(List.of("offhand=minecraft:totem_of_undying")) && this.entityEvents(this.attackerConnection, EntityEvent.SWAP_HANDS) == 0,
                totem + ": the attacker behind the wall gets the off hand's totem and no swap event " + this.equipment(this.attackerConnection));
            this.clearConnections();
            this.victim.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
        });
        this.after(2, totem + " (check)", () -> {
            this.check(this.equipment(this.attackerConnection).isEmpty(), totem + ": its loss from the off hand doesn't reach the attacker " + this.equipment(this.attackerConnection));
            this.clearConnections();
            this.wall(false);
        });
        this.after(8, totem + " (open)", () -> {
            final List<String> hands = this.equipment(this.attackerConnection);
            this.check(hands.contains("mainhand=minecraft:air") && hands.contains("offhand=minecraft:air"), totem + ": the attacker is caught up on both empty hands " + hands);
            this.check(this.frozenPairs() == 0, totem + ": nothing stays frozen");
        });
    }

    // What the swap-hands key does: ServerGamePacketListenerImpl.handlePlayerAction, SWAP_ITEM_WITH_OFFHAND
    private void swapHands() {
        final ItemStack off = this.victim.getItemInHand(InteractionHand.OFF_HAND);
        this.victim.setItemInHand(InteractionHand.OFF_HAND, this.victim.getItemInHand(InteractionHand.MAIN_HAND));
        this.victim.setItemInHand(InteractionHand.MAIN_HAND, off);
    }

    // Frozen view turned off while a player eats: a viewer paired afterwards gets the real using flag, not the one from before the meal
    private void switchedOff() {
        final String name = "frozen view: turned off mid-meal";
        this.handsThenWall(name, false, () -> {
            this.victim.getFoodData().setFoodLevel(10);
            this.victim.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BREAD));
        });
        this.after(2, name + " (eat)", () -> this.victim.startUsingItem(InteractionHand.MAIN_HAND));
        this.after(2, name + " (off)", () -> {
            this.revivalYml("perception-gate.frozen-view.enabled", false);
            this.attacker.getBukkitEntity().hidePlayer(this, this.victim.getBukkitEntity());
        });
        this.after(2, name + " (pair)", () -> {
            this.clearConnections();
            this.attacker.getBukkitEntity().showPlayer(this, this.victim.getBukkitEntity());
        });
        this.after(1, name + " (check)", () -> {
            this.check(this.victim.isUsingItem() && spawned(this.attackerConnection, this.victim), name + ": paired again while still eating");
            this.check(this.usingFlags(this.attackerConnection).contains(true), name + ": the new viewer gets the real using flag " + this.usingFlags(this.attackerConnection));
            this.victim.stopUsingItem();
        });
    }

    // Frozen view's tests of the last tick, from /revival status
    private int frozenTestsLastTick() {
        return gg.hcfr.revival.obfuscator.PerceptionGate.stats().frozenTests();
    }

    // The victim's equipment slots in what a connection got, in order, as "slot=item"
    private List<String> equipment(final RecordingConnection connection) {
        final List<String> slots = new java.util.ArrayList<>();
        for (final Packet<?> packet : this.flatten(connection)) {
            if (packet instanceof final ClientboundSetEquipmentPacket equipment && equipment.getEntity() == this.victim.getId()) {
                for (final var pair : equipment.getSlots()) {
                    if (pair.getFirst() == EquipmentSlot.MAINHAND || pair.getFirst() == EquipmentSlot.OFFHAND) {
                        slots.add(pair.getFirst().getName() + "=" + net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(pair.getSecond().getItem()));
                    }
                }
            }
        }
        return slots;
    }

    // The victim's using-item bit in each flags value a connection got
    private List<Boolean> usingFlags(final RecordingConnection connection) {
        final List<Boolean> using = new java.util.ArrayList<>();
        final int id = dataId("DATA_LIVING_ENTITY_FLAGS");
        for (final var value : this.dataValues(connection)) {
            if (value.id() == id) {
                using.add(((Byte) value.value() & 1) != 0);
            }
        }
        return using;
    }

    // The victim's frozen ticks in each data value a connection got
    private List<Integer> frozenTicks(final RecordingConnection connection) {
        final int id = net.minecraft.world.entity.Entity.DATA_TICKS_FROZEN.id();
        return this.dataValues(connection).stream().filter(value -> value.id() == id).map(value -> (Integer) value.value()).toList();
    }

    private int particleValues(final RecordingConnection connection) {
        final int id = dataId("DATA_EFFECT_PARTICLES");
        return (int) this.dataValues(connection).stream().filter(value -> value.id() == id).count();
    }

    private int emptyParticleValues(final RecordingConnection connection) {
        final int id = dataId("DATA_EFFECT_PARTICLES");
        return (int) this.dataValues(connection).stream().filter(value -> value.id() == id && ((List<?>) value.value()).isEmpty()).count();
    }

    private List<net.minecraft.network.syncher.SynchedEntityData.DataValue<?>> dataValues(final RecordingConnection connection) {
        final List<net.minecraft.network.syncher.SynchedEntityData.DataValue<?>> values = new java.util.ArrayList<>();
        for (final Packet<?> packet : this.flatten(connection)) {
            if (packet instanceof final net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket data && data.id() == this.victim.getId()) {
                values.addAll(data.packedItems());
            }
        }
        return values;
    }

    private List<Packet<?>> flatten(final RecordingConnection connection) {
        final List<Packet<?>> packets = new java.util.ArrayList<>();
        for (final Packet<?> packet : connection.sent) {
            if (packet instanceof final ClientboundBundlePacket bundle) {
                bundle.subPackets().forEach(packets::add);
            } else {
                packets.add(packet);
            }
        }
        return packets;
    }

    private static int dataId(final String field) {
        try {
            final java.lang.reflect.Field accessor = net.minecraft.world.entity.LivingEntity.class.getDeclaredField(field);
            accessor.setAccessible(true);
            return ((net.minecraft.network.syncher.EntityDataAccessor<?>) accessor.get(null)).id();
        } catch (final ReflectiveOperationException failure) {
            throw new IllegalStateException(failure);
        }
    }

    // The frozen pairs of the last tick, from /revival status
    private int frozenPairs() {
        return gg.hcfr.revival.obfuscator.PerceptionGate.stats().frozenPairs();
    }

    // The gated-entity tests of the last tick, from /revival status
    private int entityTestsLastTick() {
        return gg.hcfr.revival.obfuscator.PerceptionGate.stats().entityTests();
    }

    // The victim throws a splash potion almost straight up from behind the wall; records, tick by tick, who gets it when
    private void potionThrow(final String name, final boolean gate, final double up) {
        this.after(1, "gated entities: thrown potion, " + name, () -> {
            this.revivalYml("perception-gate.enabled", gate);
            this.clearConnections();
            java.util.Arrays.fill(this.potionSpawnTick, -1);
            java.util.Arrays.fill(this.potionOwner, -1);
            this.potionClearTick = -1;
            this.potionGoneTick = -1;
            this.launchShooter = null;
            this.splashShooter = null;
            this.gatedPotion = new ThrownSplashPotion(this.level, this.victim, PotionContents.createItemStack(Items.SPLASH_POTION, Potions.HEALING));
            this.gatedPotion.setDeltaMovement(0.0, up, 0.02);
            this.level.addFreshEntity(this.gatedPotion);
            this.recordPotion(0);
        });
        for (int tick = 1; tick <= 70; tick++) {
            final int elapsed = tick;
            this.after(1, "gated entities: thrown potion, " + name + " (tick " + tick + ")", () -> this.recordPotion(elapsed));
        }
    }

    private void recordPotion(final int tick) {
        final RecordingConnection[] connections = {this.attackerConnection, this.victimConnection, this.bystanderConnection};
        for (int i = 0; i < connections.length; i++) {
            final ClientboundAddEntityPacket add = addPacket(connections[i], this.gatedPotion.getId());
            if (this.potionSpawnTick[i] < 0 && add != null) {
                this.potionSpawnTick[i] = tick;
                this.potionOwner[i] = add.getData();
            }
        }
        if (this.gatedPotion.isRemoved()) {
            if (this.potionGoneTick < 0) {
                this.potionGoneTick = tick;
            }
            return;
        }
        final var box = this.gatedPotion.getBoundingBox();
        if (this.potionClearTick < 0 && LineOfSight.blockedAt(new LineOfSight.LevelOccluder().reset(this.level),
            (box.minX + box.maxX) * 0.5, (box.minY + box.maxY) * 0.5, (box.minZ + box.maxZ) * 0.5,
            this.attacker.getX(), this.attacker.getEyeY(), this.attacker.getZ()) < 0) {
            this.potionClearTick = tick;
        }
    }

    private String potionResult() {
        return "spawn ticks attacker/thrower/bystander " + java.util.Arrays.toString(this.potionSpawnTick) + ", owners " + java.util.Arrays.toString(this.potionOwner)
            + ", clear tick " + this.potionClearTick + ", gone tick " + this.potionGoneTick;
    }

    // A still item at the victim's feet, dropped by the victim, that nobody picks up
    private ItemEntity dropItem(final Item item) {
        final ItemEntity entity = new ItemEntity(this.level, this.victim.getX(), this.victim.getY(), this.victim.getZ(), new ItemStack(item));
        entity.setThrower(this.victim);
        entity.setPickUpDelay(32767);
        entity.setDeltaMovement(Vec3.ZERO);
        this.level.addFreshEntity(entity);
        return entity;
    }

    private void clearConnections() {
        this.attackerConnection.sent.clear();
        this.victimConnection.sent.clear();
        this.bystanderConnection.sent.clear();
    }

    private static ClientboundAddEntityPacket addPacket(final RecordingConnection connection, final int id) {
        for (final Packet<?> packet : connection.sent) {
            if (packet instanceof final ClientboundAddEntityPacket add && add.getId() == id) {
                return add;
            }
            if (packet instanceof final ClientboundBundlePacket bundle) {
                for (final Packet<?> sub : bundle.subPackets()) {
                    if (sub instanceof final ClientboundAddEntityPacket add && add.getId() == id) {
                        return add;
                    }
                }
            }
        }
        return null;
    }

    private static boolean removedId(final RecordingConnection connection, final int id) {
        return connection.sent.stream().anyMatch(packet -> packet instanceof final ClientboundRemoveEntitiesPacket remove && remove.entityIds().contains(id));
    }

    // Places everyone and a potion on the ground in front of the victim (behind the wall, when there is one, and where
    // the victim and both viewers face it), then fires every gated event and checks the packets
    private void perceptionCase(final String name, final Runnable setup, final Runnable checks) {
        this.after(25, name + " (setup)", () -> {
            this.reset(Items.DIAMOND_SWORD, 20);
            this.victim.snapTo(this.spawn.getX(), this.spawn.getY(), this.spawn.getZ() + 6.0, 180.0F, 0.0F);
            this.bystander.snapTo(this.spawn.getX() + 2.0, this.spawn.getY(), this.spawn.getZ(), 0.0F, 0.0F);
            setup.run();
            this.perceptionItem = new ItemEntity(this.level, this.spawn.getX() + 2.0, this.spawn.getY(), this.spawn.getZ() + 4.5, new ItemStack(Items.POTION));
            this.perceptionItem.setPickUpDelay(200);
            this.level.addFreshEntity(this.perceptionItem);
        });
        this.after(5, name, () -> {
            this.attackerConnection.sent.clear();
            this.bystanderConnection.sent.clear();
            this.victimConnection.sent.clear();
            // Totem pop
            this.victim.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.TOTEM_OF_UNDYING));
            this.victim.setHealth(1.0F);
            this.victim.damageCooldownTime = 0;
            this.hurt(this.level.damageSources().magic(), 5.0F);
            this.check(this.victim.isAlive() && this.victim.getOffhandItem().isEmpty(), "the totem saved the victim");
            // Eating: a golden apple and bread, chew and finish sounds
            for (final Item food : new Item[] {Items.GOLDEN_APPLE, Items.BREAD}) {
                final ItemStack stack = new ItemStack(food);
                final Consumable consumable = stack.get(DataComponents.CONSUMABLE);
                consumable.emitParticlesAndSounds(this.victim.getRandom(), this.victim, stack, 16);
                stack.get(DataComponents.FOOD).onConsume(this.level, this.victim, stack, consumable);
            }
            // A splash potion the victim threw, splashing at their feet
            final ThrownSplashPotion potion = new ThrownSplashPotion(this.level, this.victim, PotionContents.createItemStack(Items.SPLASH_POTION, Potions.HEALING));
            potion.snapTo(this.victim.getX(), this.victim.getY(), this.victim.getZ());
            potion.splash(null);
            // The victim picks up the potion on the ground
            this.perceptionItem.setPickUpDelay(0);
            this.perceptionItem.snapTo(this.victim.getX(), this.victim.getY(), this.victim.getZ());
            this.perceptionItem.playerTouch(this.victim);
            this.check(this.perceptionItem.isRemoved(), "the victim picked up the potion");
            this.check(this.totemEvents(this.victimConnection) == 1, "the victim always gets its own totem pop");
            this.check(this.takes(this.victimConnection) == 1, "the picker always gets its own pickup animation");
            this.check(this.levelEvents(this.victimConnection) == 1, "the thrower always gets its own splash");
            checks.run();
            this.victim.setHealth(20.0F);
            this.victim.removeAllEffects();
        });
    }

    private void expectExact(final RecordingConnection connection, final String who) {
        this.check(this.totemEvents(connection) == 1 && this.sounds(connection, SoundEvents.TOTEM_USE).isEmpty(), who + " gets the totem pop and no separate sound");
        final List<ClientboundSoundPacket> eating = this.sounds(connection, SoundEvents.GENERIC_EAT.value());
        this.check(eating.size() == 4 && eating.stream().allMatch(this::atVictim), who + " gets 4 eating sounds at the victim (" + this.describe(eating) + ")");
        this.check(this.levelEvents(connection) == 1 && this.sounds(connection, SoundEvents.SPLASH_POTION_BREAK).isEmpty(), who + " gets the splash level event");
        this.check(this.breakEvents(connection) == 1, who + " gets the glass break as 26.x's own level event (" + this.breakEvents(connection) + ")");
        this.check(this.takes(connection) == 1, who + " sees the pickup animation");
    }

    private void expectBlurred(final RecordingConnection connection, final String who) {
        final List<ClientboundSoundPacket> totem = this.sounds(connection, SoundEvents.TOTEM_USE);
        this.check(this.totemEvents(connection) == 0, who + " gets no totem pop event");
        this.check(totem.size() == 1 && this.blurredOffset(totem.getFirst()), who + " hears the totem from within one 6x6x3 cell of the victim (" + this.describe(totem) + ")");
        final List<ClientboundSoundPacket> eating = this.sounds(connection, SoundEvents.GENERIC_EAT.value());
        this.check(eating.size() == 4 && eating.stream().allMatch(this::blurredOffset), who + " hears all 4 eating sounds, golden apple and bread alike, blurred (" + this.describe(eating) + ")");
        // The victim stands still, so every blurred sound this listener hears comes from the one point of its cell
        this.check(totem.size() == 1 && eating.stream().allMatch(sound -> sound.getX() == totem.getFirst().getX() && sound.getY() == totem.getFirst().getY() && sound.getZ() == totem.getFirst().getZ()),
            who + " hears every blurred sound from the same point");
        final List<ClientboundSoundPacket> breaks = this.sounds(connection, SoundEvents.SPLASH_POTION_BREAK);
        this.check(this.levelEvents(connection) == 0 && this.breakEvents(connection) == 0, who + " gets no splash level event");
        this.check(breaks.size() == 1 && this.blurredSplash(breaks.getFirst()), who + " hears the glass break from a blurred point, not from the splash point (" + this.describe(breaks) + ")");
        this.check(this.takes(connection) == 0, who + " sees no pickup animation");
    }

    private int totemEvents(final RecordingConnection connection) {
        return this.entityEvents(connection, EntityEvent.PROTECTED_FROM_DEATH);
    }

    private int entityEvents(final RecordingConnection connection, final byte id) {
        int count = 0;
        for (final Packet<?> packet : connection.sent) {
            if (packet instanceof final ClientboundEntityEventPacket event && event.getEventId() == id && event.getEntity(this.level) == this.victim) {
                count++;
            }
        }
        return count;
    }

    private int levelEvents(final RecordingConnection connection) {
        return this.levelEvents(connection, LevelEvent.PARTICLES_INSTANT_POTION_SPLASH, LevelEvent.PARTICLES_SPELL_POTION_SPLASH);
    }

    /** 26.x sends a splash's glass break as a level event of its own. */
    private int breakEvents(final RecordingConnection connection) {
        return this.levelEvents(connection, LevelEvent.SOUND_INSTANT_POTION_SPLASH, LevelEvent.SOUND_SPELL_POTION_SPLASH);
    }

    private int levelEvents(final RecordingConnection connection, final int instant, final int spell) {
        int count = 0;
        for (final Packet<?> packet : connection.sent) {
            if (packet instanceof final ClientboundLevelEventPacket event && (event.getType() == instant || event.getType() == spell)) {
                count++;
            }
        }
        return count;
    }

    private int takes(final RecordingConnection connection) {
        int count = 0;
        for (final Packet<?> packet : connection.sent) {
            if (packet instanceof final ClientboundTakeItemEntityPacket take && take.itemId() == this.perceptionItem.getId()) {
                count++;
            }
        }
        return count;
    }

    private List<ClientboundSoundPacket> sounds(final RecordingConnection connection, final net.minecraft.sounds.SoundEvent sound) {
        final List<ClientboundSoundPacket> sounds = new java.util.ArrayList<>();
        for (final Packet<?> packet : connection.sent) {
            if (packet instanceof final ClientboundSoundPacket played && played.getSound().value() == sound) {
                sounds.add(played);
            }
        }
        return sounds;
    }

    // Sound packets carry positions in eighths of a block
    private boolean atVictim(final ClientboundSoundPacket sound) {
        return Math.abs(sound.getX() - this.victim.getX()) < 0.2 && Math.abs(sound.getZ() - this.victim.getZ()) < 0.2;
    }

    // Within one cell (6 wide, 3 high) of the victim on each axis; y is blurred too, so it need not match
    private boolean blurredOffset(final ClientboundSoundPacket sound) {
        return Math.abs(sound.getX() - this.victim.getX()) < 6.0 + 0.2 && Math.abs(sound.getZ() - this.victim.getZ()) < 6.0 + 0.2
            && Math.abs(sound.getY() - this.victim.getY()) < 3.0 + 0.2;
    }

    // Within one cell of the splash point (the centre of the victim's block, where the exact sound would be) and not at it.
    // A sound packet's position is in eighths of a block, so a blurred point lands on it about once in 55,000
    private boolean blurredSplash(final ClientboundSoundPacket sound) {
        final double dx = Math.abs(sound.getX() - (this.victim.getBlockX() + 0.5));
        final double dy = Math.abs(sound.getY() - (this.victim.getBlockY() + 0.5));
        final double dz = Math.abs(sound.getZ() - (this.victim.getBlockZ() + 0.5));
        return dx < 6.0 + 0.2 && dy < 3.0 + 0.2 && dz < 6.0 + 0.2 && (dx > 0.01 || dy > 0.01 || dz > 0.01);
    }

    private String describe(final List<ClientboundSoundPacket> sounds) {
        final StringBuilder out = new StringBuilder();
        for (final ClientboundSoundPacket sound : sounds) {
            out.append(String.format(java.util.Locale.ROOT, "[%.2f %.2f %.2f]", sound.getX() - this.victim.getX(), sound.getY() - this.victim.getY(), sound.getZ() - this.victim.getZ()));
        }
        return out.length() == 0 ? "none" : "offsets " + out;
    }

    private boolean hurt(final DamageSource source, final float damage) {
        return this.victim.hurtServer(this.level, source, damage);
    }

    // An arrow from the attacker, flying at the victim
    private boolean arrow(final float damage) {
        final Arrow arrow = new Arrow(this.level, this.attacker, new ItemStack(Items.ARROW), new ItemStack(Items.BOW));
        arrow.setDeltaMovement(0.0, 0.0, 2.0);
        return this.hurt(this.level.damageSources().arrow(arrow, this.attacker), damage);
    }

    // Performance smoke test ---------------------------------------------------------------------------------------
    // None of the code ported from Leaf runs on an empty server, so a boot check proves nothing about it. This puts a
    // player among mobs at night and checks that spawning, the mob cap, pathing, despawning, random ticks, block
    // entities and entity activation still do their job, with the performance switches as the run's revival.yml has them.

    private static final int PERF_TICKS = 600;
    private static final double PERF_RING = 20.0;
    private static final int PERF_RANDOM_TICK_SPEED = 24;
    private int naturalSpawns;
    private final List<org.bukkit.entity.Entity> perfZombies = new java.util.ArrayList<>();
    private Location perfCentre;
    private org.bukkit.entity.Entity perfFarZombie;
    private double perfClosest = Double.MAX_VALUE;
    private int perfPeakMonsters;
    private final List<org.bukkit.block.Block> perfCacti = new java.util.ArrayList<>();
    private org.bukkit.block.Block perfFurnace;
    private final List<org.bukkit.entity.Entity> perfPiglins = new java.util.ArrayList<>();
    private org.bukkit.entity.Entity perfFarCow;
    private org.bukkit.entity.Entity perfStand;
    private boolean cancelShots;

    private void perfSuite() {
        final boolean expectOn = Boolean.getBoolean(PERF_ON_PROPERTY);
        final java.util.Map<String, Boolean> switches = gg.hcfr.revival.perf.Perf.applied().switches();
        this.check(switches.values().stream().allMatch(on -> on == expectOn), "every performance switch is " + (expectOn ? "on" : "off") + ": " + switches);

        final org.bukkit.World world = this.level.getWorld();
        // The middle of the spawn chunk. On a chunk border (the world spawn is on a corner) a shove moves the player to
        // the next chunk and back, and the area the mob cap counts moves with it
        this.perfCentre = new Location(world, (this.spawn.getBlockX() >> 4 << 4) + 8.5, this.spawn.getY(), (this.spawn.getBlockZ() >> 4 << 4) + 8.5);
        world.setTime(18000L); // midnight, so monsters spawn on the surface
        world.setDifficulty(org.bukkit.Difficulty.NORMAL);
        this.attackerConnection = new RecordingConnection();
        this.attacker = this.fakePlayer("RevivalPerf", this.attackerConnection);
        // Takes no damage but is still a target, so the zombies keep coming for the whole run
        this.attacker.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 20 * 600, 4));
        // Held in place: mobs shove the player around otherwise, which moves the area the mob cap counts
        this.getServer().getScheduler().runTaskTimer(this, () -> {
            this.attacker.snapTo(this.perfCentre.getX(), this.perfCentre.getY(), this.perfCentre.getZ(), 0.0F, 0.0F);
            this.attacker.doTick();
            for (final org.bukkit.entity.Entity zombie : this.perfZombies) {
                if (zombie.isValid()) {
                    this.perfClosest = Math.min(this.perfClosest, zombie.getLocation().distance(this.perfCentre));
                }
            }
            this.perfPeakMonsters = Math.max(this.perfPeakMonsters, this.attacker.mobCounts[net.minecraft.world.entity.MobCategory.MONSTER.ordinal()]);
        }, 1L, 1L);

        // The player has to land and the chunks around it load first: mobs summoned earlier fall or are unloaded
        this.after(80, "summon mobs around the player", () -> {
            for (int i = 0; i < 60; i++) {
                final double angle = Math.PI * 2.0 * i / 60.0;
                final Location at = this.perfCentre.clone().add(Math.cos(angle) * PERF_RING, 0.0, Math.sin(angle) * PERF_RING);
                switch (i % 3) {
                    case 0 -> this.perfZombies.add(world.spawnEntity(at, org.bukkit.entity.EntityType.ZOMBIE));
                    case 1 -> world.spawnEntity(at, org.bukkit.entity.EntityType.VILLAGER);
                    default -> world.spawnEntity(at, org.bukkit.entity.EntityType.COW);
                }
            }
            // Past the hard despawn range (128 blocks) of the only player, in a chunk that keeps ticking
            final Location far = this.perfCentre.clone().add(200.0, 0.0, 0.0);
            world.setChunkForceLoaded(far.getBlockX() >> 4, far.getBlockZ() >> 4, true);
            world.getChunkAt(far);
            this.perfFarZombie = world.spawnEntity(far, org.bukkit.entity.EntityType.ZOMBIE);
            this.check(this.perfFarZombie.isValid() && this.perfZombies.stream().allMatch(org.bukkit.entity.Entity::isValid), "20 zombies, 20 villagers and 20 cows stand " + PERF_RING + " blocks from the player");

            // A creeper next to the cacti or the furnace would decide the result
            this.level.getGameRules().set(net.minecraft.world.level.gamerules.GameRules.MOB_GRIEFING, false, this.level);
            // Random ticks: a cactus ages by one per random tick, whatever the light, so 64 of them count the ticks they
            // got. The speed is raised from 3 to make the count comparable, and kept low so that few reach age 8, where
            // a cactus may flower and stop. They fill the chunk two over from the player's, out of the zombies' way
            this.level.getGameRules().set(net.minecraft.world.level.gamerules.GameRules.RANDOM_TICK_SPEED, PERF_RANDOM_TICK_SPEED, this.level);
            for (int i = 0; i < 64; i++) {
                final org.bukkit.block.Block sand = this.perfCentre.clone().add(24 + (i % 8) * 2 + 1, -1.0, 24 + (i / 8) * 2 + 1).getBlock();
                sand.setType(org.bukkit.Material.SAND);
                sand.getRelative(org.bukkit.block.BlockFace.UP).setType(org.bukkit.Material.CACTUS);
                this.perfCacti.add(sand.getRelative(org.bukkit.block.BlockFace.UP));
            }
            // Block entities: a furnace smelts one item per 200 ticks
            this.perfFurnace = this.perfCentre.clone().add(0.0, 0.0, -6.0).getBlock();
            this.perfFurnace.setType(org.bukkit.Material.FURNACE);
            final org.bukkit.inventory.FurnaceInventory furnace = ((org.bukkit.block.Furnace) this.perfFurnace.getState(false)).getInventory();
            furnace.setFuel(new org.bukkit.inventory.ItemStack(org.bukkit.Material.COAL, 2));
            furnace.setSmelting(new org.bukkit.inventory.ItemStack(org.bukkit.Material.RAW_IRON, 8));
            // Mob AI: a piglin has a brain and isn't on the dab blacklist. Without AI they stand where they are put
            for (final double distance : new double[] {6.0, 30.0}) {
                final org.bukkit.entity.Piglin piglin = (org.bukkit.entity.Piglin) world.spawnEntity(this.perfCentre.clone().add(-distance, 0.0, 0.0), org.bukkit.entity.EntityType.PIGLIN);
                piglin.setAI(false);
                piglin.setImmuneToZombification(true);
                piglin.setRemoveWhenFarAway(false);
                piglin.getEquipment().setHelmet(null); // one in ten spawns wearing the golden helmet the player-path check puts on
                this.perfPiglins.add(piglin);
            }
            // Past every activation range (32 blocks at most), inside the simulation distance
            this.perfFarCow = world.spawnEntity(this.perfCentre.clone().add(0.0, 0.0, 60.0), org.bukkit.entity.EntityType.COW);

            // Fixes ported from Leaf. A bow shot a plugin cancels (a safe zone) keeps its arrow
            final ItemStack bow = new ItemStack(Items.BOW);
            this.attacker.setItemInHand(InteractionHand.MAIN_HAND, bow);
            this.attacker.getInventory().setItem(9, new ItemStack(Items.ARROW, 8));
            this.cancelShots = true;
            bow.releaseUsing(this.level, this.attacker, 0);
            final int afterCancelled = this.attacker.getInventory().getItem(9).getCount();
            this.cancelShots = false;
            bow.releaseUsing(this.level, this.attacker, 0);
            this.check(afterCancelled == 8 && this.attacker.getInventory().getItem(9).getCount() == 7, "a cancelled bow shot keeps its arrow (" + afterCancelled + " of 8 left), the next shot uses one");
            this.attacker.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            // A health change used to resend the player's attributes, which stops the client sprinting
            final long attributePackets = this.attackerConnection.sent.stream().filter(net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket.class::isInstance).count();
            this.attacker.setHealth(15.0F);
            this.check(this.attacker.getHealth() == 15.0F
                && this.attackerConnection.sent.stream().filter(net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket.class::isInstance).count() == attributePackets,
                "a health change sends the player no attribute update");
            this.attacker.setHealth(20.0F);
        });
        this.after(PERF_TICKS, "mobs spawn, path and despawn", () -> {
            // The crowd around the player kills some of them (entity cramming), which is vanilla; despawning one would not be
            final long despawned = this.perfZombies.stream()
                .filter(zombie -> ((org.bukkit.craftbukkit.entity.CraftEntity) zombie).getHandle().getRemovalReason() == net.minecraft.world.entity.Entity.RemovalReason.DISCARDED).count();
            this.check(despawned == 0, "none of the 20 zombies near the player despawned (" + this.perfZombies.stream().filter(org.bukkit.entity.Entity::isValid).count() + " are alive)");
            this.check(this.perfClosest < 6.0, "a zombie walked from " + PERF_RING + " blocks to " + this.perfClosest + " blocks from the player");
            this.check(!this.perfFarZombie.isValid(), "a zombie 200 blocks from the only player despawned");
            this.check(this.naturalSpawns > 0, this.naturalSpawns + " mobs spawned naturally in " + PERF_TICKS + " ticks");
            // The server's own count of monsters near the player, sampled every tick. Stock Purpur stops at
            // spawn-limits.monsters (70); a spawner that lost count puts several hundred here in this time. The margin
            // is for jockeys, whose rider is only counted the tick after it spawns.
            this.check(this.perfPeakMonsters > 0 && this.perfPeakMonsters <= 75, "at most " + this.perfPeakMonsters + " monsters counted against the player at once; the cap is 70");
            int randomTicks = 0;
            for (final org.bukkit.block.Block cactus : this.perfCacti) {
                if (cactus.getBlockData() instanceof final org.bukkit.block.data.Ageable aged) {
                    randomTicks += aged.getAge();
                }
            }
            // About 10% either way is chance (more with optimize-random-tick, which ticks a chunk one tick in four)
            final double vanilla = this.perfCacti.size() * PERF_TICKS * PERF_RANDOM_TICK_SPEED / 4096.0;
            this.check(randomTicks > vanilla * 0.6 && randomTicks < vanilla * 1.4, "64 cacti got " + randomTicks + " random ticks in " + PERF_TICKS + " ticks; vanilla's rate gives " + Math.round(vanilla));
            final org.bukkit.inventory.ItemStack smelted = ((org.bukkit.block.Furnace) this.perfFurnace.getState(false)).getInventory().getResult();
            this.check(smelted != null && smelted.getType() == org.bukkit.Material.IRON_INGOT && smelted.getAmount() >= 2, "the furnace smelted " + (smelted == null ? 0 : smelted.getAmount()) + " iron in " + PERF_TICKS + " ticks");
            final long now = net.minecraft.server.MinecraftServer.currentTick;
            final net.minecraft.world.entity.Entity nearPiglin = ((org.bukkit.craftbukkit.entity.CraftEntity) this.perfPiglins.get(0)).getHandle();
            final net.minecraft.world.entity.Entity farPiglin = ((org.bukkit.craftbukkit.entity.CraftEntity) this.perfPiglins.get(1)).getHandle();
            final net.minecraft.world.entity.Entity farCow = ((org.bukkit.craftbukkit.entity.CraftEntity) this.perfFarCow).getHandle();
            this.check(nearPiglin.isAlive() && farPiglin.isAlive() && now - nearPiglin.activatedTick <= 2 && now - farPiglin.activatedTick <= 2, "piglins 6 and 30 blocks from the player are active");
            this.check(farCow.isAlive() && now - farCow.activatedTick > 100, "a cow 60 blocks from the player, past every activation range, is not active");
            // dab: every distance² / 2^8 ticks past 12 blocks, so 3 at 30 blocks; every tick with it off
            this.check(nearPiglin.activatedPriority == 1 && (farPiglin.activatedPriority > 1) == expectOn, "the piglin 30 blocks away thinks every " + farPiglin.activatedPriority + " ticks, the one 6 blocks away every tick");
            // Tab ping goes to each player in its own tick of every 600, not to everyone in the same one
            final long pings = this.attackerConnection.sent.stream()
                .filter(packet -> packet instanceof final net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket info
                    && info.actions().equals(java.util.EnumSet.of(net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket.Action.UPDATE_LATENCY)))
                .count();
            this.check(pings == 1 || pings == 2, "the player got " + pings + " tab ping update in " + (80 + PERF_TICKS) + " ticks");
            // 26.4 does this itself, so Leaf's fix for it is not ported; this keeps it true
            final net.minecraft.world.damagesource.CombatTracker tracker = ((net.minecraft.world.entity.LivingEntity) farPiglin).getCombatTracker();
            tracker.recordDamage(this.level.damageSources().playerAttack(this.attacker), 1.0F);
            final boolean fought = tracker.inCombat;
            farPiglin.remove(net.minecraft.world.entity.Entity.RemovalReason.CHANGED_DIMENSION);
            this.check(fought && !tracker.inCombat && !tracker.takingDamage, "a mob in combat leaves it when it changes world");
        });
        // A despawn time counts the ticks an entity was loaded but not ticked (production sets one for ender pearls).
        // Freezing the tick rate stops entities ticking while the server's tick counter runs on
        this.after(1, "freeze ticking with a despawn time set", () -> {
            this.level.paperConfig().entities.spawning.despawnTime.put(net.minecraft.world.entity.EntityTypes.ARMOR_STAND,
                new io.papermc.paper.configuration.type.number.IntOr.Disabled(java.util.OptionalInt.of(100)));
            this.perfStand = world.spawnEntity(this.perfCentre.clone().add(0.0, 0.0, -10.0), org.bukkit.entity.EntityType.ARMOR_STAND);
            this.server.tickRateManager().setFrozen(true);
        });
        this.after(150, "unfreeze", () -> {
            this.check(this.perfStand.isValid(), "an armour stand with a despawn time of 100 ticks is still there after 150 frozen ticks");
            this.server.tickRateManager().setFrozen(false);
        });
        this.after(5, "despawn time counts unticked time", () -> {
            this.check(((org.bukkit.craftbukkit.entity.CraftEntity) this.perfStand).getHandle().getRemovalReason() == net.minecraft.world.entity.Entity.RemovalReason.DISCARDED,
                "it despawned once it was ticked again");
        });
        // The optimisations ported from Leaf have no switch, so both runs check what they touch
        this.after(1, "player path: setup", this::playerPathSetup);
        this.after(60, "player path", this::playerPathChecks);
        // The entity tracker: what a player is told about an entity near them
        this.after(1, "tracker: setup", () -> {
            this.pathMark = this.attackerConnection.sent.size();
            this.perfPiglins.get(0).setGlowing(true);
            this.perfPiglins.get(0).setVelocity(new org.bukkit.util.Vector(0.0, 0.2, 0.0));
        });
        this.after(5, "tracker: data and motion", () -> {
            final org.bukkit.entity.Entity piglin = this.perfPiglins.get(0);
            final List<Packet<?>> since = this.sentSince(this.pathMark);
            this.check(since.stream().anyMatch(packet -> packet instanceof final net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket data && data.id() == piglin.getEntityId()),
                "the player is sent a piglin's glow");
            this.check(since.stream().anyMatch(packet -> packet instanceof final ClientboundSetEntityMotionPacket motion && motion.id() == piglin.getEntityId()),
                "the player is sent a piglin's new velocity");
            // The vanish API; staff vanish hides players the same way
            this.pathMark = this.attackerConnection.sent.size();
            this.attacker.getBukkitEntity().hideEntity(this, piglin);
        });
        this.after(3, "tracker: hidden", () -> {
            final org.bukkit.entity.Entity piglin = this.perfPiglins.get(0);
            this.check(!this.attacker.getBukkitEntity().canSee(piglin) && this.sentSince(this.pathMark).stream()
                .anyMatch(packet -> packet instanceof final ClientboundRemoveEntitiesPacket remove && remove.entityIds().contains(piglin.getEntityId())), "an entity hidden from the player is removed for them");
            this.pathMark = this.attackerConnection.sent.size();
            this.attacker.getBukkitEntity().showEntity(this, piglin);
        });
        this.after(3, "tracker: shown", () -> {
            final org.bukkit.entity.Entity piglin = this.perfPiglins.get(0);
            this.check(this.attacker.getBukkitEntity().canSee(piglin) && this.sentSince(this.pathMark).stream()
                .anyMatch(packet -> packet instanceof final ClientboundAddEntityPacket add && add.getId() == piglin.getEntityId()), "and is sent again once it is shown");
        });
        // Mobs and the world: brains, goals, game events, block entities, fluids, merging, and Gale's intervals
        this.after(1, "world: setup", this::worldSetup);
        this.after(8, "world: a few ticks in", this::worldEarlyChecks);
        this.after(150, "world", this::worldChecks);
        this.after(1, "startup and world generation", this::startupChecks);
        this.next();
    }

    private org.bukkit.entity.Villager worldVillager;
    private org.bukkit.entity.Mob worldCow;
    private org.bukkit.entity.Mob worldGoat;
    private org.bukkit.entity.Mob worldWallCow;
    private org.bukkit.entity.Mob worldLeashed;
    private org.bukkit.entity.Mob worldLeashHolder;
    private org.bukkit.entity.Mob worldPistonCow;
    private final List<org.bukkit.entity.Zombie> worldZombies = new java.util.ArrayList<>();
    private final List<org.bukkit.block.Block> worldBarrels = new java.util.ArrayList<>();
    private org.bukkit.block.Block worldSensor;
    private org.bukkit.block.Block worldPiston;
    private org.bukkit.block.Block worldWater;
    private org.bukkit.block.Block worldSpawner;
    private Location worldItems;
    private Location worldFullStacks;
    private Location worldOrbs;
    private org.bukkit.entity.Arrow worldArrow;
    private double worldArrowX;
    private int worldPlayTime;
    private int worldTick;

    /** A mob that stays where it is put: no goals and no brain, but it is still ticked, pushed and hurt. */
    private <T extends org.bukkit.entity.Mob> T still(final Location at, final Class<T> type) {
        return at.getWorld().spawn(at, type, mob -> {
            mob.setAware(false);
            mob.setRemoveWhenFarAway(false);
        });
    }

    private void worldSetup() {
        final org.bukkit.World world = this.level.getWorld();
        final Location centre = this.perfCentre.getBlock().getLocation();
        world.setTime(6000L); // noon
        world.setStorm(false);
        // A trial spawner needs the rule. Slimes spawn in a flat world's slime chunks whatever the light, so no monster may
        this.level.getGameRules().set(net.minecraft.world.level.gamerules.GameRules.SPAWN_MOBS, true, this.level);
        world.setSpawnLimit(org.bukkit.entity.SpawnCategory.MONSTER, 0);
        this.worldTick = net.minecraft.server.MinecraftServer.currentTick;
        this.worldPlayTime = this.attacker.getStats().getValue(net.minecraft.stats.Stats.CUSTOM.get(net.minecraft.stats.Stats.PLAY_TIME));

        // Nothing left from the earlier checks may wander into the fixtures below: a slime that hops into the cow on the
        // piston knocks it off
        world.getEntitiesByClass(org.bukkit.entity.Mob.class).forEach(org.bukkit.entity.Entity::remove);
        // Brains: a villager with no job takes the one a free workstation offers. It is the only villager: one with a
        // site in mind hands it to any other that can walk there, and then who gets the job is chance
        final Location home = centre.clone().add(14.5, 0.0, -13.5);
        home.getBlock().getRelative(org.bukkit.block.BlockFace.EAST).setType(org.bukkit.Material.LECTERN);
        // Walled in, so that it sees no zombie: one that does runs, and then takes whichever job site is nearest to
        // where it ends up (the hoppers' barrels are eight blocks away)
        for (final org.bukkit.block.BlockFace side : new org.bukkit.block.BlockFace[] {org.bukkit.block.BlockFace.NORTH, org.bukkit.block.BlockFace.SOUTH, org.bukkit.block.BlockFace.WEST}) {
            home.getBlock().getRelative(side).setType(org.bukkit.Material.STONE);
            home.getBlock().getRelative(side).getRelative(org.bukkit.block.BlockFace.UP).setType(org.bukkit.Material.STONE);
        }
        home.getBlock().getRelative(org.bukkit.block.BlockFace.EAST).getRelative(org.bukkit.block.BlockFace.UP).setType(org.bukkit.Material.STONE);
        this.worldVillager = world.spawn(home, org.bukkit.entity.Villager.class, villager -> villager.setRemoveWhenFarAway(false));
        // Tempting: a cow follows by a goal, a goat by its brain
        this.attacker.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WHEAT));
        this.worldCow = world.spawn(centre.clone().add(5.5, 0.0, 5.5), org.bukkit.entity.Cow.class, cow -> cow.setRemoveWhenFarAway(false));
        this.worldGoat = world.spawn(centre.clone().add(-5.5, 0.0, 5.5), org.bukkit.entity.Goat.class, goat -> goat.setRemoveWhenFarAway(false));
        // The sun sets a zombie alight
        for (int i = 0; i < 3; i++) {
            final org.bukkit.entity.Zombie zombie = this.still(centre.clone().add(20.5 + i * 2, 0.0, -11.5), org.bukkit.entity.Zombie.class);
            zombie.setAdult();
            zombie.getEquipment().setHelmet(null);
            this.worldZombies.add(zombie);
        }
        // A mob with its head in a block suffocates
        this.worldWallCow = this.still(centre.clone().add(18.5, 0.0, -17.5), org.bukkit.entity.Cow.class);
        centre.clone().add(18.0, 1.0, -18.0).getBlock().setType(org.bukkit.Material.STONE);
        // A leash
        this.worldLeashHolder = this.still(centre.clone().add(22.5, 0.0, -17.5), org.bukkit.entity.Cow.class);
        this.worldLeashed = this.still(centre.clone().add(24.5, 0.0, -17.5), org.bukkit.entity.Cow.class);
        this.check(this.worldLeashed.setLeashHolder(this.worldLeashHolder), "a mob is put on a leash");
        // A piston lifts the mob on it, and lets it down again
        this.worldPiston = centre.clone().add(28.0, 0.0, -18.0).getBlock();
        this.worldPiston.setBlockData(org.bukkit.Bukkit.createBlockData("minecraft:piston[facing=up]"), false);
        this.worldPistonCow = this.still(this.worldPiston.getLocation().add(0.5, 1.0, 0.5), org.bukkit.entity.Cow.class);
        this.worldPiston.getRelative(org.bukkit.block.BlockFace.EAST).setType(org.bukkit.Material.REDSTONE_BLOCK);
        // Game events: a sculk sensor hears a block placed two blocks away
        this.worldSensor = centre.clone().add(30.0, 0.0, -12.0).getBlock();
        this.worldSensor.setType(org.bukkit.Material.SCULK_SENSOR);
        world.sendGameEvent(null, org.bukkit.GameEvent.BLOCK_PLACE, this.worldSensor.getLocation().add(2.5, 0.5, 0.5).toVector());
        // Block entities: three hoppers empty into barrels, and the middle one is removed while they run
        for (int i = 0; i < 3; i++) {
            final org.bukkit.block.Block barrel = centre.clone().add(14.0 + i * 2, 0.0, -22.0).getBlock();
            barrel.setType(org.bukkit.Material.BARREL);
            barrel.getRelative(org.bukkit.block.BlockFace.UP).setType(org.bukkit.Material.HOPPER);
            ((org.bukkit.block.Hopper) barrel.getRelative(org.bukkit.block.BlockFace.UP).getState(false)).getInventory().addItem(new org.bukkit.inventory.ItemStack(org.bukkit.Material.COBBLESTONE, 4));
            this.worldBarrels.add(barrel);
        }
        // Fluids: water on a flat floor runs towards the one hole in reach (three blocks east), and nowhere else
        this.worldWater = centre.clone().add(14.0, 0.0, -30.0).getBlock();
        this.worldWater.getRelative(3, -1, 0).setType(org.bukkit.Material.AIR);
        this.worldWater.setType(org.bukkit.Material.WATER);
        // Merging: two part stacks become one, two full stacks stay two, and experience orbs merge in their id groups
        this.worldItems = centre.clone().add(8.5, 0.0, -8.5);
        this.worldFullStacks = centre.clone().add(11.5, 0.0, -8.5);
        for (final double offset : new double[] {0.0, 0.3}) {
            world.dropItem(this.worldItems.clone().add(offset, 0.0, 0.0), new org.bukkit.inventory.ItemStack(org.bukkit.Material.COBBLESTONE, 10), item -> item.setVelocity(new org.bukkit.util.Vector()));
            world.dropItem(this.worldFullStacks.clone().add(offset, 0.0, 0.0), new org.bukkit.inventory.ItemStack(org.bukkit.Material.STONE, 64), item -> item.setVelocity(new org.bukkit.util.Vector()));
        }
        this.worldOrbs = centre.clone().add(8.5, 0.0, -12.5);
        for (int i = 0; i < 80; i++) {
            world.spawn(this.worldOrbs, org.bukkit.entity.ExperienceOrb.class, orb -> {
                orb.setExperience(1);
                orb.setVelocity(new org.bukkit.util.Vector()); // an orb is thrown a little way otherwise
            });
        }
        // A projectile crosses a chunk border inside the loaded area
        final Location bow = centre.clone().add(24.5, 1.5, -34.5);
        this.worldArrow = world.spawnArrow(bow, new org.bukkit.util.Vector(-1.0, 0.1, 0.0), 1.5F, 0.0F);
        this.worldArrowX = bow.getX();
        // A trial spawner notices the player. Bats don't spawn on the surface, so it stays as it is after that
        this.worldSpawner = centre.clone().add(0.0, 0.0, 10.0).getBlock();
        this.worldSpawner.setType(org.bukkit.Material.TRIAL_SPAWNER);
        final org.bukkit.block.TrialSpawner spawner = (org.bukkit.block.TrialSpawner) this.worldSpawner.getState();
        spawner.getNormalConfiguration().setSpawnedType(org.bukkit.entity.EntityType.BAT);
        spawner.update();
        // Saving: what a save of a chunk writes is read back. The chunk 200 blocks out has had no light in it so far,
        // and has now been saved once that way
        this.worldLamp = ((org.bukkit.craftbukkit.block.CraftBlock) this.perfCentre.clone().add(200.0, 0.0, 0.0).getBlock()).getPosition();
        this.check(savedBlockLight(this.savedSection(this.worldLamp), this.worldLamp.above()) == 0, "a chunk with no light source is saved with no block light");
        this.level.setBlockAndUpdate(this.worldLamp, net.minecraft.world.level.block.Blocks.GLOWSTONE.defaultBlockState());
    }

    private net.minecraft.core.BlockPos worldLamp;

    private void startupChecks() {
        // Every block state's "collision shape is larger than a block" flag, worked out at startup, against vanilla's formula
        int large = 0;
        int wrong = 0;
        for (final net.minecraft.world.level.block.state.BlockState state : net.minecraft.world.level.block.Block.BLOCK_STATE_REGISTRY) {
            if (state.getBlock().hasDynamicShape()) {
                continue; // no cached shape
            }
            final net.minecraft.world.phys.shapes.VoxelShape shape = state.getCollisionShape(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, net.minecraft.core.BlockPos.ZERO);
            final boolean expected = java.util.Arrays.stream(net.minecraft.core.Direction.Axis.values()).anyMatch(axis -> shape.min(axis) < 0.0 || shape.max(axis) > 1.0);
            large += expected ? 1 : 0;
            wrong += state.hasLargeCollisionShape() == expected ? 0 : 1;
        }
        this.check(wrong == 0 && large > 0 && net.minecraft.world.level.block.Blocks.OAK_FENCE.defaultBlockState().hasLargeCollisionShape(),
            large + " block states have a collision shape larger than a block (a fence is one), and " + wrong + " are flagged wrongly");

        // The noise generator's sea level, which the flat overworld doesn't use: the Nether's lava is at 32
        final org.bukkit.World nether = org.bukkit.Bukkit.getWorlds().stream().filter(world -> world.getEnvironment() == org.bukkit.World.Environment.NETHER).findFirst().orElseThrow();
        final org.bukkit.World end = org.bukkit.Bukkit.getWorlds().stream().filter(world -> world.getEnvironment() == org.bukkit.World.Environment.THE_END).findFirst().orElseThrow();
        final org.bukkit.Chunk generated = nether.getChunkAt(0, 0);
        this.check(nether.getSeaLevel() == 32 && end.getSeaLevel() == 0 && generated.getBlock(0, nether.getMinHeight(), 0).getType() == org.bukkit.Material.BEDROCK,
            "the Nether's sea level is " + nether.getSeaLevel() + " and the End's " + end.getSeaLevel() + ", and a Nether chunk generates");

        // An entity selector with a scores option
        final org.bukkit.scoreboard.Objective objective = org.bukkit.Bukkit.getScoreboardManager().getMainScoreboard()
            .registerNewObjective("revperf", org.bukkit.scoreboard.Criteria.DUMMY, net.kyori.adventure.text.Component.text("revperf"));
        objective.getScoreFor(this.worldLeashed).setScore(5);
        final List<org.bukkit.entity.Entity> five = org.bukkit.Bukkit.selectEntities(org.bukkit.Bukkit.getConsoleSender(), "@e[scores={revperf=5}]");
        final List<org.bukkit.entity.Entity> six = org.bukkit.Bukkit.selectEntities(org.bukkit.Bukkit.getConsoleSender(), "@e[scores={revperf=6..}]");
        this.check(five.equals(List.of(this.worldLeashed)) && six.isEmpty(), "@e[scores={...}] selects the one entity with that score (" + five.size() + "), and none for a score nobody has (" + six.size() + ")");
    }

    /** The section a save of the chunk would write for a block right now, read back from the written data. */
    private net.minecraft.world.level.chunk.storage.SerializableChunkData.SectionData savedSection(final net.minecraft.core.BlockPos pos) {
        final net.minecraft.nbt.CompoundTag written = net.minecraft.world.level.chunk.storage.SerializableChunkData.copyOf(this.level, this.level.getChunkAt(pos)).write();
        return net.minecraft.world.level.chunk.storage.SerializableChunkData.parse(this.level, this.level.palettedContainerFactory(), written).sectionData().stream()
            .filter(section -> section.y() == net.minecraft.core.SectionPos.blockToSectionCoord(pos.getY())).findFirst().orElseThrow();
    }

    private static int savedBlockLight(final net.minecraft.world.level.chunk.storage.SerializableChunkData.SectionData section, final net.minecraft.core.BlockPos pos) {
        return section.blockLight() == null ? 0 : section.blockLight().get(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15);
    }

    private static net.minecraft.world.level.block.state.BlockState savedBlock(final net.minecraft.world.level.chunk.storage.SerializableChunkData.SectionData section, final net.minecraft.core.BlockPos pos) {
        return section.chunkSection().getBlockState(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15);
    }

    private void worldEarlyChecks() {
        final net.minecraft.core.BlockPos sensor = ((org.bukkit.craftbukkit.block.CraftBlock) this.worldSensor).getPosition();
        this.check(this.level.getBlockState(sensor).getValue(net.minecraft.world.level.block.SculkSensorBlock.PHASE) == net.minecraft.world.level.block.state.properties.SculkSensorPhase.ACTIVE,
            "a sculk sensor hears a block placed two blocks away");
        final double lifted = this.worldPistonCow.getLocation().getY() - this.worldPiston.getY();
        this.check(this.worldPiston.getRelative(org.bukkit.block.BlockFace.UP).getType() == org.bukkit.Material.PISTON_HEAD && lifted > 1.9, "a piston lifts the mob standing on it (" + lifted + " blocks up)");
        this.worldPiston.getRelative(org.bukkit.block.BlockFace.EAST).setType(org.bukkit.Material.AIR);
        this.worldBarrels.get(1).getRelative(org.bukkit.block.BlockFace.UP).setType(org.bukkit.Material.AIR);
        final int lit = this.level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, this.worldLamp.above());
        final net.minecraft.world.level.chunk.storage.SerializableChunkData.SectionData saved = this.savedSection(this.worldLamp);
        this.check(lit == 14 && savedBlockLight(saved, this.worldLamp.above()) == 14 && savedBlock(saved, this.worldLamp).is(net.minecraft.world.level.block.Blocks.GLOWSTONE),
            "saved again with a lamp in it, the chunk holds the lamp and its light (" + savedBlockLight(saved, this.worldLamp.above()) + " above it, " + lit + " in the world)");
        this.level.setBlockAndUpdate(this.worldLamp, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
    }

    private void worldChecks() {
        final boolean expectOn = Boolean.getBoolean(PERF_ON_PROPERTY);
        final org.bukkit.World world = this.level.getWorld();
        this.check(this.worldVillager.getProfession() == org.bukkit.entity.Villager.Profession.LIBRARIAN, "a villager beside a free lectern is now a " + this.worldVillager.getProfession().getKey().getKey());
        final double cow = this.worldCow.getLocation().distance(this.perfCentre);
        final double goat = this.worldGoat.getLocation().distance(this.perfCentre);
        this.check(cow < 4.5 && goat < 4.5, "a cow and a goat walked from 7.8 blocks to a player holding wheat (" + cow + " and " + goat + " blocks away)");
        this.check(this.worldZombies.stream().anyMatch(zombie -> zombie.getFireTicks() > 0), "a zombie in the noon sun is on fire");
        this.check(this.worldWallCow.isDead() || this.worldWallCow.getHealth() < 10.0, "a mob with its head in a block was hurt (health " + this.worldWallCow.getHealth() + " of 10)");
        this.check(this.worldLeashed.isLeashed() && this.worldLeashed.getLeashHolder().equals(this.worldLeashHolder), "the mob on a leash is still on it");
        final double lowered = this.worldPistonCow.getLocation().getY() - this.worldPiston.getY();
        this.check(this.worldPistonCow.isValid() && this.worldPiston.getRelative(org.bukkit.block.BlockFace.UP).getType() == org.bukkit.Material.AIR && Math.abs(lowered - 1.0) < 0.01,
            "and lets it down again when it retracts (" + lowered + " blocks up)");
        this.check(java.util.stream.IntStream.of(0, 2).allMatch(i -> ((org.bukkit.block.Barrel) this.worldBarrels.get(i).getState(false)).getInventory().contains(org.bukkit.Material.COBBLESTONE, 4)),
            "two hoppers emptied into their barrels after a third was removed next to them");
        this.check(this.worldWater.getRelative(1, 0, 0).getType() == org.bukkit.Material.WATER && this.worldWater.getRelative(3, -1, 0).getType() == org.bukkit.Material.WATER
            && this.worldWater.getRelative(-1, 0, 0).getType() == org.bukkit.Material.AIR && this.worldWater.getRelative(0, 0, 1).getType() == org.bukkit.Material.AIR
            && this.worldWater.getRelative(0, 0, -1).getType() == org.bukkit.Material.AIR && this.worldWater.getRelative(1, 0, 1).getType() == org.bukkit.Material.AIR,
            "water on a flat floor ran to the hole three blocks east and in no other direction");
        final List<Integer> merged = world.getNearbyEntitiesByType(org.bukkit.entity.Item.class, this.worldItems, 1.5).stream().map(item -> item.getItemStack().getAmount()).toList();
        final List<Integer> full = world.getNearbyEntitiesByType(org.bukkit.entity.Item.class, this.worldFullStacks, 1.5).stream().map(item -> item.getItemStack().getAmount()).toList();
        this.check(merged.equals(List.of(20)) && full.equals(List.of(64, 64)), "two dropped stacks of 10 merged into " + merged + ", two full stacks stayed " + full);
        final java.util.Collection<org.bukkit.entity.ExperienceOrb> orbs = world.getNearbyEntitiesByType(org.bukkit.entity.ExperienceOrb.class, this.worldOrbs, 2.0);
        final int orbCount = orbs.stream().mapToInt(org.bukkit.entity.ExperienceOrb::getCount).sum();
        // Vanilla merges orbs whose ids are 40 apart: 80 spawned in a row are 40 pairs
        this.check(orbs.size() == 40 && orbCount == 80, "80 experience orbs in one spot merged into " + orbs.size() + " holding " + orbCount);
        final double flown = this.worldArrowX - this.worldArrow.getLocation().getX();
        this.check(this.worldArrow.isInBlock() && flown > 8.0, "an arrow flew " + flown + " blocks across a chunk border and landed");
        final net.minecraft.core.BlockPos spawner = ((org.bukkit.craftbukkit.block.CraftBlock) this.worldSpawner).getPosition();
        this.check(this.level.getBlockState(spawner).getValue(net.minecraft.world.level.block.TrialSpawnerBlock.STATE) == net.minecraft.world.level.block.entity.trialspawner.TrialSpawnerState.ACTIVE,
            "a trial spawner 10 blocks from the player noticed them");

        final net.minecraft.world.level.chunk.storage.SerializableChunkData.SectionData saved = this.savedSection(this.worldLamp);
        this.check(this.level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, this.worldLamp.above()) == 0 && savedBlockLight(saved, this.worldLamp.above()) == 0
            && savedBlock(saved, this.worldLamp).isAir(), "and saved a third time with the lamp gone, neither");

        // Recipes: one shapeless, one shaped, and one that is none
        final org.bukkit.inventory.ItemStack[] flintAndIron = new org.bukkit.inventory.ItemStack[9];
        flintAndIron[0] = new org.bukkit.inventory.ItemStack(org.bukkit.Material.FLINT);
        flintAndIron[4] = new org.bukkit.inventory.ItemStack(org.bukkit.Material.IRON_INGOT);
        final org.bukkit.inventory.ItemStack[] wheatRow = new org.bukkit.inventory.ItemStack[9];
        java.util.Arrays.fill(wheatRow, 3, 6, new org.bukkit.inventory.ItemStack(org.bukkit.Material.WHEAT));
        final org.bukkit.inventory.ItemStack[] stick = new org.bukkit.inventory.ItemStack[9];
        stick[0] = new org.bukkit.inventory.ItemStack(org.bukkit.Material.STICK);
        this.check(org.bukkit.Bukkit.craftItem(flintAndIron, world).getType() == org.bukkit.Material.FLINT_AND_STEEL && org.bukkit.Bukkit.craftItem(wheatRow, world).getType() == org.bukkit.Material.BREAD
            && org.bukkit.Bukkit.craftItem(stick, world).getType() == org.bukkit.Material.AIR, "flint and iron craft a flint and steel, a row of wheat crafts bread, a stick crafts nothing");

        // Heightmaps, which a chunk gets in one pass when it is generated, against the blocks that are there
        final net.minecraft.world.level.chunk.LevelChunk chunk = this.level.getChunkAt(this.attacker.blockPosition());
        int wrong = 0;
        for (final net.minecraft.world.level.levelgen.Heightmap.Types type : new net.minecraft.world.level.levelgen.Heightmap.Types[] {
            net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, net.minecraft.world.level.levelgen.Heightmap.Types.OCEAN_FLOOR,
            net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES}) {
            for (int column = 0; column < 256; column++) {
                final int x = chunk.getPos().getMinBlockX() + (column & 15);
                final int z = chunk.getPos().getMinBlockZ() + (column >> 4);
                int top = chunk.getMinY() - 1;
                for (int y = chunk.getMaxY(); y >= chunk.getMinY(); y--) {
                    if (type.isOpaque().test(chunk.getBlockState(new net.minecraft.core.BlockPos(x, y, z)))) {
                        top = y;
                        break;
                    }
                }
                if (chunk.getHeight(type, x, z) != top) {
                    wrong++;
                }
            }
        }
        this.check(wrong == 0, "the player's chunk has " + wrong + " wrong heights in its four heightmaps of 256 columns");

        // Gale's intervals: every tick with the stock file, Gale's values with the switches-on file
        final int interval = gg.hcfr.revival.perf.Perf.increaseTimeStatisticsInterval;
        final int played = this.attacker.getStats().getValue(net.minecraft.stats.Stats.CUSTOM.get(net.minecraft.stats.Stats.PLAY_TIME)) - this.worldPlayTime;
        final int ticks = net.minecraft.server.MinecraftServer.currentTick - this.worldTick;
        this.check(interval == (expectOn ? 20 : 1) && played % interval == 0 && Math.abs(played - ticks) <= interval, "the player's play time grew by " + played + " in " + ticks + " ticks, counted every " + interval);
        // Async pathfinding: without the switch there is no pool; with it, the paths above were found on it
        final java.util.concurrent.ThreadPoolExecutor pool = gg.hcfr.revival.perf.async.path.AsyncPathProcessor.PATH_PROCESSING_EXECUTOR;
        this.check(expectOn ? pool != null && pool.getCompletedTaskCount() > 0 : pool == null,
            expectOn ? "the pathfinding threads have found " + (pool == null ? 0 : pool.getCompletedTaskCount()) + " paths" : "there are no pathfinding threads without the switch");
        // A plugin that asks for a path gets a finished one either way
        final com.destroystokyo.paper.entity.Pathfinder.PathResult asked = this.worldCow.getPathfinder().findPath(this.worldCow.getLocation().add(4.0, 0.0, 0.0));
        this.check(asked != null && asked.getPoints().size() > 1 && asked.getFinalPoint() != null, "a plugin that asks for a mob's path four blocks away gets a finished one of " + (asked == null ? 0 : asked.getPoints().size()) + " points");
        final java.util.Map<String, Object> changed = gg.hcfr.revival.perf.Perf.applied().intervals().changed();
        this.check(changed.size() == (expectOn ? 7 : 0), "intervals and limits that are not vanilla's: " + (changed.isEmpty() ? "none" : changed));
    }

    /** The packets the player was sent since {@code mark}, with bundles opened. */
    private List<Packet<?>> sentSince(final int mark) {
        final List<Packet<?>> packets = new java.util.ArrayList<>();
        for (final Packet<?> sent : this.attackerConnection.sent.subList(mark, this.attackerConnection.sent.size())) {
            if (sent instanceof final ClientboundBundlePacket bundle) {
                bundle.subPackets().forEach(packets::add);
            } else {
                packets.add(sent);
            }
        }
        return packets;
    }

    private final List<org.bukkit.entity.Cow> pathCows = new java.util.ArrayList<>();
    private org.bukkit.block.Block pathPlate;
    private org.bukkit.block.Block pathFence;
    private int pathMark;
    private double pathSpeed;

    /** A cow that stays where physics puts it: no goals, so only a shove, a fall or water moves it. */
    private org.bukkit.entity.Cow pathCow(final Location at) {
        final org.bukkit.entity.Cow cow = (org.bukkit.entity.Cow) at.getWorld().spawnEntity(at, org.bukkit.entity.EntityType.COW);
        cow.setAware(false);
        this.pathCows.add(cow);
        return cow;
    }

    private void playerPathSetup() {
        final org.bukkit.World world = this.level.getWorld();
        // Nothing else may walk into the fixtures below. Every mob, not only monsters: a slime isn't one, and the ring's
        // cows and villagers have wandered for a minute. One shove takes a cow off its plate or its fence
        this.level.getGameRules().set(net.minecraft.world.level.gamerules.GameRules.SPAWN_MOBS, false, this.level);
        world.getEntitiesByClass(org.bukkit.entity.Mob.class).stream().filter(mob -> !this.perfPiglins.contains(mob)).forEach(org.bukkit.entity.Entity::remove);
        // An empty corner of the ticking area, opposite the cacti
        final Location corner = this.perfCentre.getBlock().getLocation().add(-30.5, 0.0, -30.5);
        // 0 and 1: two mobs standing in each other push apart (not from the very same spot: vanilla has no direction then)
        this.pathCow(corner);
        this.pathCow(corner.clone().add(0.2, 0.0, 0.0));
        // 2: a mob on a pressure plate presses it
        this.pathPlate = corner.clone().add(4.0, 0.0, 0.0).getBlock();
        this.pathPlate.setType(org.bukkit.Material.STONE_PRESSURE_PLATE, false);
        this.pathCow(corner.clone().add(4.0, 0.0, 0.0));
        // 3: a mob dropped into a one-block pool is in water
        corner.clone().add(8.0, -1.0, 0.0).getBlock().setType(org.bukkit.Material.WATER, false);
        this.pathCow(corner.clone().add(8.0, 0.0, 0.0));
        // 4: a mob inside a ladder block is climbing
        corner.clone().add(12.0, 0.0, 0.0).getBlock().setType(org.bukkit.Material.LADDER, false);
        this.pathCow(corner.clone().add(12.0, 0.0, 0.0));
        // 5: a mob on a fence stands on the fence, not on the air block its feet are in
        this.pathFence = corner.clone().add(16.0, 0.0, 0.0).getBlock();
        this.pathFence.setType(org.bukkit.Material.OAK_FENCE, false);
        this.pathCow(corner.clone().add(16.0, 1.5, 0.0));

        this.pathMark = this.attackerConnection.sent.size();
        // Equipment: the piglin 6 blocks away puts a helmet on, and the player has to be told
        ((org.bukkit.entity.Piglin) this.perfPiglins.get(0)).getEquipment().setHelmet(new org.bukkit.inventory.ItemStack(org.bukkit.Material.GOLDEN_HELMET));
        // Effects and attributes: speed adds 20% for two seconds
        this.pathSpeed = this.attacker.getAttributeValue(Attributes.MOVEMENT_SPEED);
        this.attacker.addEffect(new MobEffectInstance(MobEffects.SPEED, 40, 0));
        this.check(Math.abs(this.attacker.getAttributeValue(Attributes.MOVEMENT_SPEED) - this.pathSpeed * 1.2) < 1.0E-9, "a speed effect raises the player's speed by 20%");
        // Inventory: 100 of an item fill a stack of 64 and one of 36, and a crafting table grants the first advancement
        final net.minecraft.world.entity.player.Inventory inventory = this.attacker.getInventory();
        inventory.clearContent();
        inventory.add(new ItemStack(Items.COBBLESTONE, 100));
        inventory.add(new ItemStack(Items.CRAFTING_TABLE));
        this.check(inventory.getItem(0).getCount() == 64 && inventory.getItem(1).getCount() == 36 && inventory.countItem(Items.COBBLESTONE) == 100
            && inventory.getItem(2).is(Items.CRAFTING_TABLE), "100 cobblestone fill a stack of 64 and one of 36");
        // Block breaking progress goes to the players nearby
        this.level.destroyBlockProgress(-7, this.attacker.blockPosition().below(), 5);
        this.check(this.attackerConnection.sent.stream().skip(this.pathMark).anyMatch(net.minecraft.network.protocol.game.ClientboundBlockDestructionPacket.class::isInstance),
            "block breaking progress next to the player is sent to them");
        // Plugin data on items (core keeps its item ids there)
        final org.bukkit.NamespacedKey key = new org.bukkit.NamespacedKey(this, "path");
        final org.bukkit.inventory.ItemStack plain = org.bukkit.craftbukkit.inventory.CraftItemStack.asBukkitMirror(new ItemStack(Items.STICK));
        final org.bukkit.inventory.ItemStack tagged = plain.clone();
        tagged.editPersistentDataContainer(data -> data.set(key, org.bukkit.persistence.PersistentDataType.STRING, "x"));
        this.check(plain.getPersistentDataContainer().isEmpty() && !plain.getPersistentDataContainer().has(key)
            && "x".equals(tagged.getPersistentDataContainer().get(key, org.bukkit.persistence.PersistentDataType.STRING))
            && tagged.getPersistentDataContainer().getKeys().equals(java.util.Set.of(key)), "an item's plugin data reads back, and an item without any reads as empty");
    }

    /** For a miss: where the fixture cow is and what, other than the fixtures, is within 3 blocks of it. Empty when nothing is. */
    private String pathNeighbours(final int cow) {
        final org.bukkit.entity.Cow fixture = this.pathCows.get(cow);
        final List<String> near = fixture.getNearbyEntities(3.0, 3.0, 3.0).stream().filter(entity -> !this.pathCows.contains(entity)).map(entity -> entity.getType().getKey().getKey()).toList();
        return near.isEmpty() ? "" : " (cow at " + fixture.getLocation().toVector() + ", beside " + near + ")";
    }

    private void playerPathChecks() {
        final List<net.minecraft.world.entity.LivingEntity> cows = this.pathCows.stream()
            .map(cow -> (net.minecraft.world.entity.LivingEntity) ((org.bukkit.craftbukkit.entity.CraftEntity) cow).getHandle()).toList();
        this.check(this.pathCows.stream().allMatch(org.bukkit.entity.Entity::isValid), "the six cows are alive");
        final double apart = this.pathCows.get(0).getLocation().distance(this.pathCows.get(1).getLocation());
        this.check(apart > 0.5, "two cows spawned 0.2 blocks apart pushed each other " + apart + " blocks apart");
        this.check(((org.bukkit.block.data.Powerable) this.pathPlate.getBlockData()).isPowered(), "a cow on a pressure plate presses it" + this.pathNeighbours(2));
        this.check(cows.get(3).isInWater() && !cows.get(2).isInWater(), "a cow in a pool is in water, one on land is not");
        this.check(cows.get(4).onClimbable() && !cows.get(2).onClimbable(), "a cow in a ladder block is climbing, one on land is not");
        final BlockPos fence = ((org.bukkit.craftbukkit.block.CraftBlock) this.pathFence).getPosition();
        this.check(cows.get(5).onGround() && cows.get(5).getOnPosLegacy().equals(fence), "a cow on a fence stands on the fence at " + fence + ": " + cows.get(5).getOnPosLegacy() + this.pathNeighbours(5));

        final List<Packet<?>> since = this.attackerConnection.sent.subList(this.pathMark, this.attackerConnection.sent.size());
        final int piglin = this.perfPiglins.get(0).getEntityId();
        this.check(since.stream().anyMatch(packet -> packet instanceof final ClientboundSetEquipmentPacket equipment && equipment.getEntity() == piglin
            && equipment.getSlots().stream().anyMatch(slot -> slot.getFirst() == EquipmentSlot.HEAD && slot.getSecond().is(Items.GOLDEN_HELMET))), "the player is sent a piglin's new helmet");
        this.check(since.stream().anyMatch(packet -> packet instanceof final net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket attributes
            && attributes.getValues().stream().anyMatch(value -> value.attribute().is(Attributes.MOVEMENT_SPEED) && !value.modifiers().isEmpty())), "the player is sent the speed effect's modifier");
        this.check(!this.attacker.hasEffect(MobEffects.SPEED) && this.attacker.getAttributeValue(Attributes.MOVEMENT_SPEED) == this.pathSpeed
            && since.stream().anyMatch(net.minecraft.network.protocol.game.ClientboundRemoveMobEffectPacket.class::isInstance), "the speed effect ran out after two seconds and took its 20% with it");
        this.check(since.stream().anyMatch(packet -> packet instanceof final net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket slot && slot.getItem().is(Items.COBBLESTONE)),
            "the player is sent the cobblestone put in their inventory");
        final net.minecraft.advancements.AdvancementHolder root = this.server.getAdvancements().get(net.minecraft.resources.Identifier.withDefaultNamespace("story/root"));
        this.check(root != null && this.attacker.getAdvancements().getOrStartProgress(root).isDone()
            && since.stream().anyMatch(net.minecraft.network.protocol.game.ClientboundUpdateAdvancementsPacket.class::isInstance), "a crafting table in the inventory grants the first advancement");

        // The wire. The fake player's packets are never encoded, so this does it: everything the player was sent is
        // written with the real protocol, read back the way a client reads it, and written again. Three kinds hold sets
        // and maps with no fixed order (on stock Purpur too), so for them the length has to match, not every byte
        final java.util.Set<String> unordered = java.util.Set.of("ClientboundLoginPacket", "ClientboundUpdateAdvancementsPacket", "ClientboundUpdateRecipesPacket");
        // Three more pack a velocity into 15 bits an axis under a whole-number scale (LpVec3). A speed just over 2 or 3
        // blocks a tick reads back a hair under it and is written with the smaller scale, so the first writing can differ
        // from the second. The second is stable, so these are compared from there
        final java.util.Set<String> packed = java.util.Set.of("ClientboundAddEntityPacket", "ClientboundAddEntityMotionPacket", "ClientboundSetEntityMotionPacket");
        final net.minecraft.network.codec.StreamCodec<io.netty.buffer.ByteBuf, Packet<? super net.minecraft.network.protocol.game.ClientGamePacketListener>> codec =
            net.minecraft.network.protocol.game.GameProtocols.CLIENTBOUND_TEMPLATE.bind(RegistryFriendlyByteBuf.decorator(this.server.registryAccess())).codec();
        final java.util.Set<String> kinds = new java.util.TreeSet<>();
        final java.util.Set<String> wrong = new java.util.TreeSet<>();
        int packets = 0;
        for (final Packet<?> sent : this.attackerConnection.sent) {
            for (final Packet<?> packet : sent instanceof final ClientboundBundlePacket bundle ? bundle.subPackets() : List.<Packet<?>>of(sent)) {
                final String kind = packet.getClass().getSimpleName();
                packets++;
                kinds.add(kind);
                try {
                    final byte[] first = wire(codec, packet);
                    final byte[] bytes = packed.contains(kind) ? wire(codec, codec.decode(Unpooled.wrappedBuffer(first))) : first;
                    final io.netty.buffer.ByteBuf buffer = Unpooled.wrappedBuffer(bytes);
                    final Packet<?> read = codec.decode(buffer);
                    final byte[] again = wire(codec, read);
                    if (buffer.isReadable() || (unordered.contains(kind) ? again.length != bytes.length : !java.util.Arrays.equals(bytes, again))) {
                        wrong.add(kind);
                    }
                } catch (final RuntimeException failure) {
                    wrong.add(kind + " (" + failure + ")");
                }
            }
        }
        this.check(wrong.isEmpty() && kinds.size() >= 40, packets + " packets of " + kinds.size() + " kinds read back from the wire as they were written" + (wrong.isEmpty() ? "" : ", but not " + wrong));

        // A chunk, block by block: the cactus chunk has stone, sand and cacti of every age
        final net.minecraft.world.level.chunk.LevelChunk chunk = this.level.getChunkAt(((org.bukkit.craftbukkit.block.CraftBlock) this.perfCacti.get(0)).getPosition());
        final net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket chunkPacket = (net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket) codec.decode(
            Unpooled.wrappedBuffer(wire(codec, new net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket(chunk, this.level.getLightEngine(), null, null, false))));
        final net.minecraft.network.FriendlyByteBuf sections = chunkPacket.chunkData().getReadBuffer();
        final java.util.Set<net.minecraft.world.level.block.state.BlockState> states = new java.util.HashSet<>();
        int differing = 0;
        for (final net.minecraft.world.level.chunk.LevelChunkSection real : chunk.getSections()) {
            final net.minecraft.world.level.chunk.LevelChunkSection read = new net.minecraft.world.level.chunk.LevelChunkSection(this.level.palettedContainerFactory());
            read.read(sections);
            for (int i = 0; i < 4096; i++) {
                states.add(real.getBlockState(i & 15, i >> 8, i >> 4 & 15));
                if (read.getBlockState(i & 15, i >> 8, i >> 4 & 15) != real.getBlockState(i & 15, i >> 8, i >> 4 & 15)) {
                    differing++;
                }
            }
        }
        this.check(differing == 0 && !sections.isReadable() && states.size() >= 6, "a chunk of " + states.size() + " kinds of block reads back from its packet block for block (" + differing + " differ)");
    }

    @SuppressWarnings("unchecked")
    private static byte[] wire(final net.minecraft.network.codec.StreamCodec<io.netty.buffer.ByteBuf, Packet<? super net.minecraft.network.protocol.game.ClientGamePacketListener>> codec, final Packet<?> packet) {
        final io.netty.buffer.ByteBuf buffer = Unpooled.buffer();
        codec.encode(buffer, (Packet<? super net.minecraft.network.protocol.game.ClientGamePacketListener>) packet);
        final byte[] bytes = new byte[buffer.readableBytes()];
        buffer.readBytes(bytes);
        return bytes;
    }

    // Helpers ------------------------------------------------------------------------------------------------------

    // Nameplates and the name mask ---------------------------------------------------------------------------------

    private static final String MASK_NAME = "§kHCFR";
    private final java.util.Map<String, Nameplate> plates = new java.util.HashMap<>();
    private int plateId;
    private int secondLineId;
    private final java.util.Map<String, Integer> asked = new java.util.HashMap<>();
    private org.bukkit.scoreboard.Team allies;

    // What the test provider shows: a plate set for the pair, else the player's name
    private Nameplate plateFor(final org.bukkit.entity.Player viewer, final org.bukkit.entity.Player target) {
        this.asked.merge(viewer.getName() + ">" + target.getName(), 1, Integer::sum);
        final Nameplate plate = this.plates.get(viewer.getName() + ">" + target.getName());
        return plate != null ? plate : Nameplate.of(net.kyori.adventure.text.Component.text(target.getName()));
    }

    private void refreshVictim() {
        this.clearConnections();
        RevivalNameplates.refresh(this.victim.getBukkitEntity());
    }

    private void nameplateScenarios() {
        final String toAttacker = "RevivalAttacker>RevivalVictim";
        final String toBystander = "RevivalBystander>RevivalVictim";
        this.after(80, "nameplates: setup", () -> {
            this.revivalYml("player-obfuscator.enabled", false);
            this.revivalYml("perception-gate.enabled", false);
            this.wall(false);
            this.reset(Items.DIAMOND_SWORD, 20);
            this.sneak(false);
            if (this.bystander == null) {
                this.bystanderConnection = new RecordingConnection();
                this.bystander = this.fakePlayer("RevivalBystander", this.bystanderConnection);
            }
            this.bystander.snapTo(this.spawn.getX() + 2.0, this.spawn.getY(), this.spawn.getZ(), 0.0F, 0.0F);
        });
        // Long enough for a new viewer's chunks to be sent, which the tracker waits for
        this.after(60, "nameplates: a provider gives every player in view a plate", () -> {
            final Nameplates.Stats before = Nameplates.stats(this.server);
            this.check(before.pairs() == 6 && before.plates() == 0 && !before.provider(), "with no provider the three players see each other and nobody has a plate: " + before);
            this.clearConnections();
            RevivalNameplates.provider(this::plateFor);
        });
        this.after(2, "nameplates: a provider gives every player in view a plate (check)", () -> {
            for (final Packet<?> packet : flat(this.attackerConnection)) {
                if (packet instanceof final ClientboundSetPassengersPacket passengers && passengers.getVehicle() == this.victim.getId()) {
                    this.plateId = passengers.getPassengers()[passengers.getPassengers().length - 1];
                }
            }
            final List<Packet<?>> bundle = bundleAdding(this.attackerConnection, this.plateId);
            this.check(this.plateId != 0 && bundle.size() == 3, "the attacker got the victim's plate as one bundle of add, values and passengers: " + bundle);
            this.check(bundle.get(0) instanceof final ClientboundAddEntityPacket add && add.getType() == net.minecraft.world.entity.EntityTypes.TEXT_DISPLAY
                && Math.abs(add.getY() - (this.victim.getY() + this.victim.getBbHeight())) < EPSILON, "the plate is a text display spawned at the top of the victim's hitbox");
            final ClientboundSetEntityDataPacket values = (ClientboundSetEntityDataPacket) bundle.get(1);
            this.check("RevivalVictim".equals(plateValue(values, TextDisplay.REVIVAL_TEXT).getString()), "the plate says what the provider returned");
            this.check(plateValue(values, TextDisplay.REVIVAL_STYLE_FLAGS) == (byte) (TextDisplay.FLAG_SEE_THROUGH | TextDisplay.FLAG_USE_DEFAULT_BACKGROUND)
                && Math.abs(plateValue(values, TextDisplay.REVIVAL_TRANSLATION).y() - 0.275F) < EPSILON, "it is drawn like a vanilla name tag, 0.275 above the hitbox");
            this.check(bundle.get(2) instanceof final ClientboundSetPassengersPacket passengers && passengers.getVehicle() == this.victim.getId(), "the plate rides the victim");
            this.check(!bundleAdding(this.bystanderConnection, this.plateId).isEmpty(), "the bystander got the same plate id");
            this.check(flat(this.victimConnection).stream().noneMatch(packet -> packet instanceof final ClientboundAddEntityPacket add && add.getId() == this.plateId), "the victim is not sent their own plate");
            final Nameplates.Stats stats = Nameplates.stats(this.server);
            this.check(stats.provider() && stats.plates() == 6, "every pair in view has a plate: " + stats);
        });
        this.after(1, "nameplates: a second line is a display of its own above the first", () -> {
            this.plates.put(toAttacker, Nameplate.of(net.kyori.adventure.text.Component.text("RevivalVictim"), net.kyori.adventure.text.Component.text("[Wardens]")));
            this.refreshVictim();
        });
        this.after(2, "nameplates: a second line is a display of its own above the first (check)", () -> {
            for (final Packet<?> packet : flat(this.attackerConnection)) {
                if (packet instanceof final ClientboundSetPassengersPacket passengers && passengers.getVehicle() == this.victim.getId()) {
                    this.secondLineId = passengers.getPassengers()[passengers.getPassengers().length - 1];
                }
            }
            final List<Packet<?>> bundle = bundleAdding(this.attackerConnection, this.secondLineId);
            this.check(this.secondLineId != 0 && this.secondLineId != this.plateId && bundle.size() == 3, "the attacker got the new line as one bundle of add, values and passengers: " + bundle);
            final ClientboundSetEntityDataPacket values = (ClientboundSetEntityDataPacket) bundle.get(1);
            this.check("[Wardens]".equals(plateValue(values, TextDisplay.REVIVAL_TEXT).getString())
                && Math.abs(plateValue(values, TextDisplay.REVIVAL_TRANSLATION).y() - 0.575F) < EPSILON, "it holds the second line alone, a line's height and the gap above the first");
            this.check(bundle.get(2) instanceof final ClientboundSetPassengersPacket passengers
                && passengers.getPassengers()[passengers.getPassengers().length - 2] == this.plateId, "both lines ride the victim");
            this.check(this.aboutVictim(this.attackerConnection).size() == 3 && this.aboutVictim(this.bystanderConnection).isEmpty(),
                "the first line is not sent again, and nothing at all goes to the bystander whose plate is the same: " + this.aboutVictim(this.attackerConnection) + " " + this.aboutVictim(this.bystanderConnection));
        });
        this.after(1, "nameplates: a refresh sends only the text that changed", () -> {
            this.plates.put(toAttacker, Nameplate.of(net.kyori.adventure.text.Component.text("RevivalVictim"), net.kyori.adventure.text.Component.text("[Rangers]")));
            this.refreshVictim();
        });
        this.after(2, "nameplates: a refresh sends only the text that changed (check)", () -> {
            final List<ClientboundSetEntityDataPacket> sent = plateData(this.attackerConnection, this.secondLineId);
            this.check(sent.size() == 1 && sent.getFirst().packedItems().size() == 1 && "[Rangers]".equals(plateValue(sent.getFirst(), TextDisplay.REVIVAL_TEXT).getString()),
                "one packet with one value, for the line that changed: " + sent);
            this.check(this.aboutVictim(this.attackerConnection).size() == 1 && this.aboutVictim(this.bystanderConnection).isEmpty(),
                "nothing else to the attacker, nothing at all to the bystander whose plate is the same: " + this.aboutVictim(this.attackerConnection) + " " + this.aboutVictim(this.bystanderConnection));
        });
        this.after(1, "nameplates: a pair refreshed from both sides is asked once", () -> {
            this.asked.clear();
            RevivalNameplates.refresh(this.victim.getBukkitEntity());
            RevivalNameplates.refreshViewer(this.attacker.getBukkitEntity());
        });
        this.after(2, "nameplates: a pair refreshed from both sides is asked once (check)", () ->
            this.check(Integer.valueOf(1).equals(this.asked.get(toAttacker)) && Integer.valueOf(1).equals(this.asked.get(toBystander))
                && Integer.valueOf(1).equals(this.asked.get("RevivalAttacker>RevivalBystander")),
                "the victim's viewers and the attacker's view of everyone were each asked once: " + this.asked));
        this.after(1, "nameplates: a style change sends the style and not the text", () -> {
            this.plates.put(toAttacker, this.plates.get(toAttacker).style(NameplateStyle.VANILLA.seeThrough(false).scale(1.5F)));
            this.refreshVictim();
        });
        this.after(2, "nameplates: a style change sends the style and not the text (check)", () -> {
            final List<ClientboundSetEntityDataPacket> sent = plateData(this.attackerConnection, this.plateId);
            this.check(sent.size() == 1 && plateValue(sent.getFirst(), TextDisplay.REVIVAL_TEXT) == null && plateValue(sent.getFirst(), TextDisplay.REVIVAL_TRANSLATION) == null,
                "the first line gets one packet without the text, and stays where it is: " + sent);
            this.check(plateValue(sent.getFirst(), TextDisplay.REVIVAL_STYLE_FLAGS) == TextDisplay.FLAG_USE_DEFAULT_BACKGROUND
                && plateValue(sent.getFirst(), TextDisplay.REVIVAL_SCALE).y() == 1.5F, "no see-through, scaled 1.5");
            final List<ClientboundSetEntityDataPacket> above = plateData(this.attackerConnection, this.secondLineId);
            this.check(above.size() == 1 && plateValue(above.getFirst(), TextDisplay.REVIVAL_TEXT) == null && plateValue(above.getFirst(), TextDisplay.REVIVAL_SCALE).y() == 1.5F
                && Math.abs(plateValue(above.getFirst(), TextDisplay.REVIVAL_TRANSLATION).y() - 0.725F) < EPSILON, "the second line is scaled too, and moves up to keep its distance: " + above);
        });
        this.after(2, "nameplates: sneaking dims the plate for every viewer", () -> {
            this.clearConnections();
            this.sneak(true);
        });
        this.after(3, "nameplates: sneaking dims the plate for every viewer (check)", () -> {
            for (final RecordingConnection viewer : List.of(this.attackerConnection, this.bystanderConnection)) {
                final List<ClientboundSetEntityDataPacket> sent = plateData(viewer, this.plateId);
                this.check(sent.size() == 1 && plateValue(sent.getFirst(), TextDisplay.REVIVAL_TEXT_OPACITY) == (byte) 32
                    && plateValue(sent.getFirst(), TextDisplay.REVIVAL_STYLE_FLAGS) == TextDisplay.FLAG_USE_DEFAULT_BACKGROUND
                    && plateValue(sent.getFirst(), TextDisplay.REVIVAL_VIEW_RANGE) == 0.5F, "one packet: opacity 32, no see-through, half the view range: " + sent);
            }
            final List<ClientboundSetEntityDataPacket> above = plateData(this.attackerConnection, this.secondLineId);
            this.check(above.size() == 1 && plateValue(above.getFirst(), TextDisplay.REVIVAL_TEXT_OPACITY) == (byte) 32, "the attacker's second line is dimmed with the first: " + above);
            this.check(plateData(this.bystanderConnection, this.secondLineId).isEmpty(), "the bystander, whose plate has one line, is sent nothing for a second");
            this.clearConnections();
            this.sneak(false);
        });
        this.after(3, "nameplates: standing up restores the plate", () -> {
            final List<ClientboundSetEntityDataPacket> sent = plateData(this.bystanderConnection, this.plateId);
            this.check(sent.size() == 1 && plateValue(sent.getFirst(), TextDisplay.REVIVAL_TEXT_OPACITY) == (byte) -1
                && (plateValue(sent.getFirst(), TextDisplay.REVIVAL_STYLE_FLAGS) & TextDisplay.FLAG_SEE_THROUGH) != 0, "opaque and see-through again: " + sent);
        });
        this.after(1, "nameplates: a plate with no lines is removed", () -> {
            this.plates.put(toAttacker, Nameplate.of());
            this.refreshVictim();
        });
        this.after(2, "nameplates: a plate with no lines is removed (check)", () -> {
            this.check(removedId(this.attackerConnection, this.plateId) && removedId(this.attackerConnection, this.secondLineId) && !removed(this.attackerConnection, this.victim),
                "the attacker lost both lines of the plate and kept the player");
            this.check(this.aboutVictim(this.bystanderConnection).isEmpty(), "the bystander's plate is untouched: " + this.aboutVictim(this.bystanderConnection));
            this.plates.remove(toAttacker);
            this.refreshVictim();
        });
        this.after(2, "nameplates: a plate that gets lines again is spawned again", () ->
            this.check(bundleAdding(this.attackerConnection, this.plateId).size() == 3, "add, values and passengers in one bundle"));

        this.after(1, "name mask: on, other players are sent under the mask name", () -> {
            this.clearConnections();
            this.revivalYml("nameplates.mask-names.enabled", true);
        });
        this.after(1, "name mask: the switch reaches one viewer a tick, not all at once", () -> {
            int reached = 0;
            for (final RecordingConnection viewer : List.of(this.attackerConnection, this.victimConnection, this.bystanderConnection)) {
                if (flat(viewer).stream().anyMatch(packet -> packet instanceof ClientboundPlayerInfoRemovePacket)) {
                    reached++;
                }
            }
            this.check(NameMask.active() && reached == 1, "one tick on, the mask is on and one of the three viewers has been sent the others again: " + reached);
        });
        this.after(3, "name mask: on, other players are sent under the mask name (check)", () -> {
            this.check(NameMask.active() && NameMask.asksServer(new net.minecraft.commands.arguments.EntityArgument(true, true)), "the mask is on, and entity arguments ask the server for names");
            final List<Packet<?>> sent = flat(this.attackerConnection);
            final List<ClientboundPlayerInfoUpdatePacket.Entry> entries = added(this.attackerConnection, this.victim);
            this.check(entries.size() == 1 && MASK_NAME.equals(entries.getFirst().profile().name()), "the attacker's entry for the victim carries the mask name: " + entries);
            this.check(entries.getFirst().profile().properties().containsKey("textures"), "and keeps the skin");
            this.check(entries.getFirst().displayName() != null && "RevivalVictim".equals(entries.getFirst().displayName().getString()), "the tab list keeps the real name");
            this.check(added(this.attackerConnection, this.attacker).isEmpty(), "the attacker's own entry is left alone");
            final int remove = index(sent, packet -> packet instanceof final ClientboundPlayerInfoRemovePacket gone && gone.profileIds().contains(this.victim.getUUID()));
            final int despawn = index(sent, packet -> packet instanceof final ClientboundRemoveEntitiesPacket gone && gone.entityIds().contains(this.victim.getId()) && gone.entityIds().contains(this.plateId));
            final int info = index(sent, packet -> packet instanceof final ClientboundPlayerInfoUpdatePacket update && update.entries().stream().anyMatch(entry -> entry.profileId().equals(this.victim.getUUID())));
            final int spawn = index(sent, packet -> packet instanceof final ClientboundAddEntityPacket add && add.getId() == this.victim.getId());
            final int plate = index(sent, packet -> packet instanceof final ClientboundAddEntityPacket add && add.getId() == this.plateId);
            this.check(remove >= 0 && remove < despawn && despawn < info && info < spawn && spawn < plate,
                "old entry, old entity and plate, new entry, new entity, new plate, in that order: " + remove + " " + despawn + " " + info + " " + spawn + " " + plate);
            this.check(!bundleAdding(this.attackerConnection, this.victim.getId()).isEmpty() && bundleAdding(this.attackerConnection, this.victim.getId()).contains(sent.get(remove)),
                "all in one bundle, so the client never draws a frame without the player");
            this.check(sent.stream().anyMatch(packet -> packet instanceof final ClientboundSetPlayerTeamPacket team && team.getName().equals("revival_mask") && team.getPlayers().contains(MASK_NAME)),
                "a team hides the name tag of anyone under the mask name");
            this.check(sent.stream().anyMatch(packet -> packet instanceof final ClientboundCustomChatCompletionsPacket completions
                && completions.action() == ClientboundCustomChatCompletionsPacket.Action.ADD && completions.entries().contains("RevivalVictim")), "chat completion is given the real name");
            this.clearConnections();
            this.attacker.connection.send(ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(List.of(this.attacker, this.victim)));
            this.check(added(this.attackerConnection, this.attacker).getFirst().profile().name().equals("RevivalAttacker")
                && added(this.attackerConnection, this.victim).getFirst().profile().name().equals(MASK_NAME), "any later entry is masked the same way, the viewer's own never");
        });
        this.after(1, "name mask: a player hidden from a viewer takes the plate and the completion along", () -> {
            this.clearConnections();
            this.attacker.getBukkitEntity().hidePlayer(this, this.victim.getBukkitEntity());
            final List<Packet<?>> sent = flat(this.attackerConnection);
            this.check(sent.stream().anyMatch(packet -> packet instanceof final ClientboundRemoveEntitiesPacket gone && gone.entityIds().contains(this.victim.getId()) && gone.entityIds().contains(this.plateId)),
                "one remove packet names the player and the plate");
            this.check(sent.stream().anyMatch(packet -> packet instanceof final ClientboundCustomChatCompletionsPacket completions
                && completions.action() == ClientboundCustomChatCompletionsPacket.Action.REMOVE && completions.entries().contains("RevivalVictim")), "the real name leaves chat completion with the entry");
            this.clearConnections();
            this.attacker.getBukkitEntity().showPlayer(this, this.victim.getBukkitEntity());
        });
        this.after(3, "name mask: a player shown again comes back masked, with a plate", () -> {
            final List<Packet<?>> bundle = bundleAdding(this.attackerConnection, this.victim.getId());
            final int spawn = index(bundle, packet -> packet instanceof final ClientboundAddEntityPacket add && add.getId() == this.victim.getId());
            final int plate = index(bundle, packet -> packet instanceof final ClientboundAddEntityPacket add && add.getId() == this.plateId);
            this.check(spawn >= 0 && spawn < plate, "the plate is in the bundle that spawns the player, after the player: " + spawn + " " + plate);
            final List<ClientboundPlayerInfoUpdatePacket.Entry> entries = added(this.attackerConnection, this.victim);
            this.check(entries.size() == 1 && MASK_NAME.equals(entries.getFirst().profile().name()), "the entry Bukkit sent was masked: " + entries);
        });
        this.after(1, "name mask: tab names follow the viewer's teams", () -> {
            this.clearConnections();
            this.allies = this.getServer().getScoreboardManager().getMainScoreboard().registerNewTeam("revival_live_allies");
            this.allies.prefix(net.kyori.adventure.text.Component.text("[A] "));
            this.allies.addEntry("RevivalAttacker");
            this.allies.addEntry("RevivalVictim");
        });
        this.after(2, "name mask: tab names follow the viewer's teams (check)", () -> {
            final List<ClientboundPlayerInfoUpdatePacket> names = flat(this.attackerConnection).stream()
                .filter(packet -> packet instanceof final ClientboundPlayerInfoUpdatePacket info && info.actions().equals(java.util.EnumSet.of(ClientboundPlayerInfoUpdatePacket.Action.UPDATE_DISPLAY_NAME)))
                .map(packet -> (ClientboundPlayerInfoUpdatePacket) packet).toList();
            this.check(names.size() == 1 && names.getFirst().entries().size() == 1 && names.getFirst().entries().getFirst().profileId().equals(this.victim.getUUID())
                && "[A] RevivalVictim".equals(names.getFirst().entries().getFirst().displayName().getString()), "one display-name packet with the victim's team prefix: " + names);
        });
        this.after(12, "name mask: an invisible teammate is sent under their own name", () -> {
            this.clearConnections();
            this.victim.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, 600, 0));
        });
        this.after(3, "name mask: an invisible teammate is sent under their own name (check)", () -> {
            final List<ClientboundPlayerInfoUpdatePacket.Entry> entries = added(this.attackerConnection, this.victim);
            this.check(this.victim.isInvisible() && entries.size() == 1 && "RevivalVictim".equals(entries.getFirst().profile().name()),
                "the teammate got the victim again under the real name, so their client draws a ghost: " + entries);
            this.check(!bundleAdding(this.attackerConnection, this.victim.getId()).isEmpty() && !bundleAdding(this.attackerConnection, this.plateId).isEmpty(), "entity and plate re-sent in a bundle");
            this.check(added(this.bystanderConnection, this.victim).isEmpty() && !removed(this.bystanderConnection, this.victim), "a viewer outside the team keeps the masked player");
            this.check(Nameplates.stats(this.server).revealed() == 1, "one revealed pair: " + Nameplates.stats(this.server));
            this.clearConnections();
            this.victim.removeEffect(MobEffects.INVISIBILITY);
        });
        this.after(4, "name mask: a flickering effect cannot re-send the player every tick", () ->
            this.check(!this.victim.isInvisible() && added(this.attackerConnection, this.victim).isEmpty(), "visible again, and inside the swap cooldown nothing was re-sent"));
        this.after(12, "name mask: masked again once the cooldown is over", () -> {
            final List<ClientboundPlayerInfoUpdatePacket.Entry> entries = added(this.attackerConnection, this.victim);
            this.check(entries.size() == 1 && MASK_NAME.equals(entries.getFirst().profile().name()), "re-sent once under the mask name: " + entries);
            this.check(Nameplates.stats(this.server).revealed() == 0, "no revealed pair left");
        });
        this.after(1, "name mask: an anonymous plate sends the player with no name and no skin", () -> {
            this.plates.put(toBystander, Nameplate.of(net.kyori.adventure.text.Component.text("Enemy")).anonymous(true));
            this.refreshVictim();
        });
        this.after(2, "name mask: an anonymous plate sends the player with no name and no skin (check)", () -> {
            final List<ClientboundPlayerInfoUpdatePacket.Entry> entries = added(this.bystanderConnection, this.victim);
            this.check(entries.size() == 1 && MASK_NAME.equals(entries.getFirst().profile().name()) && entries.getFirst().profile().properties().isEmpty(), "mask name, no skin: " + entries);
            this.check("[A] RevivalVictim".equals(entries.getFirst().displayName().getString()), "the tab list still has the real name, with the prefix the viewer's scoreboard gives it");
            final List<Packet<?>> bundle = bundleAdding(this.bystanderConnection, this.plateId);
            this.check(bundle.stream().anyMatch(packet -> packet instanceof final ClientboundSetEntityDataPacket data && data.id() == this.plateId
                && "Enemy".equals(plateValue(data, TextDisplay.REVIVAL_TEXT).getString())), "the plate says Enemy");
            this.check(this.aboutVictim(this.attackerConnection).isEmpty(), "nothing changes for the other viewer: " + this.aboutVictim(this.attackerConnection));
            this.clearConnections();
            this.revivalYml("nameplates.mask-names.enabled", false);
        });
        this.after(4, "name mask: off, and an anonymous pair stays anonymous", () -> {
            this.check(!NameMask.active() && !NameMask.asksServer(new net.minecraft.commands.arguments.EntityArgument(true, true)), "the mask is off");
            this.check("RevivalVictim".equals(added(this.attackerConnection, this.victim).getLast().profile().name()), "the attacker has the victim under the real name again");
            final ClientboundPlayerInfoUpdatePacket.Entry entry = added(this.bystanderConnection, this.victim).getLast();
            this.check(MASK_NAME.equals(entry.profile().name()) && entry.profile().properties().isEmpty(), "the bystander still has no name and no skin");
            this.bystander.getBukkitEntity().hidePlayer(this, this.victim.getBukkitEntity());
            this.clearConnections();
            this.bystander.getBukkitEntity().showPlayer(this, this.victim.getBukkitEntity());
        });
        this.after(3, "name mask: a pair that forms anonymous gets the blank entry ahead of the spawn", () -> {
            final List<Packet<?>> bundle = bundleAdding(this.bystanderConnection, this.victim.getId());
            final int blank = index(bundle, packet -> packet instanceof final ClientboundPlayerInfoUpdatePacket info && info.entries().getFirst().profile() != null
                && MASK_NAME.equals(info.entries().getFirst().profile().name()) && info.entries().getFirst().profile().properties().isEmpty());
            final int spawn = index(bundle, packet -> packet instanceof final ClientboundAddEntityPacket add && add.getId() == this.victim.getId());
            this.check(blank >= 0 && blank < spawn, "the blank entry is in the spawn bundle, before the player: " + blank + " " + spawn);
            this.clearConnections();
            this.victim.snapTo(this.spawn.getX() + 150.0, this.spawn.getY(), this.spawn.getZ(), 0.0F, 0.0F);
        });
        this.after(10, "name mask: a pair that leaves view goes back to the default entry", () -> {
            this.check(removed(this.bystanderConnection, this.victim), "150 blocks away the bystander no longer has the victim");
            final List<ClientboundPlayerInfoUpdatePacket.Entry> entries = added(this.bystanderConnection, this.victim);
            this.check(entries.size() == 1 && "RevivalVictim".equals(entries.getFirst().profile().name()) && !entries.getFirst().profile().properties().isEmpty(), "real name and skin back in the list: " + entries);
            this.check(Nameplates.stats(this.server).anonymous() == 0, "no anonymous pair left");
            this.victim.snapTo(this.spawn.getX(), this.spawn.getY(), this.spawn.getZ() + 2.5, 180.0F, 0.0F);
        });
        this.after(20, "nameplates: removing the provider removes every plate", () -> {
            this.check(Nameplates.stats(this.server).anonymous() == 1 && Nameplates.stats(this.server).plates() == 6, "back in view, anonymous to the bystander again: " + Nameplates.stats(this.server));
            this.clearConnections();
            RevivalNameplates.provider(null);
        });
        this.after(2, "nameplates: removing the provider removes every plate (check)", () -> {
            this.check(removedId(this.attackerConnection, this.plateId) && !removed(this.attackerConnection, this.victim), "the attacker lost the plate and kept the player");
            final List<ClientboundPlayerInfoUpdatePacket.Entry> entries = added(this.bystanderConnection, this.victim);
            this.check(entries.size() == 1 && "RevivalVictim".equals(entries.getFirst().profile().name()), "the anonymous pair got its name back: " + entries);
            final Nameplates.Stats stats = Nameplates.stats(this.server);
            this.check(!stats.provider() && stats.plates() == 0 && stats.anonymous() == 0 && stats.pairs() == 6, "no provider, no plates, every pair still in view: " + stats);
            this.allies.unregister();
            this.plates.clear();
        });
    }

    /** The packets a connection was sent about the victim's plate, or that add, remove or re-list the victim. Other traffic (health, latency, time) is left out. */
    private List<Packet<?>> aboutVictim(final RecordingConnection connection) {
        final List<Packet<?>> about = new java.util.ArrayList<>();
        for (final Packet<?> packet : flat(connection)) {
            if (packet instanceof final ClientboundSetEntityDataPacket data && (data.id() == this.plateId || data.id() == this.secondLineId)
                || packet instanceof final ClientboundAddEntityPacket add && (add.getId() == this.plateId || add.getId() == this.secondLineId || add.getId() == this.victim.getId())
                || packet instanceof final ClientboundRemoveEntitiesPacket gone
                    && (gone.entityIds().contains(this.plateId) || gone.entityIds().contains(this.secondLineId) || gone.entityIds().contains(this.victim.getId()))
                || packet instanceof final ClientboundSetPassengersPacket passengers && passengers.getVehicle() == this.victim.getId()
                || packet instanceof final ClientboundPlayerInfoRemovePacket unlisted && unlisted.profileIds().contains(this.victim.getUUID())
                || packet instanceof final ClientboundPlayerInfoUpdatePacket info && info.actions().contains(ClientboundPlayerInfoUpdatePacket.Action.ADD_PLAYER)
                    && info.entries().stream().anyMatch(entry -> entry.profileId().equals(this.victim.getUUID()))) {
                about.add(packet);
            }
        }
        return about;
    }

    /** Every packet a connection was sent, with bundles opened. */
    private static List<Packet<?>> flat(final RecordingConnection connection) {
        final List<Packet<?>> packets = new java.util.ArrayList<>();
        for (final Packet<?> packet : connection.sent) {
            if (packet instanceof final ClientboundBundlePacket bundle) {
                bundle.subPackets().forEach(packets::add);
            } else {
                packets.add(packet);
            }
        }
        return packets;
    }

    /** The contents of the bundle that adds this entity id, or nothing. */
    private static List<Packet<?>> bundleAdding(final RecordingConnection connection, final int id) {
        for (final Packet<?> packet : connection.sent) {
            if (packet instanceof final ClientboundBundlePacket bundle) {
                final List<Packet<?>> subs = new java.util.ArrayList<>();
                bundle.subPackets().forEach(subs::add);
                if (index(subs, sub -> sub instanceof final ClientboundAddEntityPacket add && add.getId() == id) >= 0) {
                    return subs;
                }
            }
        }
        return List.of();
    }

    private static int index(final List<Packet<?>> packets, final java.util.function.Predicate<Packet<?>> test) {
        for (int i = 0; i < packets.size(); i++) {
            if (test.test(packets.get(i))) {
                return i;
            }
        }
        return -1;
    }

    private static List<ClientboundSetEntityDataPacket> plateData(final RecordingConnection connection, final int plateId) {
        final List<ClientboundSetEntityDataPacket> packets = new java.util.ArrayList<>();
        for (final Packet<?> packet : flat(connection)) {
            if (packet instanceof final ClientboundSetEntityDataPacket data && data.id() == plateId) {
                packets.add(data);
            }
        }
        return packets;
    }

    @SuppressWarnings("unchecked")
    private static <T> T plateValue(final ClientboundSetEntityDataPacket packet, final net.minecraft.network.syncher.EntityDataAccessor<T> accessor) {
        for (final net.minecraft.network.syncher.SynchedEntityData.DataValue<?> value : packet.packedItems()) {
            if (value.id() == accessor.id()) {
                return (T) value.value();
            }
        }
        return null;
    }

    /** The player-list entries a connection was sent for this player with their profile, in order. */
    private static List<ClientboundPlayerInfoUpdatePacket.Entry> added(final RecordingConnection connection, final ServerPlayer player) {
        final List<ClientboundPlayerInfoUpdatePacket.Entry> entries = new java.util.ArrayList<>();
        for (final Packet<?> packet : flat(connection)) {
            if (packet instanceof final ClientboundPlayerInfoUpdatePacket info && info.actions().contains(ClientboundPlayerInfoUpdatePacket.Action.ADD_PLAYER)) {
                for (final ClientboundPlayerInfoUpdatePacket.Entry entry : info.entries()) {
                    if (entry.profileId().equals(player.getUUID())) {
                        entries.add(entry);
                    }
                }
            }
        }
        return entries;
    }

    private ServerPlayer fakePlayer(final String name, final RecordingConnection connection) {
        // A skin, so the name mask's scenarios can tell a kept skin from a blanked one
        final GameProfile profile = new GameProfile(UUID.nameUUIDFromBytes(("revival-live-" + name).getBytes()), name,
            new com.mojang.authlib.properties.PropertyMap(com.google.common.collect.ImmutableMultimap.of("textures", new com.mojang.authlib.properties.Property("textures", "revival-live"))));
        final ServerPlayer player = new ServerPlayer(this.server, this.level, profile, ClientInformation.createDefault());
        this.server.getPlayerList().placeNewPlayer(connection, player, CommonListenerCookie.createInitial(profile, false));
        player.connection.handleAcceptPlayerLoad(new ServerboundPlayerLoadedPacket());
        return player;
    }

    // Attacker at spawn facing +z (yaw 0), victim 2.5 blocks ahead, both standing, fresh counters
    private void reset(final Item weapon, final int window) {
        this.attacker.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(weapon));
        this.victim.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        this.attacker.snapTo(this.spawn.getX(), this.spawn.getY(), this.spawn.getZ(), 0.0F, 0.0F);
        this.victim.snapTo(this.spawn.getX(), this.spawn.getY(), this.spawn.getZ() + 2.5, 180.0F, 0.0F);
        this.victim.setDeltaMovement(Vec3.ZERO);
        this.victim.setHealth(20.0F);
        this.victim.invulnerableDuration = window;
        this.victim.damageCooldownTime = 0;
        this.victim.lastHurt = 0.0F;
        this.victim.revivalDamageWindows = null;
        this.knockbacks = 0;
        this.velocityEvents = 0;
        this.revivalKnocks = 0;
        this.victimConnection.sent.clear();
    }

    private void hit() {
        this.attacker.connection.handleAttack(new ServerboundAttackPacket(this.victim.getId()));
    }

    private void sprint(final boolean start) {
        this.attacker.connection.handlePlayerCommand(new ServerboundPlayerCommandPacket(this.attacker,
            start ? ServerboundPlayerCommandPacket.Action.START_SPRINTING : ServerboundPlayerCommandPacket.Action.STOP_SPRINTING));
    }

    private List<Vec3> motionPackets() {
        return this.victimConnection.sent.stream()
            .filter(packet -> packet instanceof final ClientboundSetEntityMotionPacket motion && motion.id() == this.victim.getId())
            .map(packet -> ((ClientboundSetEntityMotionPacket) packet).movement())
            .toList();
    }

    private DataComponentPatch encodedPatch(final ItemStack stack) {
        final RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), this.level.registryAccess());
        ItemStack.OPTIONAL_STREAM_CODEC.encode(buffer, stack);
        buffer.readVarInt();
        Item.STREAM_CODEC.decode(buffer);
        return DataComponentPatch.STREAM_CODEC.decode(buffer);
    }

    private ItemStack roundTrip(final ItemStack stack) {
        final RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), this.level.registryAccess());
        ItemStack.OPTIONAL_STREAM_CODEC.encode(buffer, stack);
        return ItemStack.OPTIONAL_STREAM_CODEC.decode(buffer);
    }

    private static boolean near(final Vec3 motion, final double x, final double y, final double z) {
        return Math.abs(motion.x - x) < EPSILON && Math.abs(motion.y - y) < EPSILON && Math.abs(motion.z - z) < EPSILON;
    }

    private void after(final int ticks, final String name, final Runnable action) {
        this.steps.add(new Step(ticks, name, action));
    }

    private void next() {
        final Step step = this.steps.poll();
        if (step == null) {
            if (this.misses > 0) {
                this.getLogger().severe("REVIVAL_LIVE_FAIL " + this.nonce + " " + this.misses + " checks or steps missed");
            }
            this.getLogger().info("REVIVAL_LIVE_DONE " + this.nonce + " checks=" + this.checks);
            this.getServer().shutdown();
            return;
        }
        this.getServer().getScheduler().runTaskLater(this, () -> {
            try {
                step.action().run();
            } catch (final Throwable failure) {
                if (!KEEP_GOING) {
                    this.fail(step.name(), failure);
                    return;
                }
                this.misses++;
                this.getLogger().warning("REVIVAL_LIVE_MISS " + this.nonce + " " + step.name() + ": " + failure);
            }
            this.next();
        }, Math.max(1, step.delay()));
    }

    private void check(final boolean passed, final String detail) {
        if (!passed) {
            if (!KEEP_GOING) {
                throw new AssertionError(detail);
            }
            this.misses++;
            this.getLogger().warning("REVIVAL_LIVE_MISS " + this.nonce + " " + detail);
            return;
        }
        this.checks++;
        this.getLogger().info("REVIVAL_LIVE_PASS " + this.nonce + " " + detail);
    }

    private void fail(final String step, final Throwable failure) {
        this.getLogger().log(Level.SEVERE, "REVIVAL_LIVE_FAIL " + this.nonce + " " + step + ": " + failure.getMessage(), failure);
        this.getServer().shutdown();
    }
}
