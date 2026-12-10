package gg.hcfr.revival.perf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import gg.hcfr.revival.RevivalTest;
import java.lang.reflect.Method;
import java.util.Locale;
import java.util.Random;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

/** Leaf's Material.matchMaterial cleans a name up without a regex. It has to give what the regex gave. */
@RevivalTest
class MaterialMatchTest {

    @Test
    void matchesTheNamesItDidBefore() {
        assertEquals(Material.STONE, Material.matchMaterial("STONE"));
        assertEquals(Material.STONE, Material.matchMaterial("minecraft:stone"));
        assertEquals(Material.STONE_BRICKS, Material.matchMaterial("Stone Bricks"));
        assertEquals(Material.STONE_BRICKS, Material.matchMaterial("stone \t bricks"));
        assertEquals(Material.DIAMOND_SWORD, Material.matchMaterial("diamond_sword!"));
        assertNull(Material.matchMaterial(" stone"));
        assertNull(Material.matchMaterial("stone-bricks"));
        assertNull(Material.matchMaterial(""));
    }

    @Test
    void cleansAsciiNamesAsTheRegexDid() throws ReflectiveOperationException {
        final Method strip = Material.class.getDeclaredMethod("matchMaterialStrip", String.class);
        strip.setAccessible(true);
        final String alphabet = "abzABZ019_ \t\n\r\f\u000B-:!.";
        final Random random = new Random(22);
        for (int i = 0; i < 200_000; i++) {
            final StringBuilder name = new StringBuilder();
            for (int length = random.nextInt(10); length > 0; length--) {
                name.append(alphabet.charAt(random.nextInt(alphabet.length())));
            }
            // The two lines the patch replaced
            final String before = name.toString().toUpperCase(Locale.ROOT).replaceAll("\\s+", "_").replaceAll("\\W", "");
            assertEquals(before, strip.invoke(null, name.toString()), "for '" + name + "'");
        }
    }
}
