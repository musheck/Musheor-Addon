// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils.hud.actions;

import musheor.compat.VersionHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.screen.ScreenHandler;

public class SendMessageAction implements ButtonAction {
    public String message;

    private static final MinecraftClient mc = MinecraftClient.getInstance();

    public SendMessageAction(String message) {
        this.message = message;
    }

    @Override
    public void execute(ScreenHandler handler) {
        if (mc.player != null && mc.player.networkHandler != null) {
            mc.player.networkHandler.sendChatMessage(message);
        }
    }

    @Override
    public String getType() { return "send_message"; }

    @Override
    public NbtCompound toTag() {
        NbtCompound tag = new NbtCompound();
        tag.putString("type", getType());
        tag.putString("message", message);
        return tag;
    }

    public static SendMessageAction fromTag(NbtCompound tag) {
        return new SendMessageAction(VersionHelper.get().getString(tag, "message"));
    }
}
