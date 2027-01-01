// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils;

import musheor.modules.automation.HighwayBuilder.BuildMode;
import musheor.utils.WorldUtils.Direction8;
import musheor.utils.internal.HighwayDetector;
import musheor.utils.internal.HighwayState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static musheor.modules.automation.HighwayBuilder.*;
import static musheor.utils.WorldUtils.*;
import static musheor.utils.WorldUtils.Direction8.*;
import static meteordevelopment.meteorclient.MeteorClient.mc;

public class BlockPositions {
    @NotNull
    public static BlockPos[] getCardinalPositions(int f, int b, boolean leftRail, boolean rightRail) {
        HighwayState state = HighwayState.get();
        boolean placeRails = getPlaceRails();
        int width = getPavementWidth();

        Direction8 direction = getPlayerInitialDirection();
        int dx, dz, start, end, step, sideSign;

        int playerX = mc.player.getBlockX();
        int playerY = state.getPlayerY();
        int playerZ = mc.player.getBlockZ();

        switch (direction) {
            case NORTH -> { dx = 0; dz = 1; start = b; end = -f; step = -1; sideSign = 1; playerX = state.getPlayerStartX();}
            case SOUTH -> { dx = 0; dz = 1; start = -b; end = f;  step = 1;  sideSign = -1; playerX = state.getPlayerStartX();}
            case EAST  -> { dx = 1; dz = 0; start = -b; end = f;  step = 1;  sideSign = 1; playerZ = state.getPlayerStartZ();}
            case WEST  -> { dx = 1; dz = 0; start = b;  end = -f; step = -1; sideSign = -1; playerZ = state.getPlayerStartZ();}
            default -> { return new BlockPos[0]; }
        }

        // Calculate left/right bounds
        int leftBound, rightBound;
        if (width % 2 == 0) {
            leftBound = width / 2;
            rightBound = leftBound - 1;
        } else {
            leftBound = rightBound = (width - 1) / 2;
        }

        List<BlockPos> positions = new ArrayList<>();
        for (int i = start; i != end + step; i += step) {

            // Pavement blocks
            for (int j = -leftBound; j <= rightBound; j++) {
                int x = playerX + dx * i + dz * (j * sideSign);
                int z = playerZ + dz * i + dx * (j * sideSign);
                positions.add(new BlockPos(x, playerY - 1, z));
            }

            // Rails
            if (placeRails) {
                int leftRailX  = playerX + dx * i + dz * ((-leftBound - 1) * sideSign);
                int leftRailZ  = playerZ + dz * i + dx * ((-leftBound - 1) * sideSign);
                int rightRailX = playerX + dx * i + dz * ((rightBound + 1) * sideSign);
                int rightRailZ = playerZ + dz * i + dx * ((rightBound + 1) * sideSign);

                if (leftRail) {
                    positions.add(new BlockPos(leftRailX, playerY, leftRailZ));
                }
                if (rightRail) {
                    positions.add(new BlockPos(rightRailX, playerY, rightRailZ));
                }
            }
        }
        positions.sort(Comparator.comparingDouble(p -> mc.player.distanceToSqr(Vec3.atLowerCornerOf(p))));
        return positions.toArray(new BlockPos[0]);
    }

    public static BlockPos[] getCardinalNukerPositions(int f, int b) {
        HighwayState state = HighwayState.get();
        int width = getPavementWidth();
        int height = 2;
        if (getHighwayMode() == BuildMode.Tunnel) height = 3;

        Direction8 direction = getPlayerInitialDirection();
        int dx, dz, start, end, step, sideSign;

        int playerX = mc.player.getBlockX();
        int playerY = state.getPlayerY();
        int playerZ = mc.player.getBlockZ();

        switch (direction) {
            case NORTH -> { dx = 0; dz = 1; start = b; end = -f; step = -1; sideSign = 1; playerX = state.getPlayerStartX();}
            case SOUTH -> { dx = 0; dz = 1; start = -b; end = f;  step = 1;  sideSign = -1; playerX = state.getPlayerStartX();}
            case EAST  -> { dx = 1; dz = 0; start = -b; end = f;  step = 1;  sideSign = 1; playerZ = state.getPlayerStartZ();}
            case WEST  -> { dx = 1; dz = 0; start = b;  end = -f; step = -1; sideSign = -1; playerZ = state.getPlayerStartZ();}
            default -> { return new BlockPos[0]; }
        }

        int leftBound, rightBound;
        if (width % 2 == 0) {
            leftBound = width / 2;
            rightBound = leftBound - 1;
        } else {
            leftBound = rightBound = (width - 1) / 2;
        }

        List<BlockPos> positions = new ArrayList<>();
        for (int i = start; i != end + step; i += step) {
            for (int j = 0; j <= height; j++) {
                // Pavement blocks
                for (int k = -leftBound; k <= rightBound; k++) {
                    int x = playerX + dx * i + dz * (k * sideSign);
                    int z = playerZ + dz * i + dx * (k * sideSign);
                    positions.add(new BlockPos(x, playerY + j, z));
                }

                // Rails
                if (getRemoveAboveRails() && j > 0) {
                    int leftRailX = playerX + dx * i + dz * ((-leftBound - 1) * sideSign);
                    int leftRailZ = playerZ + dz * i + dx * ((-leftBound - 1) * sideSign);
                    int rightRailX = playerX + dx * i + dz * ((rightBound + 1) * sideSign);
                    int rightRailZ = playerZ + dz * i + dx * ((rightBound + 1) * sideSign);
                    positions.add(new BlockPos(leftRailX, playerY + j, leftRailZ));
                    positions.add(new BlockPos(rightRailX, playerY + j, rightRailZ));

                }
            }
        }
        positions.sort(Comparator.comparingDouble(p -> mc.player.distanceToSqr(Vec3.atLowerCornerOf(p))));
        return positions.toArray(new BlockPos[0]);
    }

