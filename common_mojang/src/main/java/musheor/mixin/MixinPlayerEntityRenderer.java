// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.mixin;

import meteordevelopment.meteorclient.systems.modules.Modules;
import musheor.modules.features.MoreTags;
import musheor.utils.manager.FlightManager;
import musheor.utils.manager.RotationManager;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import static musheor.utils.Handlers.mc;

import com.mojang.blaze3d.vertex.PoseStack;

@Mixin(AvatarRenderer.class)
public class MixinPlayerEntityRenderer {

    // Snap the local player MODEL to the flight direction (body + head), and drop the elytra dive-roll
    // animation, so it reads as a sharp turn onto the axis. The camera renders from the real yaw, so the
    // screen is unaffected — only the model moves.
    @Inject(
        method = "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V",
        at = @At("TAIL")
    )
    private void applyServerRotation(Avatar player, AvatarRenderState state, float tickDelta, CallbackInfo ci) {
        if (player != mc.player) return;

        if (RotationManager.isActive()) {
            Float yaw = RotationManager.getPendingYaw();
            Float pitch = RotationManager.getPendingPitch();
            if (yaw != null) state.bodyRot = yaw;
            if (pitch != null) state.xRot = pitch;
            state.yRot = 0f;
            state.flyingYRot = 0;
        }

        // Fake-fly keeps us in the server's fall-flying state while we actually wear a chestplate, so the
        // model leans into a gliding/swimming crawl even though getPose() reports STANDING. When a fly
        // module is flying us without an elytra on, stand the model straight up. (During fake-fly's brief
        // mod-4 elytra window the check lapses, but that never spans a rendered frame.)
        if (FlightManager.isFlying() && !player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA)) {
            state.pose = Pose.STANDING;
            state.isFallFlying = false;
            state.isVisuallySwimming = false;
            state.swimAmount = 0f;
            state.flyingYRot = 0f;
            state.fallFlyingTimeInTicks = 0f;
            state.shouldApplyFlyingYRot = false;
        }
    }

    @Inject(
        method = "submitNameDisplay(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
        at = @At("HEAD"),
        cancellable = true
    )
    private void cancelDefaultNametag(AvatarRenderState state, PoseStack matrixStack, SubmitNodeCollector queue, CameraRenderState cameraRenderState, CallbackInfo ci) {
        MoreTags module = Modules.get().get(MoreTags.class);
        if (module != null && module.isActive() && module.playerTags.get()) {
            ci.cancel();
        }
    }
}
