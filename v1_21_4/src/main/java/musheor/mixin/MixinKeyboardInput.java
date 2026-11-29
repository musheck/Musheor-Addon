// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.mixin;

import musheor.utils.manager.RotationManager;
import net.minecraft.client.input.Input;
import net.minecraft.client.input.KeyboardInput;
import net.minecraft.util.PlayerInput;
import net.minecraft.util.math.Vec2f;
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
 * Note this runs BEFORE any speed modifier. KeyboardInput.tick() only reads keys into raw +/-1 components;
 * ClientPlayerEntity.tickMovement() applies the item-use 0.2 and the SNEAKING_SPEED 0.3 factors afterwards.
 * So we write the same raw +/-1 vanilla would — sneak-slowed walking stays slow because the multiplier
 * lands downstream of what we write, and a diagonal's √2 is normalized by movementInputToVelocity.
 *
 * PER-VERSION COPY — see also v1_21_5 / v1_21_8 / v1_21_11. Input's movement field layout differs across
 * the versions we build: 1.21.4 (this one) keeps movementSideways/movementForward floats, 1.21.5+ keeps a
 * single movementVector Vec2f. This file used to live in common and pick whichever field existed by
 * reflecting on the Yarn name, which works in dev but silently no-ops in every shipped jar: Minecraft is
 * intermediary-mapped there, so the field is field_3905 rather than "movementForward", and loom never
 * remaps string literals. Writing the field directly means loom remaps the reference, and a future layout
 * change becomes a compile error instead of dead code.
 *
 * Extends Input because playerInput and the movement fields are declared there, not on KeyboardInput —
 * {@code @Shadow} cannot resolve inherited fields against the target.
 */
@Mixin(KeyboardInput.class)
public abstract class MixinKeyboardInput extends Input {

    @Inject(method = "tick", at = @At("TAIL"))
    private void musheor$rewriteInput(CallbackInfo ci) {
        Vec2f rewritten = RotationManager.rewriteInput(getMovementInput());
        if (rewritten == null) return;

        // Raw +/-1 per axis, exactly as vanilla's own key read produces on this version: a diagonal is
        // (±1, ±1) with magnitude √2 and movementInputToVelocity normalizes it. Writing a pre-normalized
        // 0.707 here instead would be a quieter input than any key press can produce, and Grim simulates
        // what the keys CAN produce.
        movementSideways = rewritten.x;
        movementForward = rewritten.y;
        playerInput = new PlayerInput(
            rewritten.y > 0f, rewritten.y < 0f,
            rewritten.x > 0f, rewritten.x < 0f,
            playerInput.jump(), playerInput.sneak(), playerInput.sprint());
    }
}
