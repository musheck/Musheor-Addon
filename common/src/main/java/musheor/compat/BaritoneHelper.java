// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.compat;

import net.minecraft.util.math.BlockPos;

import java.util.List;

/**
 * Optional dependency interface for Baritone.
 * Loaded only when a Baritone mod ("baritone" or "baritone-meteor") is present at runtime.
 * Nothing outside {@link BaritoneHelperImpl} may reference Baritone classes; go through
 * {@link musheor.utils.internal.PathingHelper}, which turns every call into a no-op without Baritone.
 */
public interface BaritoneHelper {

    // ── Pathing state ────────────────────────────────────────────────────────

    boolean isPathing();

    boolean hasPath();

    /** Pathing, calculating a path, or holding a custom goal — see PathingHelper#isBusy. */
    boolean isBusy();

    boolean isElytraActive();

    // ── Pathing control ──────────────────────────────────────────────────────

    void cancel();

    void pathTo(int x, int y, int z);

    void pathNear(int x, int y, int z, int range);

    void pathToXZ(int x, int z);

    /** Starts the elytra process towards x/z; false if it was already running. */
    boolean flyToXZ(int x, int z);

    void executeCommand(String command);

    // ── Selections ───────────────────────────────────────────────────────────

    /** Every Baritone selection as a {min, max} pair, empty if there are none. */
    List<BlockPos[]> getSelections();

    // ── Static access ─────────────────────────────────────────────────────────

    static boolean isLoaded() {
        return BaritoneHelperHolder.INSTANCE != null;
    }

    static BaritoneHelper get() {
        return BaritoneHelperHolder.INSTANCE;
    }

    static void setInstance(BaritoneHelper instance) {
        BaritoneHelperHolder.INSTANCE = instance;
    }

    class BaritoneHelperHolder {
        static BaritoneHelper INSTANCE = null;
    }
}
