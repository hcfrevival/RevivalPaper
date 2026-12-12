package gg.hcfr.revival.nameplate;

import gg.hcfr.revival.api.NameplateStyle;
import gg.hcfr.revival.config.NameplateSettings;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.SynchedEntityData.DataValue;
import net.minecraft.util.Brightness;
import net.minecraft.world.entity.Display.TextDisplay;
import org.joml.Vector3f;

/** One line of a nameplate as the synced values of a text display. Pure, so it is tested without a server. */
final class PlateData {

    /** How tall the client draws one line with its background: ten text pixels at a display's 1/40 scale. */
    static final float LINE_HEIGHT = 0.25F;

    private PlateData() {
    }

    /** Every value a new line needs. */
    static List<DataValue<?>> spawn(final Component text, final int line, final NameplateStyle style, final boolean sneaking, final NameplateSettings settings) {
        final List<DataValue<?>> values = new ArrayList<>(10);
        values.add(text(text));
        placement(values, line, style.scale(), settings);
        style(values, style, sneaking, settings);
        return values;
    }

    static DataValue<?> text(final Component text) {
        return DataValue.create(TextDisplay.REVIVAL_TEXT, text);
    }

    /** What revival.yml fixes for every line: above the head, facing the viewer, never wrapping. */
    static void placement(final List<DataValue<?>> values, final int line, final float scale, final NameplateSettings settings) {
        values.add(DataValue.create(TextDisplay.DATA_LINE_WIDTH_ID, settings.lineWidth()));
        values.add(DataValue.create(TextDisplay.REVIVAL_BILLBOARD, TextDisplay.REVIVAL_BILLBOARD_CENTER));
        values.add(offset(line, scale, settings));
    }

    /**
     * Where a line sits above the point every line rides at: the first at the configured height, each further one
     * its own height and the gap above the one below, in the plate's scale.
     */
    static DataValue<?> offset(final int line, final float scale, final NameplateSettings settings) {
        return DataValue.create(TextDisplay.REVIVAL_TRANSLATION,
            new Vector3f(0.0F, (float) (settings.height() + line * (LINE_HEIGHT + settings.lineGap()) * scale), 0.0F));
    }

    /**
     * What the style chooses. Every value is sent, defaults included, because the client keeps the last one it was
     * given. A sneaking player's plate is dimmed, depth tested and seen from half as far, as a vanilla name tag is.
     */
    static void style(final List<DataValue<?>> values, final NameplateStyle style, final boolean sneaking, final NameplateSettings settings) {
        final Integer background = style.backgroundArgb();
        byte flags = 0;
        if (style.shadow()) {
            flags |= TextDisplay.FLAG_SHADOW;
        }
        if (style.seeThrough() && !sneaking) {
            flags |= TextDisplay.FLAG_SEE_THROUGH;
        }
        if (background == null) {
            flags |= TextDisplay.FLAG_USE_DEFAULT_BACKGROUND;
        }
        final int opacity = style.textOpacity() & 0xFF;
        final float scale = style.scale();
        final Integer block = style.blockLight();
        final Integer sky = style.skyLight();
        values.add(DataValue.create(TextDisplay.REVIVAL_STYLE_FLAGS, flags));
        values.add(DataValue.create(TextDisplay.DATA_BACKGROUND_COLOR_ID, background == null ? TextDisplay.INITIAL_BACKGROUND : background));
        values.add(DataValue.create(TextDisplay.REVIVAL_TEXT_OPACITY, (byte) (sneaking ? Math.min(opacity, settings.sneakOpacity()) : opacity)));
        // Scaled about its lower edge: the translation is applied after the scale, so the first line stays put
        values.add(DataValue.create(TextDisplay.REVIVAL_SCALE, new Vector3f(scale, scale, scale)));
        values.add(DataValue.create(TextDisplay.REVIVAL_VIEW_RANGE, sneaking ? style.viewRange() * (float) settings.sneakViewRange() : style.viewRange()));
        values.add(DataValue.create(TextDisplay.REVIVAL_BRIGHTNESS, block == null || sky == null ? -1 : new Brightness(block, sky).pack()));
    }
}
