package gg.hcfr.revival.command;

import gg.hcfr.revival.config.RevivalConfig;
import gg.hcfr.revival.config.RevivalSettings;
import io.papermc.paper.ServerBuildInfo;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;
import org.bukkit.plugin.PluginManager;
import org.bukkit.util.StringUtil;
import org.jspecify.annotations.Nullable;

/** {@code /revival reload [force] | version | status [section] | kb ...}. */
public final class RevivalCommand extends Command {

    public static final String LABEL = "revival";
    public static final String PERMISSION = "revival.command";
    public static final String RELOAD_PERMISSION = PERMISSION + ".reload";
    public static final String VERSION_PERMISSION = PERMISSION + ".version";
    public static final String KNOCKBACK_PERMISSION = PERMISSION + ".knockback";

    private static final String RELOAD = "reload";
    private static final String FORCE = "force";
    private static final String VERSION = "version";
    private static final String STATUS = "status";

    public RevivalCommand() {
        super(LABEL);
        this.description = "RevivalPaper commands";
        this.usageMessage = "/" + LABEL + " [" + RELOAD + " [" + FORCE + "] | " + VERSION + " | " + STATUS + " | " + KnockbackCommand.LABEL + "]";
        this.setPermission(PERMISSION);
    }

    /** Registers the command permissions once; safe to call again after {@code /reload}. */
    public static void registerPermissions() {
        final PluginManager pluginManager = Bukkit.getPluginManager();
        addPermission(pluginManager, new Permission(RELOAD_PERMISSION, "Reload revival.yml", PermissionDefault.OP));
        addPermission(pluginManager, new Permission(VERSION_PERMISSION, "Show the RevivalPaper build", PermissionDefault.OP));
        addPermission(pluginManager, new Permission(KNOCKBACK_PERMISSION, "Edit and assign knockback profiles", PermissionDefault.OP));
        addPermission(pluginManager, new Permission(gg.hcfr.revival.obfuscator.PlayerObfuscator.BYPASS_PERMISSION, "See players the player obfuscator withholds", PermissionDefault.OP));
        addPermission(pluginManager, new Permission(PERMISSION, "Use /revival", PermissionDefault.OP, Map.of(RELOAD_PERMISSION, true, VERSION_PERMISSION, true, KNOCKBACK_PERMISSION, true)));
    }

    private static void addPermission(final PluginManager pluginManager, final Permission permission) {
        if (pluginManager.getPermission(permission.getName()) == null) {
            pluginManager.addPermission(permission);
        }
    }

    @Override
    public boolean execute(final CommandSender sender, final String commandLabel, final String[] args) {
        if (!this.testPermission(sender)) {
            return true;
        }
        final String subcommand = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        switch (subcommand) {
            case RELOAD -> this.reload(sender, args.length > 1 && args[1].equalsIgnoreCase(FORCE));
            case VERSION, "ver" -> this.version(sender);
            case STATUS -> this.status(sender, args);
            case KnockbackCommand.LABEL, "knockback" -> {
                if (sender.hasPermission(KNOCKBACK_PERMISSION)) {
                    KnockbackCommand.execute(sender, args);
                } else {
                    sender.sendMessage(Bukkit.permissionMessage());
                }
            }
            default -> sender.sendMessage(Component.text("Usage: " + this.usageMessage, NamedTextColor.RED));
        }
        return true;
    }

    @Override
    public List<String> tabComplete(final CommandSender sender, final String alias, final String[] args, final @Nullable Location location) {
        if (args.length == 0 || !this.testPermissionSilent(sender)) {
            return List.of();
        }
        if (args.length > 1) {
            if (args.length == 2 && args[0].equalsIgnoreCase(RELOAD) && sender.hasPermission(RELOAD_PERMISSION)) {
                return StringUtil.copyPartialMatches(args[1], List.of(FORCE), new ArrayList<>(1));
            }
            if (args.length == 2 && args[0].equalsIgnoreCase(STATUS) && sender.hasPermission(VERSION_PERMISSION)) {
                return StringUtil.copyPartialMatches(args[1], StatusReport.SECTION_KEYS, new ArrayList<>(StatusReport.SECTION_KEYS.size()));
            }
            return args[0].equalsIgnoreCase(KnockbackCommand.LABEL) && sender.hasPermission(KNOCKBACK_PERMISSION) ? KnockbackCommand.tabComplete(args) : List.of();
        }
        final List<String> options = new ArrayList<>(4);
        if (sender.hasPermission(RELOAD_PERMISSION)) {
            options.add(RELOAD);
        }
        if (sender.hasPermission(VERSION_PERMISSION)) {
            options.add(VERSION);
            options.add(STATUS);
        }
        if (sender.hasPermission(KNOCKBACK_PERMISSION)) {
            options.add(KnockbackCommand.LABEL);
        }
        return StringUtil.copyPartialMatches(args[0], options, new ArrayList<>(options.size()));
    }

