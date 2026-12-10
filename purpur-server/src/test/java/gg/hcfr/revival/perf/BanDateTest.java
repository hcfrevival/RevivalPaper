package gg.hcfr.revival.perf;

import static org.junit.jupiter.api.Assertions.assertEquals;

import gg.hcfr.revival.RevivalTest;
import net.minecraft.server.players.BanListEntry;
import org.junit.jupiter.api.Test;

/** Leaf's faster ban date parser has to read the dates vanilla wrote into banned-players.json and banned-ips.json. */
@RevivalTest
class BanDateTest {

    @Test
    void readsVanillaDates() {
        // The format of BanListEntry.DATE_FORMAT in vanilla: yyyy-MM-dd HH:mm:ss Z
        assertEquals(1704164645000L, BanListEntry.parseToDate("2024-01-02 03:04:05 +0000").getTime());
        assertEquals(1704164645000L, BanListEntry.parseToDate("2024-01-01 22:04:05 -0500").getTime());
    }
}