    public static BlockPos[] getCardinalCeilingPositions(int f, int b, boolean leftRail, boolean rightRail) {
        HighwayState state = HighwayState.get();
        boolean placeRails = getPlaceRails();
        int width = getPavementWidth();

        assert mc.player != null;
        int playerX = mc.player.getBlockX();
        int playerY = mc.player.getBlockY();
        int playerZ = mc.player.getBlockZ();

        int ceilingY = playerY + 3;

        // Calculate left/right bounds
        int leftBound, rightBound;
        if (width % 2 == 0) {
            leftBound = width / 2;
            rightBound = leftBound - 1;
        } else {
            leftBound = rightBound = (width - 1) / 2;
        }

        Direction8 direction = getPlayerInitialDirection();

        int dx, dz, start, end, step, sideSign;
        switch (direction) {
            case NORTH -> { dx = 0; dz = 1; start = b;  end = -f; step = -1; sideSign = 1; playerX = state.getPlayerStartX(); }
            case SOUTH -> { dx = 0; dz = 1; start = -b; end = f;  step = 1;  sideSign = -1; playerX = state.getPlayerStartX(); }
            case EAST  -> { dx = 1; dz = 0; start = -b; end = f;  step = 1;  sideSign = 1; playerZ = state.getPlayerStartZ(); }
            case WEST  -> { dx = 1; dz = 0; start = b;  end = -f; step = -1; sideSign = -1; playerZ = state.getPlayerStartZ(); }
            default -> { return new BlockPos[0]; }
        }

        List<BlockPos> positions = new ArrayList<>();

        for (int i = start; i != end + step; i += step) {

            for (int j = -leftBound; j <= rightBound; j++) {
                int x = playerX + dx * i + dz * (j * sideSign);
                int z = playerZ + dz * i + dx * (j * sideSign);
                positions.add(new BlockPos(x, ceilingY, z));
            }

            // rails
            if (placeRails) {
                if (leftRail) {
                    int x = playerX + dx * i + dz * ((-leftBound - 1) * sideSign);
                    int z = playerZ + dz * i + dx * ((-leftBound - 1) * sideSign);
                    positions.add(new BlockPos(x, ceilingY, z));
                }

                if (rightRail) {
                    int x = playerX + dx * i + dz * ((rightBound + 1) * sideSign);
                    int z = playerZ + dz * i + dx * ((rightBound + 1) * sideSign);
                    positions.add(new BlockPos(x, ceilingY, z));
                }
            }
        }
        positions.sort(Comparator.comparingDouble(p -> mc.player.distanceToSqr(Vec3.atLowerCornerOf(p))));
        return positions.toArray(new BlockPos[0]);
    }

    // ── diagonal coordinate helpers ──────────────────────────────────────────
    //
    // A diagonal highway uses two axes:
    //   u  (perpendicular) = inv(x,z) − K, where inv = x+z for NE-SW, x−z for NW-SE
    //   v  (along-axis)   = var(x,z),      where var = x−z for NE-SW, x+z for NW-SE
    //
    // The floor band is u ∈ [−HW, HW]; rail slots are at u = ±(HW+1).
    // Integer coordinates exist iff (u + K + v) is even (parity check).
    // Each full diagonal step changes v by ±2; intermediate v±1 rows fill the
    // alternating 4-block cross-sections that the old L-strip approach missed.

    /**
     * Appends every valid integer (x, y, z) block inside the (u,v) rectangle.
     * Pairs where (u + K + v) is odd are skipped — they do not land on integer coords.
     */
    private static void addDiagBand(int vMin, int vMax, int uMin, int uMax,
                                    int K, boolean isNESW, int y, List<BlockPos> out) {
        for (int v = vMin; v <= vMax; v++) {
            for (int u = uMin; u <= uMax; u++) {
                if (((u + K + v) & 1) != 0) continue;
                int x =  (u + K + v) >> 1;
                int z = isNESW ? (u + K - v) >> 1 : (v - u - K) >> 1;
                out.add(new BlockPos(x, y, z));
            }
        }
    }

