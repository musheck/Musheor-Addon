// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils.hud;

import meteordevelopment.meteorclient.settings.Setting;
import musheor.compat.VersionHelper;
import net.minecraft.client.font.DrawnTextConsumer;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Style;
import net.minecraft.text.TextColor;

import java.util.function.Supplier;

/**
 * 1.21.11: ButtonWidget is abstract and PressableWidget.renderWidget is final.
 * We implement drawIcon (new abstract method) for the CTRL-drag overlay and
 * override getMessage so the default drawLabel picks up our custom text color.
 * Mouse events use the new Click-based API.
 *
 * Note: ButtonWidget has an inner class also named "Text", so we use the fully
 * qualified net.minecraft.text.Text throughout to avoid the ambiguity.
 */
public class DraggableButtonWidget extends ButtonWidget {
    private boolean dragging = false;
    private int dragOffsetX, dragOffsetY;
    private final net.minecraft.text.Text displayLabel;
    private final Supplier<net.minecraft.text.Text> labelSupplier;
    private final int textColor;
    private final PositionSaveCallback onPositionSaved;

    public interface PositionSaveCallback {
        void save(int x, int y);
    }

    public DraggableButtonWidget(int x, int y, int width, int height,
                                 net.minecraft.text.Text label, PressAction action,
                                 Setting<Integer> settingX, Setting<Integer> settingY) {
        super(x, y, width, height, net.minecraft.text.Text.empty(), action, DEFAULT_NARRATION_SUPPLIER);
        this.displayLabel = label;
        this.labelSupplier = null;
        this.textColor = 0xFFFFFF;
        this.onPositionSaved = (nx, ny) -> {
            settingX.set(nx);
            settingY.set(ny);
        };
    }

    public DraggableButtonWidget(int x, int y, int width, int height,
                                 Supplier<net.minecraft.text.Text> labelSupplier, PressAction action,
                                 Setting<Integer> settingX, Setting<Integer> settingY) {
        super(x, y, width, height, net.minecraft.text.Text.empty(), action, DEFAULT_NARRATION_SUPPLIER);
        this.displayLabel = net.minecraft.text.Text.empty();
        this.labelSupplier = labelSupplier;
        this.textColor = 0xFFFFFF;
        this.onPositionSaved = (nx, ny) -> {
            settingX.set(nx);
            settingY.set(ny);
        };
    }

    public DraggableButtonWidget(int x, int y, int width, int height,
                                 net.minecraft.text.Text label, int textColor, PressAction action,
                                 PositionSaveCallback onPositionSaved) {
        super(x, y, width, height, net.minecraft.text.Text.empty(), action, DEFAULT_NARRATION_SUPPLIER);
        this.displayLabel = label;
        this.labelSupplier = null;
        this.textColor = textColor;
        this.onPositionSaved = onPositionSaved;
    }

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        if (VersionHelper.get().hasControlDown() && isMouseOver(click.x(), click.y())) {
            dragging = true;
            dragOffsetX = (int) click.x() - getX();
            dragOffsetY = (int) click.y() - getY();
            return true;
        }
        return super.mouseClicked(click, doubled);
    }

    @Override
    public boolean mouseDragged(Click click, double deltaX, double deltaY) {
        if (dragging && VersionHelper.get().hasControlDown()) {
            setX((int) click.x() - dragOffsetX);
            setY((int) click.y() - dragOffsetY);
            return true;
        } else if (dragging) {
            dragging = false;
        }
        return super.mouseDragged(click, deltaX, deltaY);
    }

    @Override
    public boolean mouseReleased(Click click) {
        if (dragging) {
            dragging = false;
            onPositionSaved.save(getX(), getY());
            return true;
        }
        return super.mouseReleased(click);
    }

    /**
     * drawLabel is called from within the final renderWidget and is the correct
     * place to render the button text in 1.21.11. We pass the styled text to
     * drawTextWithMargin (inherited from ClickableWidget) so it is centered the
     * same way a normal button label would be.
     */
    @Override
    protected void drawLabel(DrawnTextConsumer consumer) {
        net.minecraft.text.Text text;
        if (VersionHelper.get().hasControlDown()) {
            text = net.minecraft.text.Text.literal("✥");
        } else {
            net.minecraft.text.Text label = labelSupplier != null ? labelSupplier.get() : displayLabel;
            // 1.21.11: drawText checks ColorHelper.getAlpha(color) != 0 before rendering.
        // TextColor.fromRgb stores raw bits — pass 0xFF alpha so the color isn't skipped.
        text = net.minecraft.text.Text.literal(label.getString())
                .setStyle(Style.EMPTY.withColor(TextColor.fromRgb(0xFF000000 | (textColor & 0xFFFFFF))));
        }
        drawTextWithMargin(consumer, text, 2);
    }

    /**
     * In 1.21.11, renderWidget calls drawIcon (abstract) and nothing else for rendering.
     * ButtonWidget$Text.drawIcon calls drawButton (background) then drawLabel via
     * context.getHoverListener — we must do the same, then overlay the CTRL-drag tint.
     */
    @Override
    protected void drawIcon(DrawContext context, int mouseX, int mouseY, float delta) {
        drawButton(context);
        drawLabel(context.getHoverListener(this, DrawContext.HoverType.NONE));
        if (VersionHelper.get().hasControlDown()) {
            context.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), 0x8814BBE5);
        }
    }
}
