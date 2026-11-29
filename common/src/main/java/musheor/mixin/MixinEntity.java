// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.mixin;

import meteordevelopment.meteorclient.systems.modules.Modules;
import musheor.modules.automation.KekBounce;
import musheor.utils.manager.FlightManager;
import musheor.utils.manager.RotationManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityPose;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.item.Items;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.UUID;

import static musheor.utils.Handlers.mc;

@Mixin(Entity.class)
public class MixinEntity {
    @Shadow
    protected UUID uuid;

    // Redirect the look vector that elytra gliding physics read, so the player glides in the flight
    // direction while their actual (camera) rotation is untouched. Only the local player, only while a
    // module has published a server rotation.
    @Inject(at = @At("RETURN"), method = "getRotationVector()Lnet/minecraft/util/math/Vec3d;", cancellable = true)
    private void getRotationVector(CallbackInfoReturnable<Vec3d> cir) {
        if (mc.player == null || this.uuid != mc.player.getUuid() || !RotationManager.isActive()) return;
        float yaw = RotationManager.yawOr(mc.player.getYaw());
        float pitch = RotationManager.pitchOr(mc.player.getPitch());
        float f = pitch * ((float) Math.PI / 180);
        float g = -yaw * ((float) Math.PI / 180);
        float cosG = MathHelper.cos(g), sinG = MathHelper.sin(g);
        float cosF = MathHelper.cos(f), sinF = MathHelper.sin(f);
        cir.setReturnValue(new Vec3d(sinG * cosF, -sinF, cosG * cosF));
    }

    // Ground movement direction. LivingEntity.applyMovementInput -> Entity.updateVelocity passes the REAL
    // yaw to movementInputToVelocity, and nothing above overrides getYaw(). So collapsing the keys onto
    // "forward" (MixinKeyboardInput) without touching this makes the client walk camera-forward no matter
    // which key is held, while the outgoing packet claims the player faces the published yaw — pressing A
    // walks you forward instead of left, and Grim sees a displacement 90 degrees off what it simulates.
    // Redirecting the single getYaw() call in updateVelocity turns the client's physics with the server
    // yaw, so the key direction, the model, and the packet all describe the same motion.
    //
    // Gated on isInputManaged() rather than isActive(): this is the counterpart of the input rewrite, so it
    // applies exactly when MixinKeyboardInput restated the keys in the published yaw's frame — the two only
    // mean what they say together. Gliding is unaffected — travelGliding goes through calcGlidingVelocity
    // -> getRotationVector(), which is redirected above, not through updateVelocity.
    @Redirect(method = "updateVelocity", at = @At(value = "INVOKE", target = "Lnet/minecraft/entity/Entity;getYaw()F"))
    private float musheor$travelYaw(Entity self) {
        float yaw = self.getYaw();
        if (mc.player == null || this.uuid != mc.player.getUuid() || !RotationManager.isInputManaged()) return yaw;
        return RotationManager.yawOr(yaw);
    }

    // FIX: previously these were @Unique field initializers (KekFly fly = Modules.get().get(KekFly.class)).
    // That ran in Entity's constructor, which on the player fires BEFORE musheor's modules are
    // registered with Meteor's Modules registry in the obfuscated-build init order — so the field
    // stayed null forever for that entity. Look them up lazily in each handler instead.

    @Inject(at = @At("HEAD"), method = "getPose()Lnet/minecraft/entity/EntityPose;", cancellable = true)
    private void getPose(CallbackInfoReturnable<EntityPose> cir) {
        KekBounce bounce = Modules.get().get(KekBounce.class);

        if (mc.player == null || this.uuid != mc.player.getUuid()) return;

        // Both fly modules report through FlightManager rather than being queried directly.
        if (FlightManager.isFlying()) {
            // Drive the stance off what is actually on the chest rather than the fake-fly setting: fake-fly
            // wears a chestplate (and only swaps an elytra on for a tick at a time), and a gliding pose while
            // wearing a chestplate desyncs from what the server will accept. Elytra on -> glide, else stand.
            boolean wearingElytra = mc.player.getEquippedStack(EquipmentSlot.CHEST).isOf(Items.ELYTRA);
            cir.setReturnValue(wearingElytra ? EntityPose.GLIDING : EntityPose.STANDING);
        } else if (bounce != null && bounce.bounceCheck()) {
            cir.setReturnValue(EntityPose.GLIDING);
        }
    }
}
