// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils.hud.actions;

import musheor.compat.VersionHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.inventory.AbstractContainerMenu;

public class SendMessageAction implements ButtonAction {
    public String message;

    private static final Minecraft mc = Minecraft.getInstance();

    public SendMessageAction(String message) {
        this.message = message;
    }

    @Override
    public void execute(AbstractContainerMenu handler) {
        if (mc.player != null && mc.player.connection != null) {
            mc.player.connection.sendChat(message);
        }
    }

    @Override
    public String getType() { return "send_message"; }

    @Override
    public CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        tag.putString("type", getType());
        tag.putString("message", message);
        return tag;
    }

    public static SendMessageAction fromTag(CompoundTag tag) {
        return new SendMessageAction(VersionHelper.get().getString(tag, "message"));
    }
}
