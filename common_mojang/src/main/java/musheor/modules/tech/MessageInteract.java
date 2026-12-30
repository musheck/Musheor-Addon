// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.modules.tech;

import meteordevelopment.meteorclient.events.game.ReceiveMessageEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.player.Rotations;
import meteordevelopment.orbit.EventHandler;
import musheor.compat.VersionHelper;
import musheor.modules.features.MoreTags;
import musheor.musheor;
import musheor.utils.manager.InventoryManager;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import musheor.utils.PearlStore;
import musheor.utils.internal.PathingHelper;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static musheor.modules.features.MoreTags.trackedPearls;
import static musheor.utils.manager.InventoryManager.dropItem;
import static musheor.utils.manager.InventoryManager.sendSequencedInteractionPacket;
import static musheor.utils.WorldUtils.*;

public class MessageInteract extends Module {
    private static final Minecraft mc = Minecraft.getInstance();
    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    public MessageInteract() {
        super(musheor.MAIN, "message-interact",
            "Performs a certain action upon receiving a message from a specific player.");
    }

    private final Setting<Action> action = sgGeneral.add(new EnumSetting.Builder<Action>()
        .name("action")
        .description("What kind of action to perform.")
        .defaultValue(Action.LoadPearl)
        .build()
    );

    private final Setting<BlockPos> position = sgGeneral.add(new BlockPosSetting.Builder()
        .name("position")
        .description("What block position the action is supposed to be for")
        .defaultValue(new BlockPos(0, 0, 0))
        .visible(() -> action.get() != Action.LoadPearl)
        .build()
    );

    private final Setting<Boolean> dropPearl = sgGeneral.add(new BoolSetting.Builder()
        .name("drop-pearl")
        .description("Drops a pearl after performing the interaction")
        .defaultValue(true)
        .visible(() -> action.get() == Action.LoadPearl)
        .build()
    );

    private final Setting<Boolean> returnToStartPos = sgGeneral.add(new BoolSetting.Builder()
        .name("return-to-start-pos")
        .description("Pathfinds back to your starting position.")
        .defaultValue(true)
        .visible(() -> action.get() == Action.LoadPearl)
        .build()
    );

    private final Setting<String> PlayerIGN = sgGeneral.add(new StringSetting.Builder()
        .name("allowed-player")
        .description("If set, only reacts to !tp whispers from this player. Leave empty to allow anyone.")
        .defaultValue("")
        .build()
    );

    boolean performing = false;
    int delay = 0;
    private int lookTicks = 0;
    private BlockPos targetPos = null;
    private BlockPos startPos = null;
    private static final Pattern WHISPER_PATTERN = Pattern.compile("([A-Za-z0-9_]{3,16}) whispers: ");

    @Override
    public void onDeactivate() {
        PathingHelper.cancel();
        performing = false;
        delay = 0;
        lookTicks = 0;
        targetPos = null;
        startPos = null;
    }

    @Override
    public void onActivate() {
        if (action.get() == Action.LoadPearl) {
            if (!Modules.get().get(MoreTags.class).isActive()) Modules.get().get(MoreTags.class).toggle();
        }
    }

    private BlockPos findPearlPos(String ownerName) {
        // 1. Try live entities first (most accurate position)
        if (mc.level != null && mc.player != null) {
            BlockPos closest = null;
            double closestDist = Double.MAX_VALUE;
            for (Map.Entry<Integer, String> entry : trackedPearls.entrySet()) {
                if (!entry.getValue().equalsIgnoreCase(ownerName)) continue;
                Entity entity = mc.level.getEntity(entry.getKey());
                if (!(entity instanceof ThrownEnderpearl pearl)) continue;
                for (BlockPos candidate : new BlockPos[]{pearl.blockPosition(), pearl.blockPosition().below()}) {
                    if (!(mc.level.getBlockState(candidate).getBlock() instanceof TrapDoorBlock)) continue;
                    double dist = VersionHelper.get().getPlayerPos().distanceToSqr(Vec3.atCenterOf(candidate));
                    if (dist < closestDist) {
                        closestDist = dist;
                        closest = candidate;
                    }
                }
            }
            if (closest != null) return closest;
        }

        // 2. Fall back to persisted records (pearl out of render distance)
        List<PearlStore.PearlRecord> saved = PearlStore.getByOwner(ownerName);
        if (saved.isEmpty()) return null;
        if (mc.player == null || saved.size() == 1) return saved.getFirst().trapdoorPos;

        // Pick closest saved record by position
        return saved.stream()
            .min(Comparator.comparingDouble(r ->
                VersionHelper.get().getPlayerPos().distanceToSqr(Vec3.atCenterOf(r.trapdoorPos))))
            .map(r -> r.trapdoorPos)
            .orElse(null);
    }

