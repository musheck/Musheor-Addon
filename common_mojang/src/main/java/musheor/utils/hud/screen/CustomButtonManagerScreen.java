// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils.hud.screen;

import musheor.utils.hud.CustomHudButton;
import musheor.utils.system.MusheorSystem;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import java.util.List;

/**
 * The main management screen for custom HUD buttons.
 * Accessible from the MusheorTab or wherever you choose to open it.
 *
 * Shows all registered custom buttons with Edit / Delete options,
 * and a "+ New Button" option at the bottom.
 */
public class CustomButtonManagerScreen extends Screen {
    private final Screen parent;
    private List<CustomHudButton> buttons;

    private static final int ROW_HEIGHT   = 26;
    private static final int LIST_START_Y = 40;

    public CustomButtonManagerScreen(Screen parent) {
        super(Component.literal("Custom HUD Buttons"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        buttons = MusheorSystem.get().customButtons;
        buildWidgets();
    }

    private void buildWidgets() {
        clearWidgets();

        int cx = width / 2;
        int y  = LIST_START_Y;

        for (CustomHudButton btn : buttons) {
            final CustomHudButton b = btn;

            // Edit
            addRenderableWidget(Button.builder(
                Component.literal("✎ Edit"),
                button -> minecraft.gui.setScreen(new EditButtonScreen(this, b, buttons))
            ).pos(cx + 188, y).size(50, 20).build());

            // Delete
            addRenderableWidget(Button.builder(
                Component.literal("✗ Delete"),
                button -> {
                    buttons.remove(b);
                    MusheorSystem.get().save();
                    init();
                }
            ).pos(cx + 240, y).size(50, 20).build());

            y += ROW_HEIGHT;
        }

        // ── New Button ──────────────────────────────────────────────────────────
        addRenderableWidget(Button.builder(
            Component.literal("+ New Button"),
            b -> {
                CustomHudButton newBtn = CustomHudButton.create("New", width / 2 - 20, 40);
                buttons.add(newBtn);
                MusheorSystem.get().save();
                minecraft.gui.setScreen(new EditButtonScreen(this, newBtn, buttons));
            }
        ).pos(cx - 50, height - 48).size(100, 20).build());

        // ── Back ───────────────────────────────────────────────────────────────
        addRenderableWidget(Button.builder(
            Component.literal("← Back"),
            b -> minecraft.gui.setScreen(parent)
        ).pos(cx - 25, height - 24).size(50, 16).build());
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
        context.fill(0, 0, width, height, 0xC0101010);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
        super.extractRenderState(context, mouseX, mouseY, delta);

        context.centeredText(font, title, width / 2, 14, 0xFFFFFFFF);

        // Column headers
        context.text(font,
            Component.literal("Label"), width / 2 - 150, 28, 0xFFAAAAAA);
        context.text(font,
            Component.literal("Actions"), width / 2 + 50, 28, 0xFFAAAAAA);

        // Button rows
        int y = LIST_START_Y;
        for (CustomHudButton btn : buttons) {
            // Label
            context.text(font,
                Component.literal(btn.label), width / 2 - 150, y + 5, 0xFFFFFFFF);

            // Action count
            context.text(font,
                Component.literal(btn.actions.size() + " action(s)"), width / 2 + 50, y + 5, 0xFF88FF88);

            y += ROW_HEIGHT;
        }

        if (buttons.isEmpty()) {
            context.centeredText(font,
                Component.literal("No buttons yet. Press '+ New Button' to create one."),
                width / 2, LIST_START_Y + 10, 0xFF888888);
        }
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
