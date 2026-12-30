// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils.hud.screen;

import musheor.utils.hud.CustomHudButton;
import musheor.utils.hud.CustomHudButton.ScreenTarget;
import musheor.utils.hud.actions.*;
import musheor.utils.system.MusheorSystem;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import java.util.List;

/**
 * 1.21.11 version: mouseClicked signature changed to (Click, boolean).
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

    private EditBox labelField;
    private ActionType selectedActionType = ActionType.ToggleModule;
    private EditBox field1;
    private EditBox field2;
    private EditBox field3;

    private enum ActionType {
        ToggleModule,
        SendMessage,
        RunCommand,
        ChangeSetting
    }

    public EditButtonScreen(Screen parent, CustomHudButton button, List<CustomHudButton> allButtons) {
        super(Component.literal("Edit Button: " + button.label));
        this.parent = parent;
        this.button = button;
        this.allButtons = allButtons;
    }

    @Override
    protected void init() {
        int cx = width / 2;

        labelField = new EditBox(font, cx - 75, 30, 150, 18, Component.literal("Label"));
        labelField.setValue(button.label);
        labelField.setMaxLength(32);
        addRenderableWidget(labelField);

        addRenderableWidget(Button.builder(
            Component.literal(""),
            b -> {
                button.cycleColor();
                MusheorSystem.get().save();
            }
        ).pos(cx - 75 + 152, 30).size(20, 20).build());

        for (ScreenTarget target : ScreenTarget.values()) {
            final ScreenTarget t = target;
            addRenderableWidget(Button.builder(
                Component.literal(target.name()),
                b -> {
                    button.screenTarget = t;
                    MusheorSystem.get().save();
                }
            ).pos(cx - 75 + target.ordinal() * 52, 62).size(50, 16).build());
        }

        addRenderableWidget(Button.builder(Component.literal("−"),
            b -> { button.width = Math.max(MIN_WIDTH, button.width - STEP); MusheorSystem.get().save(); }
        ).pos(cx - 75, 88).size(16, 16).build());

        addRenderableWidget(Button.builder(Component.literal("+"),
            b -> { button.width = Math.min(MAX_WIDTH, button.width + STEP); MusheorSystem.get().save(); }
        ).pos(cx - 75 + 50, 88).size(16, 16).build());

        addRenderableWidget(Button.builder(Component.literal("−"),
            b -> { button.height = Math.max(MIN_HEIGHT, button.height - STEP); MusheorSystem.get().save(); }
        ).pos(cx + 10, 88).size(16, 16).build());

        addRenderableWidget(Button.builder(Component.literal("+"),
            b -> { button.height = Math.min(MAX_HEIGHT, button.height + STEP); MusheorSystem.get().save(); }
        ).pos(cx + 10 + 50, 88).size(16, 16).build());

        for (ActionType type : ActionType.values()) {
            final ActionType t = type;
            addRenderableWidget(Button.builder(
                Component.literal(type.name()),
                b -> {
                    selectedActionType = t;
                    rebuildInputFields();
                }
            ).pos(cx - 150 + type.ordinal() * 78, 116).size(76, 16).build());
        }

        rebuildInputFields();

        addRenderableWidget(Button.builder(
            Component.literal("Add Action"),
            b -> addAction()
        ).pos(cx - 80, height - 55).size(76, 20).build());

        addRenderableWidget(Button.builder(
            Component.literal("Save & Back"),
            b -> {
                if (!labelField.getValue().isBlank()) button.label = labelField.getValue();
                MusheorSystem.get().save();
                minecraft.setScreen(parent);
            }
        ).pos(cx + 4, height - 55).size(76, 20).build());

        addRenderableWidget(Button.builder(
            Component.literal("← Back"),
            b -> minecraft.setScreen(parent)
        ).pos(cx - 25, height - 28).size(50, 16).build());
    }

    private void rebuildInputFields() {
        if (field1 != null) removeWidget(field1);
        if (field2 != null) removeWidget(field2);
        if (field3 != null) removeWidget(field3);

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

        if (field1 != null) addRenderableWidget(field1);
        if (field2 != null) addRenderableWidget(field2);
        if (field3 != null) addRenderableWidget(field3);
    }

    private EditBox makeField(int x, int y, String placeholder) {
        EditBox f = new EditBox(font, x, y, 150, 20, Component.literal(placeholder));
        f.setHint(Component.literal(placeholder));
        f.setMaxLength(128);
        return f;
    }

    private void addAction() {
        if (field1 == null || field1.getValue().isBlank()) return;

        ButtonAction action = switch (selectedActionType) {
            case ToggleModule  -> new ToggleModuleAction(field1.getValue().trim());
            case SendMessage   -> new SendMessageAction(field1.getValue().trim());
            case RunCommand    -> new RunCommandAction(field1.getValue().trim());
            case ChangeSetting -> {
                if (field2 == null || field3 == null) yield null;
                if (field2.getValue().isBlank() || field3.getValue().isBlank()) yield null;
                yield new ChangeSettingAction(
                    field1.getValue().trim(),
                    field2.getValue().trim(),
                    field3.getValue().trim()
                );
            }
        };

        if (action != null) {
            button.actions.add(action);
            field1.setValue("");
            if (field2 != null) field2.setValue("");
            if (field3 != null) field3.setValue("");
        }
    }

    @Override
    public void renderBackground(GuiGraphics context, int mouseX, int mouseY, float delta) {
        context.fill(0, 0, width, height, 0xC0101010);
    }

    @Override
    public void render(GuiGraphics context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);

        int cx = width / 2;

        context.drawCenteredString(font, title, cx, 10, 0xFFFFFFFF);
        context.drawString(font, Component.literal("Label:"), cx - 75, 20, 0xFFAAAAAA);

        int swatchX = cx - 75 + 152;
        context.fill(swatchX + 2, 32, swatchX + 18, 48, 0xFF000000 | button.getTextColor());

        if (mouseX >= swatchX && mouseX <= swatchX + 20
            && mouseY >= 30 && mouseY <= 50) {
            context.drawString(font,
                Component.literal(CustomHudButton.COLOR_NAMES[button.textColorIndex]),
                swatchX + 22, 37,
                0xFF000000 | button.getTextColor());
        }

        context.drawString(font, Component.literal("Show on:"), cx - 75, 52, 0xFFAAAAAA);
        for (ScreenTarget target : ScreenTarget.values()) {
            if (button.screenTarget == target) {
                int bx = cx - 75 + target.ordinal() * 52;
                context.fill(bx, 62, bx + 50, 78, 0x8814BBE5);
            }
        }

        context.drawString(font, Component.literal("Size:"), cx - 75, 80, 0xFFAAAAAA);
        context.drawString(font, Component.literal("W:"), cx - 75 + 18, 90, 0xFFAAAAAA);
        context.drawCenteredString(font,
            Component.literal(String.valueOf(button.width)), cx - 75 + 33, 90, 0xFFFFFFFF);
        context.drawString(font, Component.literal("H:"), cx + 10 + 18, 90, 0xFFAAAAAA);
        context.drawCenteredString(font,
            Component.literal(String.valueOf(button.height)), cx + 10 + 33, 90, 0xFFFFFFFF);

        context.drawString(font, Component.literal("Action type:"), cx - 75, 106, 0xFFAAAAAA);
        for (ActionType type : ActionType.values()) {
            if (selectedActionType == type) {
                int bx = cx - 150 + type.ordinal() * 78;
                context.fill(bx, 116, bx + 76, 132, 0x8814BBE5);
            }
        }

        context.drawString(font, Component.literal("── Current actions ──"), cx - 75, 208, 0xFFAAAAAA);

        int ay = 220;
        for (int i = 0; i < button.actions.size(); i++) {
            context.drawString(font,
                Component.literal((i + 1) + ". " + describeAction(button.actions.get(i))),
                cx - 75, ay, 0xFFFFFFFF);

            int removeX = cx + 80;
            if (mouseX >= removeX && mouseX <= removeX + 30
                && mouseY >= ay - 2 && mouseY <= ay + 10) {
                context.fill(removeX, ay - 2, removeX + 30, ay + 10, 0x88FF3333);
            }
            context.drawString(font, Component.literal("[x]"), removeX, ay, 0xFFFF4444);
            ay += 14;
        }

        if (button.actions.isEmpty()) {
            context.drawString(font,
                Component.literal("No actions yet."), cx - 75, ay, 0xFF888888);
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
        int cx = width / 2;
        int ay = 220;
        double mouseX = click.x();
        double mouseY = click.y();
        for (int i = 0; i < this.button.actions.size(); i++) {
            int removeX = cx + 80;
            if (mouseX >= removeX && mouseX <= removeX + 30
                && mouseY >= ay - 2 && mouseY <= ay + 10) {
                this.button.actions.remove(i);
                return true;
            }
            ay += 14;
        }
        return super.mouseClicked(click, doubled);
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
    public boolean isPauseScreen() { return false; }
}
