// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils;

/**
 * The kinds of items the restocking logic knows how to grab from a shulker (or the enderchest).
 * The concrete match/steal rules for each live in {@code InventoryManager.shouldSteal}.
 */
public enum RestockType {
    /** Pavement material. When the pavement block is obsidian, ender chests count too. */
    PAVEMENT,
    /** Pickaxes without Silk Touch (what paving needs to actually drop obsidian). */
    PICKAXE_NON_SILK,
    /** Pickaxes with Silk Touch. */
    PICKAXE_SILK,
    /** Anything with the food data component (respecting the AutoEat blacklist). */
    FOOD
}
