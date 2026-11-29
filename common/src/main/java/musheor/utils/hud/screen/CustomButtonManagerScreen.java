// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils.hud.screen;

import musheor.utils.hud.CustomHudButton;
import musheor.utils.system.MusheorSystem;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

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
        super(Text.literal("Custom HUD Buttons"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        buttons = MusheorSystem.get().customButtons;
        buildWidgets();
    }

    private void buildWidgets() {
        clearChildren();

        int cx = width / 2;
        int y  = LIST_START_Y;

        for (CustomHudButton btn : buttons) {
            final CustomHudButton b = btn;

            // Edit
            addDrawableChild(ButtonWidget.builder(
                Text.literal("✎ Edit"),
                button -> client.setScreen(new EditButtonScreen(this, b, buttons))
            ).position(cx + 188, y).size(50, 20).build());

            // Delete
            addDrawableChild(ButtonWidget.builder(
                Text.literal("✗ Delete"),
                button -> {
                    buttons.remove(b);
                    MusheorSystem.get().save();
                    init();
                }
            ).position(cx + 240, y).size(50, 20).build());

            y += ROW_HEIGHT;
        }

        // ── New Button ──────────────────────────────────────────────────────────
        addDrawableChild(ButtonWidget.builder(
            Text.literal("+ New Button"),
            b -> {
                CustomHudButton newBtn = CustomHudButton.create("New", width / 2 - 20, 40);
                buttons.add(newBtn);
                MusheorSystem.get().save();
                client.setScreen(new EditButtonScreen(this, newBtn, buttons));
            }
        ).position(cx - 50, height - 48).size(100, 20).build());

        // ── Back ───────────────────────────────────────────────────────────────
        addDrawableChild(ButtonWidget.builder(
            Text.literal("← Back"),
            b -> client.setScreen(parent)
        ).position(cx - 25, height - 24).size(50, 16).build());
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        context.fill(0, 0, width, height, 0xC0101010);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);

        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 14, 0xFFFFFFFF);

        // Column headers
        context.drawTextWithShadow(textRenderer,
            Text.literal("Label"), width / 2 - 150, 28, 0xFFAAAAAA);
        context.drawTextWithShadow(textRenderer,
            Text.literal("Actions"), width / 2 + 50, 28, 0xFFAAAAAA);

        // Button rows
        int y = LIST_START_Y;
        for (CustomHudButton btn : buttons) {
            // Label
            context.drawTextWithShadow(textRenderer,
                Text.literal(btn.label), width / 2 - 150, y + 5, 0xFFFFFFFF);

            // Action count
            context.drawTextWithShadow(textRenderer,
                Text.literal(btn.actions.size() + " action(s)"), width / 2 + 50, y + 5, 0xFF88FF88);

            y += ROW_HEIGHT;
        }

        if (buttons.isEmpty()) {
            context.drawCenteredTextWithShadow(textRenderer,
                Text.literal("No buttons yet. Press '+ New Button' to create one."),
                width / 2, LIST_START_Y + 10, 0xFF888888);
        }
    }

    @Override
    public boolean shouldPause() { return false; }
}
