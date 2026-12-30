// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.mixin;

import musheor.compat.VersionHelper;
import musheor.utils.hud.CustomHudButton;
import musheor.utils.hud.DraggableButtonWidget;
import musheor.utils.system.MusheorSystem;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 1.21.11 version: mouseClicked signature changed to (Click, boolean).
 */
@Mixin(ChatScreen.class)
public abstract class ChatScreenMixin extends Screen {

    @Shadow protected EditBox input;

    protected ChatScreenMixin(Component title) {
        super(title);
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void onInit(CallbackInfo info) {
        try {
            DraggableButtonWidget ircBtn = (DraggableButtonWidget) Class
                .forName("musheor.plus.PlusChatScreenInit")
                .getMethod("createChatButton", int.class)
                .invoke(null, height);
            if (ircBtn != null) addRenderableWidget(ircBtn);
        } catch (Exception ignored) {}

        for (CustomHudButton btn : MusheorSystem.get().customButtons) {
            if (btn.screenTarget.matches(CustomHudButton.ScreenTarget.Chat)) {
                addRenderableWidget(btn.build(null));
            }
        }
    }

    @Inject(method = "mouseClicked", at = @At("RETURN"))
    private void onMouseClicked(MouseButtonEvent click, boolean bl, CallbackInfoReturnable<Boolean> cir) {
        if (getFocused() instanceof DraggableButtonWidget && !VersionHelper.get().hasControlDown()) {
            setFocused(input);
        }
    }

    @Inject(method = "keyPressed", at = @At("RETURN"))
    private void onKeyPressed(KeyEvent key, CallbackInfoReturnable<Boolean> cir) {
        if (getFocused() instanceof DraggableButtonWidget && !VersionHelper.get().hasControlDown()) {
            setFocused(input);
        }
    }
}
