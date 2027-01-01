// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils.hud;

import musheor.compat.VersionHelper;
import musheor.utils.hud.actions.ButtonAction;
import musheor.utils.hud.actions.CompositeAction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.AbstractContainerMenu;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Represents a single user-defined HUD button.
 * Holds its label, text color, size, persisted position, target screen(s),
 * and a list of actions to run on click.
 */
public class CustomHudButton {

    // ── The 16 Minecraft formatting colors in order ───────────────────────────
    public static final int[] TEXT_COLORS = {
        0xFFFFFF, // 0  White
        0xFFFF55, // 1  Yellow
        0x55FFFF, // 2  Aqua
        0x55FF55, // 3  Green
        0xFF55FF, // 4  Light Purple
        0xFF5555, // 5  Red
        0xAAAAAA, // 6  Gray
        0x555555, // 7  Dark Gray
        0x5555FF, // 8  Blue
        0x00AA00, // 9  Dark Green
        0x00AAAA, // 10 Dark Aqua
        0xAA0000, // 11 Dark Red
        0xAA00AA, // 12 Dark Purple
        0xFFAA00, // 13 Gold
        0x0000AA, // 14 Dark Blue
        0x000000, // 15 Black
    };

    public static final String[] COLOR_NAMES = {
        "White", "Yellow", "Aqua", "Green", "Light Purple", "Red",
        "Gray", "Dark Gray", "Blue", "Dark Green", "Dark Aqua",
        "Dark Red", "Dark Purple", "Gold", "Dark Blue", "Black"
    };

    public enum ScreenTarget {
        Inventory,
        Chat,
        Both;

        public boolean matches(ScreenTarget context) {
            return this == Both || this == context;
        }
    }

    public String id;
    public String label;
    public int textColorIndex = 0; // index into TEXT_COLORS, default white
    public int defaultX;
    public int defaultY;
    public int width      = 40;
    public int height     = 20;
    public ScreenTarget screenTarget = ScreenTarget.Inventory;

    /** Saved screen position — loaded from NBT, updated on drag-release. */
    public int savedX = Integer.MIN_VALUE;
    public int savedY = Integer.MIN_VALUE;

    public final List<ButtonAction> actions = new ArrayList<>();

    public CustomHudButton(String id, String label, int defaultX, int defaultY) {
        this.id = id;
        this.label = label;
        this.defaultX = defaultX;
        this.defaultY = defaultY;
    }

    /** Convenience factory that auto-generates an ID. */
    public static CustomHudButton create(String label, int defaultX, int defaultY) {
        return new CustomHudButton(UUID.randomUUID().toString(), label, defaultX, defaultY);
    }

    public CustomHudButton addAction(ButtonAction action) {
        actions.add(action);
        return this;
    }

    /** Cycles to the next color in the palette. */
    public void cycleColor() {
        textColorIndex = (textColorIndex + 1) % TEXT_COLORS.length;
    }

    /** Returns the resolved ARGB color for the label text. */
    public int getTextColor() {
        return TEXT_COLORS[textColorIndex];
    }

    public int resolveX() {
        return savedX != Integer.MIN_VALUE ? savedX : defaultX;
    }

    public int resolveY() {
        return savedY != Integer.MIN_VALUE ? savedY : defaultY;
    }

    /**
     * Builds a ready-to-add DraggableButtonWidget.
     * Passes textColor so the widget renders the label in the chosen color.
     */
    public DraggableButtonWidget build(AbstractContainerMenu handler) {
        CompositeAction composite = new CompositeAction(actions);

        return new DraggableButtonWidget(
            resolveX(), resolveY(), width, height,
            Component.literal(label),
            getTextColor(),
            btn -> composite.execute(handler),
            (newX, newY) -> {
                savedX = newX;
                savedY = newY;
                musheor.utils.system.MusheorSystem.get().save();
            }
        );
    }

    // ── NBT ───────────────────────────────────────────────────────────────────

    public CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        tag.putString("id",             id);
        tag.putString("label",          label);
        tag.putInt("textColorIndex",    textColorIndex);
        tag.putInt("defaultX",          defaultX);
        tag.putInt("defaultY",          defaultY);
        tag.putInt("width",             width);
        tag.putInt("height",            height);
        tag.putInt("savedX",            savedX);
        tag.putInt("savedY",            savedY);
        tag.putString("screenTarget",   screenTarget.name());

        ListTag actionList = new ListTag();
        for (ButtonAction action : actions) {
            actionList.add(action.toTag());
        }
        tag.put("actions", actionList);

        return tag;
    }

    public static CustomHudButton fromTag(CompoundTag tag) {
        CustomHudButton btn = new CustomHudButton(
            VersionHelper.get().getString(tag, "id"),
            VersionHelper.get().getString(tag, "label"),
            VersionHelper.get().getInt(tag, "defaultX", 0),
            VersionHelper.get().getInt(tag, "defaultY", 0)
        );

        if (tag.contains("textColorIndex")) btn.textColorIndex = VersionHelper.get().getInt(tag, "textColorIndex", 0);
        if (tag.contains("width"))          btn.width          = VersionHelper.get().getInt(tag, "width", 40);
        if (tag.contains("height"))         btn.height         = VersionHelper.get().getInt(tag, "height", 20);
        if (tag.contains("savedX"))         btn.savedX         = VersionHelper.get().getInt(tag, "savedX", Integer.MIN_VALUE);
        if (tag.contains("savedY"))         btn.savedY         = VersionHelper.get().getInt(tag, "savedY", Integer.MIN_VALUE);
        if (tag.contains("screenTarget")) {
            try {
                btn.screenTarget = ScreenTarget.valueOf(VersionHelper.get().getString(tag, "screenTarget"));
            } catch (IllegalArgumentException ignored) {
                btn.screenTarget = ScreenTarget.Inventory;
            }
        }

        ListTag actionList = VersionHelper.get().getList(tag, "actions", Tag.TAG_COMPOUND);
        for (Tag el : actionList) {
            ButtonAction action = ButtonAction.fromTag((CompoundTag) el);
            if (action != null) btn.actions.add(action);
        }

        return btn;
    }
}
