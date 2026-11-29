// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.modules.hud;

import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.hud.HudElement;
import meteordevelopment.meteorclient.systems.hud.HudElementInfo;
import meteordevelopment.meteorclient.systems.hud.HudRenderer;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import musheor.modules.features.CoordHider;
import musheor.musheor;
import net.minecraft.client.MinecraftClient;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class DimensionalPosition extends HudElement {
    private final MinecraftClient mc = MinecraftClient.getInstance();
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgRender = settings.createGroup("Render");

    private final Setting<Boolean> showOppositeDimension = sgGeneral.add(new BoolSetting.Builder()
        .name("show-opposite-dimension")
        .description("Show relative position in opposite dimension.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> horizontal = sgGeneral.add(new BoolSetting.Builder()
        .name("display-horizontal")
        .description("Displays opposite dimension horizontally instead of vertically.")
        .defaultValue(true)
        .visible(showOppositeDimension::get)
        .build()
    );

    private final Setting<Double> scale = sgGeneral.add(new DoubleSetting.Builder()
        .name("text-scale")
        .description("Scale of the text.")
        .defaultValue(1.0)
        .sliderRange(0.1, 3.0)
        .decimalPlaces(1)
        .build()
    );

    private final Setting<Boolean> showDecimalPlaces = sgGeneral.add(new BoolSetting.Builder()
        .name("show-decimal-places")
        .description("Displays the decimal places of the coordinates.")
        .defaultValue(true)
        .visible(showOppositeDimension::get)
        .build()
    );

    private final Setting<SettingColor> overworldColor = sgRender.add(new ColorSetting.Builder()
        .name("overworld-color")
        .description("Color for overworld coordinates.")
        .defaultValue(new SettingColor(0, 255, 0, 255))
        .build()
    );

    private final Setting<SettingColor> netherColor = sgRender.add(new ColorSetting.Builder()
        .name("nether-color")
        .description("Color for nether coordinates.")
        .defaultValue(new SettingColor(255, 0, 0, 255))
        .build()
    );

    private final Setting<SettingColor> endColor = sgRender.add(new ColorSetting.Builder()
        .name("end-color")
        .description("Color for end coordinates.")
        .defaultValue(new SettingColor(255, 0, 255, 255))
        .build()
    );

    public static final HudElementInfo<DimensionalPosition> POSITION
        = new HudElementInfo<>(musheor.MUSHEOR_HUD, "dimensional-position", "A hud module that displays your position", DimensionalPosition::new);

    public DimensionalPosition() {
        super(POSITION);
    }

    @Override
    public void render(HudRenderer renderer) {
        if (mc.player == null || mc.world == null) return;

        CoordHider ch = Modules.get().get(CoordHider.class);
        boolean hiding = ch != null && ch.isActive();

        double px = mc.player.getX();
        double py = mc.player.getY();
        double pz = mc.player.getZ();

        String sx = hiding ? "?" : fmt(px);
        String sy = hiding ? "?" : fmt(py);
        String sz = hiding ? "?" : fmt(pz);

        // Each row: { label, xStr, yStr, zStr }
        List<String[]>       rows   = new ArrayList<>();
        List<SettingColor>   colors = new ArrayList<>();

        if (mc.world.getRegistryKey() == World.OVERWORLD) {
            rows.add(new String[]{"Overworld:", sx, sy, sz});
            colors.add(overworldColor.get());
            if (showOppositeDimension.get()) {
                rows.add(new String[]{"Nether:", hiding ? "?" : fmt(px / 8), sy, hiding ? "?" : fmt(pz / 8)});
                colors.add(netherColor.get());
            }
        } else if (mc.world.getRegistryKey() == World.NETHER) {
            rows.add(new String[]{"Nether:", sx, sy, sz});
            colors.add(netherColor.get());
            if (showOppositeDimension.get()) {
                rows.add(new String[]{"Overworld:", hiding ? "?" : fmt(px * 8), sy, hiding ? "?" : fmt(pz * 8)});
                colors.add(overworldColor.get());
            }
        } else if (mc.world.getRegistryKey() == World.END) {
            rows.add(new String[]{"End:", sx, sy, sz});
            colors.add(endColor.get());
        }

        if (rows.isEmpty()) return;

        double lineHeight = renderer.textHeight(true, scale.get());
        double sepW       = renderer.textWidth(", ", true, scale.get());
        double gapW       = renderer.textWidth(" ",  true, scale.get());

        if (rows.size() == 2 && horizontal.get()) {
            // Horizontal: both groups on one line, separated by spaces
            double cx = x;
            for (int i = 0; i < rows.size(); i++) {
                if (i > 0) cx += renderer.textWidth("   ", true, scale.get());
                cx = renderRowInline(renderer, rows.get(i), colors.get(i), cx, y, sepW, gapW);
            }
            setSize(cx - x, lineHeight);
        } else {
            // Vertical: right-align each column so decimals/commas stack perfectly
            double labelW = 0, xW = 0, yW = 0, zW = 0;
            for (String[] row : rows) {
                labelW = Math.max(labelW, renderer.textWidth(row[0], true, scale.get()));
                xW     = Math.max(xW,     renderer.textWidth(row[1], true, scale.get()));
                yW     = Math.max(yW,     renderer.textWidth(row[2], true, scale.get()));
                zW     = Math.max(zW,     renderer.textWidth(row[3], true, scale.get()));
            }

            double totalWidth = labelW + gapW + xW + sepW + yW + sepW + zW;
            double currentY   = y;

            for (int i = 0; i < rows.size(); i++) {
                String[]     row   = rows.get(i);
                SettingColor color = colors.get(i);
                double cx = x;

                renderer.text(row[0], cx + labelW - renderer.textWidth(row[0], true, scale.get()), currentY, color, true, scale.get());
                cx += labelW + gapW;

                renderer.text(row[1], cx + xW - renderer.textWidth(row[1], true, scale.get()), currentY, color, true, scale.get());
                cx += xW;

                renderer.text(" ", cx, currentY, color, true, scale.get());
                cx += sepW;

                renderer.text(row[2], cx + yW - renderer.textWidth(row[2], true, scale.get()), currentY, color, true, scale.get());
                cx += yW;

                renderer.text(" ", cx, currentY, color, true, scale.get());
                cx += sepW;

                renderer.text(row[3], cx + zW - renderer.textWidth(row[3], true, scale.get()), currentY, color, true, scale.get());

                currentY += lineHeight;
            }

            setSize(totalWidth, currentY - y);
        }
    }

    // Renders a row inline (left-to-right) and returns the x position after the last character
    private double renderRowInline(HudRenderer renderer, String[] row, SettingColor color, double startX, double startY, double sepW, double gapW) {
        double cx = startX;

        renderer.text(row[0], cx, startY, color, true, scale.get());
        cx += renderer.textWidth(row[0], true, scale.get()) + gapW;

        renderer.text(row[1], cx, startY, color, true, scale.get());
        cx += renderer.textWidth(row[1], true, scale.get());

        renderer.text(" ", cx, startY, color, true, scale.get());
        cx += sepW;

        renderer.text(row[2], cx, startY, color, true, scale.get());
        cx += renderer.textWidth(row[2], true, scale.get());

        renderer.text(" ", cx, startY, color, true, scale.get());
        cx += sepW;

        renderer.text(row[3], cx, startY, color, true, scale.get());
        cx += renderer.textWidth(row[3], true, scale.get());

        return cx;
    }

    private String fmt(double v) {
        if (!showDecimalPlaces.get()) return String.format(Locale.US, "%,.0f", v);
        return String.format(Locale.US, "%,.1f", v);
    }
}
