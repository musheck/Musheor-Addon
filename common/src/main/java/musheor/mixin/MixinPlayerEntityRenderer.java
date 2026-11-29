// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.mixin;

import meteordevelopment.meteorclient.systems.modules.Modules;
import musheor.modules.automation.KekBounce;
import musheor.modules.features.MoreTags;
import musheor.utils.manager.FlightManager;
import musheor.utils.manager.RotationManager;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.EntityPose;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.item.Items;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import static musheor.utils.Handlers.mc;

@Mixin(PlayerEntityRenderer.class)
public class MixinPlayerEntityRenderer {

    // Snap the local player MODEL to the flight direction (body + head), and drop the elytra dive-roll
    // animation, so it reads as a sharp turn onto the axis. The camera renders from the real yaw, so the
    // screen is unaffected — only the model moves.
    @Inject(
        method = "updateRenderState(Lnet/minecraft/client/network/AbstractClientPlayerEntity;Lnet/minecraft/client/render/entity/state/PlayerEntityRenderState;F)V",
        at = @At("TAIL")
    )
    private void applyServerRotation(AbstractClientPlayerEntity player, PlayerEntityRenderState state, float tickDelta, CallbackInfo ci) {
        KekBounce bounce = Modules.get().get(KekBounce.class);
        if (player != mc.player) return;

        if (RotationManager.isActive()) {
            Float yaw = RotationManager.getPendingYaw();
            Float pitch = RotationManager.getPendingPitch();
            if (yaw != null) state.bodyYaw = yaw;
            if (pitch != null) state.pitch = pitch;
            RotationManager.setModelHeadYaw(state, 0f); // field renamed across versions; set via helper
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
        method = "renderLabelIfPresent(Lnet/minecraft/client/render/entity/state/PlayerEntityRenderState;Lnet/minecraft/text/Text;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;I)V",
        at = @At("HEAD"),
        cancellable = true
    )
    private void cancelDefaultNametag(PlayerEntityRenderState playerEntityRenderState, Text text, MatrixStack matrixStack, VertexConsumerProvider vertexConsumerProvider, int i, CallbackInfo ci) {
        MoreTags module = Modules.get().get(MoreTags.class);
        if (module != null && module.isActive() && module.playerTags.get()) {
            ci.cancel();
        }
    }
}
