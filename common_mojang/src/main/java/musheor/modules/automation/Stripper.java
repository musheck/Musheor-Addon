// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.modules.automation;

import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BlockSetting;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.misc.Names;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.orbit.EventHandler;
import musheor.mixin.AxeItemAccessor;
import musheor.musheor;
import musheor.utils.internal.HighwayState;
import musheor.utils.internal.PlacementEngine;
import musheor.utils.manager.FlightManager;
import musheor.utils.system.MusheorSystem;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundBlockChangedAckPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.HoneycombItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.WeatheringCopper;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static musheor.modules.automation.HighwayBuilder.isAttacking;
import static musheor.modules.automation.HighwayBuilder.isEating;
import static musheor.modules.features.KekMine.kekStance;
import static musheor.utils.RenderUtils.renderGroupedPositions;
import static musheor.utils.RenderUtils.renderSinglePosition;
import static musheor.utils.WorldUtils.lookAtBlockSideCenter;
import static musheor.utils.internal.RateController.canInteract;
import static musheor.utils.manager.InventoryManager.*;
import static musheor.utils.system.MusheorSystem.Manager;

/**
 * Single: place a block in front of you, strip it, break it, repeat.
 * Auto: strip every matching block already in reach.
 *
 * Every step is decided from the world state the server has confirmed. Each batch of packets records the
 * interaction sequence it ended on, and nothing acts on that position again until the server's
 * PlayerActionResponse for that sequence is in (or a ping-scaled timeout runs out). By then any block update
 * the server sent has been applied and any client prediction it disagreed with has been rolled back. The old
 * stage machine moved on blind, which at high ping re-placed into still-unconfirmed air and occasionally broke
 * a log whose strip the server had dropped.
 */
