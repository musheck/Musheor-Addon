// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils;

import meteordevelopment.meteorclient.systems.modules.Modules;
import musheor.modules.automation.HighwayBuilder;
import musheor.utils.WorldUtils.Direction8;
import musheor.utils.internal.HighwayState;
import net.minecraft.world.item.Items;

import static meteordevelopment.meteorclient.MeteorClient.mc;
import static musheor.modules.automation.HighwayBuilder.*;
import static musheor.utils.manager.InventoryManager.countItemsInInventory;
import static musheor.utils.WorldUtils.*;
import static musheor.utils.WorldUtils.Direction8.*;

public class StatsHandler {
    public static String calculatePercentage(int sectionSize) {
        double distanceLeft = getDistanceLeft(sectionSize);
        double percentage = ((sectionSize - distanceLeft) / sectionSize) * 100.0;
        return String.format("%.2f", percentage);
    }

    public static int distanceTravelled = 0;

    public static int getDistance() {
        Direction8 direction = getPlayerInitialDirection();
        assert mc.player != null;
        int distanceTravelled = 0;

        if (direction == NORTH || direction == SOUTH) {
            distanceTravelled = Math.abs(mc.player.getBlockZ()) - Math.abs(HighwayState.get().getPlayerStartZ());
        } else if (direction == EAST || direction == WEST) {
            distanceTravelled = Math.abs(mc.player.getBlockX()) - Math.abs(HighwayState.get().getPlayerStartX());
        }

        if (direction == NORTH_EAST || direction == NORTH_WEST || direction == SOUTH_EAST || direction == SOUTH_WEST) {
            distanceTravelled = Math.abs(Math.abs(mc.player.getBlockX()) - (Math.abs(HighwayState.get().getPlayerStartX())));
        }
        return Math.abs(distanceTravelled);
    }

    public static int getDistanceTravelled() {
        if (Modules.get().get(HighwayBuilder.class).isActive()) {
            distanceTravelled = getDistance(); // Update distanceTravelled
        }
        return distanceTravelled; // Return the last saved distance
    }

    public static double getPlacingSpeed() {
        if (!Modules.get().get(HighwayBuilder.class).isActive()) return -1.0;

        double obsidianPlaced = HighwayState.get().getObsidianPlaced();
        double ticksPassed = HighwayState.get().getTickCounter();

        if (obsidianPlaced == 0 || ticksPassed == 0) return 0.0; // Avoid division by zero

        return obsidianPlaced / (ticksPassed / 20.0);
    }

    public static double getBreakSpeed() {
        if (!Modules.get().get(HighwayBuilder.class).isActive()) return -1.0;
        HighwayState state = HighwayState.get();

        double blocksBroken = state.getObsidianMined() + state.getNetherrackMined() + state.getEchestsBroken();
        double ticksPassed = state.getTickCounter();

        if (blocksBroken == 0 || ticksPassed == 0) return 0.0; // Avoid division by zero
        return blocksBroken / (ticksPassed / 20.0);
    }

    public static int getMaterialsLeft() {
        return (countItemsInInventory(Items.ENDER_CHEST) * 8) + countItemsInInventory(Items.OBSIDIAN);
    }

    public static double getAverageSpeed(double distanceTravelled, double ticksPassed) {
        double secondsPassed = ticksPassed / 20;
        if (secondsPassed <= 0) return 0; // prevent division by zero
        return distanceTravelled / secondsPassed;
    }

    public static double getETA(int sectionSize) {
        HighwayState state = HighwayState.get();
        if (getDistanceTravelled() < 1 || state.getTickCounter() < 1) return 0;
        long remainingDistance = getDistanceLeft(sectionSize);
        long distanceTravelled = getDistanceTravelled();
        long distancePerSecond = getDistanceTravelled() / (state.getTickCounter() / 20);

        if (distanceTravelled <= 1) return (long) -2.0; // To display "Waiting..."
        if (state.getTickCounter() <= 200) return (long) -1.0; // To display "Calculating..."

        return remainingDistance / getAverageSpeed(distanceTravelled, state.getTickCounter());
    }