    /** Shared setup for all three diagonal position functions. */
    private static int[] diagSetup(HighwayState state, int f, int b) {
        // returns {K, HW, vMin, vMax, py, isNESWflag}
        // null-safe anchor init is done by callers
        Direction8 dir = getPlayerInitialDirection();
        if (dir != NORTH_EAST && dir != SOUTH_WEST && dir != NORTH_WEST && dir != SOUTH_EAST)
            return null;

        int px = state.getPlayerX(), pz = state.getPlayerZ();
        boolean isNESW = (dir == NORTH_EAST || dir == SOUTH_WEST);

        var detected = state.getDetectedHighway();
        // K is the perpendicular centerline — pinned to the detected highway (anchor
        // fallback only when nothing is detected). This stays fixed while travelling.
        int K  = (detected != null) ? (int) detected.axisValue : (isNESW ? px + pz : px - pz);
        int HW = (getPavementWidth() - 1) / 2;

        // The along-highway coordinate v is taken from the LIVE player position, mirroring
        // getCardinalPositions (which adds the forward offset to mc.player.getBlockX/Z).
        // Using the frozen anchor here would make the forward scan window stop tracking the
        // player during an auto-bounce, so isHighwayClearForBounce would keep re-checking the
        // already-paved region behind the player and never see gaps/obstacles ahead.
        int lpx = mc.player.getBlockX(), lpz = mc.player.getBlockZ();
        int vPlayer     = isNESW ? (lpx - lpz) : (lpx + lpz);
        boolean vInc    = (dir == NORTH_EAST || dir == SOUTH_EAST);
        int vMin = vInc ? vPlayer - 2 * b : vPlayer - 2 * f;
        int vMax = vInc ? vPlayer + 2 * f : vPlayer + 2 * b;

        return new int[]{K, HW, vMin, vMax, state.getPlayerY(), isNESW ? 1 : 0};
    }

    public static BlockPos[] getDiagonalPositions(int f, int b, boolean leftRail, boolean rightRail) {
        HighwayState state = HighwayState.get();
        assert mc.player != null;
        if (state.getPlayerX() == null) state.setPlayerX(mc.player.getBlockX());
        if (state.getPlayerY() == null) state.setPlayerY(mc.player.getBlockY());
        if (state.getPlayerZ() == null) state.setPlayerZ(mc.player.getBlockZ());

        int[] s = diagSetup(state, f, b);
        if (s == null) return new BlockPos[0];
        int K = s[0], HW = s[1], vMin = s[2], vMax = s[3], py = s[4];
        boolean isNESW = s[5] == 1;

        List<BlockPos> positions = new ArrayList<>();

        // Floor: all positions in the diagonal band
        addDiagBand(vMin, vMax, -HW, HW, K, isNESW, py - 1, positions);

        // Rails: one step outside the floor band.
        // "left" rail aligns with the +Z extension of the old left strip:
        //   NE-SW → u > 0 (southeast side);  NW-SE → u < 0 (southwest side).
        if (getPlaceRails()) {
            int leftU  = isNESW ?  (HW + 1) : -(HW + 1);
            int rightU = isNESW ? -(HW + 1) :  (HW + 1);
            if (leftRail)  addDiagBand(vMin, vMax, leftU,  leftU,  K, isNESW, py, positions);
            if (rightRail) addDiagBand(vMin, vMax, rightU, rightU, K, isNESW, py, positions);
        }

        positions.sort(Comparator.comparingDouble(p -> mc.player.distanceToSqr(Vec3.atLowerCornerOf(p))));
        return positions.toArray(new BlockPos[0]);
    }

    public static BlockPos[] getDiagonalCeilingPositions(int f, int b, boolean leftRail, boolean rightRail) {
        HighwayState state = HighwayState.get();
        assert mc.player != null;
        if (state.getPlayerX() == null) state.setPlayerX(mc.player.getBlockX());
        if (state.getPlayerY() == null) state.setPlayerY(mc.player.getBlockY());
        if (state.getPlayerZ() == null) state.setPlayerZ(mc.player.getBlockZ());

        int[] s = diagSetup(state, f, b);
        if (s == null) return new BlockPos[0];
        int K = s[0], HW = s[1], vMin = s[2], vMax = s[3], py = s[4];
        boolean isNESW = s[5] == 1;
        int ceilingY = py + 3;

        List<BlockPos> positions = new ArrayList<>();
        addDiagBand(vMin, vMax, -HW, HW, K, isNESW, ceilingY, positions);

        if (getPlaceRails()) {
            int leftU  = isNESW ?  (HW + 1) : -(HW + 1);
            int rightU = isNESW ? -(HW + 1) :  (HW + 1);
            if (leftRail)  addDiagBand(vMin, vMax, leftU,  leftU,  K, isNESW, ceilingY, positions);
            if (rightRail) addDiagBand(vMin, vMax, rightU, rightU, K, isNESW, ceilingY, positions);
        }

        positions.sort(Comparator.comparingDouble(p -> mc.player.distanceToSqr(Vec3.atLowerCornerOf(p))));
        return positions.toArray(new BlockPos[0]);
    }

