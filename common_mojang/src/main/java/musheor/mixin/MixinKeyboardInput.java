// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.mixin;

import musheor.utils.manager.RotationManager;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec2;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Re-encodes the local player's freshly-computed movement input whenever a module publishes a server yaw
 * (see {@link RotationManager#rewriteInput}). Runs at the TAIL of tick(), after the real keys have been
 * read — so the physical keys stay readable by the module, and every consumer downstream (travel, the
 * sprint check, and the PlayerInputC2SPacket sent to the server) sees the rewritten press.
 *
 * Publishing a yaw redefines what "forward" means server-side, so the keys have to be restated in that
 * frame or the server predicts us moving somewhere we are not and sets us back. The manager decides WHAT
 * to press; this file only writes it into the fields, which differ per version.
 *
 * Note this runs BEFORE any speed modifier. KeyboardInput.tick() only reads keys into raw +/-1 components
 * (then normalizes the pair); ClientPlayerEntity.tickMovement() applies the item-use 0.2 and the
 * SNEAKING_SPEED 0.3 factors afterwards. So sneak-slowed walking stays slow because the multiplier lands
 * downstream of what we write.
 *
 * PER-VERSION COPY — see also the other v1_21_* modules. Input's movement field layout differs across the
 * versions we build: 1.21.4 keeps movementSideways/movementForward floats, 1.21.5+ (this one) keeps a
 * single movementVector Vec2f. This file used to live in common and pick whichever field existed by
 * reflecting on the Yarn name, which works in dev but silently no-ops in every shipped jar: Minecraft is
 * intermediary-mapped there, so the field is field_3905 rather than "movementForward", and loom never
 * remaps string literals. Writing the field directly means loom remaps the reference, and a future layout
 * change becomes a compile error instead of dead code.
 *
 * Extends Input because playerInput and movementVector are declared there, not on KeyboardInput —
 * {@code @Shadow} cannot resolve inherited fields against the target.
 */
@Mixin(KeyboardInput.class)
public abstract class MixinKeyboardInput extends ClientInput {

    @Inject(method = "tick", at = @At("TAIL"))
    private void musheor$rewriteInput(CallbackInfo ci) {
        Vec2 rewritten = RotationManager.rewriteInput(getMoveVector());
        if (rewritten == null) return;

        // KeyboardInput.tick() normalizes this vector on this version, so a diagonal arrives as 0.707s and
        // the value we replace it with has to be normalized the same way — writing the raw (±1, ±1) the
        // manager hands back would be a √2 impulse no key press can produce, and Grim rubberbands it.
        float length = (float) Math.sqrt(rewritten.x * rewritten.x + rewritten.y * rewritten.y);
        moveVector = length > 1f ? new Vec2(rewritten.x / length, rewritten.y / length) : rewritten;
        keyPresses = new Input(
            rewritten.y > 0f, rewritten.y < 0f,
            rewritten.x > 0f, rewritten.x < 0f,
            keyPresses.jump(), keyPresses.shift(), keyPresses.sprint());
    }
}
