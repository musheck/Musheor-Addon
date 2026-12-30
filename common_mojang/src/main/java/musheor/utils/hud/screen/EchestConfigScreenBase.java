// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils.hud.screen;

import com.mojang.blaze3d.platform.InputConstants;
import meteordevelopment.meteorclient.utils.player.EChestMemory;
import musheor.utils.internal.EchestSlotConfig;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.NonNullList;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/**
 * Client-side 9x3 "enderchest" configuration screen for echest-restocking.
 *
 * <p>Slots are populated with the last-seen contents of the player's enderchest
 * ({@link EChestMemory}) when known, mirroring Better Tooltips' echest preview; otherwise
 * the grid is left empty ("unknown inventory"). Left-clicking a slot whitelists it (green
 * background), right-clicking blacklists it (red background). The choices are persisted through
 * {@link EchestSlotConfig} so the restocking logic can later see which slots it may pull from.
 *
 * <p>Holding the mouse button and dragging across slots applies the same action to each, for fast
 * bulk configuring.
 *
 * <p>Rendering and hit-testing live here; the concrete per-version subclass only overrides the
 * version-specific {@code mouseClicked}/{@code mouseDragged} and delegates to
 * {@link #handleSlotClick(double, double, int)}, because the input API signature changed across
 * Minecraft versions.
 */
public abstract class EchestConfigScreenBase extends Screen {
    private static final int COLS = 9;
    private static final int ROWS = 3;
    private static final int SLOT = 18;      // 16px item + 1px border each side
    private static final int PADDING = 8;

    // Slot background colors.
    private static final int COLOR_WHITELIST = 0xFF3BA55D; // green
    private static final int COLOR_BLACKLIST = 0xFFED4245; // red
    private static final int COLOR_BORDER    = 0xFF2B2B2B;
    private static final int COLOR_HOVER     = 0x40FFFFFF;
    private static final int COLOR_PANEL     = 0xF0181818;

    private final Screen parent;

    private int gridLeft;
    private int gridTop;

    protected EchestConfigScreenBase(Screen parent) {
        super(Component.literal("E-Chest Restock Config"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int gridW = COLS * SLOT;
        int gridH = ROWS * SLOT;
        gridLeft = (width - gridW) / 2;
        gridTop = (height - gridH) / 2;
    }

    private NonNullList<ItemStack> contents() {
        return EChestMemory.isKnown() ? EChestMemory.ITEMS : null;
    }

    /** Returns the 0..26 slot index under the cursor, or -1 if none. */
    private int slotAt(double mouseX, double mouseY) {
        int relX = (int) (mouseX - gridLeft);
        int relY = (int) (mouseY - gridTop);
        if (relX < 0 || relY < 0) return -1;

        int col = relX / SLOT;
        int row = relY / SLOT;
        if (col >= COLS || row >= ROWS) return -1;

        return row * COLS + col;
    }

    /**
     * Applies a click to the slot (if any) under the cursor. Left click whitelists, right click blacklists;
     * the numeric button codes differ between 26.2 and 26.3, hence the constants. Returns true if a slot was hit.
     */
    protected boolean handleSlotClick(double mouseX, double mouseY, int button) {
        int slot = slotAt(mouseX, mouseY);
        if (slot == -1) return false;

        if (button == InputConstants.MOUSE_BUTTON_LEFT) EchestSlotConfig.whitelist(slot);
        else if (button == InputConstants.MOUSE_BUTTON_RIGHT) EchestSlotConfig.blacklist(slot);
        return true;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
        context.fill(0, 0, width, height, 0xC0101010);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
        super.extractRenderState(context, mouseX, mouseY, delta);

        int gridW = COLS * SLOT;
        int gridH = ROWS * SLOT;

        // Panel behind the grid.
        context.fill(gridLeft - PADDING, gridTop - PADDING,
            gridLeft + gridW + PADDING, gridTop + gridH + PADDING, COLOR_PANEL);

        // Title + hint.
        context.centeredText(font, title, width / 2, gridTop - PADDING - 28, 0xFFFFFFFF);
        context.centeredText(font,
            Component.literal("Left-click = whitelist (green)   |   Right-click = blacklist (red)"),
            width / 2, gridTop - PADDING - 14, 0xFFAAAAAA);

        NonNullList<ItemStack> items = contents();
        if (items == null) {
            context.centeredText(font,
                Component.literal("unknown inventory"),
                width / 2, gridTop + gridH + PADDING + 8, 0xFF888888);
        }

        int hovered = slotAt(mouseX, mouseY);
        ItemStack hoveredStack = null;

        for (int slot = 0; slot < COLS * ROWS; slot++) {
            int col = slot % COLS;
            int row = slot / COLS;
            int x = gridLeft + col * SLOT;
            int y = gridTop + row * SLOT;

            // Border, then whitelist/blacklist background inside it.
            context.fill(x, y, x + SLOT, y + SLOT, COLOR_BORDER);
            int bg = EchestSlotConfig.isBlacklisted(slot) ? COLOR_BLACKLIST : COLOR_WHITELIST;
            context.fill(x + 1, y + 1, x + SLOT - 1, y + SLOT - 1, bg);

            // Item on top of the colored background.
            if (items != null) {
                ItemStack stack = items.get(slot);
                if (!stack.isEmpty()) {
                    context.item(stack, x + 1, y + 1);
                    context.itemDecorations(font, stack, x + 1, y + 1);
                    if (slot == hovered) hoveredStack = stack;
                }
            }

            if (slot == hovered) context.fill(x + 1, y + 1, x + SLOT - 1, y + SLOT - 1, COLOR_HOVER);
        }

        if (hoveredStack != null && !hoveredStack.isEmpty()) {
            context.setTooltipForNextFrame(font, hoveredStack, mouseX, mouseY);
        }
    }

    @Override
    public void onClose() {
        // Commit the config through Meteor's module serialization (saved as NBT like settings).
        EchestSlotConfig.save();
        if (minecraft != null) minecraft.gui.setScreen(parent);
        else super.onClose();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
