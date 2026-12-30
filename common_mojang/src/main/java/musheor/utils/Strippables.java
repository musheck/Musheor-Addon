// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;

import java.util.HashMap;
import java.util.Map;

/**
 * Block to stripped block, as an axe would turn it.
 * <p>
 * 26.3 made stripping data-driven, so there is no static {@code AxeItem.STRIPPABLES} table to read any more.
 * Every vanilla result is named {@code stripped_<source>}, so the table is rebuilt from the block registry.
 * Mods that add strippable blocks under other names are not picked up.
 */
public final class Strippables {
    private static final String PREFIX = "stripped_";
    private static Map<Block, Block> cache;

    private Strippables() {}

    public static Map<Block, Block> get() {
        if (cache == null) {
            Map<Block, Block> map = new HashMap<>();
            for (Block stripped : BuiltInRegistries.BLOCK) {
                Identifier id = BuiltInRegistries.BLOCK.getKey(stripped);
                if (!id.getPath().startsWith(PREFIX)) continue;
                Identifier source = Identifier.fromNamespaceAndPath(id.getNamespace(), id.getPath().substring(PREFIX.length()));
                BuiltInRegistries.BLOCK.getOptional(source).ifPresent(block -> map.put(block, stripped));
            }
            cache = Map.copyOf(map);
        }
        return cache;
    }
}
