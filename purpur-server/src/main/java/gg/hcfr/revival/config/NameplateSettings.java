package gg.hcfr.revival.config;

/**
 * The global {@code nameplates} section: the parts of a server-side nameplate that a plugin's
 * {@link gg.hcfr.revival.api.NameplateStyle} does not choose, and the name mask.
 *
 * @param height how far above the top of the player's hitbox the first line's lower edge sits, in blocks; 0.275 is
 *     where a vanilla name tag is
 * @param lineGap the space between one line of a plate and the line above it, in blocks, for a plate at scale 1
 * @param lineWidth the width in pixels past which the client would wrap a line; wide enough that it never does
 * @param sneakOpacity the text opacity (4 to 255) of a sneaking player's plate; 32 is a vanilla sneaking name tag
 * @param sneakViewRange what a sneaking player's plate multiplies its view range by; 0.5 is vanilla's 32 blocks
 * @param maskNames whether every other player reaches a client under {@code maskName} instead of their own name.
 *     Runs only while a plugin has set a nameplate provider, which draws the real names
 * @param maskName the profile name masked players are sent under, at most 16 characters
 * @param revealInvisibleAllies whether an invisible player is sent under their own name to viewers whose scoreboard
 *     team has them as a friendly invisible, so those clients still draw them translucent
 * @param swapCooldownTicks ticks one viewer's copy of a player keeps its identity before it may be re-sent under
 *     another, so an effect that flickers cannot respawn the player every tick
 */
public record NameplateSettings(
    double height,
    double lineGap,
    int lineWidth,
    int sneakOpacity,
    double sneakViewRange,
    boolean maskNames,
    String maskName,
    boolean revealInvisibleAllies,
    int swapCooldownTicks
) {

    static final String PATH = "nameplates.";
    static final String MASK = PATH + "mask-names.";
    static final String DEFAULT_MASK_NAME = "§kHCFR";
    /** The longest profile name a client accepts. */
    static final int MAX_NAME_LENGTH = 16;

    static NameplateSettings read(final ConfigReader reader) {
        int lineWidth = reader.getInt(PATH + "line-width", 1000);
        if (lineWidth < 1) {
            reader.problem(PATH + "line-width", lineWidth, "1 or more", 1000);
            lineWidth = 1000;
        }
        // Below 4 the client draws text fully opaque, which is the opposite of what a small number asks for
        int sneakOpacity = reader.getInt(PATH + "sneak-opacity", 32);
        if (sneakOpacity < 4 || sneakOpacity > 255) {
            reader.problem(PATH + "sneak-opacity", sneakOpacity, "4 to 255", 32);
            sneakOpacity = 32;
        }
        double sneakViewRange = reader.getDouble(PATH + "sneak-view-range", 0.5);
        if (sneakViewRange < 0.0) {
            reader.problem(PATH + "sneak-view-range", sneakViewRange, "0 or more", 0.5);
            sneakViewRange = 0.5;
        }
        String maskName = reader.getString(MASK + "name", DEFAULT_MASK_NAME);
        if (maskName.isEmpty() || maskName.length() > MAX_NAME_LENGTH) {
            reader.problem(MASK + "name", maskName, "1 to " + MAX_NAME_LENGTH + " characters", DEFAULT_MASK_NAME);
            maskName = DEFAULT_MASK_NAME;
        }
        int swapCooldown = reader.getInt(MASK + "swap-cooldown-ticks", 10);
        if (swapCooldown < 0) {
            reader.problem(MASK + "swap-cooldown-ticks", swapCooldown, "0 or more", 10);
            swapCooldown = 10;
        }
        return new NameplateSettings(
            reader.getDouble(PATH + "height", 0.275),
            reader.getDouble(PATH + "line-gap", 0.05),
            lineWidth,
            sneakOpacity,
            sneakViewRange,
            reader.getBoolean(MASK + "enabled", false),
            maskName,
            reader.getBoolean(MASK + "reveal-invisible-allies", true),
            swapCooldown
        );
    }
}
