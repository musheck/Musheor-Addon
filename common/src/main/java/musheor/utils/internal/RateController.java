// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils.internal;
import meteordevelopment.meteorclient.systems.modules.Modules;
import musheor.modules.features.CreativeFly;
import musheor.modules.hud.HudInfoPlus;
import net.minecraft.client.MinecraftClient;
import static musheor.utils.system.MusheorSystem.Manager;

public class RateController {

    private RateController() {}

    public static boolean canInteract() {
        if (MinecraftClient.getInstance().player.isCreative()) return true;

        return Modules.get().get(CreativeFly.class).isActive() ? HudInfoPlus.getLastInteractionRate() < 8 : HudInfoPlus.getLastInteractionRate() < 9;
    }

    public static boolean canClickSlot() {
        if (MinecraftClient.getInstance().player.isCreative()) return true;
        return HudInfoPlus.getLastInventoryRate() < Manager.invPacketLimit.get();
    }

    public static int currentSlotRate() {
        return HudInfoPlus.getLastInventoryRate();
    }

    public static int slotClicksLeft() {
        return Manager.invPacketLimit.get() - currentSlotRate();
    }
}
