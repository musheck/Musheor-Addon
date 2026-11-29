// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.mixin;

import meteordevelopment.meteorclient.systems.modules.Modules;
import musheor.modules.features.MoreTags;
import musheor.utils.manager.FlightManager;
import musheor.utils.manager.RotationManager;
import net.minecraft.client.render.command.OrderedRenderCommandQueue;
import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import net.minecraft.client.render.state.CameraRenderState;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.EntityPose;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.PlayerLikeEntity;
import net.minecraft.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import static musheor.utils.Handlers.mc;

/**
 * PER-VERSION COPY of the common mixin of the same name — see common/src/main/java/musheor/mixin.
 * Both target methods changed shape in 1.21.11 and the common descriptors no longer resolve here:
 *   - updateRenderState took AbstractClientPlayerEntity, now takes PlayerLikeEntity (the renderer became
 *     generic over {@code AvatarlikeEntity extends PlayerLikeEntity & ClientPlayerLikeEntity}).
 *   - renderLabelIfPresent dropped its Text and VertexConsumerProvider/int parameters for the new
 *     OrderedRenderCommandQueue + CameraRenderState pair; the label text now comes off the render state.
 * With defaultRequire=1 a stale descriptor is a hard startup failure, not a silent no-op, so this file
 * must be kept in step with the common copy whenever either changes.
 */
@Mixin(PlayerEntityRenderer.class)
public class MixinPlayerEntityRenderer {

    // Snap the local player MODEL to the flight direction (body + head), and drop the elytra dive-roll
    // animation, so it reads as a sharp turn onto the axis. The camera renders from the real yaw, so the
    // screen is unaffected — only the model moves.
    @Inject(
        method = "updateRenderState(Lnet/minecraft/entity/PlayerLikeEntity;Lnet/minecraft/client/render/entity/state/PlayerEntityRenderState;F)V",
        at = @At("TAIL")
    )
    private void applyServerRotation(PlayerLikeEntity player, PlayerEntityRenderState state, float tickDelta, CallbackInfo ci) {
        if (player != mc.player) return;

        if (RotationManager.isActive()) {
            Float yaw = RotationManager.getPendingYaw();
            Float pitch = RotationManager.getPendingPitch();
            if (yaw != null) state.bodyYaw = yaw;
            if (pitch != null) state.pitch = pitch;
            // Set directly rather than through RotationManager.setModelHeadYaw(): that helper reflects on the
            // Yarn field name, which resolves in dev but not in a remapped jar. The field is stable on 1.21.11.
            state.relativeHeadYaw = 0f;
            state.flyingRotation = 0;
        }

        // Fake-fly keeps us in the server's fall-flying state while we actually wear a chestplate, so the
        // model leans into a gliding/swimming crawl even though getPose() reports STANDING. When a fly
        // module is flying us without an elytra on, stand the model straight up. (During fake-fly's brief
        // mod-4 elytra window the check lapses, but that never spans a rendered frame.)
        if (FlightManager.isFlying() && !player.getEquippedStack(EquipmentSlot.CHEST).isOf(Items.ELYTRA)) {
            state.pose = EntityPose.STANDING;
            state.isGliding = false;
            state.isSwimming = false;
            state.leaningPitch = 0f;
            state.flyingRotation = 0f;
            state.glidingTicks = 0f;
            state.applyFlyingRotation = false;
        }
    }

    @Inject(
        method = "renderLabelIfPresent(Lnet/minecraft/client/render/entity/state/PlayerEntityRenderState;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;Lnet/minecraft/client/render/state/CameraRenderState;)V",
        at = @At("HEAD"),
        cancellable = true
    )
    private void cancelDefaultNametag(PlayerEntityRenderState state, MatrixStack matrixStack, OrderedRenderCommandQueue queue, CameraRenderState cameraRenderState, CallbackInfo ci) {
        MoreTags module = Modules.get().get(MoreTags.class);
        if (module != null && module.isActive() && module.playerTags.get()) {
            ci.cancel();
        }
    }
}
