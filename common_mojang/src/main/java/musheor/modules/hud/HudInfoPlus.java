// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.modules.hud;

import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.hud.HudElement;
import meteordevelopment.meteorclient.systems.hud.HudElementInfo;
import meteordevelopment.meteorclient.systems.hud.HudRenderer;
import meteordevelopment.meteorclient.utils.render.color.Color;
import musheor.musheor;

import java.util.ArrayDeque;
import java.util.Deque;

import static musheor.utils.system.MusheorSystem.Manager;

public class HudInfoPlus extends HudElement {
    public static final HudElementInfo<HudInfoPlus> INFO = new HudElementInfo<>(musheor.MUSHEOR_HUD, "packet-limits",
        "A hud module that displays how many packets you are sending to the server", HudInfoPlus::new);

    public HudInfoPlus() {
        super(INFO);
    }

    private final Setting<Double> scale = settings.getDefaultGroup().add(new DoubleSetting.Builder()
        .name("scale")
        .defaultValue(1.00)
        .build()
    );

    private static final Deque<Long> inventoryTimestamp = new ArrayDeque<>();
    private static final Deque<Long> generalTimestamp = new ArrayDeque<>();
    private static final Deque<Long> interactionTimestamp = new ArrayDeque<>();

    public static void recordInventoryPacket() {
        synchronized (inventoryTimestamp) {
            inventoryTimestamp.addLast(System.currentTimeMillis());
        }
    }

    public static void recordGeneralPacket() {
        synchronized (generalTimestamp) {
            generalTimestamp.addLast(System.currentTimeMillis());
        }
    }

    public static void recordInteractionPacket() {
        synchronized (interactionTimestamp) {
            interactionTimestamp.addLast(System.currentTimeMillis());
        }
    }

    public static void tick() {
        long now = System.currentTimeMillis();

        synchronized (inventoryTimestamp) {
            Long first;
            while ((first = inventoryTimestamp.peekFirst()) != null && now - first > 4000) {
                inventoryTimestamp.pollFirst();
            }
        }

        synchronized (generalTimestamp) {
            Long first;
            while ((first = generalTimestamp.peekFirst()) != null && now - first > 4000) {
                generalTimestamp.pollFirst();
            }
        }

        synchronized (interactionTimestamp) {
            Long first = interactionTimestamp.peekFirst();
            if (first != null && now - first > 310) {
                interactionTimestamp.clear();
            }
        }
    }

    public static int getLastInventoryRate() {
        synchronized (inventoryTimestamp) { return inventoryTimestamp.size(); }
    }
    public static int getLastGlobalRate() {
        synchronized (generalTimestamp) { return generalTimestamp.size(); }
    }
    public static int getLastInteractionRate() {
        synchronized (interactionTimestamp) { return interactionTimestamp.size(); }
    }

    @Override
    public void render(HudRenderer renderer) {
        int inventoryCount = getLastInventoryRate();
        int generalCount = getLastGlobalRate();
        int InteractionCount = getLastInteractionRate();
        String[][] lines = {
            {"Inv", String.valueOf(inventoryCount)},
            {"Global", String.valueOf(generalCount)},
            {"Int", String.valueOf(InteractionCount)}
        };

        double lineHeight = renderer.textHeight(true, scale.get());
        double width = 0;

        // Calculate maximum width of title-value pairs
        for (String[] line : lines) {
            double lineWidth = renderer.textWidth(line[0], true) + renderer.textWidth(": ", true) + renderer.textWidth(line[1], true, scale.get());
            width = Math.max(width, lineWidth);
        }

        setSize(width, lineHeight * lines.length);

        // Render each line
        double Y = y;
        Color color;
        Color color2;
        Color color3;
        double X = x;

        // Calculate color thresholds
        if (inventoryCount < Manager.invPacketLimit.get() * 0.5) {
            color = Color.GREEN;
        } else if (inventoryCount < Manager.invPacketLimit.get() * 0.8) {
            color = Color.YELLOW;
        } else {
            color = Color.RED;
        }

        if (generalCount < Manager.globalPacketLimit.get() * 0.5) {
            color2 = Color.GREEN;
        } else if (generalCount < Manager.globalPacketLimit.get() * 0.8) {
            color2 = Color.YELLOW;
        } else {
            color2 = Color.RED;
        }

        if (InteractionCount < 9 * 0.5) {
            color3 = Color.GREEN;
        } else if (InteractionCount < 9 * 0.8) {
            color3 = Color.YELLOW;
        } else {
            color3 = Color.RED;
        }

        String text2 = String.format("global: %d/%d", generalCount, Manager.globalPacketLimit.get());
        renderer.text(text2, X, Y, color2, true, scale.get());

        Y += lineHeight;

        String text = String.format("inv: %d/%d", inventoryCount, Manager.invPacketLimit.get());
        renderer.text(text, X, Y, color, true, scale.get());

        Y += lineHeight;

        String text3 = String.format("int: %d/%d", InteractionCount, 9);
        renderer.text(text3, X, Y, color3, true, scale.get());
    }
}