    // TODO:Replace with distance left based on the materials the user has (only if paving).
    public static int getDistanceLeft(int sectionSize) {
        assert mc.player != null;
        Direction8 direction = getPlayerInitialDirection();
        int blockCoordinate;

        switch (direction) {
            case NORTH, SOUTH -> blockCoordinate = mc.player.getBlockZ();
            case EAST, WEST, NORTH_EAST, NORTH_WEST, SOUTH_EAST, SOUTH_WEST -> blockCoordinate = mc.player.getBlockX();
            case null, default -> blockCoordinate = 0;
        }

        int sectionStart = Math.floorDiv(blockCoordinate, sectionSize) * sectionSize;
        int sectionEnd = sectionStart + sectionSize;

        // Reverse the sections for SOUTH and WEST
        if (direction == SOUTH || direction == WEST || direction == NORTH_EAST || direction == SOUTH_EAST) {
            sectionStart = sectionEnd;
        }

        int blocksLeft = sectionStart - blockCoordinate;

        return Math.abs(blocksLeft);
    }

    public static String formatCount(int value) {
        if (value >= 1_000_000) return String.format("%.2fm", value / 1_000_000.0);
        if (value >= 1_000)     return String.format("%.2fk", value / 1_000.0);
        return String.valueOf(value);
    }

    public static String formatPlacementsPerSecond(double placementsPerSecond) {
        if (placementsPerSecond == -1.0) return "Waiting...";

        return String.format("%.2f blocks / s", placementsPerSecond);
    }

    public static String formatPlacementsPerHour(double placementsPerSecond) {
        if (placementsPerSecond == -1.0) return "Waiting...";

        return String.format("%.2f blocks / h", placementsPerSecond * 3600);
    }

    public static String formatDistancePerSecond(int distanceTravelled) {
        if (distanceTravelled < 1) return "Waiting...";

        return String.format("%.2f blocks / s", (float) getAverageSpeed(distanceTravelled, HighwayState.get().getTickCounter()));
    }

    public static String formatDistancePerHour(int distanceTravelled) {
        if (distanceTravelled < 1) return "Waiting...";

        return String.format("%.2f blocks / h", (float) getAverageSpeed(distanceTravelled, HighwayState.get().getTickCounter()) * 3600);
    }

    public static String formatBreakingPerSecond(double breakingPerSecond) {
        if (breakingPerSecond == -1.0) return "Waiting...";

        return String.format("%.2f blocks / s", breakingPerSecond);
    }

    public static String formatTimeBeforeRefill() {
        if (getPlacingSpeed() == -1.0) return "Waiting...";

        long timeLeft = (long) (getMaterialsLeft() / getPlacingSpeed());

        long hours = timeLeft / 3600;
        long minutes = (timeLeft % 3600) / 60;
        long seconds = timeLeft % 60;
        return String.format("%d:%02d:%02d", hours, minutes, seconds);
    }

    public static String formatTimeBeforeSection(int sectionSize) {
        if (getPlacingSpeed() == -1.0) return "Waiting...";

        long timeLeft = (long) (getDistanceLeft(sectionSize) / getAverageSpeed(getDistanceTravelled(), HighwayState.get().getTickCounter()));
        long hours = timeLeft / 3600;
        long minutes = (timeLeft % 3600) / 60;
        long seconds = timeLeft % 60;
        return String.format("%d:%02d:%02d", hours, minutes, seconds);
    }

    public static String formatTime(long ticks) {
        if (ticks == -1) return "Calculating...";
        if (ticks == -2) return "Waiting...";

        long totalSeconds = ticks / 20;
        long hours = totalSeconds / 3600;
        long minutes = (totalSeconds % 3600) / 60;
        long seconds = totalSeconds % 60;
        return String.format("%d:%02d:%02d", hours, minutes, seconds);
    }
}
