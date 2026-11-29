// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils.hud.screen;

import musheor.utils.hud.CustomHudButton;
import musheor.utils.hud.CustomHudButton.ScreenTarget;
import musheor.utils.hud.actions.*;
import musheor.utils.system.MusheorSystem;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

import java.util.List;

/**
 * Lets the player configure a CustomHudButton:
 *   - Edit the label
 *   - Cycle through 16 text colors via a swatch button next to the label field
 *   - Choose which screen(s) the button appears on (Inventory / Chat / Both)
 *   - Adjust width and height with +/- steppers
 *   - Add / remove actions (toggle module, send message, run command, change setting)
 *   - Save changes back to MusheorSystem
 */
public class EditButtonScreen extends Screen {
    private final Screen parent;
    private final CustomHudButton button;
    private final List<CustomHudButton> allButtons;

    private static final int MIN_WIDTH  = 20;
    private static final int MAX_WIDTH  = 200;
    private static final int MIN_HEIGHT = 10;
    private static final int MAX_HEIGHT = 40;
    private static final int STEP       = 2;

    private TextFieldWidget labelField;
    private ActionType selectedActionType = ActionType.ToggleModule;
    private TextFieldWidget field1;
    private TextFieldWidget field2;
    private TextFieldWidget field3;

    private enum ActionType {
        ToggleModule,
        SendMessage,
        RunCommand,
        ChangeSetting
    }

    public EditButtonScreen(Screen parent, CustomHudButton button, List<CustomHudButton> allButtons) {
        super(Text.literal("Edit Button: " + button.label));
        this.parent = parent;
        this.button = button;
        this.allButtons = allButtons;
    }

