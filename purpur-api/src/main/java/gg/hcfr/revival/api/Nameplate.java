package gg.hcfr.revival.api;

import java.util.List;
import java.util.Objects;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.NullMarked;

/**
 * What one viewer sees above one player. See {@link RevivalNameplates}.
 *
 * @param lines the text, one entry per line: the first sits where a vanilla name tag sits and each further one is
 *     drawn above it as a tag of its own, as wide as its own text. No lines means no plate
 * @param style how the plate is drawn
 * @param anonymous whether this viewer is sent the player under the mask name with the default skin, so nothing on
 *     their client says who it is. The tab list keeps the player's real name
 */
@NullMarked
public record Nameplate(List<Component> lines, NameplateStyle style, boolean anonymous) {

    public Nameplate {
        lines = List.copyOf(lines);
        Objects.requireNonNull(style, "style");
    }

    /** A plate with these lines that looks like a vanilla name tag. */
    public static Nameplate of(final Component... lines) {
        return new Nameplate(List.of(lines), NameplateStyle.VANILLA, false);
    }

    /** A plate with these lines that looks like a vanilla name tag. */
    public static Nameplate of(final List<Component> lines) {
        return new Nameplate(lines, NameplateStyle.VANILLA, false);
    }

    public Nameplate style(final NameplateStyle style) {
        return new Nameplate(this.lines, style, this.anonymous);
    }

    public Nameplate anonymous(final boolean anonymous) {
        return new Nameplate(this.lines, this.style, anonymous);
    }
}
