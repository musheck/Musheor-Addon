// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.modules.features;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.ChatUtils;
import meteordevelopment.orbit.EventHandler;
import musheor.musheor;
import net.minecraft.client.gui.screen.ingame.AnvilScreen;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.c2s.play.ClickSlotC2SPacket;
import net.minecraft.screen.AnvilScreenHandler;

import java.util.ArrayDeque;
import java.util.List;

public class ItemBranding extends Module {

    private final Setting<List<Item>> list = settings.getDefaultGroup().add(
        new ItemListSetting.Builder()
            .name("items")
            .description("Items to automatically rename (or exclude from being renamed, if blacklist mode is enabled.)")
            .build()
    );

    private final Setting<String> name = settings.getDefaultGroup().add(
        new StringSetting.Builder()
            .name("item-name")
            .description("The name you want to give the item(s).")
            .defaultValue("")
            .onChanged(name -> {
                if (name.length() > 50) {
                    ChatUtils.warning("§4Custom name exceeds max length!", this.name);
                }
            })
            .build()
    );

    private final Setting<Integer> packetLimit = settings.getDefaultGroup().add(
        new IntSetting.Builder()
            .name("packet-limit")
            .description("Decrease this if the server is kicking you.")
            .min(20).sliderMax(100)
            .defaultValue(60)
            .build()
    );

    private final Setting<Boolean> closeOnDone = settings.getDefaultGroup().add(
        new BoolSetting.Builder()
            .name("close-anvil")
            .description("Automatically close the anvil screen when no more items can be renamed.")
            .defaultValue(true)
            .build()
    );

    private final Setting<Boolean> disableOnDone = settings.getDefaultGroup().add(
        new BoolSetting.Builder()
            .name("disable-on-done")
            .description("Automatically disable the module when no more items can be renamed.")
            .defaultValue(false)
            .build()
    );

    public ItemBranding() {
        super(musheor.MAIN, "item-branding", "Renames specific items really fast in anvils");
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.player == null || mc.world == null || mc.currentScreen == null) return;
        if (!(mc.currentScreen instanceof AnvilScreen) || !(mc.player.currentScreenHandler instanceof AnvilScreenHandler anvil)) return;

        ItemStack input = anvil.getSlot(0).getStack();
        if (input.isEmpty()) {
            ArrayDeque<ClickSlotC2SPacket> packetQueue = new ArrayDeque<>();

        }
    }
}
