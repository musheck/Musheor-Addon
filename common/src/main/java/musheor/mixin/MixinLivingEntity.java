// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.mixin;

import meteordevelopment.meteorclient.systems.modules.Modules;
import musheor.modules.automation.KekBounce;
import musheor.modules.features.HorseFly;
import musheor.modules.features.NoMoreJumpDelay;
import musheor.utils.manager.FlightManager;
import musheor.utils.manager.RotationManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.brain.Brain;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import static musheor.utils.Handlers.mc;

@Mixin(LivingEntity.class)
public abstract class MixinLivingEntity extends Entity {
    @Shadow
    private int jumpingCooldown;

    public MixinLivingEntity(EntityType<?> type, World world) {
        super(type, world);
    }

    @Shadow
    public abstract Brain<?> getBrain();

    // Drive movement physics (elytra gliding reads getPitch()/getYaw() directly, not just the rotation
    // vector) with the server rotation, then restore before anything renders. Scoped to travel() so it
    // never touches the head/render fields that tickMovement would.
    //
    // ONLY the local player. This mixin targets LivingEntity, so without the check the spoof ran for every
    // mob and remote player in the world — and travel() opens with `if (!isLogicalSideForUpdatingMovement())
    // return;`, which is false for all of them on the client. They took the HEAD spoof and returned before
    // the restore ever ran, so their yaw and pitch stayed pinned to OUR published rotation for as long as a
    // module published one: every entity around you snapped to face the locked direction.
    @Unique private boolean musheor$travelSpoof;
    @Unique private float musheor$travelYaw, musheor$travelPitch;

    @Unique
    private boolean musheor$isLocalPlayer() {
        return mc.player != null && (Object) this == mc.player;
    }

    // HorseFly: replaces the ridden horse's travel() outright. Declared before travelHead so it runs first;
    // the horse is never the local player, so cancelling here can't strand a rotation spoof.
    @Inject(method = "travel", at = @At("HEAD"), cancellable = true)
    private void musheor$horseFlyTravel(Vec3d movementInput, CallbackInfo ci) {
        HorseFly horseFly = Modules.get() == null ? null : Modules.get().get(HorseFly.class);
        if (horseFly != null && horseFly.travel((LivingEntity) (Object) this)) ci.cancel();
    }

    @Inject(method = "travel", at = @At("HEAD"))
    private void musheor$travelHead(Vec3d movementInput, CallbackInfo ci) {
        musheor$travelSpoof = false;
        if (!musheor$isLocalPlayer() || !RotationManager.isActive()) return;
        musheor$travelYaw = getYaw();
        musheor$travelPitch = getPitch();
        setYaw(RotationManager.yawOr(musheor$travelYaw));
        setPitch(RotationManager.pitchOr(musheor$travelPitch));
        musheor$travelSpoof = true;
    }

    // RETURN, not TAIL: TAIL is the single last return, so any early exit added to travel() (there is
    // already one at the top) would skip the restore and leak the flight rotation onto the real player
    // rotation the camera renders from. RETURN covers every exit.
    @Inject(method = "travel", at = @At("RETURN"))
    private void musheor$travelTail(Vec3d movementInput, CallbackInfo ci) {
        if (musheor$travelSpoof) {
            setYaw(musheor$travelYaw);
            setPitch(musheor$travelPitch);
            musheor$travelSpoof = false;
        }
    }

    // jump() applies the sprint-jump horizontal boost (+0.2 in getYaw()'s direction), and it runs in
    // tickMovement BEFORE travel(), so our travel() wrap doesn't cover it. Left alone, that boost goes in
    // the camera yaw while the move packet reports serverYaw — the server predicts the boost in serverYaw,
    // gets it elsewhere, and sets us back. Only shows on jump. Spoof yaw here too so the boost matches.
    @Unique private boolean musheor$jumpSpoof;
    @Unique private float musheor$jumpYaw, musheor$jumpPitch;

    @Inject(method = "jump", at = @At("HEAD"))
    private void musheor$jumpHead(CallbackInfo ci) {
        musheor$jumpSpoof = false;
        if (!musheor$isLocalPlayer() || !RotationManager.isActive()) return;
        musheor$jumpYaw = getYaw();
        musheor$jumpPitch = getPitch();
        setYaw(RotationManager.yawOr(musheor$jumpYaw));
        setPitch(RotationManager.pitchOr(musheor$jumpPitch));
        musheor$jumpSpoof = true;
    }

    @Inject(method = "jump", at = @At("RETURN"))
    private void musheor$jumpTail(CallbackInfo ci) {
        if (musheor$jumpSpoof) {
            setYaw(musheor$jumpYaw);
            setPitch(musheor$jumpPitch);
            musheor$jumpSpoof = false;
        }
    }

    // FIX: previously these were @Unique field initializers — they ran in Entity's constructor before
    // musheor's modules were registered with Meteor's Modules registry under obfuscation, leaving the
    // fields null forever. Look them up lazily in each handler instead.

    @Inject(at = @At("HEAD"), method = "tickMovement()V")
    private void tickMovement(CallbackInfo ci)
    {
        NoMoreJumpDelay njd = Modules.get().get(NoMoreJumpDelay.class);
        KekBounce bounce = Modules.get().get(KekBounce.class);

        // Both fly modules report through FlightManager rather than being queried directly.
        if (mc.player != null && mc.player.getBrain().equals(this.getBrain()) &&
            ((njd != null && njd.isActive()) || FlightManager.isActive()
                || (bounce != null && bounce.bounceCheck())))
        {
            this.jumpingCooldown = 0;
        }
    }
}
