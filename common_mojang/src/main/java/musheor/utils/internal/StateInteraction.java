// SPDX-License-Identifier: GPL-3.0-or-later

/*
 * This file is part of the Musheor Addon (https://github.com/musheck/musheor-addon).
 * Copyright (c) musheck.
 *
 * Edited and maintained by musheck.
 */

package musheor.utils.internal;

import net.minecraft.block.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ComparatorBlock;
import net.minecraft.world.level.block.DaylightDetectorBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.NoteBlock;
import net.minecraft.world.level.block.RepeaterBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The interaction half of the printer's simulation.
 *
 * The printer's placement simulation works out how to get a block into the world facing the right way.
 * That is only half of matching a schematic: plenty of blocks also carry a state the player has to click
 * them into — a trapdoor has to be opened, a repeater stepped to the right delay, a comparator flipped to
 * subtract mode.
 *
 * This class answers the one question the printer needs: <em>how many right-clicks turn what is in the
 * world into what the schematic wants?</em> {@link #IMPOSSIBLE} means no number of clicks will do it, and
 * the printer leaves the block alone.
 *
 * <h2>Why a table and not a simulation</h2>
 * Placement is simulated by actually calling {@code Block#getPlacedState} — it is a pure function of the
 * placement context, so we can run it as many times as we like with nothing to clean up. Interaction has
 * no such counterpart: {@code onUse} mutates the world, plays sounds, opens screens and drives block
 * entities, so it cannot be probed speculatively. What each interactable block does to its own state is,
 * however, always the same shape — it steps ONE property forward through that property's value list and
 * wraps around — so the step count falls out of the property's own value order (see {@link #cycleSteps}),
 * and the only thing that has to be written down is which property a given block cycles.
 */
public final class StateInteraction {

    /** No sequence of interactions gets this block from its current state to the target state. */
    public static final int IMPOSSIBLE = -1;

    private StateInteraction() {}

    /**
     * Properties the player has no direct say over — they are driven by redstone, by neighbouring blocks,
     * or by the world around them. A mismatch in one of these is not a reason to refuse the block: it is
     * either something the world will settle on its own (a repeater that is not powered yet) or something
     * we were never able to control (a wall's connections, a leaf's distance). Anything NOT on this list
     * that differs means the block itself is wrong and needs re-placing, not clicking.
     */
    private static final Set<String> DERIVED_PROPERTIES = Set.of(
        "powered", "locked", "lit", "waterlogged", "triggered", "extended",
        "north", "south", "east", "west", "up", "down",
        "distance", "persistent", "snowy", "signal_fire", "attached", "disarmed",
        "in_wall", "occupied", "bloom", "shrieking", "can_summon", "berries",
        "age", "stage", "level", "moisture", "hatch", "eggs", "power"
    );

    /** Blocks whose "open" property only ever moves on a redstone signal, never on a click. */
    private static final Set<String> REDSTONE_ONLY_DOORS = Set.of("iron_door", "iron_trapdoor");

    /**
     * How many right-click interactions turn {@code current} into a state matching {@code target}.
     *
     * @return 0 when the state already matches, a positive click count when it can be clicked into place,
     *         or {@link #IMPOSSIBLE} when it cannot — a different block, a block with no clickable state,
     *         a state that needs redstone or specific neighbours instead, or a block that is simply facing
     *         the wrong way and has to be broken and re-placed.
     */
    public static int interactionsNeeded(BlockState current, BlockState target) {
        if (current == null || target == null) return IMPOSSIBLE;
        if (current.getBlock() != target.getBlock()) return IMPOSSIBLE;

        Property<?> cycled = cycledProperty(current);
        if (cycled == null) return IMPOSSIBLE;

        // Everything the click does NOT touch has to already agree, or clicking is pointless: a trapdoor
        // hung on the wrong half stays wrong however often we open it.
        for (Property<?> other : target.getProperties()) {
            if (other == cycled) continue;
            if (DERIVED_PROPERTIES.contains(other.getName())) continue;
            if (!current.hasProperty(other)) continue;
            if (!current.getValue(other).equals(target.getValue(other))) return IMPOSSIBLE;
        }

        return cycleSteps(cycled, current, target);
    }

    /** True when interacting with this block can change a state we are able to compare against. */
    public static boolean isInteractable(BlockState state) {
        return cycledProperty(state) != null;
    }

    /**
     * The single property a right-click steps forward on this block, or null if clicking it changes
     * nothing we can match a schematic against.
     *
     * Blocks left out on purpose: anything whose state the player can only reach through an item or a
     * side effect rather than a bare click — candles and campfires (flint and steel), composters and cakes
     * (consumed items, and no way back round the cycle), lecterns and jukeboxes (need the book/disc, and
     * the state is really an inventory) — and the transient press of buttons and pressure plates, which
     * springs back long before a schematic could be compared against it.
     */
    private static Property<?> cycledProperty(BlockState state) {
        Block block = state.getBlock();
        String name;

        if (block instanceof TrapDoorBlock || block instanceof DoorBlock || block instanceof FenceGateBlock) {
            if (REDSTONE_ONLY_DOORS.contains(BuiltInRegistries.BLOCK.getKey(block).getPath())) return null;
            // A door is one click for two blocks: both halves swing together, so we only ever act on the
            // lower half. Treating the upper half as its own job would send a second click that shuts it.
            if (block instanceof DoorBlock) {
                Property<?> half = block.getStateDefinition().getProperty("half");
                if (half != null && "upper".equals(valueName(state, half))) return null;
            }
            name = "open";
        }
        else if (block instanceof RepeaterBlock)         name = "delay";
        else if (block instanceof ComparatorBlock)       name = "mode";
        else if (block instanceof NoteBlock)             name = "note";
        else if (block instanceof DaylightDetectorBlock) name = "inverted";
        else if (block instanceof LeverBlock)            name = "powered";
        else return null;

        return block.getStateDefinition().getProperty(name);
    }

    /**
     * Steps from the current value to the target value around the property's value list.
     *
     * Every clickable state in vanilla is a wrapping cycle over exactly that list in exactly that order —
     * a repeater's delay runs 1,2,3,4,1, a note block's note 0..24 then back to 0, a boolean simply flips —
     * so the click count is the forward distance between the two values, modulo the list length.
     */
    private static <T extends Comparable<T>> int cycleSteps(Property<T> prop, BlockState current, BlockState target) {
        if (!current.hasProperty(prop) || !target.hasProperty(prop)) return IMPOSSIBLE;

        List<T> values = new ArrayList<>(prop.getPossibleValues());
        int from = values.indexOf(current.getValue(prop));
        int to   = values.indexOf(target.getValue(prop));
        if (from < 0 || to < 0) return IMPOSSIBLE;

        int size = values.size();
        return ((to - from) % size + size) % size;
    }

    /** The serialized name of a state's value for a wildcard property (e.g. "upper"). */
    private static <T extends Comparable<T>> String valueName(BlockState state, Property<T> prop) {
        return prop.getName(state.getValue(prop));
    }
}
