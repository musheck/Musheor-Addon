// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.mixin;

import com.mojang.authlib.GameProfile;
import musheor.utils.manager.RotationManager;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Spoofs the outgoing movement packet with the server rotation (see {@link RotationManager}) and nothing
 * else. The real yaw/pitch are set only for the duration of sendMovementPackets() — which reads them to
 * build PlayerMoveC2SPacket and to update its own change-detection fields — then restored immediately, so
 * no render frame ever sees the flight rotation on the camera. Physics + model are redirected elsewhere.
 */
@Mixin(ClientPlayerEntity.class)
public abstract class MixinClientPlayerEntity extends AbstractClientPlayerEntity {
    public MixinClientPlayerEntity(ClientWorld world, GameProfile profile) {
        super(world, profile);
    }

    @Unique private boolean musheor$spoofed;
    @Unique private float musheor$yaw, musheor$pitch;
    @Unique private int musheor$sinceResync;

    /**
     * Ticks between forced re-sends of the published rotation. sendMovementPackets only puts a rotation on
     * the wire when the value CHANGED since the last one it sent, so a rotation that never changes is sent
     * exactly ONCE, on the tick the override starts.
     *
     * That is fine until something else moves the server's idea of where we face — an item-use packet
     * (PlayerInteractItemC2SPacket carries yaw/pitch and the server applies them, see FlightManager#fireRocket),
     * a plugin teleport, another client rotating us. Nothing ever corrects it: the client keeps predicting the
     * glide with the published rotation while the server simulates it with whatever it last heard, the two
     * position streams diverge, and we get set back — for as long as the override is held.
     *
     * A yaw that tracks the camera hides all of this, because the value changes constantly and is therefore
     * re-sent constantly. A frozen one (KekBounce's on-activate lock) does not, which is exactly why the lock
     * modes that follow the head look fine and the one that freezes does not.
     */
    @Unique private static final int RESYNC_TICKS = 20;

    /**
     * Nudge applied to the packet — and ONLY the packet — on a resync tick, so vanilla's own
     * "did the rotation change?" check fires and re-sends the published rotation through its normal packet
     * path. It lands two orders of magnitude below anything the server acts on, and physics are unaffected:
     * they read {@link RotationManager} directly, not this.
     */
    @Unique private static final float RESYNC_NUDGE = 0.001f;

    @Inject(method = "sendMovementPackets", at = @At("HEAD"))
    private void musheor$spoofPacketRotation(CallbackInfo ci) {
        musheor$spoofed = false;
        if (!RotationManager.isActive()) {
            musheor$sinceResync = 0;
            return;
        }

        musheor$yaw = getYaw();
        musheor$pitch = getPitch();

        float yaw = RotationManager.yawOr(musheor$yaw);
        float pitch = RotationManager.pitchOr(musheor$pitch);

        // Every RESYNC_TICKS, offset the packet just enough to differ from the last rotation sent. Vanilla
        // then sends this one, and the tick after sends the exact value (it differs from the nudged one) —
        // so the server is re-pinned to the published rotation twice a second whatever else moved it.
        if (++musheor$sinceResync >= RESYNC_TICKS) {
            musheor$sinceResync = 0;
            yaw += RESYNC_NUDGE;
        }

        setYaw(yaw);
        setPitch(pitch);
        musheor$spoofed = true;
    }

    // RETURN rather than TAIL so an early exit can never leave the flight rotation on the camera.
    @Inject(method = "sendMovementPackets", at = @At("RETURN"))
    private void musheor$restorePacketRotation(CallbackInfo ci) {
        if (musheor$spoofed) {
            setYaw(musheor$yaw);
            setPitch(musheor$pitch);
            musheor$spoofed = false;
        }
    }
}
