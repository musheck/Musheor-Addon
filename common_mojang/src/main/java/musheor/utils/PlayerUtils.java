// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils;

import net.minecraft.world.phys.Vec3;
import meteordevelopment.meteorclient.systems.modules.misc.AutoReconnect;
import meteordevelopment.meteorclient.systems.modules.movement.AutoWalk;
import musheor.compat.VersionHelper;
import musheor.modules.automation.HighwayBuilder;
import musheor.modules.automation.HighwayBuilder.Mode;
import musheor.utils.WorldUtils.Direction8;
import musheor.utils.internal.HighwayState;
import musheor.utils.internal.PathingHelper;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.render.FreeLook;
import meteordevelopment.meteorclient.utils.misc.input.Input;
import meteordevelopment.meteorclient.utils.player.ChatUtils;
import musheor.modules.automation.GatherItem;
import musheor.utils.system.MusheorSystem;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;

import static meteordevelopment.meteorclient.utils.player.PlayerUtils.squaredDistance;
import static musheor.modules.automation.HighwayBuilder.*;
import static musheor.modules.tech.MessageInteract.randomString;
import static musheor.utils.WorldUtils.Direction8.*;
import static musheor.utils.WorldUtils.*;


public class PlayerUtils {
    private static final Minecraft mc = Minecraft.getInstance();

    public static boolean isWithinReach(double x, double y, double z) {
        return squaredDistance(mc.player.getX(), mc.player.getEyeY(), mc.player.getZ(), x, y, z) <= mc.player.blockInteractionRange() * mc.player.blockInteractionRange();
    }

    public static boolean isCenterWithinReach(BlockPos blockPos) {
        return isWithinReach(Vec3.atCenterOf(blockPos).x(), Vec3.atCenterOf(blockPos).y(), Vec3.atCenterOf(blockPos).z());
    }

    public static void cancelBaritone() {
        PathingHelper.cancel();
    }

    public static void disconnect(String reason) {
        assert mc.player != null;
        MutableComponent text = Component.literal("[Musheor]: " + reason);

        if (Modules.get().get(AutoReconnect.class).isActive()) Modules.get().get(AutoReconnect.class).toggle();
        mc.player.connection.handleDisconnect(new ClientboundDisconnectPacket(text));
    }

    public static void toggleAutoWalk(boolean active) {
        if (getMode() == Mode.Auto) {
            Module autoWalk = Modules.get().get(AutoWalk.class);

            if (active && !autoWalk.isActive()) autoWalk.toggle();
            if (!active && autoWalk.isActive()) autoWalk.toggle();
        }
    }

    public static void setPressed(KeyMapping key, boolean pressed) {
        key.setDown(pressed);
        Input.setKeyState(key, pressed);
    }

    public static void unpress() {
        setPressed(mc.options.keyUp, false);
        setPressed(mc.options.keyDown, false);
        setPressed(mc.options.keyLeft, false);
        setPressed(mc.options.keyRight, false);
        setPressed(mc.options.keyJump, false);
    }

    public static void disableHighwayBuilder() {
        disableModules();
        Module BetterHighwayBuilder = Modules.get().get(HighwayBuilder.class);
        BetterHighwayBuilder.toggle();
    }

    public static void startFreeLook() {
        if(mc.player != null && mc.level != null){
            setModuleSetting(FreeLook.class, "mode", FreeLook.Mode.Camera);
            setModuleSetting(FreeLook.class, "camera-sensitivity", 8.0);
            setModuleSetting(FreeLook.class, "arrows-control-opposite", false);

            // To get a good look at the player in FreeLook
            mc.player.setXRot(15);
            Modules.get().get(FreeLook.class).toggle();
        }
    }

