// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.modules.hud;

import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.meteorclient.systems.hud.HudElement;
import meteordevelopment.meteorclient.systems.hud.HudElementInfo;
import meteordevelopment.meteorclient.systems.hud.HudRenderer;
import musheor.musheor;
import musheor.utils.StatsHandler;
import musheor.utils.internal.HighwayState;
import net.minecraft.client.MinecraftClient;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static musheor.modules.automation.HighwayBuilder.*;

public class StatsViewer extends HudElement {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    public static final HudElementInfo<StatsViewer> INFO = new HudElementInfo<>(musheor.MUSHEOR_HUD, "stats-viewer",
        "View your stats while using the HighwayBuilder module.", StatsViewer::new);

    public StatsViewer() {
        super(INFO);
    }

    private final Setting<Double> scale = sgGeneral.add(new DoubleSetting.Builder()
        .name("scale")
        .description("I mean cmon do I really have to explain??")
        .defaultValue(1.00)
        .build()
    );

    private final Setting<Integer> sectionSize = sgGeneral.add(new IntSetting.Builder()
        .name("section-size")
        .description("Distance or size of a single highway section")
        .defaultValue(10000)
        .build()
    );

    private final Setting<Boolean> displaySession = sgGeneral.add(new BoolSetting.Builder()
        .name("display-session")
        .description("Display statistics of the current session.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> displayBlocks = sgGeneral.add(new BoolSetting.Builder()
        .name("display-blocks")
        .description("Display statistics of blocks mined and placed.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> displayPerformance = sgGeneral.add(new BoolSetting.Builder()
        .name("display-performance")
        .description("Display statistics of paver's performance.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> displayInfo = sgGeneral.add(new BoolSetting.Builder()
        .name("display-info")
        .description("Display extra information about the environment, inventory and ETA.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> displayLifetime = sgGeneral.add(new BoolSetting.Builder()
        .name("display-lifetime")
        .description("Display lifetime statistics about the paver.")
        .defaultValue(true)
        .build()
    );

    private final Setting<SettingColor> prefixColor = sgGeneral.add(new ColorSetting.Builder()
        .name("prefix-color")
        .description("Text color of the hud info lines.")
        .defaultValue(new SettingColor(255, 255, 225, 255))
        .build()
    );

    private final Setting<SettingColor> valueColor = sgGeneral.add(new ColorSetting.Builder()
        .name("value-color")
        .description("Text color of the hud info lines.")
        .defaultValue(new SettingColor(255, 0, 208, 255))
        .build()
    );
    private String[][] getLines() {
        List<String[]> lines = new ArrayList<>();
        HighwayState state = HighwayState.get();

        String[][] session = new String[][]{
            {"Latest session: ", ""},
            {"  Runtime: ", StatsHandler.formatTime(state.getTickCounter())},
            {"  Direction: ", String.valueOf(getPlayerInitialDirection()).toLowerCase()},
            {"  Distance travelled: ", String.valueOf(StatsHandler.getDistanceTravelled())},
        };
        String[][] blocks = new String[][]{
            {"Blocks", ""},
            {"  Obsidian Placed: ", StatsHandler.formatCount(state.getObsidianPlaced())},
            {"  Obsidian Mined: ", StatsHandler.formatCount(state.getObsidianMined())},
            {"  Enderchests mined: ", StatsHandler.formatCount(state.getEchestsBroken())},
            {"  Netherrack mined: ", StatsHandler.formatCount(state.getNetherrackMined())},
            {"  Total mined: ", StatsHandler.formatCount(state.getObsidianMined() + state.getNetherrackMined() + state.getEchestsBroken())},
        };
        String[][] performance = new String[][]{
            {"Performance", ""},
            {"  Placements / s: ", StatsHandler.formatPlacementsPerSecond(StatsHandler.getPlacingSpeed())},
            {"  Placements / h: ", StatsHandler.formatPlacementsPerHour(StatsHandler.getPlacingSpeed())},
            {"  Breaks / s: ", StatsHandler.formatBreakingPerSecond(StatsHandler.getBreakSpeed())},
            {"  Distance / s: ", StatsHandler.formatDistancePerSecond(StatsHandler.getDistanceTravelled())},
            {"  Distance / h: ", StatsHandler.formatDistancePerHour(StatsHandler.getDistanceTravelled())},
        };
        String[][] info = new String[][]{
            {"Info", ""},
            {"  Distance to next section: ", String.valueOf(StatsHandler.getDistanceLeft(sectionSize.get()))},
            {"  Percentage completed: ", StatsHandler.calculatePercentage(sectionSize.get())},
            {"  Material Count: ", String.valueOf(StatsHandler.getMaterialsLeft())},
            {"  ETA to next section: ", StatsHandler.formatTimeBeforeSection(sectionSize.get())},
            {"  ETA to next refill: ", StatsHandler.formatTimeBeforeRefill()},
        };
        String[][] lifetime = new String[][]{
            {"Lifetime: ", ""},
            {"  Obsidian Placed: ", StatsHandler.formatCount(state.getLifetimeObsidianPlaced())},
            {"  Obsidian Mined: ", StatsHandler.formatCount(state.getLifetimeObsidianMined())},
            {"  Enderchests mined: ", StatsHandler.formatCount(state.getLifetimeEchestsMined())},
            {"  Netherrack mined: ", StatsHandler.formatCount(state.getLifetimeNetherrackMined())},
            {"  Total mined: ", StatsHandler.formatCount(state.getLifetimeBlocksMined())}
        };

        // Collect enabled sections
        if (displaySession.get()) lines.addAll(Arrays.asList(session));
        if (displayBlocks.get()) lines.addAll(Arrays.asList(blocks));
        if (displayPerformance.get()) lines.addAll(Arrays.asList(performance));
        if (displayInfo.get()) lines.addAll(Arrays.asList(info));
        if (displayLifetime.get()) lines.addAll(Arrays.asList(lifetime));

        // Convert back into a 2D array
        return lines.toArray(new String[0][]);
    }

    @Override
    public void render(HudRenderer renderer) {
        if (MinecraftClient.getInstance().player == null || MinecraftClient.getInstance().world == null) return;

        String[][] lines = getLines();

        double lineHeight = renderer.textHeight(true, scale.get());
        double width = 0;

        // Calculate maximum width of title-value pairs
        for (String[] line : lines) {
            double lineWidth = renderer.textWidth(line[0], true) + renderer.textWidth(": ", true) + renderer.textWidth(line[1], true, scale.get());
            width = Math.max(width, lineWidth);
        }

        setSize(width, lineHeight * lines.length);

        // Render each line
        double currentY = y;
        for (String[] line : lines) {
            double currentX = x;

            renderer.text(line[0], currentX, currentY, prefixColor.get(), true, scale.get());
            currentX += renderer.textWidth(line[0], true, scale.get());

            renderer.text("", currentX, currentY, prefixColor.get(), true, scale.get());
            currentX += renderer.textWidth("", true, scale.get());

            // Handle the progress line differently
            if (line[0].equals("Progress")) {
                String percentageText = line[1];
                String doneText = " done";

                double percentageWidth = renderer.textWidth(percentageText, true);
                renderer.textWidth(doneText, true, scale.get());

                renderer.text(percentageText, currentX, currentY, valueColor.get(), true, scale.get());
                currentX += percentageWidth;

                renderer.text(doneText, currentX, currentY, prefixColor.get(), true, scale.get());
            } else {
                renderer.text(line[1], currentX, currentY, valueColor.get(), true, scale.get());
            }
            currentY += lineHeight;
        }
    }
}
