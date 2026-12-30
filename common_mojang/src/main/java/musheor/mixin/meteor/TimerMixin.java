// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.mixin.meteor;
import musheor.musheor;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.world.Timer;
@Mixin(value = Timer.class, remap = false)
public abstract class TimerMixin extends Module {
    public TimerMixin() {
        super(musheor.AUTOMATION, "auto-timer", "Automatically changes the speed of everything in your client");
    }
    @Shadow @Final private Setting<Double> multiplier;
    @Unique private Setting<Boolean> autoTimer;
    @Unique private Setting<Boolean> onlyWhenFlying;
    @Unique private Setting<Double> minThreshold;
    @Unique private Setting<Double> maxThreshold;
    @Unique private Setting<Integer> scanRadius;
    @Unique private Setting<Integer> unloadedThreshold;
    @Unique private Setting<Double> adjustmentFactor;
    @Unique private double currentThreshold;

    @Inject(method = "<init>", at = @At("TAIL"))
    private void onInit(CallbackInfo ci) {
        autoTimer = settings.getDefaultGroup().add(new BoolSetting.Builder()
            .name("auto-timer")
            .description("Automatically adjust timer speed based on chunk loading")
            .defaultValue(false).build()
        );
        onlyWhenFlying = settings.getDefaultGroup().add(new BoolSetting.Builder()
            .name("only-when-flying")
            .description("Only activates and adjusts itself when the player is flying with an elytra")
            .visible(autoTimer::get).defaultValue(true).build()
        );
        minThreshold = settings.getDefaultGroup().add(new DoubleSetting.Builder()
            .name("min-threshold")
            .description("Minimum value timer is allowed to set itself to")
            .defaultValue(0.4).sliderRange(0.1, 1.0).decimalPlaces(2)
            .visible(autoTimer::get).build()
        );
        maxThreshold = settings.getDefaultGroup().add(new DoubleSetting.Builder()
            .name("max-threshold")
            .description("Maximum value timer is allowed to set itself to [default = 1.0]")
            .defaultValue(1.0).sliderRange(0.1, 1.0).decimalPlaces(2)
            .visible(autoTimer::get).build()
        );
        scanRadius = settings.getDefaultGroup().add(new IntSetting.Builder()
            .name("scan-radius")
            .description("Radius in chunks to scan")
            .defaultValue(4).sliderRange(1, 10)
            .visible(autoTimer::get).build()
        );
        unloadedThreshold = settings.getDefaultGroup().add(new IntSetting.Builder()
            .name("unloaded-threshold")
            .description("Amount of unloaded chunks before timer is allowed to adjust itself")
            .defaultValue(5).sliderRange(1, 20)
            .visible(autoTimer::get).build()
        );
        adjustmentFactor = settings.getDefaultGroup().add(new DoubleSetting.Builder()
            .name("adjustment-factor")
            .description("The factor in which timer is allowed to adjust itself")
            .defaultValue(0.10).sliderRange(0.10, 1.0).decimalPlaces(2)
            .visible(autoTimer::get).build()
        );
    }
    @Override
    public void onActivate() {
        currentThreshold = multiplier.get();
    }
    @Unique
    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.level == null || !autoTimer.get()) return;
        if (!mc.player.isFallFlying() && onlyWhenFlying.get()) return;

        int unloadedChunks = countUnloadedChunks();
        double severity = Math.min(1.0, (double) unloadedChunks / (unloadedThreshold.get() * 2.0));
        double targetSpeed = unloadedChunks > unloadedThreshold.get()
            ? minThreshold.get() + (maxThreshold.get() - minThreshold.get()) * (1.0 - severity) : maxThreshold.get();

        double difference = targetSpeed - currentThreshold;
        if (Math.abs(difference) > 0.01) {
            currentThreshold += difference * adjustmentFactor.get();
            multiplier.set(currentThreshold);
        }
    }

    @Unique
    private int countUnloadedChunks() {
        ClientChunkCache chunkManager = mc.level.getChunkSource();
        ChunkPos playerPos = mc.player.chunkPosition();
        int radius = scanRadius.get();
        int unloadedCount = 0;

        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                if (chunkManager.getChunk(playerPos.x() + x, playerPos.z() + z, ChunkStatus.FULL, false) == null) {
                    if (++unloadedCount > unloadedThreshold.get()) return unloadedCount;
                }
            }
        }
        return unloadedCount;
    }
}
