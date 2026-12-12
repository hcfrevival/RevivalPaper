package gg.hcfr.revival.api;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * How a {@link Nameplate} is drawn: the text display values that suit a tag above a player's head. Where it sits,
 * that it faces the viewer and that it never wraps are fixed by the server. A sneaking player's plate is dimmed and
 * stops showing through walls whatever the style says, as a vanilla name tag does.
 *
 * @param shadow whether the text has a drop shadow
 * @param seeThrough whether the plate shows through blocks
 * @param backgroundArgb the background colour as ARGB, or null for the client's own name tag background
 * @param textOpacity the text's opacity as an unsigned byte; -1 is opaque
 * @param scale the plate's size; the first line stays at head height and the plate grows upward
 * @param viewRange how far away the plate is drawn; 1 is 64 blocks at the client's default entity distance
 * @param blockLight the block light the plate is lit with, 0 to 15, or null for the light where it is
 * @param skyLight the sky light the plate is lit with, 0 to 15, or null for the light where it is
 */
@NullMarked
public record NameplateStyle(
    boolean shadow,
    boolean seeThrough,
    @Nullable Integer backgroundArgb,
    byte textOpacity,
    float scale,
    float viewRange,
    @Nullable Integer blockLight,
    @Nullable Integer skyLight
) {

    /** A plate that looks like a vanilla name tag. */
    public static final NameplateStyle VANILLA = new NameplateStyle(false, true, null, (byte) -1, 1.0F, 1.0F, null, null);

    public NameplateStyle {
        if (!(scale > 0.0F)) {
            throw new IllegalArgumentException("scale must be positive: " + scale);
        }
        if (!(viewRange >= 0.0F)) {
            throw new IllegalArgumentException("viewRange must not be negative: " + viewRange);
        }
        if ((blockLight == null) != (skyLight == null)) {
            throw new IllegalArgumentException("blockLight and skyLight are set together or not at all");
        }
        if (blockLight != null && (blockLight < 0 || blockLight > 15)) {
            throw new IllegalArgumentException("blockLight must be 0-15: " + blockLight);
        }
        if (skyLight != null && (skyLight < 0 || skyLight > 15)) {
            throw new IllegalArgumentException("skyLight must be 0-15: " + skyLight);
        }
    }

    public NameplateStyle shadow(final boolean shadow) {
        return new NameplateStyle(shadow, this.seeThrough, this.backgroundArgb, this.textOpacity, this.scale, this.viewRange, this.blockLight, this.skyLight);
    }

    public NameplateStyle seeThrough(final boolean seeThrough) {
        return new NameplateStyle(this.shadow, seeThrough, this.backgroundArgb, this.textOpacity, this.scale, this.viewRange, this.blockLight, this.skyLight);
    }

    public NameplateStyle backgroundArgb(final @Nullable Integer backgroundArgb) {
        return new NameplateStyle(this.shadow, this.seeThrough, backgroundArgb, this.textOpacity, this.scale, this.viewRange, this.blockLight, this.skyLight);
    }

    public NameplateStyle textOpacity(final byte textOpacity) {
        return new NameplateStyle(this.shadow, this.seeThrough, this.backgroundArgb, textOpacity, this.scale, this.viewRange, this.blockLight, this.skyLight);
    }

    public NameplateStyle scale(final float scale) {
        return new NameplateStyle(this.shadow, this.seeThrough, this.backgroundArgb, this.textOpacity, scale, this.viewRange, this.blockLight, this.skyLight);
    }

    public NameplateStyle viewRange(final float viewRange) {
        return new NameplateStyle(this.shadow, this.seeThrough, this.backgroundArgb, this.textOpacity, this.scale, viewRange, this.blockLight, this.skyLight);
    }

    /** Lights the plate with fixed block and sky light (0 to 15 each), or with the light where it is when both are null. */
    public NameplateStyle brightness(final @Nullable Integer blockLight, final @Nullable Integer skyLight) {
        return new NameplateStyle(this.shadow, this.seeThrough, this.backgroundArgb, this.textOpacity, this.scale, this.viewRange, blockLight, skyLight);
    }
}