    public static BlockPos[] getDiagonalNukerPositions(int f, int b) {
        HighwayState state = HighwayState.get();
        int height = 2;
        if (getHighwayMode() == BuildMode.Tunnel) height = 3;

        if (state.getPlayerX() == null) state.setPlayerX(mc.player.getBlockX());
        if (state.getPlayerY() == null) state.setPlayerY(mc.player.getBlockY());
        if (state.getPlayerZ() == null) state.setPlayerZ(mc.player.getBlockZ());

        int[] s = diagSetup(state, f, b);
        if (s == null) return new BlockPos[0];
        int K = s[0], HW = s[1], vMin = s[2], vMax = s[3], py = s[4];
        boolean isNESW = s[5] == 1;

        List<BlockPos> positions = new ArrayList<>();
        for (int j = 0; j <= height; j++) {
            addDiagBand(vMin, vMax, -HW, HW, K, isNESW, py + j, positions);
            if (getRemoveAboveRails() && j > 0) {
                addDiagBand(vMin, vMax, -(HW + 1), -(HW + 1), K, isNESW, py + j, positions);
                addDiagBand(vMin, vMax,  (HW + 1),  (HW + 1), K, isNESW, py + j, positions);
            }
        }

        positions.sort(Comparator.comparingDouble(p -> mc.player.distanceToSqr(Vec3.atLowerCornerOf(p))));
        return positions.toArray(new BlockPos[0]);
    }

    public static BlockPos[] getDiggingBlocksBehindPlayer() {
        HighwayState state = HighwayState.get();
        int width = getPavementWidth();
        int leftBound = 0;
        int rightBound = 0;

        if (getPlayerInitialDirection() == null) return new BlockPos[0];
        assert mc.player != null;
        if (state.getPlayerX() == null) state.setPlayerX(mc.player.getBlockX());
        if (state.getPlayerY() == null) state.setPlayerY(mc.player.getBlockY());
        if (state.getPlayerZ() == null) state.setPlayerZ(mc.player.getBlockZ());

        // if the width is even -> player stands on the right block, meaning left side is 1 block wider
        if (width % 2 == 0) leftBound = ((width) / 2) + 1;
        rightBound = leftBound - 1;
        // if the width is uneven -> symmetrical so
        if (width % 2 != 0) leftBound = rightBound = ((width - 1) / 2) + 1;

        int height = 2;
        int length = 4;

        return switch (getPlayerInitialDirection()) {
            case NORTH -> {
                List<BlockPos> positions = new ArrayList<>();
                // check rail positions if allowed
                if (getRemoveAboveRails()) {
                    for (int i = length; i > 0; i--) {
                        // from left to right + rails (because above)
                        for (int k = 0; k < height; k++) {
                            positions.add(new BlockPos(state.getPlayerX() - leftBound, state.getPlayerY() + k + 1, mc.player.getBlockZ() + i));
                            positions.add(new BlockPos(state.getPlayerX() + rightBound, state.getPlayerY() + k + 1, mc.player.getBlockZ() + i));
                        }
                    }
                }
                // normal positions in between rails, from above floor till roof
                for (int i = length; i > 0; i--) {
                    for (int j = -leftBound + 1; j < rightBound; j++) {
                        for (int k = 0; k <= height; k++) {
                            positions.add(new BlockPos(state.getPlayerX() + j, state.getPlayerY() + k, mc.player.getBlockZ() + i));
                        }
                    }
                }
                yield positions.toArray(new BlockPos[0]);
            }
            case EAST -> {
                List<BlockPos> positions = new ArrayList<>();
                // check rail positions if allowed
                if (getRemoveAboveRails()) {
                    for (int i = -length; i < 0; i++) {
                        // from left to right + rails (because above)
                        for (int k = 0; k < height; k++) {
                            positions.add(new BlockPos(state.getPlayerX() + i, state.getPlayerY() + k + 1, mc.player.getBlockZ() - leftBound));
                            positions.add(new BlockPos(state.getPlayerX() + i, state.getPlayerY() + k + 1, mc.player.getBlockZ() + rightBound));
                        }
                    }
                }
                // normal positions in between rails, from above floor till roof
                for (int i = -length; i < 0; i++) {
                    for (int j = -leftBound + 1; j < rightBound; j++) {
                        for (int k = 0; k <= height; k++) {
                            positions.add(new BlockPos(mc.player.getBlockX() + i, state.getPlayerY() + k, state.getPlayerZ() + j));
                        }
                    }
                }
                yield positions.toArray(new BlockPos[0]);
            }
            case SOUTH -> {
                List<BlockPos> positions = new ArrayList<>();
                // check rail positions if allowed
                if (getRemoveAboveRails()) {
                    for (int i = -length; i < 0; i++) {
                        for (int k = 0; k < height; k++) {
                            positions.add(new BlockPos(state.getPlayerX() + leftBound, state.getPlayerY() + k + 1, mc.player.getBlockZ() + i));
                            positions.add(new BlockPos(state.getPlayerX() - rightBound, state.getPlayerY() + k + 1, mc.player.getBlockZ() + i));
                        }
                    }
                }
                // normal positions in between rails, from above floor till roof
                for (int i = -length; i < 0; i++) {
                    for (int j = leftBound - 1; j > -rightBound; j--) {
                        for (int k = 0; k <= height; k++) {
                            positions.add(new BlockPos(state.getPlayerX() + j, state.getPlayerY() + k, mc.player.getBlockZ() + i));
                        }
                    }
                }
                yield positions.toArray(new BlockPos[0]);
            }
            case WEST -> {
                List<BlockPos> positions = new ArrayList<>();
                // check rail positions if allowed
                if (getRemoveAboveRails()) {
                    for (int i = length; i > 0; i--) {
                        // from left to right + rails (because above)
                        for (int k = 0; k < height; k++) {
                            positions.add(new BlockPos(mc.player.getBlockX() + i, state.getPlayerY() + k + 1, state.getPlayerZ() + leftBound));
                            positions.add(new BlockPos(mc.player.getBlockX() + i, state.getPlayerY() + k + 1, state.getPlayerZ() - rightBound));
                        }
                    }
                }
                // normal positions in between rails, from above floor till roof
                for (int i = length; i > 0; i--) {
                    for (int j = leftBound - 1; j > -rightBound; j--) {
                        for (int k = 0; k <= height; k++) {
                            positions.add(new BlockPos(mc.player.getBlockX() + i, state.getPlayerY() + k, state.getPlayerZ() + j));
                        }
                    }
                }
                yield positions.toArray(new BlockPos[0]);
            }
            default -> new BlockPos[0];
        };
    }

