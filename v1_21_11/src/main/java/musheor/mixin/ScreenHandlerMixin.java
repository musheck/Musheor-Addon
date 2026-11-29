// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.mixin;

import meteordevelopment.meteorclient.systems.modules.Modules;
import musheor.modules.tech.ContainerTweaks;
import musheor.utils.hud.CustomHudButton;
import musheor.utils.hud.DraggableButtonWidget;
import musheor.utils.internal.RateController;
import musheor.utils.system.MusheorSystem;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.gui.screen.ingame.ScreenHandlerProvider;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import static musheor.modules.tech.ContainerTweaks.CTInstance;
import static musheor.utils.system.MusheorSystem.Manager;

@Mixin(HandledScreen.class)
public abstract class ScreenHandlerMixin<T extends ScreenHandler> extends Screen implements ScreenHandlerProvider<T> {
    @Shadow public abstract T getScreenHandler();
    @Shadow protected T handler;
    @Shadow protected int x;
    @Shadow protected int y;

    public ScreenHandlerMixin(Text title) {
        super(title);
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void onInit(CallbackInfo info) {
        ContainerTweaks ct = Modules.get().get(ContainerTweaks.class);

        if (ct.isActive() && ct.showButtons.get()) {
            int stealX = ct.stealOffsetX.get() != 0 ? ct.stealOffsetX.get() : x;
            int stealY = ct.stealOffsetY.get() != 0 ? ct.stealOffsetY.get() : y - 22;
            int dumpX  = ct.dumpOffsetX.get()  != 0 ? ct.dumpOffsetX.get()  : x + 42;
            int dumpY  = ct.dumpOffsetY.get()  != 0 ? ct.dumpOffsetY.get()  : y - 22;

            addDrawableChild(new DraggableButtonWidget(
                stealX, stealY, 40, 20,
                net.minecraft.text.Text.literal("Steal"), button -> ct.steal(getScreenHandler()),
                ct.stealOffsetX, ct.stealOffsetY
            ));

            addDrawableChild(new DraggableButtonWidget(
                dumpX, dumpY, 40, 20,
                net.minecraft.text.Text.literal("Dump"), button -> ct.dump(getScreenHandler()),
                ct.dumpOffsetX, ct.dumpOffsetY
            ));
        }

        for (CustomHudButton btn : MusheorSystem.get().customButtons) {
            if (btn.screenTarget.matches(CustomHudButton.ScreenTarget.Inventory)) {
                addDrawableChild(btn.build(getScreenHandler()));
            }
        }
    }

    @Inject(method = "onMouseClick(Lnet/minecraft/screen/slot/Slot;IILnet/minecraft/screen/slot/SlotActionType;)V", at = @At("HEAD"), cancellable = true)
    private void onMouseClick(
        Slot slot,
        int slotId,
        int button,
        SlotActionType actionType,
        CallbackInfo ci
    ) {
        // Prevent inventory actions when at packet limit
        if (CTInstance.isActive() && Manager.noPacketKick.get() && !RateController.canClickSlot()) {
            ci.cancel();
            return;
        }

        if (CTInstance == null || !CTInstance.isActive()) return;

        if (slot == null || !slot.hasStack()) return;

        if (CTInstance.moveAllKeybind.get().isPressed()) {
            CTInstance.moveAll(handler, slot);
            ci.cancel();
        }

        if (CTInstance.moveMatchingKeybind.get().isPressed()) {
            CTInstance.moveMatching(handler, slot);
            ci.cancel();
        }
    }
}
