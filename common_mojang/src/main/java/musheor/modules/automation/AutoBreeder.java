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
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.item.ItemStack;
import musheor.utils.internal.PathingHelper;
import java.util.*;

public class AutoBreeder extends Module {
    private final Minecraft mc = Minecraft.getInstance();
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
        if (mc.player == null || mc.level == null) return;

        // Remove entries that have passed the 5-minute cooldown
        long now = System.currentTimeMillis();
        animalsFed.entrySet().removeIf(e -> now - e.getValue() >= BREED_COOLDOWN_MS);

        // Collect breedable candidates, sorted closest -> furthest
        List<Animal> candidates = new ArrayList<>();
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof Animal animal)) continue;
            if (!entities.get().contains(animal.getType())) continue;
            if (animalsFed.containsKey(animal.getUUID())) continue;
            if (animal.isBaby() || !animal.isFood(mc.player.getMainHandItem())) continue;
            if (!PlayerUtils.isWithin(animal, distance.get())) continue;
            candidates.add(animal);
        }

        candidates.sort(Comparator.comparingDouble(a -> a.distanceToSqr(mc.player)));

        if (!candidates.isEmpty()) {
            Animal first = candidates.getFirst();
            if (!first.isFood(mc.player.getMainHandItem())) {
                for (int slot = 0; slot < mc.player.getInventory().items.size(); slot++) {
                    ItemStack stack = mc.player.getInventory().getItem(slot);
                    if (first.isFood(stack) && slot < 8) {
                        mc.player.getInventory().selected = slot;
                    } else if (first.isFood(stack)) InventoryManager.moveItemToHotbar(stack.getItem());
                    else {
                        info("No breeding items found in inventory, disabling...");
                        this.toggle();
                        return;
                    }
                }
                return;
            }
        }

        for (Animal animal : candidates) {
            if (!animal.closerThan(mc.player, 2.5)) {
                // Only (re)start pathing if the target changed or Baritone isn't already on it
                UUID uuid = animal.getUUID();
                if (!uuid.equals(pathingTarget) || !PathingHelper.isPathing()) {
                    pathingTarget = uuid;
                    PathingHelper.pathTo(animal.blockPosition());
                }
                return;
            } else PathingHelper.cancel();

            pathingTarget = null;
            float yaw = (float) Rotations.getYaw(animal);
            float pitch = (float) Rotations.getPitch(animal);
            Rotations.rotate(yaw, pitch);

            mc.gameMode.startPrediction(mc.level, sequence ->
                new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, sequence, yaw, pitch));
            VersionHelper.get().interactEntityAt(animal, InteractionHand.MAIN_HAND);
            mc.gameMode.startPrediction(mc.level, sequence ->
                ServerboundInteractPacket.createInteractionPacket(animal, false, InteractionHand.MAIN_HAND));

            animalsFed.put(animal.getUUID(), System.currentTimeMillis());
            return;
        }
    }
}