    public static BlockPos[] getBlocksBehindPlayer() {
        HighwayState state = HighwayState.get();
        int width = getPavementWidth();
        int leftBound = 0;
        int rightBound = 0;

        if (getPlayerInitialDirection() == null) return new BlockPos[0];
        assert mc.player != null;

        if (state.getPlayerX() == null) state.setPlayerX(mc.player.getBlockX());
        if (state.getPlayerY() == null) state.setPlayerY(mc.player.getBlockY());
        if (state.getPlayerY() == null) state.setPlayerZ(mc.player.getBlockZ());

        // if the width is even -> player stands on the right block, meaning left side is 1 block wider
        if (width % 2 == 0) leftBound = (width) / 2;
        rightBound = leftBound - 1;
        // if the width is uneven -> symmetrical so
        if (width % 2 != 0) leftBound = rightBound = (width - 1) / 2;

        return switch (getPlayerInitialDirection()) {
            case NORTH -> {
                List<BlockPos> positions = new ArrayList<>();
                for (int i = 4; i <= 7; i++) {
                    int z = state.getPlayerZ() + i;
                    for (int j = -leftBound; j < rightBound; j++) {
                        positions.add(new BlockPos(state.getPlayerX() + j, state.getPlayerY() - 1, z));
                    }
                    // add rails to the positions if enabled
                    if (getPlaceRails()) {
                        positions.add(new BlockPos(state.getPlayerX() - leftBound - 1, state.getPlayerY(), z));
                        positions.add(new BlockPos(state.getPlayerX() + rightBound + 1, state.getPlayerY(), z));
                    }
                }
                yield positions.toArray(new BlockPos[0]);
            }
            case EAST -> {
                List<BlockPos> positions = new ArrayList<>();
                for (int i = 4; i <= 7; i++) {
                    int x = state.getPlayerX() - i;
                    for (int j = -leftBound; j < rightBound; j++) {
                        positions.add(new BlockPos(x, state.getPlayerY() - 1, state.getPlayerZ() + j));
                    }
                    // add rails to the positions if enabled
                    if (getPlaceRails()) {
                        positions.add(new BlockPos(x, state.getPlayerY(), state.getPlayerZ() - leftBound - 1));
                        positions.add(new BlockPos(x, state.getPlayerY(), state.getPlayerZ() + rightBound + 1));
                    }
                }
                yield positions.toArray(new BlockPos[0]);
            }
            case SOUTH -> {
                List<BlockPos> positions = new ArrayList<>();
                // 3 blocks behind the player, 2 blocks in front
                for (int i = 4; i <= 7; i++) {
                    int z = state.getPlayerZ() - i;
                    for (int j = leftBound; j > -rightBound; j--) {
                        positions.add(new BlockPos(state.getPlayerX() + j, state.getPlayerY() - 1, z));
                    }
                    // add rails to the positions if enabled
                    if (getPlaceRails()) {
                        positions.add(new BlockPos(state.getPlayerX() + leftBound + 1, state.getPlayerY(), z));
                        positions.add(new BlockPos(state.getPlayerX() - rightBound - 1, state.getPlayerY(), z));
                    }
                }
                yield positions.toArray(new BlockPos[0]);
            }
            case WEST -> {
                List<BlockPos> positions = new ArrayList<>();
                // 3 blocks behind the player, 2 blocks in front
                for (int i = 4; i <= 7; i++) {
                    int x = state.getPlayerX() + i;
                    for (int j = leftBound; j > -rightBound; j--) {
                        positions.add(new BlockPos(x, state.getPlayerY() - 1, state.getPlayerZ() + j));
                    }
                    // add rails to the positions if enabled
                    if (getPlaceRails()) {
                        positions.add(new BlockPos(x, state.getPlayerY(), state.getPlayerZ() + leftBound + 1));
                        positions.add(new BlockPos(x, state.getPlayerY(), state.getPlayerZ() - rightBound - 1));
                    }
                }
                yield positions.toArray(new BlockPos[0]);
            }
            default -> new BlockPos[0];
        };
    }

