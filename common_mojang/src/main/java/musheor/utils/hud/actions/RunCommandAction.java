// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils.hud.actions;

import meteordevelopment.meteorclient.utils.player.ChatUtils;
import musheor.compat.VersionHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.inventory.AbstractContainerMenu;

public class RunCommandAction implements ButtonAction {
    public String command;

    private static final Minecraft mc = Minecraft.getInstance();

    public RunCommandAction(String command) {
        this.command = command;
    }

    @Override
    public void execute(AbstractContainerMenu handler) {
        if (mc.player == null || mc.getConnection() == null) return;

        if (command.startsWith(".")) {
            ChatUtils.sendPlayerMsg(command);
        } else if (command.startsWith("/")) {
            VersionHelper.get().sendCommand(command.substring(1));
        } else {
            VersionHelper.get().sendCommand(command);
        }
    }

    @Override
    public String getType() { return "run_command"; }

    @Override
    public CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        tag.putString("type", getType());
        tag.putString("command", command);
        return tag;
    }

    public static RunCommandAction fromTag(CompoundTag tag) {
        return new RunCommandAction(VersionHelper.get().getString(tag, "command"));
    }
}
