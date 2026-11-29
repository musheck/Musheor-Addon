// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.compat;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.goals.GoalNear;
import baritone.api.pathing.goals.GoalXZ;
import baritone.api.selection.ISelection;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.List;

public class BaritoneHelperImpl implements BaritoneHelper {

    private static IBaritone baritone() {
        return BaritoneAPI.getProvider().getPrimaryBaritone();
    }

    @Override
    public boolean isPathing() {
        return baritone().getPathingBehavior().isPathing();
    }

    @Override
    public boolean hasPath() {
        return baritone().getPathingBehavior().hasPath();
    }

    @Override
    public boolean isBusy() {
        IBaritone baritone = baritone();
        return baritone.getPathingBehavior().isPathing()
            || baritone.getPathingBehavior().getInProgress().isPresent()
            || baritone.getCustomGoalProcess().isActive();
    }

    @Override
    public boolean isElytraActive() {
        return baritone().getElytraProcess().isActive();
    }

    @Override
    public void cancel() {
        baritone().getPathingBehavior().cancelEverything();
    }

    @Override
    public void pathTo(int x, int y, int z) {
        baritone().getCustomGoalProcess().setGoalAndPath(new GoalBlock(x, y, z));
    }

    @Override
    public void pathNear(int x, int y, int z, int range) {
        baritone().getCustomGoalProcess().setGoalAndPath(new GoalNear(new BlockPos(x, y, z), range));
    }

    @Override
    public void pathToXZ(int x, int z) {
        baritone().getCustomGoalProcess().setGoalAndPath(new GoalXZ(x, z));
    }

    @Override
    public boolean flyToXZ(int x, int z) {
        if (baritone().getElytraProcess().isActive()) return false;
        baritone().getElytraProcess().pathTo(new GoalXZ(x, z));
        return true;
    }

    @Override
    public void executeCommand(String command) {
        baritone().getCommandManager().execute(command);
    }

    @Override
    public List<BlockPos[]> getSelections() {
        List<BlockPos[]> boxes = new ArrayList<>();
        ISelection[] selections = baritone().getSelectionManager().getSelections();
        if (selections == null) return boxes;
        for (ISelection selection : selections) {
            boxes.add(new BlockPos[]{ selection.min(), selection.max() });
        }
        return boxes;
    }
}
