// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.modules.automation;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.EntityTypeListSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.PlayerUtils;
import meteordevelopment.meteorclient.utils.player.Rotations;
import meteordevelopment.orbit.EventHandler;
import musheor.compat.VersionHelper;
import musheor.musheor;
import musheor.utils.manager.InventoryManager;
import musheor.utils.internal.PathingHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.passive.AnimalEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractItemC2SPacket;
import net.minecraft.util.Hand;

import java.util.*;

public class AutoBreeder extends Module {
    private final MinecraftClient mc = MinecraftClient.getInstance();
    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Set<EntityType<?>>> entities = sgGeneral.add(new EntityTypeListSetting.Builder()
        .name("entities")
        .description("Specific entities to breed.")
        .defaultValue()
        .onlyAttackable()
        .build()
    );

    private final Setting<Double> distance = sgGeneral.add(new DoubleSetting.Builder()
        .name("distance")
        .description("Maximum distance to pathfind to new mobs.")
        .defaultValue(32)
        .sliderRange(4, 128)
        .decimalPlaces(1)
        .build()
    );

    public AutoBreeder() {
        super(musheor.AUTOMATION, "auto-breeder",
            "Automatically breeds specific animals.");
    }

    private static final long BREED_COOLDOWN_MS = 5 * 60 * 1000L;

    // Maps entity UUID -> timestamp when we last bred it
    private final Map<UUID, Long> animalsFed = new HashMap<>();
    private UUID pathingTarget = null;

    @Override
    public void onActivate() {
        animalsFed.clear();
        pathingTarget = null;
    }

    @Override
    public void onDeactivate() {
        PathingHelper.cancel();
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null) return;

        // Remove entries that have passed the 5-minute cooldown
        long now = System.currentTimeMillis();
        animalsFed.entrySet().removeIf(e -> now - e.getValue() >= BREED_COOLDOWN_MS);

        // Collect breedable candidates, sorted closest -> furthest
        List<AnimalEntity> candidates = new ArrayList<>();
        for (Entity entity : mc.world.getEntities()) {
            if (!(entity instanceof AnimalEntity animal)) continue;
            if (!entities.get().contains(animal.getType())) continue;
            if (animalsFed.containsKey(animal.getUuid())) continue;
            if (animal.isBaby() || !animal.isBreedingItem(mc.player.getMainHandStack())) continue;
            if (!PlayerUtils.isWithin(animal, distance.get())) continue;
            candidates.add(animal);
        }

        candidates.sort(Comparator.comparingDouble(a -> a.squaredDistanceTo(mc.player)));

        if (!candidates.isEmpty()) {
            AnimalEntity first = candidates.getFirst();
            if (!first.isBreedingItem(mc.player.getMainHandStack())) {
                for (int slot = 0; slot < mc.player.getInventory().main.size(); slot++) {
                    ItemStack stack = mc.player.getInventory().getStack(slot);
                    if (first.isBreedingItem(stack) && slot < 8) {
                        mc.player.getInventory().selectedSlot = slot;
                    } else if (first.isBreedingItem(stack)) InventoryManager.moveItemToHotbar(stack.getItem());
                    else {
                        info("No breeding items found in inventory, disabling...");
                        this.toggle();
                        return;
                    }
                }
                return;
            }
        }

        for (AnimalEntity animal : candidates) {
            if (!animal.isInRange(mc.player, 2.5)) {
                // Only (re)start pathing if the target changed or Baritone isn't already on it
                UUID uuid = animal.getUuid();
                if (!uuid.equals(pathingTarget) || !PathingHelper.isPathing()) {
                    pathingTarget = uuid;
                    PathingHelper.pathTo(animal.getBlockPos());
                }
                return;
            } else PathingHelper.cancel();

            pathingTarget = null;
            float yaw = (float) Rotations.getYaw(animal);
            float pitch = (float) Rotations.getPitch(animal);
            Rotations.rotate(yaw, pitch);

            mc.interactionManager.sendSequencedPacket(mc.world, sequence ->
                new PlayerInteractItemC2SPacket(Hand.MAIN_HAND, sequence, yaw, pitch));
            VersionHelper.get().interactEntityAt(animal, Hand.MAIN_HAND);
            mc.interactionManager.sendSequencedPacket(mc.world, sequence ->
                PlayerInteractEntityC2SPacket.interact(animal, false, Hand.MAIN_HAND));

            animalsFed.put(animal.getUuid(), System.currentTimeMillis());
            return;
        }
    }
}
