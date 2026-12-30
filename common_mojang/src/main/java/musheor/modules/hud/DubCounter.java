// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.modules.hud;

import net.minecraft.world.level.block.entity.BlockEntityTypes;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.hud.HudElement;
import meteordevelopment.meteorclient.systems.hud.HudElementInfo;
import meteordevelopment.meteorclient.systems.hud.HudRenderer;
import meteordevelopment.meteorclient.utils.Utils;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import musheor.musheor;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Counts storage in the loaded chunks around the player — by default only connected double chests.
 *
 * A double chest is two block entities whose states say LEFT and RIGHT; it is counted once, on its LEFT
 * half. The RIGHT half only counts when its partner's chunk is not loaded (a double chest straddling the
 * render-distance edge), so a pair is never counted twice nor dropped.
 *
 * Chests and trapped chests are governed by the double/single settings; selecting them in the
 * other-storages list as well is ignored rather than counted twice.
 */
public class DubCounter extends HudElement {
    private final Minecraft mc = Minecraft.getInstance();
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgRender = settings.createGroup("Render");

    private final Setting<Boolean> doubleChests = sgGeneral.add(new BoolSetting.Builder()
        .name("double-chests")
        .description("Counts connected double chests (including trapped ones).")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> singleChests = sgGeneral.add(new BoolSetting.Builder()
        .name("single-chests")
        .description("Counts single, unconnected chests (including trapped ones).")
        .defaultValue(false)
        .build()
    );

    private final Setting<List<BlockEntityType<?>>> otherStorages = sgGeneral.add(new StorageBlockListSetting.Builder()
        .name("other-storages")
        .description("Other storage blocks to count. Chests are handled by the settings above.")
        .defaultValue()
        .build()
    );

    private final Setting<Boolean> separateLines = sgGeneral.add(new BoolSetting.Builder()
        .name("separate-lines")
        .description("Shows a line per storage type instead of a single total.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> updateDelay = sgGeneral.add(new IntSetting.Builder()
        .name("update-delay")
        .description("Ticks between rescans of the loaded chunks.")
        .defaultValue(10)
        .min(1)
        .sliderRange(1, 100)
        .build()
    );

    private final Setting<Double> scale = sgRender.add(new DoubleSetting.Builder()
        .name("text-scale")
        .description("Scale of the text.")
        .defaultValue(1.0)
        .sliderRange(0.1, 3.0)
        .decimalPlaces(1)
        .build()
    );

    private final Setting<SettingColor> labelColor = sgRender.add(new ColorSetting.Builder()
        .name("label-color")
        .description("Color of the labels.")
        .defaultValue(new SettingColor(255, 255, 255, 255))
        .build()
    );

    private final Setting<SettingColor> valueColor = sgRender.add(new ColorSetting.Builder()
        .name("value-color")
        .description("Color of the counts.")
        .defaultValue(new SettingColor(175, 175, 175, 255))
        .build()
    );

    public static final HudElementInfo<DubCounter> INFO
        = new HudElementInfo<>(musheor.MUSHEOR_HUD, "dub-counter", "Counts connected double chests (and optionally other storage) in render distance", DubCounter::new);

    public DubCounter() {
        super(INFO);
    }

    private int dubs;
    private int singles;
    /** Counts for the other-storages list, in list order. */
    private final Map<BlockEntityType<?>, Integer> others = new LinkedHashMap<>();
    private int ticksUntilScan;

    @Override
    public void tick(HudRenderer renderer) {
        if (mc.level == null) return;
        if (--ticksUntilScan > 0) return;
        ticksUntilScan = updateDelay.get();
        scan();
    }

    private void scan() {
        dubs = 0;
        singles = 0;
        others.clear();
        for (BlockEntityType<?> type : otherStorages.get()) {
            if (!isChestType(type)) others.put(type, 0);
        }

        for (BlockEntity be : Utils.blockEntities()) {
            if (be instanceof ChestBlockEntity) {
                BlockState state = be.getBlockState();
                if (!state.hasProperty(ChestBlock.TYPE)) continue;
                ChestType type = state.getValue(ChestBlock.TYPE);
                if (type == ChestType.SINGLE) singles++;
                else if (type == ChestType.LEFT || !partnerLoaded(be.getBlockPos(), state)) dubs++;
                continue;
            }
            others.computeIfPresent(be.getType(), (t, n) -> n + 1);
        }
    }

    /** Whether the other half of a connected chest is in a loaded chunk, so it counts the pair itself. */
    private boolean partnerLoaded(BlockPos pos, BlockState state) {
        BlockPos partner = pos.relative(ChestBlock.getConnectedDirection(state));
        return mc.level.getChunkSource().hasChunk(partner.getX() >> 4, partner.getZ() >> 4);
    }

    private static boolean isChestType(BlockEntityType<?> type) {
        return type == BlockEntityTypes.CHEST || type == BlockEntityTypes.TRAPPED_CHEST;
    }

    @Override
    public void render(HudRenderer renderer) {
        List<String[]> rows = new ArrayList<>();
        int total = 0;

        if (doubleChests.get()) {
            rows.add(new String[]{"Dubs: ", Integer.toString(dubs)});
            total += dubs;
        }
        if (singleChests.get()) {
            rows.add(new String[]{"Single Chests: ", Integer.toString(singles)});
            total += singles;
        }
        for (Map.Entry<BlockEntityType<?>, Integer> entry : others.entrySet()) {
            rows.add(new String[]{name(entry.getKey()) + ": ", Integer.toString(entry.getValue())});
            total += entry.getValue();
        }

        if (!separateLines.get() || rows.isEmpty()) {
            String label = rows.size() == 1 ? rows.get(0)[0] : "Storage: ";
            rows.clear();
            rows.add(new String[]{label, Integer.toString(total)});
        }

        double lineHeight = renderer.textHeight(true, scale.get());
        double width = 0;
        double cy = y;
        for (String[] row : rows) {
            double labelW = renderer.textWidth(row[0], true, scale.get());
            renderer.text(row[0], x, cy, labelColor.get(), true, scale.get());
            renderer.text(row[1], x + labelW, cy, valueColor.get(), true, scale.get());
            width = Math.max(width, labelW + renderer.textWidth(row[1], true, scale.get()));
            cy += lineHeight;
        }
        setSize(width, cy - y);
    }

    /** "minecraft:shulker_box" -> "Shulker Box". */
    private static String name(BlockEntityType<?> type) {
        Identifier id = BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(type);
        if (id == null) return "Unknown";
        StringBuilder sb = new StringBuilder();
        for (String word : id.getPath().split("_")) {
            if (word.isEmpty()) continue;
            if (!sb.isEmpty()) sb.append(' ');
            sb.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
        }
        return sb.toString();
    }
}
