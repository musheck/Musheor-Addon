// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.mixin;

import meteordevelopment.meteorclient.systems.modules.Modules;
import musheor.modules.tech.ContainerTweaks;
import musheor.utils.hud.CustomHudButton;
import musheor.utils.hud.DraggableButtonWidget;
import musheor.utils.internal.RateController;
import musheor.utils.system.MusheorSystem;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import static musheor.modules.tech.ContainerTweaks.CTInstance;
import static musheor.utils.system.MusheorSystem.Manager;

@Mixin(AbstractContainerScreen.class)
public abstract class ScreenHandlerMixin<T extends AbstractContainerMenu> extends Screen implements MenuAccess<T> {
    @Shadow public abstract T getMenu();
    @Shadow protected T menu;
    @Shadow protected int leftPos;
    @Shadow protected int topPos;

    public ScreenHandlerMixin(Component title) {
        super(title);
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void onInit(CallbackInfo info) {
        ContainerTweaks ct = Modules.get().get(ContainerTweaks.class);

        if (ct.isActive() && ct.showButtons.get()) {
            int stealX = ct.stealOffsetX.get() != 0 ? ct.stealOffsetX.get() : leftPos;
            int stealY = ct.stealOffsetY.get() != 0 ? ct.stealOffsetY.get() : topPos - 22;
            int dumpX  = ct.dumpOffsetX.get()  != 0 ? ct.dumpOffsetX.get()  : leftPos + 42;
            int dumpY  = ct.dumpOffsetY.get()  != 0 ? ct.dumpOffsetY.get()  : topPos - 22;

            addRenderableWidget(new DraggableButtonWidget(
                stealX, stealY, 40, 20,
                net.minecraft.network.chat.Component.literal("Steal"), button -> ct.steal(getMenu()),
                ct.stealOffsetX, ct.stealOffsetY
            ));

            addRenderableWidget(new DraggableButtonWidget(
                dumpX, dumpY, 40, 20,
                net.minecraft.network.chat.Component.literal("Dump"), button -> ct.dump(getMenu()),
                ct.dumpOffsetX, ct.dumpOffsetY
            ));
        }

        for (CustomHudButton btn : MusheorSystem.get().customButtons) {
            if (btn.screenTarget.matches(CustomHudButton.ScreenTarget.Inventory)) {
                addRenderableWidget(btn.build(getMenu()));
            }
        }
    }

    @Inject(method = "slotClicked(Lnet/minecraft/world/inventory/Slot;IILnet/minecraft/world/inventory/ContainerInput;)V", at = @At("HEAD"), cancellable = true)
    private void onMouseClick(
        Slot slot,
        int slotId,
        int button,
        ContainerInput actionType,
        CallbackInfo ci
    ) {
        // Prevent inventory actions when at packet limit
        if (CTInstance.isActive() && Manager.noPacketKick.get() && !RateController.canClickSlot()) {
            ci.cancel();
            return;
        }

        if (CTInstance == null || !CTInstance.isActive()) return;

        if (slot == null || !slot.hasItem()) return;

        if (CTInstance.moveAllKeybind.get().isPressed()) {
            CTInstance.moveAll(menu, slot);
            ci.cancel();
        }

        if (CTInstance.moveMatchingKeybind.get().isPressed()) {
            CTInstance.moveMatching(menu, slot);
            ci.cancel();
        }
    }
}
