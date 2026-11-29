// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils.hud;

import meteordevelopment.meteorclient.settings.Setting;
import musheor.compat.VersionHelper;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.text.TextColor;

import java.util.function.Supplier;

/**
 * A ButtonWidget that can be repositioned by holding CTRL and dragging.
 * We pass Text.empty() to the super constructor so vanilla never renders
 * the label text (which would appear in white and scroll). Instead we draw
 * the label ourselves in renderWidget() with the chosen color.
 */
public class DraggableButtonWidget extends ButtonWidget {
    private boolean dragging = false;
    private int dragOffsetX, dragOffsetY;
    private final Text displayLabel;
    private final Supplier<Text> labelSupplier;
    private final int textColor;
    private final PositionSaveCallback onPositionSaved;

    public interface PositionSaveCallback {
        void save(int x, int y);
    }

    public DraggableButtonWidget(int x, int y, int width, int height,
                                 Text label, PressAction action,
                                 Setting<Integer> settingX, Setting<Integer> settingY) {
        super(x, y, width, height, Text.empty(), action, DEFAULT_NARRATION_SUPPLIER);
        this.displayLabel = label;
        this.labelSupplier = null;
        this.textColor = 0xFFFFFF;
        this.onPositionSaved = (nx, ny) -> {
            settingX.set(nx);
            settingY.set(ny);
        };
    }

    public DraggableButtonWidget(int x, int y, int width, int height,
                                 Supplier<Text> labelSupplier, PressAction action,
                                 Setting<Integer> settingX, Setting<Integer> settingY) {
        super(x, y, width, height, Text.empty(), action, DEFAULT_NARRATION_SUPPLIER);
        this.displayLabel = Text.empty();
        this.labelSupplier = labelSupplier;
        this.textColor = 0xFFFFFF;
        this.onPositionSaved = (nx, ny) -> {
            settingX.set(nx);
            settingY.set(ny);
        };
    }

    public DraggableButtonWidget(int x, int y, int width, int height,
                                 Text label, int textColor, PressAction action,
                                 PositionSaveCallback onPositionSaved) {
        super(x, y, width, height, Text.empty(), action, DEFAULT_NARRATION_SUPPLIER);
        this.displayLabel = label;
        this.labelSupplier = null;
        this.textColor = textColor;
        this.onPositionSaved = onPositionSaved;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (VersionHelper.get().hasControlDown() && isHovered()) {
            dragging = true;
            dragOffsetX = (int) mouseX - getX();
            dragOffsetY = (int) mouseY - getY();
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
        if (dragging && VersionHelper.get().hasControlDown()) {
            setX((int) mouseX - dragOffsetX);
            setY((int) mouseY - dragOffsetY);
            return true;
        } else if (dragging) {
            dragging = false;
        }
        return super.mouseDragged(mouseX, mouseY, button, deltaX, deltaY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (dragging) {
            dragging = false;
            onPositionSaved.save(getX(), getY());
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    /**
     * Provide styled text to vanilla's rendering pipeline without mutating the widget via setMessage().
     * Vanilla calls getMessage() inside drawScrollableText(), so overriding here is side-effect-free.
     */
    @Override
    public Text getMessage() {
        if (VersionHelper.get().hasControlDown()) {
            return Text.literal("✥");
        }
        Text label = labelSupplier != null ? labelSupplier.get() : displayLabel;
        return Text.literal(label.getString())
            .setStyle(Style.EMPTY.withColor(TextColor.fromRgb(textColor & 0xFFFFFF)));
    }

    @Override
    public void renderWidget(DrawContext context, int mouseX, int mouseY, float delta) {
        super.renderWidget(context, mouseX, mouseY, delta);
        if (VersionHelper.get().hasControlDown()) {
            context.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), 0x8814BBE5);
        }
    }
}