    @EventHandler
    private void onReceiveMessage(ReceiveMessageEvent event) {
        String msg = event.getMessage().getString();
        if (!msg.contains("!tp")) return;

        Matcher matcher = WHISPER_PATTERN.matcher(msg);
        if (!matcher.find()) return;
        String senderName = matcher.group(1);
        info("Received message from: " + senderName);

        // Optional allowlist: only react if PlayerIGN is set and matches
        if (!PlayerIGN.get().isEmpty() && !senderName.equalsIgnoreCase(PlayerIGN.get())) return;

        if (action.get() == Action.LoadPearl) {
            targetPos = findPearlPos(senderName);
            if (targetPos == null) {
                info("!tp from " + senderName + " but no tracked pearl with trapdoor found.");
                replyTo(senderName, "Could not find a tracked pearl or trapdoor for you.", randomString(8));
                return;
            }
            else if (mc.player.distanceToSqr(Vec3.atCenterOf(targetPos)) > 256) {
                info("!tp from " + senderName + " but pearl is out of render distance.");
                replyTo(senderName, "Pearl is out of render distance.", randomString(8));
                return;
            }

            info("Pearl found at " + targetPos + " — pathfinding to load for " + senderName);
            replyTo(senderName, "Pearl found, loading...", randomString(8));
            startPos = BlockPos.containing(VersionHelper.get().getPlayerPos());
        }

        lookTicks = 0;
        performing = true;
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.level == null || !performing) return;

        // Resolve the target: manual setting for click actions, runtime pos for LoadPearl
        BlockPos resolvedPos = (action.get() == Action.LoadPearl) ? targetPos : position.get();
        if (resolvedPos == null) {
            performing = false;
            return;
        }

        if (delay > 0) {
            delay--;
            if (delay == 0) {
                sendSequencedInteractionPacket(new BlockHitResult(
                    Vec3.atCenterOf(resolvedPos), Direction.UP, resolvedPos, false));
                if (action.get() == Action.LoadPearl && dropPearl.get()) {
                    int pearlSlot = InventoryManager.getSlotWithItem(Items.ENDER_PEARL);
                    if (pearlSlot != -1) dropItem(pearlSlot, false);
                }
                performing = false;
                targetPos = null;
                if (returnToStartPos.get() && startPos != null) PathingHelper.pathTo(startPos);
            }
            return;
        }

        if (!inRangeOf(resolvedPos, 4)) {
            lookTicks = 0;
            PathingHelper.pathNear(resolvedPos, 2);
            return;
        }

        PathingHelper.cancel();

        double yaw = Rotations.getYaw(resolvedPos);
        double pitch = Rotations.getPitch(resolvedPos);
        Rotations.rotate(yaw, pitch);
        lookTicks++;

        if (lookTicks < 3) return;

        if (action.get() == Action.Hit) {
            mc.gameMode.startDestroyBlock(resolvedPos, Direction.UP);
            lookTicks = 0;
            performing = false;
        } else if (action.get() == Action.Interact) {
            sendSequencedInteractionPacket(new BlockHitResult(
                Vec3.atCenterOf(resolvedPos), Direction.UP, resolvedPos, false));
            lookTicks = 0;
            performing = false;
        } else { // LoadPearl
            if (mc.level.getBlockState(resolvedPos).getBlock() instanceof TrapDoorBlock) {
                sendSequencedInteractionPacket(new BlockHitResult(
                    Vec3.atCenterOf(resolvedPos), Direction.UP, resolvedPos, false));
                lookTicks = 0;
                delay = 10;
            } else {
                // Trapdoor gone (pearl already loaded / moved), abort
                info("Trapdoor no longer present at " + resolvedPos + ", aborting.");
                lookTicks = 0;
                performing = false;
                targetPos = null;
            }
        }
    }

    private void replyTo(String playerName, String message, String antiSpam) {
        if (mc.player == null) return;
        mc.player.connection.sendCommand("msg " + playerName + " " + message + " " + antiSpam);
    }

    public enum Action {
        Interact,
        Hit,
        LoadPearl
    }

    private static final String CHARACTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
    private static final Random RANDOM = new Random();

    public static String randomString(int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(CHARACTERS.charAt(RANDOM.nextInt(CHARACTERS.length())));
        }
        return "[" + sb + "]";
    }
}