    public static BlockPos[] getCardinalBlocksAhead() {
        HighwayState state = HighwayState.get();
        int width = getPavementWidth();
        int leftBound = 0;
        int rightBound = 0;

        if (getPlayerInitialDirection() == null) return new BlockPos[0];
        assert mc.player != null;
        if (state.getPlayerX() == null) state.setPlayerX(mc.player.getBlockX());
        if (state.getPlayerY() == null) state.setPlayerY(mc.player.getBlockY());
        if (state.getPlayerZ() == null) state.setPlayerZ(mc.player.getBlockZ());

        // if the width is even -> player stands on the right block, meaning left side is 1 block wider
        if (width % 2 == 0) leftBound = ((width) / 2) + 1;
        rightBound = leftBound - 1;
        // if the width is uneven -> symmetrical so
        if (width % 2 != 0) leftBound = rightBound = ((width - 1) / 2) + 1;

        int height = 0;
        if (getHighwayMode() == BuildMode.Pave) height = 3;
        if (getHighwayMode() == BuildMode.Tunnel) height = 4;

        return switch (getPlayerInitialDirection()) {
            case NORTH -> {
                List<BlockPos> positions = new ArrayList<>();
                // check rail positions if allowed
                if (getRemoveAboveRails()) {
                    for (int i = 0; i > -10; i--) {
                        // from left to right + rails (because above)
                        for (int k = 0; k < height; k++) {
                            positions.add(new BlockPos(state.getPlayerX() - leftBound - 1, state.getPlayerY() + k + 1, mc.player.getBlockZ() + i));
                            positions.add(new BlockPos(state.getPlayerX() + rightBound + 1, state.getPlayerY() + k + 1, mc.player.getBlockZ() + i));
                            positions.add(new BlockPos(state.getPlayerX() - leftBound, state.getPlayerY() + k + 1, mc.player.getBlockZ() + i));
                            positions.add(new BlockPos(state.getPlayerX() + rightBound, state.getPlayerY() + k + 1, mc.player.getBlockZ() + i));
                        }
                    }
                }
                // normal positions in between rails, from above floor till roof
                for (int i = 0; i >= -10; i--) {
                    for (int j = -leftBound; j < rightBound; j++) {
                        for (int k = 0; k <= height; k++) {
                            positions.add(new BlockPos(state.getPlayerX() + j, state.getPlayerY() + k, mc.player.getBlockZ() + i));
                        }
                    }
                }
                yield positions.toArray(new BlockPos[0]);
            }
            case EAST -> {
                List<BlockPos> positions = new ArrayList<>();
                // check rail positions if allowed
                for (int i = 10; i >= 0; i--) {
                    // from left to right + rails (because above)
                    for (int k = 0; k < height; k++) {
                        positions.add(new BlockPos(mc.player.getBlockX() + i, state.getPlayerY() + k + 1, mc.player.getBlockZ() - leftBound - 1));
                        positions.add(new BlockPos(mc.player.getBlockX() + i, state.getPlayerY() + k + 1, mc.player.getBlockZ() + rightBound + 1));
                        positions.add(new BlockPos(mc.player.getBlockX() + i, state.getPlayerY() + k + 1, mc.player.getBlockZ() - leftBound));
                        positions.add(new BlockPos(mc.player.getBlockX() + i, state.getPlayerY() + k + 1, mc.player.getBlockZ() + rightBound));
                    }
                }
                // normal positions in between rails, from above floor till roof
                for (int i = 10; i >= 0; i--) {
                    for (int j = -leftBound + 1; j < rightBound; j++) {
                        for (int k = 0; k <= height; k++) {
                            positions.add(new BlockPos(mc.player.getBlockX() + i, state.getPlayerY() + k, state.getPlayerZ() + j));
                        }
                    }
                }
                yield positions.toArray(new BlockPos[0]);
            }
            case SOUTH -> {
                List<BlockPos> positions = new ArrayList<>();
                // check rail positions if allowed
                if (getRemoveAboveRails()) {
                    for (int i = 10; i >= 0; i--) {
                        for (int k = 0; k < height; k++) {
                            positions.add(new BlockPos(state.getPlayerX() + leftBound, state.getPlayerY() + k + 1, mc.player.getBlockZ() + i));
                            positions.add(new BlockPos(state.getPlayerX() - rightBound, state.getPlayerY() + k + 1, mc.player.getBlockZ() + i));
                            positions.add(new BlockPos(state.getPlayerX() + leftBound + 1, state.getPlayerY() + k + 1, mc.player.getBlockZ() + i));
                            positions.add(new BlockPos(state.getPlayerX() - rightBound - 1, state.getPlayerY() + k + 1, mc.player.getBlockZ() + i));
                        }
                    }
                }
                // normal positions in between rails, from above floor till roof
                for (int i = 10; i >= 0; i--) {
                    for (int j = leftBound; j > -rightBound; j--) {
                        for (int k = 0; k <= height; k++) {
                            positions.add(new BlockPos(state.getPlayerX() + j, state.getPlayerY() + k, mc.player.getBlockZ() + i));
                        }
                    }
                }
                yield positions.toArray(new BlockPos[0]);
            }
            case WEST -> {
                List<BlockPos> positions = new ArrayList<>();
                // check rail positions if allowed
                if (getRemoveAboveRails()) {
                    for (int i = -10; i <= 0; i++) {
                        // from left to right + rails (because above)
                        for (int k = 0; k < height; k++) {
                            positions.add(new BlockPos(mc.player.getBlockX() + i, state.getPlayerY() + k + 1, state.getPlayerZ() + leftBound));
                            positions.add(new BlockPos(mc.player.getBlockX() + i, state.getPlayerY() + k + 1, state.getPlayerZ() - rightBound));
                            positions.add(new BlockPos(mc.player.getBlockX() + i, state.getPlayerY() + k + 1, state.getPlayerZ() + leftBound + 1));
                            positions.add(new BlockPos(mc.player.getBlockX() + i, state.getPlayerY() + k + 1, state.getPlayerZ() - rightBound - 1));
                        }
                    }
                }
                // normal positions in between rails, from above floor till roof
                for (int i = -10; i <= 0; i++) {
                    for (int j = leftBound; j > -rightBound; j--) {
                        for (int k = 0; k <= height; k++) {
                            positions.add(new BlockPos(mc.player.getBlockX() + i, state.getPlayerY() + k, state.getPlayerZ() + j));
                        }
                    }
                }
                yield positions.toArray(new BlockPos[0]);
            }
            default -> new BlockPos[0];
        };
    }

