// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.mixin;

import musheor.utils.manager.RotationManager;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerRotationPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import static musheor.utils.Handlers.mc;

/**
 * Keeps the camera where the player pointed it when the SERVER hands us a rotation.
 *
 * Two packets do that: a teleport (and a setback is just a teleport) carries a rotation the handler applies
 * before confirming, and PlayerRotationS2CPacket sets one outright. The rotation they carry is whatever the
 * server believes we face — which, while a module publishes a server rotation (see {@link RotationManager}),
 * is the PUBLISHED one, not the camera's. So every setback yanked the view onto the flight/lock direction,
 * and the further you had looked away from it the further it snapped. That is what breaks "free look" the
 * moment anything sets you back, and it is why a lock that tracks the head barely shows it (the snap is a
 * couple of degrees) while a frozen lock is unusable (the snap is however far you had turned).
 *
 * The handshake itself is untouched: position is applied normally, and the teleport confirmation plus the
 * Full packet the handler sends still carry the server's rotation, so nothing about what we tell the server
 * changes. We only put the camera back afterwards — the server already has the published rotation, and the
 * publisher keeps re-asserting it (see MixinClientPlayerEntity's resync).
 *
 * A relative-rotation teleport loses its delta here, and a server-driven rotation is ignored outright. Both
 * are deliberate and both are scoped to "a module is currently overriding our rotation": for as long as that
 * is true the module owns what the server sees, and the camera belongs to the player.
 */
@Mixin(ClientPacketListener.class)
public class MixinClientPlayNetworkHandler {
    @Unique private boolean musheor$keepLook;
    @Unique private float musheor$yaw, musheor$pitch;

    @Unique
    private void musheor$capture() {
        musheor$keepLook = mc.player != null && RotationManager.isActive();
        if (!musheor$keepLook) return;
        musheor$yaw = mc.player.getYRot();
        musheor$pitch = mc.player.getXRot();
    }

    @Unique
    private void musheor$restore() {
        if (!musheor$keepLook) return;
        musheor$keepLook = false;
        if (mc.player == null) return;
        mc.player.setYRot(musheor$yaw);
        mc.player.setXRot(musheor$pitch);
    }

    @Inject(method = "handleMovePlayer", at = @At("HEAD"))
    private void musheor$captureOnTeleport(ClientboundPlayerPositionPacket packet, CallbackInfo ci) {
        musheor$capture();
    }

    @Inject(method = "handleMovePlayer", at = @At("RETURN"))
    private void musheor$restoreOnTeleport(ClientboundPlayerPositionPacket packet, CallbackInfo ci) {
        musheor$restore();
    }

    @Inject(method = "handleRotatePlayer", at = @At("HEAD"))
    private void musheor$captureOnRotation(ClientboundPlayerRotationPacket packet, CallbackInfo ci) {
        musheor$capture();
    }

    @Inject(method = "handleRotatePlayer", at = @At("RETURN"))
    private void musheor$restoreOnRotation(ClientboundPlayerRotationPacket packet, CallbackInfo ci) {
        musheor$restore();
    }
}
