// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.modules.automation;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.player.ChestSwap;
import meteordevelopment.meteorclient.utils.misc.Keybind;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.orbit.EventHandler;
import musheor.musheor;
import musheor.utils.manager.FlightManager;
import musheor.utils.system.MusheorSystem;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import static musheor.utils.manager.InventoryManager.*;

public class ElytraTweakz extends Module {

    private final Setting<Boolean> autoEquipOnDoubleJump = settings.getDefaultGroup().add(new BoolSetting.Builder()
        .name("double-jump-equip-elytra")
        .description("Equip your elytra and start gliding when double-tapping spacebar while airborne")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> autoEquipOnLand = settings.getDefaultGroup().add(new BoolSetting.Builder()
        .name("land-equip-chestplate")
        .description("Automatically equip your chestplate when landing after gliding")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> autoSwapBroken = settings.getDefaultGroup().add(new BoolSetting.Builder()
        .name("auto-swap-broken")
        .description("Automatically swap with a new elytra when your current one is broken / damaged")
        .defaultValue(true)
        .build()
    );

    public final Setting<Integer> durabilityThreshold = settings.getDefaultGroup().add(new IntSetting.Builder()
        .name("durability-threshold")
        .defaultValue(10)
        .sliderRange(1, 100)
        .visible(autoSwapBroken::get)
        .build()
    );

    private final Setting<Keybind> fireRocketKeybind = settings.getDefaultGroup().add(new KeybindSetting.Builder()
        .name("fire-rocket-keybind")
        .description("Fires a rocket when pressed/held. Does nothing if there is already an active rocket")
        .defaultValue(Keybind.none())
        .build()
    );

    public static ElytraTweakz elytraTweakz;

    public ElytraTweakz() {
        super(musheor.MAIN, "elytra-tweakz", "Useful elytra enhancements and tweaks");
        elytraTweakz = this;
    }

    private boolean prevJumpPressed;
    private boolean prevOnGround;
    private boolean prevGliding;
    private long lastJumpPressTime;
    private int pendingGlideTicks;
    private int pendingRocketTicks;

    @Override
    public void onActivate() {
        prevJumpPressed = false;
        prevOnGround = false;
        prevGliding = false;
        lastJumpPressTime = 0;
        pendingGlideTicks = 0;
        pendingRocketTicks = 0;
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.level == null) return;

        boolean onGround = mc.player.onGround();
        boolean gliding = mc.player.isFallFlying();
        boolean jumpPressed = mc.options.keyJump.isDown();
        boolean jumpJustPressed = jumpPressed && !prevJumpPressed;

        // Auto swap broken elytra — this runs regardless of the fly modules: swapping a worn-out elytra
        // for a fresh one is useful (and safe) even while KekFly / KekBounce / CreativeFly are steering.
        if (autoSwapBroken.get()) {
            ItemStack chest = mc.player.getItemBySlot(EquipmentSlot.CHEST);
            if (chest.is(Items.ELYTRA)) {
                int dura = chest.getMaxDamage() - chest.getDamageValue();
                if (dura <= durabilityThreshold.get()) {
                    for (int i = 0; i < mc.player.getInventory().items.size(); i++) {
                        ItemStack stack = mc.player.getInventory().getItem(i);
                        if (stack.is(Items.ELYTRA) && stack.getMaxDamage() - stack.getDamageValue() > durabilityThreshold.get()) {
                            InvUtils.move().from(i).toArmor(2);
                            break;
                        }
                    }
                }
            }
        }

        // Below is takeoff / landing / rocket steering. A dedicated fly module owns that while it's active,
        // so we yield to it. FlightManager.isActive() covers both KekFly and CreativeFly (both report
        // through it), so we don't have to query either directly; KekBounce is checked separately.
        if (FlightManager.isActive() || Modules.get().get(KekBounce.class).isActive()) {
            prevJumpPressed = jumpPressed;
            prevOnGround = onGround;
            prevGliding = gliding;
            return;
        }
        FlightManager.tick();

        // Auto equip elytra + start gliding on double-tap spacebar
        if (autoEquipOnDoubleJump.get()) {
            if (jumpJustPressed) {
                long now = System.currentTimeMillis();
                if (!onGround && now - lastJumpPressTime < 300) {
                    if (mc.player.isCreative() || mc.player.getAbilities().flying) return;
                    ItemStack chest = mc.player.getItemBySlot(EquipmentSlot.CHEST);
                    if (!chest.is(Items.ELYTRA)) {
                        // Only swap if a non-broken elytra exists in inventory
                        boolean hasElytra = mc.player.getInventory().items.stream()
                            .anyMatch(s -> s.is(Items.ELYTRA) && s.getMaxDamage() - s.getDamageValue() > durabilityThreshold.get());
                        if (hasElytra) {
                            chestSwap();
                            pendingGlideTicks = 1;
                            return;
                        }
                    } else if (chest.getMaxDamage() - chest.getDamageValue() > durabilityThreshold.get()) {
                        FlightManager.glide();
                    }
                }
                lastJumpPressTime = now;
            }

            if (pendingGlideTicks > 0) {
                pendingGlideTicks--;
                FlightManager.glide();
            }
        }

        // Auto re-equip chestplate when landing after a glide
        if (autoEquipOnLand.get() && !prevOnGround && onGround && prevGliding) {
            if (mc.player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA)) {
                Modules.get().get(ChestSwap.class).swap();
            }
        }

        // Rocket keybind - Only fire when gliding + wearing an elytra
        if (mc.player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA)
            && mc.player.isFallFlying()) {
            if (pendingRocketTicks > 0) pendingRocketTicks--;
            if (fireRocketKeybind.get().isPressed() && pendingRocketTicks == 0) {
                FlightManager.tryRocket();
                pendingRocketTicks = MusheorSystem.Manager.rocketTimeout.get();
            }
        }

        prevJumpPressed = jumpPressed;
        prevOnGround = onGround;
        prevGliding = gliding;
    }
}
