// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.modules.automation;

import net.minecraft.world.item.ItemStackTemplate;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;
import musheor.musheor;
import musheor.utils.internal.RateController;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.CartographyTableMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.BundleItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.level.saveddata.maps.MapId;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Duplicates maparts at a cartography table.
 */
public class MapDuper extends Module {

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgBundles = settings.createGroup("Bundles");

    private final Setting<Integer> copies = sgGeneral.add(new IntSetting.Builder()
        .name("copies")
        .description("How many duplicates to make of each map. Each one costs one empty map.")
        .defaultValue(1)
        .sliderRange(1, 16)
        .build()
    );

    private final Setting<Integer> delay = sgGeneral.add(new IntSetting.Builder()
        .name("delay")
        .description("Extra ticks to wait between slot actions. 0 acts once every tick.")
        .defaultValue(3)
        .sliderRange(0, 20)
        .build()
    );

    private final Setting<Boolean> disableWhenDone = sgGeneral.add(new BoolSetting.Builder()
        .name("disable-when-done")
        .description("Turn the module off once a run finishes.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> closeTableWhenDone = sgGeneral.add(new BoolSetting.Builder()
        .name("close-table-when-done")
        .description("Close the cartography table once a run finishes.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> chatFeedback = sgGeneral.add(new BoolSetting.Builder()
        .name("chat-feedback")
        .description("Reports what was duplicated, and why a run stopped early.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> useBundles = sgBundles.add(new BoolSetting.Builder()
        .name("use-bundles")
        .description("Take the maps to copy out of a bundle first. Off, the loose maps in your inventory are the job.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> dropOverflow = sgBundles.add(new BoolSetting.Builder()
        .name("drop-overflow")
        .description("A bundle holds more maps than the inventory has slots, so once it is full the rest are thrown on the floor — looking straight down, so they land at your feet.")
        .defaultValue(false)
        .visible(useBundles::get)
        .build()
    );

    private final Setting<Boolean> originalsToSource = sgBundles.add(new BoolSetting.Builder()
        .name("originals-to-source")
        .description("Put one of each map back into the bundle it came out of.")
        .defaultValue(true)
        .visible(useBundles::get)
        .build()
    );

    private final Setting<Boolean> copiesToBundles = sgBundles.add(new BoolSetting.Builder()
        .name("copies-to-bundles")
        .description("Put the new copies into the other bundles in your inventory, filling them in slot order. Off, or with no bundle free, copies are left loose.")
        .defaultValue(true)
        .visible(useBundles::get)
        .build()
    );

    private final Setting<Integer> mapsPerBundle = sgBundles.add(new IntSetting.Builder()
        .name("maps-per-bundle")
        .description("How many maps to put in a copy bundle before moving on to the next one. A bundle holds 64.")
        .defaultValue(64)
        .min(1)
        .sliderRange(1, 64)
        .visible(() -> useBundles.get() && copiesToBundles.get())
        .build()
    );

    private static final int TABLE_SLOTS = 3;
    private static final int OUTSIDE_SLOT = -999;
    private static final int BUNDLE_CAPACITY = 64;
    private static final int MAX_BATCH_STEPS = 160;
    private static final int RESULT_SLOTS = 2;
    private static final int EXTRACT_RESERVE = 4;
    private enum Stage { Extract, Copy, Store, Done }
    private Stage stage = Stage.Done;
    private final Set<MapId> planned = new LinkedHashSet<>();
    private final Deque<MapId> queue = new ArrayDeque<>();
    private int roundsLeft;
    private boolean awaitingResult;
    private final Set<MapId> storedOriginals = new LinkedHashSet<>();
    private final Set<MapId> completed = new LinkedHashSet<>();
    private int sourceSlot = -1;
    private int pendingBundle = -1;
    private int ticks;
    private int startedWith;
    private boolean pitchSet;
    private int ranAtSyncId = -1;

    public MapDuper() {
        super(musheor.AUTOMATION, "map-duper",
            "Duplicates maparts at a cartography table, optionally straight out of and back into bundles.");
    }

    @Override
    public void onActivate() { resetAll(); }

    @Override
    public void onDeactivate() { resetAll(); }

    private void reset() {
        stage = Stage.Done;
        planned.clear();
        queue.clear();
        roundsLeft = 0;
        awaitingResult = false;
        storedOriginals.clear();
        completed.clear();
        sourceSlot = -1;
        pendingBundle = -1;
        ticks = 0;
        startedWith = 0;
        pitchSet = false;
    }

    private void resetAll() {
        reset();
        ranAtSyncId = -1;
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.level == null || mc.gameMode == null) return;

        CartographyTableMenu handler = handler();
        if (handler == null) {
            if (stage != Stage.Done) finish("Cartography table closed");
            return;
        }

        if (stage == Stage.Done) {
            if (handler.containerId == ranAtSyncId) return; // already done this table; wait for a new one
            plan(handler);
            if (stage == Stage.Done) return; // nothing here to duplicate
        }

        if (--ticks > 0) return;
        ticks = delay.get() + 1;
        if (!RateController.canClickSlot()) return;
        step(handler);
    }

    private CartographyTableMenu handler() {
        if (mc.player == null) return null;
        AbstractContainerMenu handler = mc.player.containerMenu;
        return handler instanceof CartographyTableMenu table ? table : null;
    }

    private void plan(CartographyTableMenu handler) {
        planned.clear();
        queue.clear();
        roundsLeft = 0;
        awaitingResult = false;
        storedOriginals.clear();
        completed.clear();
        pendingBundle = -1;
        pitchSet = false;

        sourceSlot = useBundles.get() ? sourceBundleSlot(handler) : -1;
        boolean bundled = sourceSlot >= 0;
        planned.addAll(bundled ? bundledMapIds(handler) : looseMapIds(handler));

        if (planned.isEmpty()) {
            sourceSlot = -1;
            return;
        }

        startedWith = planned.size();
        if (bundled) {
            stage = Stage.Extract;
        } else {
            beginCopy(handler);
        }

        if (chatFeedback.get()) {
            info("Duplicating §b%d§r map(s) §b%d§r time(s) each%s.",
                planned.size(), copies.get(), bundled ? " from a bundle" : "");
        }
    }

    private void beginCopy(CartographyTableMenu handler) {
        queue.clear();
        awaitingResult = false;
        for (MapId id : planned) {
            if (completed.contains(id)) continue;
            if (countMaps(handler, id) > 0) queue.addLast(id);
        }
        roundsLeft = copies.get();
        stage = Stage.Copy;
    }

    private boolean step(CartographyTableMenu handler) {
        return switch (stage) {
            case Extract -> stepExtract(handler);
            case Copy -> stepCopy(handler);
            case Store -> stepStore(handler);
            case Done -> false;
        };
    }

    private boolean stepExtract(CartographyTableMenu handler) {
        boolean acted = false;
        for (int i = 0; i < MAX_BATCH_STEPS; i++) {
            if (!RateController.canClickSlot()) break;
            boolean hadPitch = pitchSet;
            if (!extractStep(handler)) break;
            acted = true;
            // extractStep hands over to Copy once the bundle is drained, and may end the run outright.
            if (handler() == null || stage != Stage.Extract) break;
            // The look-down that makes overflow land at our feet leaves with this tick's MOVEMENT packet,
            // which is sent after TickEvent.Pre — so it is still behind us here. Give up the rest of the
            // tick the moment it is set, or every drop batched after it goes out on the old rotation and
            // sails off wherever we happened to be facing.
            if (!hadPitch && pitchSet) break;
        }
        return acted;
    }

    private boolean extractStep(CartographyTableMenu handler) {
        if (mapId(handler.getCarried()) != null) {
            int free = freeSlots(handler) > EXTRACT_RESERVE ? freeSlot(handler) : -1;

            if (free >= 0) {
                click(handler, free, 0, ContainerInput.PICKUP);
                return true;
            }

            if (!dropOverflow.get()) {
                return fail("Inventory full and drop-overflow is off");
            }

            if (!pitchSet) {
                mc.player.setXRot(90f);
                pitchSet = true;
                return true;
            }
            click(handler, OUTSIDE_SLOT, 0, ContainerInput.PICKUP);
            return true;
        }

        if (parkCursor(handler)) return true; // something that is not a map ended up on the cursor

        if (!bundleHasMaps(handler, sourceSlot)) {
            beginCopy(handler); // drained, or the bundle is no longer there
            return true;
        }

        click(handler, sourceSlot, 1, ContainerInput.PICKUP);
        return true;
    }

    private boolean stepCopy(CartographyTableMenu handler) {
        if (parkCursor(handler)) return true;

        if (freeSlots(handler) < RESULT_SLOTS) {
            if (drainStore(handler, true)) return true;
            return fail("Inventory full and nothing left that can be put away");
        }

        MapId id = queue.peekFirst();
        if (id == null) {
            stage = Stage.Store;
            return true;
        }

        if (handler.getSlot(CartographyTableMenu.RESULT_SLOT).hasItem()) {
            click(handler, CartographyTableMenu.RESULT_SLOT, 0, ContainerInput.QUICK_MOVE);
            if (awaitingResult) {
                awaitingResult = false;
                if (--roundsLeft <= 0) advance(id);
            }
            return true;
        }

        if (mapId(handler.getSlot(CartographyTableMenu.MAP_SLOT).getItem()) != null) {
            if (loadMaterial(handler)) return true;
            awaitingResult = true;
            return false;
        }

        if (loadMaterial(handler)) return true;

        int slot = findInventory(handler, stack -> id.equals(mapId(stack)));
        if (slot < 0) {
            advance(id);
            return true;
        }
        click(handler, slot, 0, ContainerInput.QUICK_MOVE);
        awaitingResult = true;
        return true;
    }

    private void advance(MapId id) {
        completed.add(id);
        queue.removeFirstOccurrence(id);
        roundsLeft = copies.get();
        awaitingResult = false;
    }

    private boolean loadMaterial(CartographyTableMenu handler) {
        if (handler.getSlot(CartographyTableMenu.ADDITIONAL_SLOT).hasItem()) return false;

        int empty = findInventory(handler, stack -> stack.is(Items.MAP));
        if (empty < 0) {
            fail("Out of empty maps");
            return true;
        }
        click(handler, empty, 0, ContainerInput.QUICK_MOVE);
        return true;
    }

    private boolean stepStore(CartographyTableMenu handler) {
        if (drainStore(handler, false)) return true;

        if (sourceHasUnprocessed(handler) && freeSlots(handler) > EXTRACT_RESERVE) {
            stage = Stage.Extract;
            return true;
        }

        finish(null);
        return false;
    }

    private boolean drainStore(CartographyTableMenu handler, boolean onlyCompleted) {
        boolean acted = false;
        for (int i = 0; i < MAX_BATCH_STEPS; i++) {
            if (!RateController.canClickSlot()) break;
            if (!storeStep(handler, onlyCompleted)) break;
            acted = true;
            if (handler() == null) break;
        }
        return acted;
    }

    private boolean storeStep(CartographyTableMenu handler, boolean onlyCompleted) {
        ItemStack cursor = handler.getCarried();
        if (mapId(cursor) != null) {
            if (cursor.getCount() > 1) {
                int free = freeSlot(handler);
                if (free >= 0) {
                    click(handler, free, 1, ContainerInput.PICKUP);
                    return true;
                }
            }

            if (pendingBundle >= 0 && bundleAccepts(handler, pendingBundle)) {
                click(handler, pendingBundle, 0, ContainerInput.PICKUP);
                pendingBundle = -1;
                return true;
            }

            pendingBundle = -1;
            return parkCursor(handler);
        }

        if (parkCursor(handler)) return true;

        for (int slot = TABLE_SLOTS; slot < handler.slots.size(); slot++) {
            MapId id = mapId(handler.getSlot(slot).getItem());
            if (id == null) continue;
            // Only ever put away maps this run is responsible for; the player's other maps are theirs.
            if (!planned.contains(id)) continue;
            if (onlyCompleted && !completed.contains(id)) continue;

            int destination = destinationFor(handler, id);
            if (destination < 0) continue; // nothing will take it; leave it loose

            pendingBundle = destination;
            click(handler, slot, 0, ContainerInput.PICKUP);
            return true;
        }

        return false;
    }

    private int destinationFor(CartographyTableMenu handler, MapId id) {
        if (originalsToSource.get() && sourceSlot >= 0
            && !storedOriginals.contains(id)
            && isBundle(handler, sourceSlot)
            && mapsIn(handler, sourceSlot) < BUNDLE_CAPACITY) {
            storedOriginals.add(id);
            return sourceSlot;
        }
        return copiesToBundles.get() ? nextCopyBundle(handler) : -1;
    }

    private int nextCopyBundle(CartographyTableMenu handler) {
        for (int slot = TABLE_SLOTS; slot < handler.slots.size(); slot++) {
            if (slot == sourceSlot) continue;
            if (!isBundle(handler, slot)) continue;
            if (!holdsOnlyMaps(handler, slot)) continue;
            if (mapsIn(handler, slot) >= mapsPerBundle.get()) continue;
            return slot;
        }
        return -1;
    }

    private boolean bundleAccepts(CartographyTableMenu handler, int slot) {
        if (!isBundle(handler, slot)) return false;
        int limit = slot == sourceSlot ? BUNDLE_CAPACITY : mapsPerBundle.get();
        return mapsIn(handler, slot) < limit;
    }

    private boolean parkCursor(CartographyTableMenu handler) {
        if (handler.getCarried().isEmpty()) return false;
        int free = freeSlot(handler);
        if (free < 0) return false;
        click(handler, free, 0, ContainerInput.PICKUP);
        return true;
    }

    private void click(AbstractContainerMenu handler, int slot, int button, ContainerInput action) {
        mc.gameMode.handleContainerInput(handler.containerId, slot, button, action, mc.player);
    }

    private boolean fail(String reason) {
        finish(reason);
        return false;
    }

    private void finish(String reason) {
        if (chatFeedback.get()) {
            if (reason == null) info("Done — §b%d§r mapart(s) duplicated.", startedWith);
            else warning("Stopped: %s.", reason);
        }

        CartographyTableMenu handler = handler();
        if (handler != null) ranAtSyncId = handler.containerId;

        reset();

        if (closeTableWhenDone.get() && mc.player != null) mc.player.closeContainer();
        if (disableWhenDone.get()) toggle();
    }

    private static MapId mapId(ItemStack stack) {
        if (stack.isEmpty() || !stack.is(Items.FILLED_MAP)) return null;
        return stack.get(DataComponents.MAP_ID);
    }

    private int countMaps(AbstractContainerMenu handler, MapId id) {
        int count = 0;
        for (int slot = TABLE_SLOTS; slot < handler.slots.size(); slot++) {
            if (id.equals(mapId(handler.getSlot(slot).getItem()))) count++;
        }
        return count;
    }

    private int findInventory(AbstractContainerMenu handler, java.util.function.Predicate<ItemStack> test) {
        for (int slot = TABLE_SLOTS; slot < handler.slots.size(); slot++) {
            ItemStack stack = handler.getSlot(slot).getItem();
            if (!stack.isEmpty() && test.test(stack)) return slot;
        }
        return -1;
    }

    private int freeSlots(AbstractContainerMenu handler) {
        int count = 0;
        for (int slot = TABLE_SLOTS; slot < handler.slots.size(); slot++) {
            if (!handler.getSlot(slot).hasItem()) count++;
        }
        return count;
    }

    private int freeSlot(AbstractContainerMenu handler) {
        for (int slot = TABLE_SLOTS; slot < handler.slots.size(); slot++) {
            if (!handler.getSlot(slot).hasItem()) return slot;
        }
        return -1;
    }

    private boolean isBundle(AbstractContainerMenu handler, int slot) {
        if (slot < TABLE_SLOTS || slot >= handler.slots.size()) return false;
        return handler.getSlot(slot).getItem().getItem() instanceof BundleItem;
    }

    private static BundleContents contents(AbstractContainerMenu handler, int slot) {
        return handler.getSlot(slot).getItem().get(DataComponents.BUNDLE_CONTENTS);
    }

    private int mapsIn(AbstractContainerMenu handler, int slot) {
        BundleContents contents = contents(handler, slot);
        if (contents == null) return 0;
        int count = 0;
        for (ItemStack inner : contents.items().stream().map(ItemStackTemplate::create).toList()) if (mapId(inner) != null) count += inner.getCount();
        return count;
    }

    private boolean holdsOnlyMaps(AbstractContainerMenu handler, int slot) {
        BundleContents contents = contents(handler, slot);
        if (contents == null || contents.isEmpty()) return true;
        for (ItemStack inner : contents.items().stream().map(ItemStackTemplate::create).toList()) if (mapId(inner) == null) return false;
        return true;
    }

    private boolean bundleHasMaps(AbstractContainerMenu handler, int slot) {
        return isBundle(handler, slot) && mapsIn(handler, slot) > 0;
    }

    private boolean sourceHasUnprocessed(AbstractContainerMenu handler) {
        if (!isBundle(handler, sourceSlot)) return false;
        BundleContents contents = contents(handler, sourceSlot);
        if (contents == null) return false;
        for (ItemStack inner : contents.items().stream().map(ItemStackTemplate::create).toList()) {
            MapId id = mapId(inner);
            if (id != null && !completed.contains(id)) return true;
        }
        return false;
    }

    private int sourceBundleSlot(CartographyTableMenu handler) {
        for (int slot = TABLE_SLOTS; slot < handler.slots.size(); slot++) {
            if (bundleHasMaps(handler, slot)) return slot;
        }
        return -1;
    }

    private Set<MapId> bundledMapIds(CartographyTableMenu handler) {
        Set<MapId> ids = new LinkedHashSet<>();
        if (sourceSlot < 0) return ids;
        BundleContents contents = contents(handler, sourceSlot);
        if (contents == null) return ids;
        for (ItemStack inner : contents.items().stream().map(ItemStackTemplate::create).toList()) {
            MapId id = mapId(inner);
            if (id != null) ids.add(id);
        }
        return ids;
    }

    private Set<MapId> looseMapIds(CartographyTableMenu handler) {
        Set<MapId> ids = new LinkedHashSet<>();
        for (int slot = TABLE_SLOTS; slot < handler.slots.size(); slot++) {
            MapId id = mapId(handler.getSlot(slot).getItem());
            if (id != null) ids.add(id);
        }
        return ids;
    }

    @Override
    public String getInfoString() {
        return stage == Stage.Done ? null : stage.name().toLowerCase();
    }
}
