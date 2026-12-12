package gg.hcfr.revival.nameplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import gg.hcfr.revival.RevivalRegistries;
import gg.hcfr.revival.RevivalTest;
import gg.hcfr.revival.api.Nameplate;
import gg.hcfr.revival.api.NameplateStyle;
import gg.hcfr.revival.config.NameplateSettings;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.SynchedEntityData.DataValue;
import net.minecraft.world.entity.Display.TextDisplay;
import org.joml.Vector3fc;
import org.junit.jupiter.api.Test;

@RevivalTest
@RevivalRegistries
class PlateDataTest {

    private static final NameplateSettings SETTINGS = new NameplateSettings(0.275, 0.05, 1000, 32, 0.5, false, "mask", true, 10);

    @SuppressWarnings("unchecked")
    private static <T> T value(final List<DataValue<?>> values, final EntityDataAccessor<T> accessor) {
        for (final DataValue<?> value : values) {
            if (value.id() == accessor.id()) {
                return (T) value.value();
            }
        }
        throw new AssertionError("no value for accessor " + accessor.id());
    }

    private static List<DataValue<?>> style(final NameplateStyle style, final boolean sneaking) {
        final List<DataValue<?>> values = new ArrayList<>();
        PlateData.style(values, style, sneaking, SETTINGS);
        return values;
    }

    private static float offset(final int line, final float scale) {
        final List<DataValue<?>> values = new ArrayList<>();
        values.add(PlateData.offset(line, scale, SETTINGS));
        return value(values, TextDisplay.REVIVAL_TRANSLATION).y();
    }

    @Test
    void eachLineSitsItsOwnHeightAndTheGapAboveTheOneBelow() {
        assertEquals(0.275F, offset(0, 1.0F));
        // One line with its background is 0.25 tall, and the gap here is 0.05
        assertEquals(0.575F, offset(1, 1.0F), 1.0E-6F);
        assertEquals(0.875F, offset(2, 1.0F), 1.0E-6F);
        // A scaled plate keeps its first line where it was and spreads the others by the same factor
        assertEquals(0.275F, offset(0, 2.0F));
        assertEquals(0.875F, offset(1, 2.0F), 1.0E-6F);
    }

    @Test
    void aVanillaPlateSitsAndLooksLikeAVanillaNameTag() {
        final List<DataValue<?>> values = PlateData.spawn(net.minecraft.network.chat.Component.literal("Name"), 0, NameplateStyle.VANILLA, false, SETTINGS);
        assertEquals("Name", value(values, TextDisplay.REVIVAL_TEXT).getString());
        assertEquals(1000, value(values, TextDisplay.DATA_LINE_WIDTH_ID));
        assertEquals(TextDisplay.REVIVAL_BILLBOARD_CENTER, value(values, TextDisplay.REVIVAL_BILLBOARD));
        final Vector3fc translation = value(values, TextDisplay.REVIVAL_TRANSLATION);
        assertEquals(0.275F, translation.y());
        assertEquals(0.0F, translation.x());
        assertEquals((byte) (TextDisplay.FLAG_SEE_THROUGH | TextDisplay.FLAG_USE_DEFAULT_BACKGROUND), value(values, TextDisplay.REVIVAL_STYLE_FLAGS));
        assertEquals((byte) -1, value(values, TextDisplay.REVIVAL_TEXT_OPACITY));
        assertEquals(1.0F, value(values, TextDisplay.REVIVAL_SCALE).y());
        assertEquals(1.0F, value(values, TextDisplay.REVIVAL_VIEW_RANGE));
        assertEquals(-1, value(values, TextDisplay.REVIVAL_BRIGHTNESS));
    }

    @Test
    void everyStyleAttributeReachesTheDisplay() {
        final List<DataValue<?>> values = style(NameplateStyle.VANILLA.shadow(true).seeThrough(false).backgroundArgb(0x40FF0000)
            .textOpacity((byte) 128).scale(1.5F).viewRange(0.25F).brightness(15, 7), false);
        assertEquals(TextDisplay.FLAG_SHADOW, value(values, TextDisplay.REVIVAL_STYLE_FLAGS));
        assertEquals(0x40FF0000, value(values, TextDisplay.DATA_BACKGROUND_COLOR_ID));
        assertEquals((byte) 128, value(values, TextDisplay.REVIVAL_TEXT_OPACITY));
        final Vector3fc scale = value(values, TextDisplay.REVIVAL_SCALE);
        assertTrue(scale.x() == 1.5F && scale.y() == 1.5F && scale.z() == 1.5F);
        assertEquals(0.25F, value(values, TextDisplay.REVIVAL_VIEW_RANGE));
        assertEquals(15 << 4 | 7 << 20, value(values, TextDisplay.REVIVAL_BRIGHTNESS));
    }

    @Test
    void sneakingDimsAnyStyleAndStopsItShowingThroughWalls() {
        final List<DataValue<?>> vanilla = style(NameplateStyle.VANILLA, true);
        assertEquals(TextDisplay.FLAG_USE_DEFAULT_BACKGROUND, value(vanilla, TextDisplay.REVIVAL_STYLE_FLAGS));
        assertEquals((byte) 32, value(vanilla, TextDisplay.REVIVAL_TEXT_OPACITY));
        assertEquals(0.5F, value(vanilla, TextDisplay.REVIVAL_VIEW_RANGE));
        // A style already fainter than a sneaking tag is not brightened by sneaking
        assertEquals((byte) 16, value(style(NameplateStyle.VANILLA.textOpacity((byte) 16), true), TextDisplay.REVIVAL_TEXT_OPACITY));
    }

    @Test
    void stylesAndPlatesRefuseValuesAClientCannotDraw() {
        assertThrows(IllegalArgumentException.class, () -> NameplateStyle.VANILLA.scale(0.0F));
        assertThrows(IllegalArgumentException.class, () -> NameplateStyle.VANILLA.viewRange(-1.0F));
        assertThrows(IllegalArgumentException.class, () -> NameplateStyle.VANILLA.brightness(16, 0));
        assertThrows(IllegalArgumentException.class, () -> NameplateStyle.VANILLA.brightness(3, null));
        final List<Component> lines = new ArrayList<>(List.of(Component.text("Name")));
        final Nameplate plate = Nameplate.of(lines);
        lines.clear();
        assertEquals(1, plate.lines().size());
        assertFalse(plate.anonymous());
        assertTrue(plate.anonymous(true).anonymous());
        assertEquals(plate, Nameplate.of(Component.text("Name")));
    }
}
