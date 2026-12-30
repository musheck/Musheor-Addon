// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.compat;

import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Optional dependency interface for Litematica (and its malilib dependency).
 * Loaded only when the "litematica" mod is present at runtime.
 * All callers must guard with {@link #isLoaded()} before calling {@link #get()}.
 */
public interface LitematicaHelper {

    // ── Schematic loading / placement ────────────────────────────────────────

    boolean ensureSchematicAt(String schematicName, BlockPos pos);

    void clearAllPlacements();

    // ── Printer helpers ──────────────────────────────────────────────────────

    boolean verifySchematic();

    /**
     * Returns all unplaced blocks whose world positions fall within [min, max],
     * intersected with actual schematic region bounds. At most maxResults entries.
     */
    Map<BlockPos, BlockState> getBlocksInBox(BlockPos min, BlockPos max, boolean onlyAir, List<Block> ignoredBlocks, int maxResults);

    /**
     * Returns world positions inside [min, max] where the world already holds the schematic's block but
     * not the schematic's state — a closed trapdoor where the schematic wants it open, a repeater on the
     * wrong delay. Values are the schematic's target state. Mirrors {@link #getBlocksInBox} but for
     * correcting blocks rather than placing them. At most maxResults entries are returned.
     */
    Map<BlockPos, BlockState> getMismatchedStatesInBox(BlockPos min, BlockPos max, List<Block> ignoredBlocks, int maxResults);

    /**
     * Returns a map of block type → total count for all non-air blocks in the schematic,
     * ignoring entries in ignoredBlocks. Does not consider world state — used for
     * material planning and restock decisions on activate.
     */
    Map<Block, Integer> getMaterialCounts(List<Block> ignoredBlocks);

    /**
     * Returns a map of block type → remaining unplaced count, scanning only currently loaded
     * chunks. Positions in unloaded chunks are skipped entirely — caller discovers them as the
     * player moves. Entries with zero remaining are omitted from the result.
     */
    Map<Block, Integer> getRemainingMaterialCounts(List<Block> ignoredBlocks, boolean onlyAir);

    /**
     * Finds the closest world position to {@code center} within {@code radius} blocks
     * that the schematic requires a block at but the world currently does not have.
     * Returns null if none found in the search area.
     */
    BlockPos findClosestUnplacedBlock(BlockPos center, int radius, boolean onlyAir, List<Block> ignoredBlocks);

    boolean isPositionInRenderLayer(BlockPos pos);

    /** The four front lines of the schematic's sign at {@code pos} as plain text, or null if there is no sign. */
    String[] getSignText(BlockPos pos);

    // ── KekNuker helpers ─────────────────────────────────────────────────────

    List<BlockPos> getWrongSchematicBlocks(double range, boolean ignoreAir);

    /**
     * Returns world positions inside [min, max] where the world has a non-air block
     * but the schematic expects a different (or air) state — i.e. blocks that need to
     * be removed. Mirrors {@link #getBlocksInBox} but for breaking rather than placing.
     * At most maxResults entries are returned.
     */
    List<BlockPos> getWrongBlocksInBox(BlockPos min, BlockPos max, boolean ignoreAir, int maxResults);

    /**
     * Returns true if the schematic still has at least one position where {@code block}
     * should be placed but the world currently does not have it. Used to detect fully-
     * placed block types so the printer can skip restocking them.
     */
    boolean hasRemainingPositions(Block block, boolean onlyAir, List<Block> ignoredBlocks);

    List<BlockPos[]> getSchematicRegionBounds();

    // ── Static access ─────────────────────────────────────────────────────────

    static boolean isLoaded() {
        return LitematicaHelperHolder.INSTANCE != null;
    }

    static LitematicaHelper get() {
        return LitematicaHelperHolder.INSTANCE;
    }

    static void setInstance(LitematicaHelper instance) {
        LitematicaHelperHolder.INSTANCE = instance;
    }

    class LitematicaHelperHolder {
        static LitematicaHelper INSTANCE = null;
    }
}
