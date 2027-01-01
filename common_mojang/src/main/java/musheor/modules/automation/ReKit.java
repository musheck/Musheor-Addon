// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.modules.automation;

import com.google.common.reflect.TypeToken;
import com.google.gson.Gson;
import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.events.game.OpenScreenEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.widgets.WWidget;
import meteordevelopment.meteorclient.gui.widgets.containers.WVerticalList;
import meteordevelopment.meteorclient.gui.widgets.pressable.WButton;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.misc.Keybind;
import meteordevelopment.orbit.EventHandler;
import musheor.musheor;
import musheor.utils.internal.RateController;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import java.io.*;
import java.lang.reflect.Type;
import java.util.*;

public class ReKit extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final Minecraft mc = Minecraft.getInstance();

    public final Setting<RekitMode> rekitMode = sgGeneral.add(new EnumSetting.Builder<RekitMode>()
        .name("mode")
        .description("Auto = triggers on container open. OnKey = triggers on keybind.")
        .defaultValue(RekitMode.Auto)
        .build()
    );

    public final Setting<Keybind> rekitKeybind = sgGeneral.add(new KeybindSetting.Builder()
        .name("key")
        .description("Keybind to trigger rekit.")
        .defaultValue(Keybind.none())
        .visible(() -> rekitMode.get() == RekitMode.OnKey)
        .build()
    );

    public final Setting<String> loadout = sgGeneral.add(new StringSetting.Builder()
        .name("kit-name")
        .description("Name of the active kit. Leave blank to disable.")
        .defaultValue("")
        .build()
    );

    private final HashMap<String, HashMap<Integer, Item>> kits = new HashMap<>();
    private boolean rekitKeyWasPressed = false;

    // Auto mode: defer rekit until container slots have arrived from server
    private int pendingAutoRekitTicks = -1;
    private AbstractContainerMenu pendingAutoHandler = null;

    public ReKit() {
        super(musheor.MAIN, "rekit", "Sorts inventory to match a saved kit loadout when opening a container or pressing a keybind.");
    }

    @Override
    public WWidget getWidget(GuiTheme theme) {
        WVerticalList list = theme.verticalList();
        WButton saveBtn  = list.add(theme.button("Save current loadout")).widget();
        WButton clearBtn = list.add(theme.button("Clear kit cache")).widget();
        saveBtn.action  = () -> saveToJson(loadout.get());
        clearBtn.action = this::clearLoadouts;
        return list;
    }

    @Override
    public void onActivate() {
        String name = loadout.get();
        if (name.isEmpty()) {
            info("No kit selected.");
            return;
        }
        HashMap<Integer, Item> kit = loadKit(name);
        if (kit == null) {
            info("Kit '§b%s§r' not found. Use §b.kit create§r to save one.", name);
        } else {
            kits.put(name, kit);
            info("Loaded kit '§b%s§r' (§b%d§r slots).", name, kit.size());
        }
    }

    // ── Events ───────────────────────────────────────────────────────────────

    @EventHandler
    private void onOpenScreen(OpenScreenEvent event) {
        if (rekitMode.get() != RekitMode.Auto) return;
        if (mc.player == null) return;
        if (!(event.screen instanceof AbstractContainerScreen<?>)) return;
        if (event.screen instanceof InventoryScreen) return;

        AbstractContainerMenu handler = mc.player.containerMenu;
        if (handler == null || handler == mc.player.inventoryMenu) return;

        // Container slot data arrives in separate packets after the screen opens —
        // wait 4 ticks before reading container contents (same pattern as RestockConfig).
        pendingAutoHandler = handler;
        pendingAutoRekitTicks = 1;
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null) return;

        // Auto mode: tick-down countdown then fire
        if (pendingAutoRekitTicks > 0) {
            if (--pendingAutoRekitTicks == 0) {
                // Verify the container is still open
                AbstractContainerMenu current = mc.player.containerMenu;
                if (current != null && current == pendingAutoHandler) {
                    performRekit(pendingAutoHandler);
                }
                pendingAutoHandler = null;
            }
        }

        // OnKey mode: rising-edge detection
        if (rekitMode.get() == RekitMode.OnKey) {
            boolean pressed = rekitKeybind.get().isPressed();
            if (pressed && !rekitKeyWasPressed) {
                rekitKeyWasPressed = true;
                AbstractContainerMenu handler = null;
                if (mc.gui.screen() instanceof AbstractContainerScreen<?>) {
                    AbstractContainerMenu current = mc.player.containerMenu;
                    if (current != null && current != mc.player.inventoryMenu) handler = current;
                }
                performRekit(handler);
            } else if (!pressed) {
                rekitKeyWasPressed = false;
            }
        }
    }

    // ── Core rekit logic ─────────────────────────────────────────────────────

    public void performRekit(AbstractContainerMenu containerHandler) {
        if (mc.player == null) return;
        String name = loadout.get();
        if (name.isEmpty()) return;

        HashMap<Integer, Item> kit = kits.computeIfAbsent(name, this::loadKit);
        if (kit == null) { info("Kit '§b%s§r' not found.", name); return; }

        Set<Integer> kitSlots  = kit.keySet();
        int syncId             = syncId(containerHandler);
        int containerSize      = (containerHandler != null && containerHandler != mc.player.inventoryMenu)
                                    ? containerHandler.slots.size() - 36 : 0;

        // ── Phase 1: Snapshot ────────────────────────────────────────────────
        // Mutable copies of inventory/container counts so Phase 2 can simulate
        // moves without reading live state again mid-plan.
        Item[] invItem  = new Item[36];
        int[]  invCount = new int[36];
        for (int i = 0; i < 36; i++) {
            ItemStack s = mc.player.getInventory().getItem(i);
            invItem[i]  = s.getItem();
            invCount[i] = s.getCount();
        }
        Item[] conItem  = new Item[containerSize];
        int[]  conCount = new int[containerSize];
        for (int i = 0; i < containerSize; i++) {
            ItemStack s = containerHandler.getSlot(i).getItem();
            conItem[i]  = s.getItem();
            conCount[i] = s.getCount();
        }

        // ── Phase 2: Plan ────────────────────────────────────────────────────
        // Each MoveOp is PICKUP(from) → PICKUP(to) [→ PICKUP(returnTo) if overflow].
        // to == -1 means QUICK_MOVE (shift-click eviction, destination uncontrolled).
        record MoveOp(int from, int to, int returnTo) {}
        List<MoveOp> plan = new ArrayList<>();

        for (Map.Entry<Integer, Item> entry : kit.entrySet()) {
            int  targetInv    = entry.getKey();
            Item targetItem   = entry.getValue();
            int  maxCount     = targetItem.getDefaultMaxStackSize();
            int  targetScreen = playerSlotToScreenSlot(targetInv, containerHandler);

            int current = (invItem[targetInv] == targetItem) ? invCount[targetInv] : 0;
            if (current >= maxCount) continue;

            // Evict wrong item from kit slot before filling
            if (invCount[targetInv] > 0 && invItem[targetInv] != targetItem) {
                int freeSlot = findFreeSlotInSnapshot(invCount, kitSlots, targetInv);
                if (freeSlot != -1) {
                    plan.add(new MoveOp(targetScreen, playerSlotToScreenSlot(freeSlot, containerHandler), -1));
                    invItem[freeSlot]  = invItem[targetInv];
                    invCount[freeSlot] = invCount[targetInv];
                } else if (containerSize > 0) {
                    plan.add(new MoveOp(targetScreen, -1, -1)); // QUICK_MOVE to container
                } else {
                    continue; // nowhere to put the wrong item
                }
                invItem[targetInv]  = Items.AIR;
                invCount[targetInv] = 0;
                current = 0;
            }

            int remaining = maxCount - current;

            // Fill from player inventory
            for (int i = 0; i < 36 && remaining > 0; i++) {
                if (invItem[i] != targetItem || i == targetInv || invCount[i] == 0) continue;
                // Don't steal from another kit slot that already has the right item there
                Item kitAtI = kit.get(i);
                if (kitAtI != null && kitAtI == targetItem) continue;

                int fromScreen = playerSlotToScreenSlot(i, containerHandler);
                int moved      = Math.min(invCount[i], remaining);
                plan.add(new MoveOp(fromScreen, targetScreen, invCount[i] > remaining ? fromScreen : -1));
                invCount[i] -= moved;
                if (invCount[i] == 0) invItem[i] = Items.AIR;
                invCount[targetInv] += moved;
                invItem[targetInv]   = targetItem;
                remaining -= moved;
            }

            // Fill from container
            for (int i = 0; i < containerSize && remaining > 0; i++) {
                if (conItem[i] != targetItem || conCount[i] == 0) continue;
                int moved = Math.min(conCount[i], remaining);
                plan.add(new MoveOp(i, targetScreen, conCount[i] > remaining ? i : -1));
                conCount[i] -= moved;
                if (conCount[i] == 0) conItem[i] = Items.AIR;
                invCount[targetInv] += moved;
                invItem[targetInv]   = targetItem;
                remaining -= moved;
            }
        }

        // ── Phase 3: Execute ─────────────────────────────────────────────────
        // returnTo is always sent — no rate-limiter gate on overflow return packets
        // since skipping them leaves items stuck on the cursor.
        for (MoveOp op : plan) {
            if (!RateController.canClickSlot()) return;
            if (op.to() == -1) {
                mc.gameMode.handleContainerInput(syncId, op.from(), 0, ContainerInput.QUICK_MOVE, mc.player);
            } else {
                mc.gameMode.handleContainerInput(syncId, op.from(), 0, ContainerInput.PICKUP, mc.player);
                mc.gameMode.handleContainerInput(syncId, op.to(),   0, ContainerInput.PICKUP, mc.player);
                if (op.returnTo() != -1) {
                    mc.gameMode.handleContainerInput(syncId, op.returnTo(), 0, ContainerInput.PICKUP, mc.player);
                }
            }
        }
    }

    /**
     * Converts a player inventory index (0-8 hotbar, 9-35 main) to the slot ID
     * in the currently active screen handler.
     *
     * Container handler (e.g. 27-slot chest, 63 total slots):
     *   0..26  = container slots
     *   27..53 = player main inventory  (inv index 9-35)
     *   54..62 = player hotbar          (inv index 0-8)
     *
     * Player screen handler (no container, 46 total slots):
     *   0..8   = crafting / armour
     *   9..35  = player main inventory  (inv index 9-35  — same ID)
     *   36..44 = player hotbar          (inv index 0-8)
     *   45     = offhand
     */
    private int playerSlotToScreenSlot(int invSlot, AbstractContainerMenu containerHandler) {
        if (containerHandler != null && containerHandler != mc.player.inventoryMenu) {
            int containerSize = containerHandler.slots.size() - 36;
            return (invSlot <= 8)
                ? containerSize + 27 + invSlot
                : containerSize + (invSlot - 9);
        }
        return (invSlot <= 8) ? 36 + invSlot : invSlot;
    }

    private int syncId(AbstractContainerMenu containerHandler) {
        return (containerHandler != null && containerHandler != mc.player.inventoryMenu)
            ? containerHandler.containerId
            : mc.player.inventoryMenu.containerId;
    }

    // ── Search helpers ────────────────────────────────────────────────────────

    /** Finds an empty inventory slot from the snapshot that isn't a kit slot. */
    private int findFreeSlotInSnapshot(int[] invCount, Set<Integer> kitSlots, int exclude) {
        for (int i = 35; i >= 9; i--) {
            if (i == exclude || kitSlots.contains(i)) continue;
            if (invCount[i] == 0) return i;
        }
        for (int i = 8; i >= 0; i--) {
            if (i == exclude || kitSlots.contains(i)) continue;
            if (invCount[i] == 0) return i;
        }
        return -1;
    }

    // ── Persistence ───────────────────────────────────────────────────────────

    public void saveToJson(String kitName) {
        if (kitName == null || kitName.isEmpty()) {
            info("Set a kit name first.");
            return;
        }
        if (mc.player == null) return;

        Map<String, String> kitData = new LinkedHashMap<>();
        for (int i = 0; i < 36; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (!stack.isEmpty()) {
                kitData.put(String.valueOf(i), BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
            }
        }

        File file = getJsonFile(kitName);
        if (file == null) return;
        file.getParentFile().mkdirs();

        try (Writer writer = new FileWriter(file)) {
            new Gson().toJson(kitData, writer);
        } catch (IOException e) {
            error("Failed to save kit: %s", e.getMessage());
            return;
        }

        HashMap<Integer, Item> itemMap = buildItemMap(kitData);
        kits.put(kitName, itemMap);
        info("Saved kit '§b%s§r' (§b%d§r slots).", kitName, itemMap.size());
    }

    public HashMap<Integer, Item> loadKit(String kitName) {
        File file = getJsonFile(kitName);
        if (file == null || !file.exists()) return null;

        try (Reader reader = new FileReader(file)) {
            Type type = new TypeToken<HashMap<String, String>>() {}.getType();
            HashMap<String, String> raw = new Gson().fromJson(reader, type);
            if (raw == null) return null;
            return buildItemMap(raw);
        } catch (Exception e) {
            error("Failed to load kit '§b%s§r': %s", kitName, e.getMessage());
            return null;
        }
    }

    private HashMap<Integer, Item> buildItemMap(Map<String, String> raw) {
        HashMap<Integer, Item> map = new HashMap<>();
        for (Map.Entry<String, String> e : raw.entrySet()) {
            try {
                int slot = Integer.parseInt(e.getKey());
                if (slot < 0 || slot > 35) continue;
                Item item = BuiltInRegistries.ITEM.getValue(Identifier.parse(e.getValue()));
                if (item != Items.AIR) map.put(slot, item);
            } catch (NumberFormatException ignored) {}
        }
        return map;
    }

    public File getJsonFile(String kitName) {
        if (kitName == null || kitName.isEmpty()) return null;
        try {
            return new File(new File(new File(MeteorClient.FOLDER, "musheor"), "kits"), kitName + ".json");
        } catch (NullPointerException e) {
            return null;
        }
    }

    public void clearLoadouts() {
        kits.clear();
        info("Cleared kit cache.");
    }

    public void deleteLoadout(String name) {
        kits.remove(name);
        File file = getJsonFile(name);
        if (file != null && file.exists() && file.delete()) {
            info("Deleted kit '§b%s§r'.", name);
        }
    }

    public boolean hasLoadout(String name) {
        if (kits.containsKey(name)) return true;
        File file = getJsonFile(name);
        return file != null && file.exists();
    }

    public List<String> listKits() {
        File kitsDir = new File(new File(MeteorClient.FOLDER, "musheor"), "kits");
        if (!kitsDir.exists()) return Collections.emptyList();
        File[] files = kitsDir.listFiles((d, n) -> n.endsWith(".json"));
        if (files == null) return Collections.emptyList();
        List<String> names = new ArrayList<>();
        for (File f : files) names.add(f.getName().replace(".json", ""));
        return names;
    }

    public enum RekitMode {
        Auto,
        OnKey
    }
}