    public static <M extends Module, T> void setModuleSetting(Class<M> module, String setting, T value) {
        if (Modules.get().get(module) != null) {
            Setting<?> s = Modules.get().get(module).settings.get(setting);
            if (Modules.get().get(module).settings.get(setting) != null) {
                try {
                    switch (value) {
                        case Integer integer -> ((IntSetting) s).set(integer);
                        case Double d -> ((DoubleSetting) s).set(d);
                        case String string -> ((StringSetting) s).set(string);
                        case Boolean bool -> ((BoolSetting) s).set(bool);
                        case Item item -> ((ItemSetting) s).set(item);
                        case Block block -> ((BlockSetting) s).set(block);
                        case Enum<?> es -> ((EnumSetting) s).set(es);

                        case null, default -> {}
                    }
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            } else ChatUtils.warning("Setting %d not found", setting);
        } else ChatUtils.warning("Module %d not found", module);
    }

    public static void lockRotation() {
        assert mc.player != null;
        // Lock pitch horizontal
        mc.player.setXRot(30);
        // Get initial yaw value from paver module when first activating
        WorldUtils.Direction8 direction = getPlayerInitialDirection();
        // Set yaw to snapped angle
        mc.player.setYRot(getYawFromD8(direction));
        mc.player.setYHeadRot(getYawFromD8(direction));
        mc.player.setYBodyRot(getYawFromD8(direction));
    }

    public static void lockYaw() {
        assert mc.player != null;
        WorldUtils.Direction8 direction = getPlayerInitialDirection();
        mc.player.setYRot(getYawFromD8(direction));
        mc.player.setYHeadRot(getYawFromD8(direction));
        mc.player.setYBodyRot(getYawFromD8(direction));
    }

    public static void gatherItem(Item item, boolean paveAfterwards) {
        setModuleSetting(GatherItem.class, "item", item);
        //TODO setPaveAfterwards(paveAfterwards);
        Module gatherItem = Modules.get().get(GatherItem.class);
        if (!isGatheringItems()) gatherItem.toggle();
    }

    public static void goToHighway(boolean paveAfter) {
        // TODO
    }

    public static void setKeyPressed(KeyMapping key, boolean pressed) {
        key.setDown(pressed);
        Input.setKeyState(key, pressed);
    }

    public static boolean isGatheringItems() {
        return Modules.get().get(GatherItem.class).isActive();
    }

    public static void alignPlayerOnCardinal() {
        if (mc.player == null || mc.level == null) return;
        HighwayState state = HighwayState.get();
        boolean pressD = false;
        boolean pressA = false;
        if (state.getPlayerDirection() == NORTH || state.getPlayerDirection() == SOUTH) {
            double currentX = VersionHelper.get().getPlayerPos().x();
            if (state.getPlayerDirection() == NORTH) {
                if (currentX > state.getAlignmentX() + 0.15) {
                    pressA = true;
                } else if (currentX < state.getAlignmentX() - 0.15) {
                    pressD = true;
                }
            } else {
                if (currentX < state.getAlignmentX() - 0.15) {
                    pressA = true;
                } else if (currentX > state.getAlignmentX() + 0.15) {
                    pressD = true;
                }
            }
        } else if (state.getPlayerDirection() == EAST || state.getPlayerDirection() == WEST) {
            double currentZ = VersionHelper.get().getPlayerPos().z();
            if (state.getPlayerDirection() == EAST) {
                if (currentZ > state.getAlignmentZ() + 0.15) {
                    pressA = true;
                } else if (currentZ < state.getAlignmentZ() - 0.15) {
                    pressD = true;
                }
            } else {
                if (currentZ < state.getAlignmentZ() - 0.15) {
                    pressA = true;
                } else if (currentZ > state.getAlignmentZ() + 0.15) {
                    pressD = true;
                }
            }
        }
        setKeyPressed(mc.options.keyRight, pressD);
        setKeyPressed(mc.options.keyLeft, pressA);
    }

    public static void alignPlayerOnDiagonal() {
        HighwayState state = HighwayState.get();
        if (state.getFluidPos() != null) return;
        assert mc.player != null;
        if (state.getPlayerX() == null || state.getPlayerY() == null || state.getPlayerZ() == null) return;
        if (state.getPlayerDirection() == null) return;
        int ax = state.getPlayerX(), ay = state.getPlayerY(), az = state.getPlayerZ();

        boolean isNESW = (state.getPlayerDirection() == NORTH_EAST || state.getPlayerDirection() == SOUTH_WEST);

        // The alignment axis is the diagonal invariant line x+z=K (NE-SW) or x-z=K (NW-SE).
        // Prefer the detected highway's K; otherwise the anchor is always on the axis so its
        // own invariant gives K.
        var detected = state.getDetectedHighway();
        int K = (detected != null) ? (int) detected.axisValue : (isNESW ? ax + az : ax - az);

        int px = mc.player.getBlockX(), pz = mc.player.getBlockZ();
        int diagVal = isNESW ? (px + pz) : (px - pz);
        if (diagVal == K) return; // already on the axis

        // Walk to the CLOSEST point on the axis at the player's current along-position — NOT
        // back to the frozen anchor. During a bounce the anchor isn't advanced, so it can sit
        // thousands of blocks behind; pathing to it made the player backtrack the whole way.
        // The nearest axis point only corrects the (small) perpendicular offset, preserving
        // all forward progress.
        int tx, tz;
        if (isNESW) {
            tx = (int) Math.round((px - pz + K) / 2.0);
            tz = K - tx;
        } else {
            tx = (int) Math.round((px + pz + K) / 2.0);
            tz = tx - K;
        }
        PathingHelper.pathTo(tx, ay, tz);
        MusheorSystem.debug("Aligning player to the diagonal axis at %s %s", tx, tz);
    }

    public static void alignToCardinal() {
        if (mc.player == null || mc.level == null) return;
        HighwayState state = HighwayState.get();
        if (state.getFluidPos() != null) return;

        Direction8 dir = state.getPlayerDirection();
        if (dir == null) return;
        boolean travelX = (dir == EAST || dir == WEST);
        boolean travelZ = (dir == NORTH || dir == SOUTH);
        if (!travelX && !travelZ) return; // diagonals are handled by alignPlayerOnDiagonal()

        // Mirror alignPlayerOnDiagonal(): steer to the nearest point on the detected highway's
        // lane, correcting only the perpendicular offset so forward progress is preserved. Works
        // for both travel directions (the old > 0.6 check only corrected one side) and for
        // ring/grid highways off X/Z=0 (the old getBlock*()!=0 guards assumed the main axis).
        BlockPos lane = nearestHighwayLanePoint();
        if (lane == null) return;

        int currentPerp = travelX ? mc.player.getBlockZ() : mc.player.getBlockX();
        int lanePerp    = travelX ? lane.getZ() : lane.getX();
        // Only engage Baritone for a clear (2+ block) perpendicular error; smaller drift is left
        // to alignPlayerOnCardinal()'s A/D key nudging so the two don't fight each other.
        if (Math.abs(currentPerp - lanePerp) < 2) return;

        PathingHelper.pathTo(lane);
        MusheorSystem.debug("Aligning player to the cardinal highway lane at %s %s", lane.getX(), lane.getZ());
    }

    public static void onChat(String playerIGN, int length) {
        String command = "!tp " + randomString(length);

        if (!VersionHelper.get().onSameServer(playerIGN)) {
            ChatUtils.error("Cannot find %s, not online?!", playerIGN);
            return;
        }

        try {
            Class.forName("musheor.plus.PlusPlayerUtils")
                .getMethod("trySendIrcPm", String.class, String.class)
                .invoke(null, playerIGN, command);
        } catch (Exception ignored) {
            mc.player.connection.send(new ServerboundChatCommandPacket("msg " + playerIGN + " " + command));
        }
    }


}
