// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.modules.features;

import meteordevelopment.meteorclient.events.game.GameJoinedEvent;
import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;
import musheor.musheor;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.animal.equine.AbstractHorse;

/**
 * Port of crabs3/horsefly (https://github.com/crabs3/horsefly).
 *
 * Takes over the ridden horse's travel() and moves it directly: WASD horizontal, jump up, sprint down.
 * With nan-input on, ViaFabricPlus (target <= 1.21.1) sends NaN steering floats, which slip past Grim's
 * range check (every comparison with NaN is false) and poison its horse prediction. The Via side lives
 * in {@link musheor.mixin.ViaClientVehicleStorageMixin}; the travel hook in MixinLivingEntity.
 */
public class HorseFly extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    public final Setting<Double> speed = sgGeneral.add(new DoubleSetting.Builder()
        .name("speed")
        .description("Horizontal speed, blocks per tick.")
        .defaultValue(5)
        .range(0.1, 50)
        .sliderRange(0.1, 10)
        .build()
    );

    public final Setting<Double> verticalSpeed = sgGeneral.add(new DoubleSetting.Builder()
        .name("vertical-speed")
        .description("Up/down speed, blocks per tick. Jump goes up, sprint goes down.")
        .defaultValue(0.5)
        .range(0, 5)
        .sliderRange(0, 5)
        .build()
    );

    public final Setting<Double> glide = sgGeneral.add(new DoubleSetting.Builder()
        .name("glide")
        .description("How far you sink each tick when you aren't going up or down.")
        .defaultValue(0.15)
        .range(0, 0.5)
        .sliderRange(0, 0.5)
        .decimalPlaces(3)
        .build()
    );

    public final Setting<Boolean> nanInput = sgGeneral.add(new BoolSetting.Builder()
        .name("nan-input")
        .description("Sends NaN horse steering input through ViaFabricPlus (server version <= 1.21.1). Needed to bypass Grim.")
        .defaultValue(true)
        .onChanged(value -> resetNan())
        .build()
    );

    public final Setting<Integer> nanDelay = sgGeneral.add(new IntSetting.Builder()
        .name("nan-delay")
        .description("Ordinary input ticks between NaN inputs. 0 sends NaN every tick.")
        .defaultValue(0)
        .range(0, 20)
        .sliderRange(0, 20)
        .visible(nanInput::get)
        .onChanged(value -> resetNan())
        .build()
    );

    // Read from Via's netty thread, hence volatile.
    private static volatile boolean nanActive;
    private static int nanTicks;

    public HorseFly() {
        super(musheor.MAIN, "horse-fly", "Fly horses.");
    }

    @Override
    public void onActivate() {
        resetNan();
    }

    @Override
    public void onDeactivate() {
        resetNan();
    }

    public static boolean nanActive() {
        return nanActive;
    }

    private static void resetNan() {
        nanActive = false;
        nanTicks = 0;
    }

    @EventHandler
    private void onPreTick(TickEvent.Pre event) {
        Entity mount = mc.player == null ? null : mc.player.getVehicle();
        boolean eligible = nanInput.get() && controlsHorse(mount);
        nanActive = eligible && nanTicks == 0;
        nanTicks = eligible && nanTicks < nanDelay.get() ? nanTicks + 1 : 0;
    }

    @EventHandler
    private void onGameLeft(GameLeftEvent event) {
        resetNan();
    }

    @EventHandler
    private void onGameJoined(GameJoinedEvent event) {
        resetNan();
    }

    private boolean controlsHorse(Entity entity) {
        return isActive() && mc.player != null && mc.level != null
            && entity != mc.player && entity instanceof AbstractHorse
            && entity.getControllingPassenger() == mc.player;
    }

    /** Called from LivingEntity.travel HEAD; returns true when it moved the entity and travel should be cancelled. */
    public boolean travel(Entity e) {
        if (!controlsHorse(e)) return false;

        // Raw keys rather than player.input: MixinKeyboardInput rewrites the movement vector for
        // server-rotation modules, and the horse should follow the camera.
        double f = (mc.options.keyUp.isDown() ? 1 : 0) - (mc.options.keyDown.isDown() ? 1 : 0);
        double s = (mc.options.keyLeft.isDown() ? 1 : 0) - (mc.options.keyRight.isDown() ? 1 : 0);
        double x = 0, z = 0;
        double len = Math.sqrt(s * s + f * f);
        if (len > 1e-4) {
            s /= len; f /= len;
            double yaw = Math.toRadians(mc.player.getYRot());
            double sin = Math.sin(yaw), cos = Math.cos(yaw);
            x = (s * cos - f * sin) * speed.get();
            z = (f * cos + s * sin) * speed.get();
        }

        boolean up = mc.options.keyJump.isDown(), down = mc.options.keySprint.isDown();
        double y = up == down ? -glide.get() : up ? verticalSpeed.get() : -verticalSpeed.get();

        e.setDeltaMovement(x, y, z);
        e.move(MoverType.SELF, e.getDeltaMovement());
        e.resetFallDistance();
        return true;
    }
}