    public static BlockPos[] getDiagonalBlocksAhead() {
        HighwayState state = HighwayState.get();
        int width = getPavementWidth();
        int leftBound = 0, rightBound = 0;
        int height = 0;
        if (getHighwayMode() == BuildMode.Pave) height = 3;
        if (getHighwayMode() == BuildMode.Tunnel) height = 4;

        // if the width is even -> player stands on the right block, meaning left side is 1 block wider
        if (width % 2 == 0) leftBound = (width) / 2;
        rightBound = leftBound - 1;
        // if the width is uneven -> symmetrical so
        if (width % 2 != 0) leftBound = rightBound = (width - 1) / 2;

        assert mc.player != null;
        if (state.getPlayerX() == null) state.setPlayerX(mc.player.getBlockX());
        if (state.getPlayerY() == null) state.setPlayerY(mc.player.getBlockY());
        if (state.getPlayerZ() == null) state.setPlayerZ(mc.player.getBlockZ());

        Direction8 direction = getPlayerInitialDirection();
        return switch (direction) {
            case NORTH_WEST -> {
                List<BlockPos> positions = new ArrayList<>();
                for (int i = -8; i <= -3; i++) {
                    for (int j = 0; j <= height; j++) {
                        for (int left = leftBound; left > 0; left--) {
                            positions.add(new BlockPos(state.getPlayerX() + i, state.getPlayerY() + j, state.getPlayerZ() + left + i));
                        }
                        if (j > 0) {
                            positions.add(new BlockPos(state.getPlayerX() + i, state.getPlayerY() + j, state.getPlayerZ() + leftBound + 1 + i));
                            positions.add(new BlockPos(state.getPlayerX() + i, state.getPlayerY() + j, state.getPlayerZ() + leftBound + 2 + i));
                        }
                        for (int right = rightBound; right >= 0; right--) {
                            positions.add(new BlockPos(state.getPlayerX() + right + i, state.getPlayerY() + j, state.getPlayerZ() + i));
                        }
                        if (j > 0) {
                            positions.add(new BlockPos(state.getPlayerX() + rightBound + 1 + i, state.getPlayerY() + j, state.getPlayerZ() + i));
                            positions.add(new BlockPos(state.getPlayerX() + rightBound + 2 + i, state.getPlayerY() + j, state.getPlayerZ() + i));
                        }
                    }
                }
                yield positions.toArray(new BlockPos[0]);
            }

            case NORTH_EAST -> {
                List<BlockPos> positions = new ArrayList<>();
                for (int i = -8; i <= -3; i++) {
                    for (int j = 0; j <= height; j++) {
                        for (int left = leftBound; left > 0; left--) {
                            positions.add(new BlockPos(state.getPlayerX() - i, state.getPlayerY() + j, state.getPlayerZ() + left + i));
                        }
                        if (j > 0) {
                            positions.add(new BlockPos(state.getPlayerX() - i, state.getPlayerY() + j, state.getPlayerZ() + leftBound + 1 + i));
                            positions.add(new BlockPos(state.getPlayerX() - i, state.getPlayerY() + j, state.getPlayerZ() + leftBound + 2 + i));
                        }
                        for (int right = rightBound; right >= 0; right--) {
                            positions.add(new BlockPos(state.getPlayerX() - right - i, state.getPlayerY() + j, state.getPlayerZ() + i));
                        }
                        if (j > 0) {
                            positions.add(new BlockPos(state.getPlayerX() - rightBound - 1 - i, state.getPlayerY() + j, state.getPlayerZ() + i));
                            positions.add(new BlockPos(state.getPlayerX() - rightBound - 2 - i, state.getPlayerY() + j, state.getPlayerZ() + i));
                        }
                    }
                }
                yield positions.toArray(new BlockPos[0]);
            }

            case SOUTH_EAST -> {
                List<BlockPos> positions = new ArrayList<>();
                for (int i = -8; i <= -3; i++) {
                    for (int j = 0; j <= height; j++) {
                        for (int left = leftBound; left > 0; left--) {
                            positions.add(new BlockPos(state.getPlayerX() - i, state.getPlayerY() + j, state.getPlayerZ() - left - i));
                        }
                        if (j > 0) {
                            positions.add(new BlockPos(state.getPlayerX() - i, state.getPlayerY() + j, state.getPlayerZ() - leftBound - 1 - i));
                            positions.add(new BlockPos(state.getPlayerX() - i, state.getPlayerY() + j, state.getPlayerZ() - leftBound - 2 - i));
                        }
                        for (int right = rightBound; right >= 0; right--) {
                            positions.add(new BlockPos(state.getPlayerX() - right - i, state.getPlayerY() + j, state.getPlayerZ() - i));
                        }
                        if (j > 0) {
                            positions.add(new BlockPos(state.getPlayerX() - rightBound - 1 - i, state.getPlayerY() + j, state.getPlayerZ() - i));
                            positions.add(new BlockPos(state.getPlayerX() - rightBound - 2 - i, state.getPlayerY() + j, state.getPlayerZ() - i));
                        }
                    }
                }
                yield positions.toArray(new BlockPos[0]);
            }

            case SOUTH_WEST -> {
                List<BlockPos> positions = new ArrayList<>();
                for (int i = -8; i <= -3; i++) {
                    for (int j = 0; j <= height; j++) {
                        for (int left = leftBound; left > 0; left--) {
                            positions.add(new BlockPos(state.getPlayerX() + i, state.getPlayerY() + j, state.getPlayerZ() - left - i));
                        }
                        if (j > 0) {
                            positions.add(new BlockPos(state.getPlayerX() + i, state.getPlayerY() + j, state.getPlayerZ() - leftBound - 1 - i));
                            positions.add(new BlockPos(state.getPlayerX() + i, state.getPlayerY() + j, state.getPlayerZ() - leftBound - 2 - i));
                        }
                        for (int right = rightBound; right >= 0; right--) {
                            positions.add(new BlockPos(state.getPlayerX() + right + i, state.getPlayerY() + j, state.getPlayerZ() - i));
                        }
                        if (j > 0) {
                            positions.add(new BlockPos(state.getPlayerX() + rightBound + 1 + i, state.getPlayerY() + j, state.getPlayerZ() - i));
                            positions.add(new BlockPos(state.getPlayerX() + rightBound + 2 + i, state.getPlayerY() + j, state.getPlayerZ() - i));
                        }
                    }
                }
                yield positions.toArray(new BlockPos[0]);
            }
            default -> new BlockPos[0];
        };
    }
}