    @Override
    protected void init() {
        int cx = width / 2;

        // ── Label field + color cycle button ──────────────────────────────────
        //   [___label field (150px)___] [■ color]
        labelField = new TextFieldWidget(textRenderer, cx - 75, 30, 150, 18, Text.literal("Label"));
        labelField.setText(button.label);
        labelField.setMaxLength(32);
        addDrawableChild(labelField);

        // Color cycle button — shows a filled square in the current color
        // Positioned immediately to the right of the label field
        addDrawableChild(ButtonWidget.builder(
            Text.literal(""),
            b -> {
                button.cycleColor();
                MusheorSystem.get().save();
            }
        ).position(cx - 75 + 152, 30).size(20, 20).build());

        // ── Screen target selector ─────────────────────────────────────────────
        for (ScreenTarget target : ScreenTarget.values()) {
            final ScreenTarget t = target;
            addDrawableChild(ButtonWidget.builder(
                Text.literal(target.name()),
                b -> {
                    button.screenTarget = t;
                    MusheorSystem.get().save();
                }
            ).position(cx - 75 + target.ordinal() * 52, 62).size(50, 16).build());
        }

        // ── Size controls ──────────────────────────────────────────────────────
        addDrawableChild(ButtonWidget.builder(Text.literal("−"),
            b -> { button.width = Math.max(MIN_WIDTH, button.width - STEP); MusheorSystem.get().save(); }
        ).position(cx - 75, 88).size(16, 16).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("+"),
            b -> { button.width = Math.min(MAX_WIDTH, button.width + STEP); MusheorSystem.get().save(); }
        ).position(cx - 75 + 50, 88).size(16, 16).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("−"),
            b -> { button.height = Math.max(MIN_HEIGHT, button.height - STEP); MusheorSystem.get().save(); }
        ).position(cx + 10, 88).size(16, 16).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("+"),
            b -> { button.height = Math.min(MAX_HEIGHT, button.height + STEP); MusheorSystem.get().save(); }
        ).position(cx + 10 + 50, 88).size(16, 16).build());

        // ── Action type selector ───────────────────────────────────────────────
        for (ActionType type : ActionType.values()) {
            final ActionType t = type;
            addDrawableChild(ButtonWidget.builder(
                Text.literal(type.name()),
                b -> {
                    selectedActionType = t;
                    rebuildInputFields();
                }
            ).position(cx - 150 + type.ordinal() * 78, 116).size(76, 16).build());
        }

        // ── Action input fields ────────────────────────────────────────────────
        rebuildInputFields();

        // ── Bottom buttons ─────────────────────────────────────────────────────
        addDrawableChild(ButtonWidget.builder(
            Text.literal("Add Action"),
            b -> addAction()
        ).position(cx - 80, height - 55).size(76, 20).build());

        addDrawableChild(ButtonWidget.builder(
            Text.literal("Save & Back"),
            b -> {
                if (!labelField.getText().isBlank()) button.label = labelField.getText();
                MusheorSystem.get().save();
                client.setScreen(parent);
            }
        ).position(cx + 4, height - 55).size(76, 20).build());

        addDrawableChild(ButtonWidget.builder(
            Text.literal("← Back"),
            b -> client.setScreen(parent)
        ).position(cx - 25, height - 28).size(50, 16).build());
    }

    private void rebuildInputFields() {
        if (field1 != null) remove(field1);
        if (field2 != null) remove(field2);
        if (field3 != null) remove(field3);

        int cx = width / 2;
        int fy = 136;

        switch (selectedActionType) {
            case ToggleModule -> {
                field1 = makeField(cx - 75, fy, "Module name (e.g. KillAura)");
                field2 = null;
                field3 = null;
            }
            case SendMessage -> {
                field1 = makeField(cx - 75, fy, "Message text");
                field2 = null;
                field3 = null;
            }
            case RunCommand -> {
                field1 = makeField(cx - 75, fy, "Command (e.g. .tp or /gamemode)");
                field2 = null;
                field3 = null;
            }
            case ChangeSetting -> {
                field1 = makeField(cx - 75, fy,      "Module name");
                field2 = makeField(cx - 75, fy + 24, "Setting name");
                field3 = makeField(cx - 75, fy + 48, "Value");
            }
        }

        if (field1 != null) addDrawableChild(field1);
        if (field2 != null) addDrawableChild(field2);
        if (field3 != null) addDrawableChild(field3);
    }

    private TextFieldWidget makeField(int x, int y, String placeholder) {
        TextFieldWidget f = new TextFieldWidget(textRenderer, x, y, 150, 20, Text.literal(placeholder));
        f.setPlaceholder(Text.literal(placeholder));
        f.setMaxLength(128);
        return f;
    }

    private void addAction() {
        if (field1 == null || field1.getText().isBlank()) return;

        ButtonAction action = switch (selectedActionType) {
            case ToggleModule  -> new ToggleModuleAction(field1.getText().trim());
            case SendMessage   -> new SendMessageAction(field1.getText().trim());
            case RunCommand    -> new RunCommandAction(field1.getText().trim());
            case ChangeSetting -> {
                if (field2 == null || field3 == null) yield null;
                if (field2.getText().isBlank() || field3.getText().isBlank()) yield null;
                yield new ChangeSettingAction(
                    field1.getText().trim(),
                    field2.getText().trim(),
                    field3.getText().trim()
                );
            }
        };

        if (action != null) {
            button.actions.add(action);
            field1.setText("");
            if (field2 != null) field2.setText("");
            if (field3 != null) field3.setText("");
        }
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        context.fill(0, 0, width, height, 0xC0101010);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);

        int cx = width / 2;

        context.drawCenteredTextWithShadow(textRenderer, title, cx, 10, 0xFFFFFF);

        // Label row
        context.drawTextWithShadow(textRenderer, Text.literal("Label:"), cx - 75, 20, 0xAAAAAA);

        // Color swatch — fill the ■ button background in the current color so the
        // player can see what color they've selected without opening anything
        int swatchX = cx - 75 + 152;
        context.fill(swatchX + 2, 32, swatchX + 18, 48, 0xFF000000 | button.getTextColor());

        // Color name tooltip shown below the swatch when hovered
        if (mouseX >= swatchX && mouseX <= swatchX + 20
            && mouseY >= 30 && mouseY <= 50) {
            context.drawTextWithShadow(textRenderer,
                Text.literal(CustomHudButton.COLOR_NAMES[button.textColorIndex]),
                swatchX + 22, 37,
                button.getTextColor());
        }

        // Screen target row — highlight active
        context.drawTextWithShadow(textRenderer, Text.literal("Show on:"), cx - 75, 52, 0xAAAAAA);
        for (ScreenTarget target : ScreenTarget.values()) {
            if (button.screenTarget == target) {
                int bx = cx - 75 + target.ordinal() * 52;
                context.fill(bx, 62, bx + 50, 78, 0x8814BBE5);
            }
        }

        // Size row
        context.drawTextWithShadow(textRenderer, Text.literal("Size:"), cx - 75, 80, 0xAAAAAA);
        context.drawTextWithShadow(textRenderer, Text.literal("W:"), cx - 75 + 18, 90, 0xAAAAAA);
        context.drawCenteredTextWithShadow(textRenderer,
            Text.literal(String.valueOf(button.width)), cx - 75 + 33, 90, 0xFFFFFF);
        context.drawTextWithShadow(textRenderer, Text.literal("H:"), cx + 10 + 18, 90, 0xAAAAAA);
        context.drawCenteredTextWithShadow(textRenderer,
            Text.literal(String.valueOf(button.height)), cx + 10 + 33, 90, 0xFFFFFF);

        // Action type row — highlight active
        context.drawTextWithShadow(textRenderer, Text.literal("Action type:"), cx - 75, 106, 0xAAAAAA);
        for (ActionType type : ActionType.values()) {
            if (selectedActionType == type) {
                int bx = cx - 150 + type.ordinal() * 78;
                context.fill(bx, 116, bx + 76, 132, 0x8814BBE5);
            }
        }

        // Current actions list
        context.drawTextWithShadow(textRenderer, Text.literal("── Current actions ──"), cx - 75, 208, 0xAAAAAA);

        int ay = 220;
        for (int i = 0; i < button.actions.size(); i++) {
            context.drawTextWithShadow(textRenderer,
                Text.literal((i + 1) + ". " + describeAction(button.actions.get(i))),
                cx - 75, ay, 0xFFFFFF);

            int removeX = cx + 80;
            if (mouseX >= removeX && mouseX <= removeX + 30
                && mouseY >= ay - 2 && mouseY <= ay + 10) {
                context.fill(removeX, ay - 2, removeX + 30, ay + 10, 0x88FF3333);
            }
            context.drawTextWithShadow(textRenderer, Text.literal("[x]"), removeX, ay, 0xFF4444);
            ay += 14;
        }

        if (button.actions.isEmpty()) {
            context.drawTextWithShadow(textRenderer,
                Text.literal("No actions yet."), cx - 75, ay, 0x888888);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int cx = width / 2;
        int ay = 220;
        for (int i = 0; i < this.button.actions.size(); i++) {
            int removeX = cx + 80;
            if (mouseX >= removeX && mouseX <= removeX + 30
                && mouseY >= ay - 2 && mouseY <= ay + 10) {
                this.button.actions.remove(i);
                return true;
            }
            ay += 14;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private String describeAction(ButtonAction action) {
        return switch (action) {
            case ToggleModuleAction  a -> "Toggle: " + a.moduleName;
            case SendMessageAction   a -> "Message: " + truncate(a.message, 24);
            case RunCommandAction    a -> "Command: " + truncate(a.command, 24);
            case ChangeSettingAction a -> "Setting: " + a.moduleName + "." + a.settingName + "=" + a.value;
            default                    -> action.getType();
        };
    }

    private String truncate(String s, int max) {
        return s.length() > max ? s.substring(0, max) + "…" : s;
    }

    @Override
    public boolean shouldPause() { return false; }
}
