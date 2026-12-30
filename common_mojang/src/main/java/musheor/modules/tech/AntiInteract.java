// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.modules.tech;

import meteordevelopment.meteorclient.events.entity.player.InteractBlockEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.ChatUtils;
import meteordevelopment.orbit.EventHandler;
import musheor.musheor;
import net.minecraft.block.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import java.util.List;

import static musheor.commands.RestockConfig.getItemName;

public class AntiInteract extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final Minecraft mc = Minecraft.getInstance();

    private final Setting<Boolean> beds = sgGeneral.add(new BoolSetting.Builder()
        .name("beds")
        .description("Stops you from interacting with beds")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> anchors = sgGeneral.add(new BoolSetting.Builder()
        .name("respawn-anchors")
        .description("Stops you from interacting with respawn anchors")
        .defaultValue(true)
        .build()
    );

    private final Setting<List<Block>> blockList = sgGeneral.add(new BlockListSetting.Builder()
        .name("block-list")
        .description("When enabled, stops you from interacting with beds")
        .defaultValue()
        .build()
    );

    @EventHandler
    private void onInteract(InteractBlockEvent event) {
        if (mc.player == null || mc.level == null) return;
        BlockPos pos = event.result.getBlockPos();
        BlockState state = mc.level.getBlockState(pos);

        if (beds.get() && state.getBlock() instanceof BedBlock) {
            event.cancel();
            ChatUtils.info("§cPrevented interaction with §e%s", getItemName(state.getBlock().asItem()));
        }
        else if (anchors.get() && state.getBlock() instanceof RespawnAnchorBlock) {
            event.cancel();
            ChatUtils.info("§cPrevented interaction with §e%s", getItemName(state.getBlock().asItem()));
        }
        else if (blockList.get().contains(state.getBlock())) {
            event.cancel();
            ChatUtils.info("§cPrevented interaction with §e%s", getItemName(state.getBlock().asItem()));
        }
    }

    public AntiInteract() {
        super(musheor.MAIN, "anti-interact", "Prevents you from interacting with certain blocks e.g. beds and respawn anchors");
    }
}