public class Stripper extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    public Stripper() {
        super(musheor.AUTOMATION, "stripper", "Automatically places, strips and breaks logs and waxed copper blocks");
    }

    private final Setting<Mode> mode = sgGeneral.add(new EnumSetting.Builder<Mode>()
        .name("mode")
        .description("Single: place, strip and break blocks in front of you. Auto: strip every selected block in reach.")
        .defaultValue(Mode.Single)
        .onChanged(m -> { if (isActive()) resetState(); })
        .build()
    );

    private final Setting<Block> selectedBlock = sgGeneral.add(new BlockSetting.Builder()
        .name("block")
        .description("Block to place and strip.")
        .filter(Stripper::isStrippable)
        .defaultValue(Blocks.OAK_LOG)
        .onChanged(block -> {
            // Snap the target to a full strip whenever the source changes, otherwise the old
            // target would be left pointing at a state the new block can never reach.
            // this.* is required here: a simple-name forward reference to a later field is a
            // compile error inside a field initializer, even from within a lambda body.
            if (this.targetState == null) return;
            List<Block> chain = stripChain(block);
            if (!chain.isEmpty()) this.targetState.set(chain.getLast());
        })
        .build()
    );

    private final Setting<Block> targetState = sgGeneral.add(new BlockSetting.Builder()
        .name("target-state")
        .description("Keep interacting until the block reaches this state.")
        .filter(block -> stripChain(selectedBlock.get()).contains(block))
        .defaultValue(Blocks.STRIPPED_OAK_LOG)
        .visible(() -> stripChain(selectedBlock.get()).size() > 1)
        .build()
    );

    private final Setting<Integer> stepDelay = sgGeneral.add(new IntSetting.Builder()
        .name("step-delay")
        .description("Extra ticks to wait after each step. 0 moves on as soon as the server has confirmed the last one.")
        .defaultValue(0)
        .sliderRange(0, 20)
        .build()
    );

    private final Setting<Boolean> selfDisable = sgGeneral.add(new BoolSetting.Builder()
        .name("self-disable")
        .description("Disables when you run out of blocks to strip (Auto: nothing left in reach), or when there is no axe left in your inventory.")
        .defaultValue(true)
        .build()
    );

    public enum Mode { Single, Auto }

    private enum Action { NONE, PLACE, STRIP, REBREAK, BREAK }

    // A rebreak the server rejects this many times running means its dig state has moved elsewhere.
    private static final int REBREAK_RETRIES = 2;
    // Auto: rounds at one position that changed nothing before it is skipped for the rest of the session.
    private static final int AUTO_FAILURE_LIMIT = 3;

    // Written from the netty thread, see onPacketReceive.
    private volatile int ackedSeq = -1;
    // Highest interaction sequence we have seen go out, and the world it was counted in.
    private int sentSeq = -1;
    private ClientLevel seqWorld;
    private int currentDelay;

    // Single
    private BlockPos target;
    private Action lastAction = Action.NONE;
    private int awaitSeq = -1;
    private int awaitTicks;
    private BlockPos primedPos;
    private int rebreakFailures;
    private int itemsBeforeRebreak;

    // Auto
    private record PendingStrip(int seq, int deadline, int needed) {}
    private final Map<BlockPos, PendingStrip> pending = new HashMap<>();
    private final Map<BlockPos, Integer> failures = new HashMap<>();
    private final Set<BlockPos> blacklist = new HashSet<>();
    private int autoTick;

    @Override
    public void onActivate() {
        resetState();
    }

    @Override
    public void onDeactivate() {
        resetState();
    }

    private void resetState() {
        currentDelay = 0;
        ackedSeq = -1;
        target = null;
        lastAction = Action.NONE;
        awaitSeq = -1;
        awaitTicks = 0;
        primedPos = null;
        rebreakFailures = 0;
        pending.clear();
        failures.clear();
        blacklist.clear();
        autoTick = 0;
    }

    /**
     * The server acks the highest interaction sequence it has processed once per tick, after the block updates
     * for it. This fires on the netty thread ahead of vanilla queueing its own handler, so the value is
     * published from a task queued behind that handler: when a tick reads it, the ack's rollbacks are applied.
     */
    @EventHandler
    private void onPacketReceive(PacketEvent.Receive event) {
        if (!(event.packet instanceof ClientboundBlockChangedAckPacket packet)) return;
        int seq = packet.sequence();
        mc.execute(() -> mc.execute(() -> ackedSeq = Math.max(ackedSeq, seq)));
    }

    @EventHandler
    private void onPacketSend(PacketEvent.Send event) {
        int seq;
        if (event.packet instanceof ServerboundUseItemOnPacket p) seq = p.getSequence();
        else if (event.packet instanceof ServerboundPlayerActionPacket p) seq = p.getSequence();
        else if (event.packet instanceof ServerboundUseItemPacket p) seq = p.getSequence();
        else return;
        sentSeq = Math.max(sentSeq, seq);
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.level == null) return;

        // Sequence numbers restart with every client world, so an ack from the last one would confirm anything.
        if (mc.level != seqWorld) {
            seqWorld = mc.level;
            sentSeq = -1;
            ackedSeq = -1;
        }

        if (isEating() || isAttacking()) return;

        if (currentDelay > 0) {
            currentDelay--;
            return;
        }

        // No axe means nothing can proceed at all, so it's checked before either mode runs.
        if (!findAxe().found()) {
            if (selfDisable.get()) {
                warning("No axe left in your inventory, disabling.");
                toggle();
            }
            return;
        }

        if (mode.get() == Mode.Single) tickSingle();
        else tickAuto();
    }

    // ---------------------------------------------------------------------------
    // Single
    // ---------------------------------------------------------------------------

    private void tickSingle() {
        BlockPos pos = mc.player.blockPosition().relative(mc.player.getDirection());

        // Turning or walking retargets us; whatever we were waiting on belongs to the old position.
        if (!pos.equals(target)) {
            target = pos;
            lastAction = Action.NONE;
            awaitSeq = -1;
        }

        if (awaiting()) return;

        BlockState state = mc.level.getBlockState(target);
        resolveLastAction(state);

        // Strip only ever runs on the confirmed state, and break only once that state no longer needs a strip,
        // so a strip the server dropped gets retried instead of the unstripped block being broken.
        if (state.canBeReplaced()) placeAndStrip();
        else if (needsStrip(state.getBlock())) strip(interactionsFrom(state.getBlock()));
        else breakTarget(state);
    }

    private void resolveLastAction(BlockState state) {
        switch (lastAction) {
            case REBREAK -> {
                // With a pipelined placement the position is occupied either way, so the item count tells us:
                // the placement only lands if the rebreak cleared the block first.
                boolean broke = state.canBeReplaced() || countNormalItems(selectedBlock.get().asItem()) < itemsBeforeRebreak;
                if (broke) rebreakFailures = 0;
                else if (++rebreakFailures >= REBREAK_RETRIES) primedPos = null;
            }
            case BREAK -> {
                // A finished dig leaves the server's mining position parked here, which is what makes the
                // next one at this spot a single STOP_DESTROY_BLOCK.
                if (state.canBeReplaced()) {
                    primedPos = target;
                    rebreakFailures = 0;
                }
            }
            default -> {}
        }
        lastAction = Action.NONE;
    }

    private void placeAndStrip() {
        // Out of blocks: only bail between cycles, never mid-cycle, so the block already
        // in the world still gets stripped and broken.
        if (countNormalItems(selectedBlock.get().asItem()) == 0) {
            if (selfDisable.get()) {
                info("§2Out of %s, disabling.", Names.get(selectedBlock.get()));
                toggle();
            }
            return;
        }

        if (!placeSelected()) return;
        lastAction = Action.PLACE;

        // The server applies these in order, so the strips land on the block the placement just made.
        if (blindStripSafe()) sendStrips(target, interactionsNeeded());

        markAwait();
    }

    private void strip(int needed) {
        sendStrips(target, needed);
        lastAction = Action.STRIP;
        markAwait();
    }

    private void breakTarget(BlockState state) {
        if (target.equals(primedPos) && rebreakFailures < REBREAK_RETRIES) {
            // Instant rebreak: the server still has this position parked from the last dig, so a bare
            // STOP_DESTROY_BLOCK re-destroys it without going through the whole start/progress cycle. The
            // server re-checks progress against the held item, so the tool has to be in hand for it.
            itemsBeforeRebreak = countNormalItems(selectedBlock.get().asItem());
            withBestTool(state, () -> kekStance.sendSequencedAction(ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK, target));
            lastAction = Action.REBREAK;

            // Pipeline the next block into the same tick: break, place, strip. Air-place only, since rotate-place
            // goes through the client's own replaceability check, which still sees the old block.
            if (itemsBeforeRebreak > 0 && blindStripSafe()
                && HighwayState.get().getPlacementType() != MusheorSystem.PlacementType.Rotate
                && placeSelected()) {
                sendStrips(target, interactionsNeeded());
            }

            markAwait();
            return;
        }

        lastAction = Action.BREAK;
        if (kekStance.isActive()) {
            kekStance.handleBlockClick(target, state, false);
        } else {
            switchToBestTool(target);
            BlockUtils.breakBlock(target, true);
        }
    }

    /** Places the selected block at the target. Returns false when nothing was sent this tick. */
    private boolean placeSelected() {
        if (!canInteract()) return false;

        if (!prepareForPlacement(selectedBlock.get().asItem())) {
            currentDelay = Manager.swapDelay.get();
            return false;
        }

        MusheorSystem.PlacementType type = HighwayState.get().getPlacementType();
        if (type.equals(MusheorSystem.PlacementType.Rotate)) lookAtBlockSideCenter(target, Direction.DOWN);
        PlacementEngine.placeSingleBlock(target, Direction.DOWN, type, Manager.silentPlace.get());
        return true;
    }

    /**
     * Strips sent before the server has confirmed what is at the position land on whatever is there. That is
     * harmless only when the target state can't be stripped any further: if the placement failed, extra clicks
     * on an already finished block do nothing. A target partway down the copper chain would get scraped past.
     */
    private boolean blindStripSafe() {
        return nextState(targetState.get()) == null;
    }

    private boolean awaiting() {
        if (awaitSeq < 0) return false;
        if (ackedSeq >= awaitSeq || --awaitTicks <= 0) {
            awaitSeq = -1;
            currentDelay = stepDelay.get();
            return currentDelay > 0;
        }
        return true;
    }

    private void markAwait() {
        awaitSeq = sequence();
        awaitTicks = confirmTimeout();
    }

    // ---------------------------------------------------------------------------
    // Auto
    // ---------------------------------------------------------------------------

    private void tickAuto() {
        autoTick++;
        int acked = ackedSeq;

        // Settle every batch the server has answered. A position that is back to needing as many clicks as
        // before was rejected (out of reach, protected, rate limited); a few of those and we leave it alone.
        pending.entrySet().removeIf(e -> {
            PendingStrip p = e.getValue();
            if (acked < p.seq() && autoTick < p.deadline()) return false;

            Block block = mc.level.getBlockState(e.getKey()).getBlock();
            if (needsStrip(block) && interactionsFrom(block) >= p.needed()) {
                if (failures.merge(e.getKey(), 1, Integer::sum) >= AUTO_FAILURE_LIMIT) blacklist.add(e.getKey());
            } else {
                failures.remove(e.getKey());
            }
            return true;
        });

        List<BlockPos> candidates = findAutoCandidates();
        if (candidates.isEmpty()) {
            if (pending.isEmpty() && selfDisable.get()) {
                info("§2Nothing left to strip in reach, disabling.");
                toggle();
            }
            return;
        }

        for (BlockPos pos : candidates) {
            if (!canInteract()) break;

            int needed = interactionsFrom(mc.level.getBlockState(pos).getBlock());
            int sent = sendStrips(pos, needed);
            if (sent == 0) break;
            pending.put(pos.immutable(), new PendingStrip(sequence(), autoTick + confirmTimeout(), needed));

            if (stepDelay.get() > 0) {
                currentDelay = stepDelay.get();
                break;
            }
            if (sent < needed) break;
        }
    }

    private List<BlockPos> findAutoCandidates() {
        double range = interactRange();
        int r = (int) Math.ceil(range) + 1;
        Vec3 eye = mc.player.getEyePosition();
        BlockPos center = mc.player.blockPosition();
        List<BlockPos> found = new ArrayList<>();

        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-r, -r, -r), center.offset(r, r, r))) {
            if (pending.containsKey(pos) || blacklist.contains(pos)) continue;
            if (!needsStrip(mc.level.getBlockState(pos).getBlock())) continue;
            if (eye.distanceToSqr(buildHit(pos).getLocation()) > range * range) continue;
            found.add(pos.immutable());
        }

        found.sort(Comparator.comparingDouble(p -> eye.distanceToSqr(Vec3.atCenterOf(p))));
        return found;
    }

    /** Clicks are bound by the server's block interaction range, which the placement range cannot exceed. */
    private double interactRange() {
        return Math.min(Manager.placementRange.get(), mc.player.blockInteractionRange());
    }

    // ---------------------------------------------------------------------------
    // Shared
    // ---------------------------------------------------------------------------

    /** Sends up to {@code count} axe interactions at {@code pos}, within the interaction budget. Returns how many went out. */
    private int sendStrips(BlockPos pos, int count) {
        int[] sent = {0};
        withAxe(() -> {
            while (sent[0] < count && canInteract()) {
                BlockUtils.interact(buildHit(pos), InteractionHand.MAIN_HAND, true);
                sent[0]++;
            }
        });
        return sent[0];
    }

    /** The sequence of the last interaction packet sent; the next batch we send ends on a higher one. */
    private int sequence() {
        return sentSeq;
    }

    /** A round trip plus two server ticks at the current TPS, and a little slack, before we stop waiting on an ack. */
    private int confirmTimeout() {
        return (int) Math.ceil((FlightManager.ping() + 2000.0 / FlightManager.tps()) / 50.0) + 2;
    }

    private FindItemResult findAxe() {
        return InvUtils.find(stack -> stack.getItem() instanceof AxeItem);
    }

    /** Runs {@code action} with an axe in the main hand and puts the previous slot straight back. */
    private void withAxe(Runnable action) {
        if (mc.player.getMainHandItem().getItem() instanceof AxeItem) {
            action.run();
            return;
        }
        FindItemResult axe = findAxe();
        if (!axe.found()) return;
        if (axe.isHotbar()) {
            InvUtils.swap(axe.slot(), true);
            action.run();
            InvUtils.swapBack();
        } else {
            silentSwap(axe.slot(), action);
        }
    }

    /** Runs {@code action} holding the fastest hotbar tool for {@code state}, then swaps back. */
    private void withBestTool(BlockState state, Runnable action) {
        int bestSlot = -1;
        float bestSpeed = mc.player.getMainHandItem().getDestroySpeed(state);
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (kekStance.preventToolBreaking.get() && !isItemNotBrokenTool(stack)) continue;
            float speed = stack.getDestroySpeed(state);
            if (speed > bestSpeed) {
                bestSpeed = speed;
                bestSlot = i;
            }
        }
        if (bestSlot == -1) {
            action.run();
            return;
        }
        InvUtils.swap(bestSlot, true);
        action.run();
        InvUtils.swapBack();
    }

    /**
     * Aims at the point of the block's outline nearest the eye, against the visible face closest to us. The
     * position may still be air on our side when a strip is pipelined behind its placement, so an empty outline
     * falls back to the full cube.
     */
    private BlockHitResult buildHit(BlockPos pos) {
        Vec3 eye = mc.player.getEyePosition();
        AABB box = new AABB(pos);
        VoxelShape shape = mc.level.getBlockState(pos).getShape(mc.level, pos);
        if (!shape.isEmpty()) box = shape.bounds().move(pos);

        Vec3 hit = new Vec3(
            Math.max(box.minX, Math.min(eye.x, box.maxX)),
            Math.max(box.minY, Math.min(eye.y, box.maxY)),
            Math.max(box.minZ, Math.min(eye.z, box.maxZ)));
        Direction side = kekStance != null ? kekStance.closestVisibleFace(pos) : KekNuker.closestFace(eye, pos);
        return new BlockHitResult(hit, side, pos, false);
    }

    /** True when {@code block} is the selected block, or a step of its chain short of the target state. */
    private boolean needsStrip(Block block) {
        List<Block> chain = stripChain(selectedBlock.get());
        int goal = chain.indexOf(targetState.get());
        if (goal < 0) return false;
        if (block == selectedBlock.get()) return true;
        int at = chain.indexOf(block);
        return at >= 0 && at < goal;
    }

    public static boolean isStrippable(Block block) {
        return nextState(block) != null;
    }

    /** The block a single axe interaction turns {@code block} into, or null if an axe does nothing to it. */
    public static Block nextState(Block block) {
        Block stripped = AxeItemAccessor.getStrippedBlocks().get(block);         // logs, wood, stems, bamboo
        if (stripped != null) return stripped;

        Block unwaxed = HoneycombItem.WAX_OFF_BY_BLOCK.get().get(block);  // waxed copper -> unwaxed, same oxidation
        if (unwaxed != null) return unwaxed;

        return WeatheringCopper.getPrevious(block).orElse(null);        // unwaxed copper -> one level less oxidized
    }

    /**
     * Every state reachable from {@code from} by repeated axe interactions, in order, excluding {@code from}.
     * Logs and unoxidized waxed copper give a single entry; waxed oxidized copper gives four
     * (dewax, then three scrapes down to a plain copper block).
     */
    public static List<Block> stripChain(Block from) {
        List<Block> chain = new ArrayList<>(4);

        Block current = from;
        while ((current = nextState(current)) != null && !chain.contains(current)) chain.add(current);

        return chain;
    }

    /** How many interactions it takes to get {@code from} to the configured target state. */
    private int interactionsFrom(Block from) {
        List<Block> chain = stripChain(from);
        int index = chain.indexOf(targetState.get());

        return index < 0 ? chain.size() : index + 1;
    }

    public int interactionsNeeded() {
        return interactionsFrom(selectedBlock.get());
    }

    @Override
    public String getInfoString() {
        int needed = interactionsNeeded();
        String block = needed > 1 ? Names.get(selectedBlock.get()) + " x" + needed : Names.get(selectedBlock.get());
        return mode.get() == Mode.Auto ? "Auto " + block : block;
    }

    @EventHandler
    private void onRender3D(Render3DEvent event) {
        if (mc.player == null || mc.level == null) return;
        if (mode.get() == Mode.Single) {
            if (target != null) renderSinglePosition(event, target);
        } else if (!pending.isEmpty()) {
            renderGroupedPositions(event, new ArrayList<>(pending.keySet()));
        }
    }
}
