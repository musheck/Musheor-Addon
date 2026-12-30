// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.modules.features;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.misc.AutoReconnect;
import meteordevelopment.meteorclient.utils.player.PlayerUtils;
import meteordevelopment.meteorclient.utils.world.Dimension;
import meteordevelopment.orbit.EventHandler;
import musheor.musheor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;

import static musheor.utils.PlayerUtils.disconnect;

public class LogoutGoal extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Dimension> dimension = sgGeneral.add(new EnumSetting.Builder<Dimension>()
        .name("dimension")
        .description("Dimension player is inside.")
        .defaultValue(Dimension.Nether)
        .build()
    );

    private final Setting<Integer> xCoords = sgGeneral.add(new IntSetting.Builder()
        .name("x-coord")
        .description("The X coordinate (world border is at ~ 29.999.983).")
        .defaultValue(0)
        .range(-29999949, 29999949)
        .noSlider()
        .build()
    );

    private final Setting<Integer> zCoords = sgGeneral.add(new IntSetting.Builder()
        .name("z-coord")
        .description("The Z coordinate (world border is at ~ 29.999.983).")
        .defaultValue(0)
        .range(-29999949, 29999949)
        .noSlider()
        .build()
    );

    private final Setting<Boolean> disableAutoReconnect = sgGeneral.add(new BoolSetting.Builder()
        .name("disable_auto-reconnect")
        .description("Turns off AutoReconnect when logging out.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> toggle = sgGeneral.add(new BoolSetting.Builder()
        .name("auto-disable")
        .description("Automatically disables itself when reaching your destination.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> range = sgGeneral.add(new IntSetting.Builder()
        .name("range")
        .description("Distance from the goal at which the player will log out.")
        .defaultValue(32)
        .min(0)
        .sliderRange(0, 200)
        .build()
    );

    private final Setting<String> text = sgGeneral.add(new StringSetting.Builder()
        .name("text")
        .description("Text displayed on disconnect.")
        .defaultValue("Arrived at destination.")
        .build()
    );

    private final Setting<Boolean> coords = sgGeneral.add(new BoolSetting.Builder()
        .name("Coords")
        .description("Display coordinates on logout screen.")
        .defaultValue(true)
        .build()
    );

    public LogoutGoal() {
        super(musheor.MAIN, "logout-goal",
            "Automatically disconnect when arriving at a specific location.");
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.level == null) return;

        int playerX = (int) Math.round(mc.player.getX());
        int playerZ = (int) Math.round(mc.player.getZ());

        if(xIsRange() && zIsRange() && PlayerUtils.getDimension() == dimension.get()) {
            String message = text.get();
            if (disableAutoReconnect.get() && Modules.get().isActive(AutoReconnect.class)) Modules.get().get(AutoReconnect.class).toggle();
            if (toggle.get()) toggle();
            if(coords.get()) message += " X: " + playerX + " Z: " + playerZ;
            disconnect(message);
            mc.player.connection.handleDisconnect(new ClientboundDisconnectPacket(Component.literal(message)));
        }
    }

    private boolean xIsRange() {
        assert mc.player != null;
        return (mc.player.getX() <= xCoords.get() + range.get() && mc.player.getX() >= xCoords.get() - range.get());
    }

    private boolean zIsRange() {
        assert mc.player != null;
        return (mc.player.getZ() <= zCoords.get() + range.get() && mc.player.getZ() >= zCoords.get() - range.get());
    }


}
