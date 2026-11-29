// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.mixin;

import musheor.compat.VersionHelper;
import musheor.utils.hud.CustomHudButton;
import musheor.utils.hud.DraggableButtonWidget;
import musheor.utils.system.MusheorSystem;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ChatScreen.class)
public abstract class ChatScreenMixin extends Screen {

    @Shadow protected TextFieldWidget chatField;

    protected ChatScreenMixin(Text title) {
        super(title);
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void onInit(CallbackInfo info) {
        // Plus-only: IRC chat toggle button. ClassNotFoundException = non-plus build, skip silently.
        try {
            DraggableButtonWidget ircBtn = (DraggableButtonWidget) Class
                .forName("musheor.plus.PlusChatScreenInit")
                .getMethod("createChatButton", int.class)
                .invoke(null, height);
            if (ircBtn != null) addDrawableChild(ircBtn);
        } catch (Exception ignored) {}

        for (CustomHudButton btn : MusheorSystem.get().customButtons) {
            if (btn.screenTarget.matches(CustomHudButton.ScreenTarget.Chat)) {
                addDrawableChild(btn.build(null));
            }
        }
    }

    // If any of our overlay buttons (DraggableButtonWidget) stole focus after a click,
    // immediately redirect focus back to the chat text field.
    @Inject(method = "mouseClicked", at = @At("RETURN"))
    private void onMouseClicked(double mouseX, double mouseY, int button, CallbackInfoReturnable<Boolean> cir) {
        if (getFocused() instanceof DraggableButtonWidget && !VersionHelper.get().hasControlDown()) {
            setFocused(chatField);
        }
    }

    // Arrow keys (and any other key) can trigger Minecraft's focus navigation, landing on a
    // DraggableButtonWidget and stealing it from the chat field. Redirect immediately after
    // every key press so the button never holds focus from keyboard input.
    @Inject(method = "keyPressed", at = @At("RETURN"))
    private void onKeyPressed(int keyCode, int scanCode, int modifiers, CallbackInfoReturnable<Boolean> cir) {
        if (getFocused() instanceof DraggableButtonWidget && !VersionHelper.get().hasControlDown()) {
            setFocused(chatField);
        }
    }
}
