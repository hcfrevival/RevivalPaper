package gg.hcfr.revival.perf.util;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.ai.attributes.Attribute;

public final class RegistryTypeManager {

    /**
     * The total number of attributes in the Built-in Registry.
     */
    public static final int ATTRIBUTE_SIZE;
    public static final Holder<Attribute>[] ATTRIBUTE;

    static {
        ATTRIBUTE_SIZE = BuiltInRegistries.ATTRIBUTE.size();
        if (ATTRIBUTE_SIZE == 0) {
            throw new ExceptionInInitializerError("RegistryTypeManager initialize before registries bootstrap");
        }
        ATTRIBUTE = new Holder[ATTRIBUTE_SIZE];
        for (int i = 0; i < ATTRIBUTE_SIZE; i++) {
            ATTRIBUTE[i] = BuiltInRegistries.ATTRIBUTE.get(i).orElseThrow();
            if (ATTRIBUTE[i].value().id != i) {
                throw new ExceptionInInitializerError();
            }
        }
    }

    private RegistryTypeManager() {
    }
}
