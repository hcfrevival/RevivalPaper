package gg.hcfr.revival.nameplate;

import gg.hcfr.revival.api.NameplateStyle;
import gg.hcfr.revival.config.NameplateSettings;
import io.papermc.paper.adventure.PaperAdventure;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.TextComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.SynchedEntityData.DataValue;
import net.minecraft.util.Brightness;
import net.minecraft.world.entity.Display.TextDisplay;
import org.joml.Vector3f;

/** A nameplate as the synced values of a text display. Pure, so it is tested without a server. */
final class PlateData {

    private PlateData() {
    }

    /** The lines as one text: a display draws its first line on top, and a plate's first line is its lowest. */
    static Component text(final List<net.kyori.adventure.text.Component> lines) {
        if (lines.size() == 1) {
            return PaperAdventure.asVanilla(lines.getFirst());
        }
        final TextComponent.Builder joined = net.kyori.adventure.text.Component.text();
        for (int i = lines.size() - 1; i >= 0; i--) {
            joined.append(lines.get(i));
            if (i != 0) {
                joined.append(net.kyori.adventure.text.Component.newline());
            }
        }
        return PaperAdventure.asVanilla(joined.build());
    }

    /** Every value a new plate needs. */
    static List<DataValue<?>> spawn(final Component text, final NameplateStyle style, final boolean sneaking, final NameplateSettings settings) {
        final List<DataValue<?>> values = new ArrayList<>(10);
        values.add(text(text));
        placement(values, settings);
        style(values, style, sneaking, settings);
        return values;
    }

    static DataValue<?> text(final Component text) {
        return DataValue.create(TextDisplay.REVIVAL_TEXT, text);
    }

    /** What revival.yml fixes for every plate: above the head, facing the viewer, never wrapping. */
    static void placement(final List<DataValue<?>> values, final NameplateSettings settings) {
        values.add(DataValue.create(TextDisplay.DATA_LINE_WIDTH_ID, settings.lineWidth()));
        values.add(DataValue.create(TextDisplay.REVIVAL_BILLBOARD, TextDisplay.REVIVAL_BILLBOARD_CENTER));
        values.add(DataValue.create(TextDisplay.REVIVAL_TRANSLATION, new Vector3f(0.0F, (float) settings.height(), 0.0F)));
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
