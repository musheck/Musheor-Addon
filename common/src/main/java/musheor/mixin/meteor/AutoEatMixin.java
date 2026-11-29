// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.mixin.meteor;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.systems.modules.Category;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.player.AutoEat;
import meteordevelopment.meteorclient.systems.modules.player.AutoGap;
import meteordevelopment.meteorclient.utils.Utils;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import static musheor.utils.PlayerUtils.setPressed;
import static musheor.utils.system.MusheorSystem.Manager;

@Mixin(value = AutoEat.class, remap = false)
public abstract class AutoEatMixin extends Module {

    @Shadow public boolean eating;
    @Shadow private int slot;

    // Swap-then-wait delay before actually pressing use
    @Unique private boolean waitingToEat = false;
    @Unique private int swapDelay = 0;

    // Stuck detection
    @Unique private int stuckTicks = 0;
    @Unique private float lastHealth = -1f;
    @Unique private int lastFood = -1;

    // Reset cycle state
    @Unique private boolean resetting = false;
    @Unique private int resetStep = 0;
    @Unique private int savedFoodSlot = -1;

    /** Vanilla's own item-use throttle — MinecraftClient.doItemUse() sets itemUseCooldown to 4. */
    @Unique private static final int USE_COOLDOWN = 4;
    @Unique private int screenUseCooldown = 0;

    public AutoEatMixin(Category category, String name, String description) {
        super(category, name, description);
    }

    /**
     * Intercept the start of eating: record the food slot, arm the 5-tick delay,
     * and clear any leftover state from a previous cycle.
     * eat() is called right after this inside startEating() — our onEat injection
     * will cancel it until the delay expires.
     */
    @Inject(method = "startEating", at = @At("HEAD"))
    private void onStartEating(CallbackInfo ci) {
        savedFoodSlot = slot;
        waitingToEat = true;
        swapDelay = Manager.swapDelay.get();
        stuckTicks = 0;
        lastHealth = -1f;
        lastFood = -1;
        resetting = false;
        resetStep = 0;
        screenUseCooldown = 0;
    }

    /**
     * Block the actual eating (setPressed + rightClick) while we are still in the
     * delay phase or executing a reset.  We force eating = true so AutoEat's own
     * onTick sees us as "already eating" and does not re-trigger startEating().
     */
    @Inject(method = "eat", at = @At("HEAD"), cancellable = true)
    private void onEat(CallbackInfo ci) {
        if (waitingToEat || resetting) {
            eating = true;
            ci.cancel();
            return;
        }

        if (mc.currentScreen != null) {
            eating = true;
            musheor$eatThroughScreen();
            ci.cancel();
        }
    }

    /**
     * AutoEat's own eat() can never finish a meal while a screen is open.
     *
     * MinecraftClient.tick() skips handleInputEvents() outright when currentScreen (or an overlay) is
     * non-null, and that method is the only place vanilla reads useKey's pressed state, applies the
     * itemUseCooldown throttle, and calls stopUsingItem. So with a screen up, setPressed(true) is inert,
     * and the only thing eat() still does is reach doItemUse() directly via Utils.rightClick() —
     * unthrottled, on every tick the client reports not-using. doItemUse() itself has no screen guard,
     * so each of those calls really does fire a fresh PlayerInteractItemC2SPacket, restarting the
     * consumption server-side. The eat animation plays forever and the food is never consumed; closing
     * the screen "fixes" it only because handleInputEvents resumes and its guards stop the hammering.
     *
     * So we re-apply the throttle vanilla would have applied, and otherwise leave an in-flight use alone.
     */
    @Unique
    private void musheor$eatThroughScreen() {
        InvUtils.swap(slot, false);

        if (mc.player.isUsingItem()) {
            // A consumption is in flight. Re-issuing the interact here is exactly what breaks it.
            screenUseCooldown = 0;
            return;
        }

        if (screenUseCooldown > 0) {
            screenUseCooldown--;
            return;
        }

        Utils.rightClick();
        screenUseCooldown = USE_COOLDOWN;
    }

    /**
     * Drives the delay countdown and the stuck-detection / reset logic.
     * Fires before AutoEat's own LOW-priority onTick, so state is consistent
     * by the time the original handler runs.
     */
    @Unique
    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || !eating) return;
        if (Modules.get().get(AutoGap.class).isEating()) return;

        // ── Reset cycle ──────────────────────────────────────────────────────────
        if (resetting) {
            setPressed(mc.options.useKey, false);
            resetStep++;
            if (resetStep == 1) {
                mc.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(mc.player.getInventory().selectedSlot));
            } else if (resetStep > 5) {
                // Swap back to the food slot and start the 5-tick wait again.
                resetting = false;
                resetStep = 0;
                waitingToEat = true;
                swapDelay = Manager.swapDelay.get();
                stuckTicks = 0;
                lastHealth = -1f;
                lastFood = -1;
                screenUseCooldown = 0;
            }
            return;
        }

        // ── Swap-delay countdown ─────────────────────────────────────────────────
        if (waitingToEat) {
            if (--swapDelay <= 0) waitingToEat = false;
            // Once waitingToEat becomes false, AutoEat's onTick will call eat()
            // on the very next tick and eating will actually begin.
            return;
        }

        // ── Stuck detection ──────────────────────────────────────────────────────
        float health = mc.player.getHealth();
        int food = mc.player.getHungerManager().getFoodLevel();

        if (lastHealth < 0) {
            // First tick after eating started — establish baseline.
            lastHealth = health;
            lastFood = food;
            return;
        }

        if (health > lastHealth || food > lastFood) {
            // Recovery detected; reset the counter and update baseline.
            stuckTicks = 0;
            lastHealth = health;
            lastFood = food;
        } else if (++stuckTicks >= 80) {
            // 5 seconds without any health or saturation gain — trigger a reset.
            savedFoodSlot = slot;
            resetting = true;
            resetStep = 0;
        }
    }
}