    private void reload(final CommandSender sender, final boolean force) {
        if (!sender.hasPermission(RELOAD_PERMISSION)) {
            sender.sendMessage(Bukkit.permissionMessage());
            return;
        }
        if (!force && RevivalConfig.loadInfo().unsavedKnockbackSinceMillis() != 0L) {
            sender.sendMessage(Component.text("Not reloaded: /revival kb edits are unsaved, and a reload drops them. Keep them with '/" + LABEL + " "
                + KnockbackCommand.LABEL + " save', or drop them with '/" + LABEL + " " + RELOAD + " " + FORCE + "'.", NamedTextColor.RED));
            return;
        }
        Command.broadcastCommandMessage(sender, Component.text("Reloading revival.yml...", NamedTextColor.GREEN));
        final RevivalConfig.Reload result = RevivalConfig.reload();
        if (!result.loaded()) {
            Command.broadcastCommandMessage(sender, Component.text("revival.yml could not be loaded, so the previous settings are still live. See the console.", NamedTextColor.RED));
        } else if (!result.problems().isEmpty()) {
            Command.broadcastCommandMessage(sender, Component.text("revival.yml reloaded, but " + result.problems().size() + " value(s) had the wrong type and use their defaults:", NamedTextColor.YELLOW));
            for (final String problem : result.problems()) {
                sender.sendMessage(Component.text(" - " + problem, NamedTextColor.YELLOW));
            }
        } else {
            Command.broadcastCommandMessage(sender, Component.text("revival.yml reloaded.", NamedTextColor.GREEN));
        }
        if (result.loaded() && RevivalConfig.performanceRestartNeeded()) {
            sender.sendMessage(Component.text("The performance section differs from what this server started with. It is only read at startup, so restart to apply it.", NamedTextColor.YELLOW));
        }
    }

    private void version(final CommandSender sender) {
        if (!sender.hasPermission(VERSION_PERMISSION)) {
            sender.sendMessage(Bukkit.permissionMessage());
            return;
        }
        final ServerBuildInfo build = ServerBuildInfo.buildInfo();
        sender.sendMessage(Component.text(
            build.brandName() + " " + build.asString(ServerBuildInfo.StringRepresentation.VERSION_FULL)
                + " (revival.yml config-version " + RevivalConfig.settings().configVersion() + ")",
            NamedTextColor.GRAY
        ));
    }

    /**
     * {@code /revival status [server | combat | obfuscator | gate]}: everything RevivalPaper is running with and its
     * counters. Gathering it reads settings, plain counters and published arrays, once per online player at most; it
     * runs no line-of-sight test and changes nothing.
     */
    private void status(final CommandSender sender, final String[] args) {
        if (!sender.hasPermission(VERSION_PERMISSION)) {
            sender.sendMessage(Bukkit.permissionMessage());
            return;
        }
        final java.util.Set<StatusReport.Section> sections = java.util.EnumSet.allOf(StatusReport.Section.class);
        if (args.length > 1) {
            final String wanted = args[1].toLowerCase(Locale.ROOT);
            sections.removeIf(section -> !section.key().equals(wanted));
            if (sections.isEmpty()) {
                sender.sendMessage(Component.text("Usage: /" + LABEL + " " + STATUS + " [" + String.join(" | ", StatusReport.SECTION_KEYS) + "]", NamedTextColor.RED));
                return;
            }
        }
        final RevivalSettings settings = RevivalConfig.settings();
        final List<net.minecraft.server.level.ServerPlayer> players = net.minecraft.server.MinecraftServer.getServer().getPlayerList().getPlayers();
        int ownKnockback = 0;
        for (final net.minecraft.server.level.ServerPlayer player : players) {
            if (player.revivalKnockbackProfile != null) {
                ownKnockback++;
            }
        }
        final java.util.Set<String> worlds = new java.util.HashSet<>();
        for (final org.bukkit.World world : Bukkit.getWorlds()) {
            worlds.add(world.getName());
        }
        final ServerBuildInfo build = ServerBuildInfo.buildInfo();
        final StatusReport.Runtime runtime = new StatusReport.Runtime(
            build.brandName() + " " + build.asString(ServerBuildInfo.StringRepresentation.VERSION_FULL),
            java.lang.management.ManagementFactory.getRuntimeMXBean().getUptime(),
            System.currentTimeMillis(),
            RevivalConfig.loadInfo(),
            ownKnockback,
            gg.hcfr.revival.combat.LegacyKnockback.DEBUG.size(),
            worlds,
            String.valueOf(io.papermc.paper.configuration.GlobalConfiguration.get().anticheat.obfuscation.items.binding.level),
            gg.hcfr.revival.obfuscator.EquipmentUpdates.compared(),
            gg.hcfr.revival.obfuscator.EquipmentUpdates.skipped(),
            gg.hcfr.revival.obfuscator.PlayerObfuscator.stats(players),
            gg.hcfr.revival.obfuscator.PerceptionGate.stats(),
            gg.hcfr.revival.nameplate.Nameplates.stats(net.minecraft.server.MinecraftServer.getServer())
        );
        final List<Component> lines = new ArrayList<>();
        lines.add(Component.text("RevivalPaper status", NamedTextColor.GOLD));
        for (final StatusReport.Line line : StatusReport.lines(settings, runtime, sections)) {
            lines.add(line.heading()
                ? Component.text(line.text(), NamedTextColor.YELLOW)
                : Component.text("  " + line.text(), NamedTextColor.GRAY));
        }
        // One message, so the console logs it as one entry
        sender.sendMessage(Component.join(net.kyori.adventure.text.JoinConfiguration.newlines(), lines));
    }
}
