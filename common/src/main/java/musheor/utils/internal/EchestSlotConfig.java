// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils.internal;

import meteordevelopment.meteorclient.systems.modules.Modules;

import java.util.HashSet;
import java.util.Set;

/**
 * Per-slot whitelist/blacklist configuration for the player's enderchest, used to tell the
 * echest-restocking logic which of the 27 enderchest slots it is allowed to restock from.
 *
 * <p>Slots are indexed 0..26 (matching a 9x3 generic container / {@code EChestMemory.ITEMS}).
 * By default every slot is whitelisted, so we only track the set of <i>blacklisted</i> slots.
 *
 * <p>Persistence rides on Meteor's normal module serialization rather than a separate file:
 * {@code HighwayBuilder#toTag}/{@code fromTag} store this as a single int bitmask
 * ({@link #toBitmask()} / {@link #loadFromBitmask(int)}), so the config is saved and loaded exactly
 * like the module's other settings.
 */
public final class EchestSlotConfig {
    public static final int SLOT_COUNT = 27;

    private static final Set<Integer> blacklisted = new HashSet<>();

    private EchestSlotConfig() {}

    /** True if the restocking logic is allowed to take items from this slot (the default). */
    public static boolean isWhitelisted(int slot) {
        return slot >= 0 && slot < SLOT_COUNT && !blacklisted.contains(slot);
    }

    /** True if this slot has been explicitly blacklisted from restocking. */
    public static boolean isBlacklisted(int slot) {
        return blacklisted.contains(slot);
    }

    /** Whitelist a slot (left-click). Call {@link #save()} to persist. */
    public static void whitelist(int slot) {
        if (slot < 0 || slot >= SLOT_COUNT) return;
        blacklisted.remove(slot);
    }

    /** Blacklist a slot (right-click). Call {@link #save()} to persist. */
    public static void blacklist(int slot) {
        if (slot < 0 || slot >= SLOT_COUNT) return;
        blacklisted.add(slot);
    }

    /** Snapshot of the currently blacklisted slot indices. */
    public static Set<Integer> getBlacklistedSlots() {
        return new HashSet<>(blacklisted);
    }

    /** Packs the blacklist into an NBT-friendly int bitmask: bit {@code i} set means slot {@code i} is blacklisted. */
    public static int toBitmask() {
        int mask = 0;
        for (int slot : blacklisted) {
            if (slot >= 0 && slot < SLOT_COUNT) mask |= (1 << slot);
        }
        return mask;
    }

    /** Restores the blacklist from a bitmask produced by {@link #toBitmask()}. */
    public static void loadFromBitmask(int mask) {
        blacklisted.clear();
        for (int slot = 0; slot < SLOT_COUNT; slot++) {
            if ((mask & (1 << slot)) != 0) blacklisted.add(slot);
        }
    }

    /**
     * Persists the current config by asking Meteor to save the modules system, which serializes
     * {@code HighwayBuilder} (and thus this config) to disk the same way settings are saved.
     */
    public static void save() {
        Modules.get().save();
    }
}
