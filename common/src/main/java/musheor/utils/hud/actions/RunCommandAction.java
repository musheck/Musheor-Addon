// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils.hud.actions;

import meteordevelopment.meteorclient.utils.player.ChatUtils;
import musheor.compat.VersionHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.screen.ScreenHandler;

public class RunCommandAction implements ButtonAction {
    public String command;

    private static final MinecraftClient mc = MinecraftClient.getInstance();

    public RunCommandAction(String command) {
        this.command = command;
    }

    @Override
    public void execute(ScreenHandler handler) {
        if (mc.player == null || mc.getNetworkHandler() == null) return;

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
    public NbtCompound toTag() {
        NbtCompound tag = new NbtCompound();
        tag.putString("type", getType());
        tag.putString("command", command);
        return tag;
    }

    public static RunCommandAction fromTag(NbtCompound tag) {
        return new RunCommandAction(VersionHelper.get().getString(tag, "command"));
    }
}
