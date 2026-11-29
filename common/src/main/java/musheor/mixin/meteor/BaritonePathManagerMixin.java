// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.mixin.meteor;

import baritone.api.BaritoneAPI;
import meteordevelopment.meteorclient.pathing.BaritonePathManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.lang.reflect.Field;

/**
 * Fixes BaritonePathManager crashing on launch when deobfuscated Baritone is used.
 * The constructor tries to obtain a VarHandle to the private field
 * LookBehavior.serverRotation via MethodHandles.Lookup.unreflectVarHandle, which
 * throws IllegalAccessException because the caller module lacks the required access.
 *
 * Fix: redirect unreflectVarHandle to a no-op so the constructor completes, then
 * overwrite the two methods that consumed serverRotation to use the public API.
 */
@Mixin(value = BaritonePathManager.class, remap = false)
public class BaritonePathManagerMixin {

    @Redirect(
        method = "<init>",
        require = 0,
        at = @At(value = "INVOKE",
            target = "Ljava/lang/invoke/MethodHandles$Lookup;unreflectVarHandle(Ljava/lang/reflect/Field;)Ljava/lang/invoke/VarHandle;")
    )
    private VarHandle redirectUnreflectVarHandle(MethodHandles.Lookup lookup, Field field) {
        return null;
    }

    /**
     * @author musheck
     * @reason BaritoneAPI Snapshot fix
     */
    @Overwrite
    public float getTargetYaw() {
        return BaritoneAPI.getProvider().getPrimaryBaritone().getPlayerContext().playerRotations().getYaw();
    }

    /**
     * @author musheck
     * @reason BaritoneAPI Snapshot fix
     */
    @Overwrite
    public float getTargetPitch() {
        return BaritoneAPI.getProvider().getPrimaryBaritone().getPlayerContext().playerRotations().getPitch();
    }
}
