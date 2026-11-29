// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.modules.features;

import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;
import musheor.musheor;
import musheor.utils.internal.HighwayState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import static musheor.modules.automation.HighwayBuilder.getPavementBlock;
import static musheor.utils.WorldUtils.distanceBetweenPlayerAndEndOfPavement;
import static musheor.utils.WorldUtils.getDirection;
import static musheor.utils.system.MusheorSystem.debug;

public class TestModule extends Module {
    private static final MinecraftClient mc = MinecraftClient.getInstance();

    public TestModule() {
        super(musheor.MAIN, "testing-module",
            "Do not use, testing for musheck...");
    }

    @Override
    public void onActivate() {
    }

    @Override
    public void onDeactivate() {
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        HighwayState.get().setPlayerDirection(getDirection());
        double distance =  distanceBetweenPlayerAndEndOfPavement(getPavementBlock());
        debug("Distance %s", distance);
    }

    @EventHandler
    private void onRender3D(Render3DEvent event) {
    }
}
