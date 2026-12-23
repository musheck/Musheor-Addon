// SPDX-License-Identifier: GPL-3.0-or-later

/*
 * This file is part of the Musheor Addon (https://github.com/musheck/musheor-addon).
 * Copyright (c) musheck.
 *
 * Edited and maintained by musheck.
 */

package musheor.modules.features;

import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.Utils;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.orbit.EventHandler;
import musheor.compat.VersionHelper;
import musheor.compat.ViaHelper;
import musheor.modules.automation.KekNuker;
import musheor.musheor;
import musheor.utils.manager.InventoryManager;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.effect.StatusEffectUtil;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.fluid.FluidState;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.sound.BlockSoundGroup;
import net.minecraft.sound.SoundCategory;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.WorldChunk;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.List;
import java.util.function.ToIntFunction;

import static musheor.modules.automation.HighwayBuilder.getIsEchestFarming;
import static musheor.modules.automation.HighwayBuilder.isEating;
import static musheor.modules.automation.HighwayBuilder.trackMinedStat;
import static musheor.utils.manager.InventoryManager.*;
import static musheor.utils.RenderUtils.renderGroupedPositions;
import static musheor.utils.RenderUtils.renderSinglePosition;
import static musheor.utils.system.MusheorSystem.Manager;
import static net.minecraft.enchantment.Enchantments.EFFICIENCY;

public class KekMine extends Module {
    private static final MinecraftClient mc = MinecraftClient.getInstance();
    private static final long COOLDOWN_MS = 290;

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgGrim = settings.createGroup("Grim");
    private final SettingGroup sgRender = settings.createGroup("Render");

    public final Setting<Boolean> preventToolBreaking = sgGeneral.add(
        new BoolSetting.Builder()
            .name("prevent-tool-breaking")
            .description("Prevents you from breaking your tool items")
            .defaultValue(true)
            .build()
    );

    public final Setting<Integer> minToolDurability = sgGeneral.add(
        new IntSetting.Builder()
            .name("min-tool-durability")
            .description("The minimum durability threshold of a usable tool")
            .defaultValue(25)
            .sliderRange(0, 500)
            .visible(preventToolBreaking::get)
            .build()
    );

    private final Setting<Boolean> silentSwap = sgGeneral.add(
        new BoolSetting.Builder()
            .name("silent-swap")
            .description("Breaks the block without holding the pickaxe")
            .defaultValue(false)
            .build()
    );

    public final Setting<Integer> holdTicks = sgGeneral.add(
        new IntSetting.Builder()
            .name("hold-ticks")
            .description("Ticks to keep the tool selected after a silent break before restoring. Prevents wrong-tool drops when sequenced block packets and slot packets race (0 = restore immediately)")
            .defaultValue(3)
            .min(0)
            .max(10)
            .visible(silentSwap::get)
            .build()
    );

    private final Setting<ListMode> listMode = sgGeneral.add(
        new EnumSetting.Builder<ListMode>()
            .name("list-mode")
            .description("Which blocks KekMine handles when you mine by hand. Blocks it skips are mined the vanilla way. Does not affect kek-nuker or other modules.")
            .defaultValue(ListMode.Disabled)
            .build()
    );

    private final Setting<List<Block>> whitelist = sgGeneral.add(
        new BlockListSetting.Builder()
            .name("whitelist")
            .description("The blocks KekMine should mine.")
            .defaultValue()
            .visible(() -> listMode.get() == ListMode.Whitelist)
            .build()
    );

    private final Setting<List<Block>> blacklist = sgGeneral.add(
        new BlockListSetting.Builder()
            .name("blacklist")
            .description("The blocks KekMine should not mine.")
            .defaultValue()
            .visible(() -> listMode.get() == ListMode.Blacklist)
            .build()
    );

    private final Setting<Boolean> debug = sgGeneral.add(
        new BoolSetting.Builder()
            .name("debug")
            .description("Logs the break packet sequence (start / park / stop / confirm) to chat")
            .defaultValue(false)
            .build()
    );

    public final Setting<Double> breakThreshold = sgGrim.add(
        new DoubleSetting.Builder()
            .name("break-threshold")
            .description("Progress at which the break is sent while a decoy hides it from Grim. The vanilla server accepts 0.7. Without a decoy blocks are mined to 1.0.")
            .defaultValue(0.7)
            .min(0.1)
            .max(1.0)
            .decimalPlaces(2)
            .build()
    );

    public final Setting<Integer> breakTimeout = sgGrim.add(
        new IntSetting.Builder()
            .name("break-timeout")
            .description("Time in ticks to wait before attempting to break the same block again (higher = safer for high ping)")
            .defaultValue(5)
            .sliderRange(0, 20)
            .build()
    );

    public final Setting<Boolean> doubleBreak = sgGrim.add(
        new BoolSetting.Builder()
            .name("double-break")
            .description("Parks the current block with the server and starts the next one while it finishes. Needs a decoy block.")
            .defaultValue(true)
            .build()
    );

    public final Setting<Boolean> validateBreak = sgGrim.add(
        new BoolSetting.Builder()
            .name("validate-break")
            .description("Waits for the server to validate the break. Disable when you have high ping (may cause rubberbanding)")
            .defaultValue(true)
            .build()
    );

    public final Setting<Boolean> autoRebreak = sgGrim.add(
        new BoolSetting.Builder()
            .name("auto-rebreak")
            .description("Automatically rebreak the last block in case it gets replaced")
            .defaultValue(false)
            .build()
    );

    private final Setting<Boolean> globalRendering = sgRender.add(new BoolSetting.Builder()
        .name("global-rendering")
        .defaultValue(true)
        .description("Synchronize rendering with Musheor-Tab")
        .build()
    );

    private final Setting<SettingColor> renderColor = sgRender.add(new ColorSetting.Builder()
        .name("color")
        .defaultValue(new SettingColor(java.awt.Color.cyan))
        .description("Custom color for rendering (lines / wireframe)")
        .visible(() -> !globalRendering.get())
        .build()
    );

    public static KekMine kekStance;

    public KekMine() {
        super(musheor.MAIN, "KekMine", "Grim-safe packet miner with an early finish and double break.");
        kekStance = this;
    }

    private MineContext primary;
    private MineContext secondary;
    /** Primaries whose STOP went out, waiting for the server to confirm the break. */
    private final List<MineContext> awaiting = new ArrayList<>();
    /** Last tick a block was started and finished in one go; at most one a tick. */
    private int lastInstantTick = -1;
    public BlockPos lastBlock;
    public final Deque<BlockPos> queue = new ArrayDeque<>();
    private int holdRestoreSlot = -1;
    private int holdRestoreTick = -1;
    /** Last hotbar slot we told the SERVER to select; only meaningful while a silent hold is active. */
    private int serverSlot = -1;
    /** The slot the server had selected when last checked, and the tick it changed to that. */
    private int lastServerSlot = -1, serverSlotSince = 0;
    private int tickCounter = 0;
    /** When the last break Grim timed went out; a new block waits out its start cooldown from here. */
    private long lastBreakTime = 0L;
    private long secondarySlotFreeAt = 0L;
    private static final int FINISH_TIMEOUT_TICKS = 5; // safety: force-clear a stuck ctx after ~1s so it can't stall the queue
    /** Grace after a CONFIRMED secondary break before the slot may be reused: one server tick. */
    private static final long SECONDARY_SLOT_GRACE_MS = 50;
    /** Safety margin held back from every break estimate so a STOP can't land a tick under the server's bar. */
    private static final long BREAK_SAFETY_MS = 50;
    /** A parked block breaks on the server's timer, so give it a longer confirmation window than a primary. */
    private static final int SECONDARY_TIMEOUT_TICKS = 10;
    /**
     * How long the parked block's tool is kept selected server-side around its completion. It must cover at
     * least one server tick (the tick {@code ServerPlayerInteractionManager#update} runs its parked-block
     * check on) plus the round trip, so it is re-armed every tick until the break is confirmed.
     */
    private static final int PARK_HOLD_TICKS = 3;
    /** Ticks before a silent break is due at which its tool is selected server-side, so its Efficiency has synced by then. */
    private static final int SETTLE_TICKS = 3;
    /**
     * Ticks a tool has to have been selected server-side before a break may count on it. The server rates a break
     * with the item selected when the packet arrives, but only adds that item's Efficiency when it next ticks the
     * player, so a STOP or START sent together with the slot packet is rated unenchanted and refused.
     */
    private static final int MIN_SETTLED_TICKS = 2;
    /** Ticks after which a tool counts as settled even though its Efficiency never showed up client-side. */
    private static final int SETTLE_TIMEOUT_TICKS = 20;

    /** Chunks each way that are searched for a decoy; the server rejects anything past reach the same way. */
    private static final int DECOY_CHUNK_RADIUS = 8;
    /** Least distance from our eyes to a decoy's centre: far enough past reach that the server still rejects it after we move a little. */
    private static final double DECOY_MIN_DISTANCE = 9.0;
    /** Time between decoy searches while there is none, and between looks for a better one. */
    private static final long DECOY_SCAN_MS = 1000, DECOY_UPGRADE_MS = 10_000;
    /** A decoy that is slow for the held item as it is, and one that needs a switch to another hotbar slot first. */
    private static final int DECOY_DIRECT = 2, DECOY_SWAP = 1;

    /** Hotbar slot packets we allow ourselves per second. A decoy that needs a slot switch costs two. */
    private static final int SLOT_PACKETS_PER_SECOND = 20;
    private final Deque<Long> slotPackets = new ArrayDeque<>();

    /** The decoy in use; checked again before every use. */
    private BlockPos decoy;
    private long nextDecoyScan, nextDecoyUpgrade, lastDecoyAt;
    /** What Grim keeps about our digging: the block FastBreak is timing, and the one WrongBreak expects a STOP for. */
    private BlockPos grimTarget, grimRemembered;

    /** environmentFactor() at the start of the previous tick and this one, for seeding new contexts. */
    private static float lastTickEnvFactor = 1.0f, thisTickEnvFactor = 1.0f;

    public enum ListMode {
        Disabled,
        Whitelist,
        Blacklist
    }

    public static class MineContext {
        public final BlockPos pos;
        public final BlockState state;
        public long startTime; // wall-clock break start; rebased when the mining tool changes to preserve progress
        public final float blockHardness;
        public boolean currentlyMining = true;
        public int finishedAtTick = -1; // tick finishBlock first ran on this ctx; drives the clear timeout
        public final boolean isPrimary;
        public final boolean silent;    // remembers whether THIS break should silent-swap
        private boolean hidden;
        private int hiddenTick = -1;
        public ItemStack miningTool;
        public boolean isInstaBreakable;
        public final MinecraftClient client = MinecraftClient.getInstance();

        public MineContext(BlockPos pos, BlockState state, boolean isPrimary) {
            this(pos, state, isPrimary, false);
        }

        public MineContext(BlockPos pos, BlockState state, boolean isPrimary, boolean silent) {
            this.pos = pos.toImmutable();
            this.state = state;
            this.blockHardness = state.getHardness(client.world, pos);
            this.isPrimary = isPrimary;
            this.silent = silent;
            this.startTime = System.currentTimeMillis();
            this.miningTool = bestUsableTool(state);
            recomputeInsta();
        }

        /**
         * Hands this primary over to the secondary slot, keeping the tool it is actually being mined with.
         * The target flips with {@code isPrimary}: a parked block has to reach a full 1.0, because the server
         * finishes it on its own timer.
         */
        public MineContext toSecondary() {
            MineContext s = new MineContext(pos, state, false, silent);
            // startTime is deliberately NOT carried over: the server restarts a parked block's progress from
            // zero at the moment of the park, so it needs a FULL break duration from here. Debug traces put the
            // confirmation at exactly park + 41 ticks + round trip in both runs, regardless of how long the
            // block had already been mined as primary. Preserving the old start time made the client predict
            // completion early — harmless for a block parked ~1 tick after starting, fatal for one parked 13
            // ticks in, because the premature STOP that followed cancelled the park outright.
            s.startTime = System.currentTimeMillis();
            s.miningTool = miningTool;
            s.recomputeInsta();
            return s;
        }

        /** Recomputes the insta-break flag for the current {@link #miningTool}. */
        private void recomputeInsta() {
            isInstaBreakable = getPerTickDelta(miningTool) >= 1.0f; // fully breaks in one tick with that tool
        }

        /**
         * Switches the tool this block is being mined with (e.g. from the secondary's held tool back to the
         * primary's own tool once the secondary is gone). Accumulated progress is preserved across the change
         * in mining rate by rebasing {@link #startTime}, so the block doesn't jump past — or fall behind — the
         * server's actual progress.
         */
        public void setMiningTool(ItemStack tool) {
            if (tool == null || (miningTool != null && miningTool.getItem() == tool.getItem())) return;

            float oldPerTick = getPerTickDelta(miningTool);
            float newPerTick = getPerTickDelta(tool);
            if (Float.isFinite(oldPerTick) && oldPerTick > 0 && Float.isFinite(newPerTick) && newPerTick > 0) {
                float elapsedTicks = Math.max(((System.currentTimeMillis() - startTime) / 50.0f) + 1.0f, 1.0f);
                float rawProgress = oldPerTick * elapsedTicks;      // progress so far, before the threshold
                float newElapsed = rawProgress / newPerTick;        // ticks to reach that same progress with the new tool
                startTime = System.currentTimeMillis() - (long) ((newElapsed - 1.0f) * 50.0f);
            }
            miningTool = tool;
            recomputeInsta();
        }

        /**
         * Sets the initial mining tool with no rebase (progress restarts from now). Used when a block is
         * created already mining with a non-best tool — e.g. a double-break primary that starts out holding
         * the secondary's tool — so it never gets credited progress it didn't make.
         */
        public void initMiningTool(ItemStack tool) {
            if (tool == null) return;
            this.miningTool = tool;
            this.startTime = System.currentTimeMillis();
            recomputeInsta();
        }

        private float getPerTickDelta() {
            return getPerTickDelta(miningTool);
        }

        private float getPerTickDelta(ItemStack bestTool) {
            return KekMine.perTickDelta(state, pos, bestTool, envFactor());
        }

        /**
         * The water / airborne factor the server may be judging by: the slowest of now and the last two ticks,
         * as it goes by the last movement packet it has. It rates the whole break with the factor of the moment,
         * so a jump only holds a break up until we are back on the ground.
         */
        private float envFactor() {
            return Math.min(environmentFactor(), Math.min(thisTickEnvFactor, lastTickEnvFactor));
        }

        /** Whether a decoy can hide this block's STOP from Grim; worked out once a tick. */
        private boolean hidden() {
            if (hiddenTick != kekStance.tickCounter) {
                hiddenTick = kekStance.tickCounter;
                hidden = kekStance.canHide(pos, miningTool);
            }
            return hidden;
        }

        /** Progress this break has to reach: the early threshold only while Grim can be kept from timing it. */
        private float targetProgress() {
            return isPrimary && hidden() ? kekStance.breakThreshold.get().floatValue() : 1.0f;
        }

        /** Progress toward a full break, whatever the target is. */
        private float rawProgress() {
            float perTick = getPerTickDelta();
            if (perTick <= 0) return 0f;
            return perTick * Math.max(((System.currentTimeMillis() - startTime - BREAK_SAFETY_MS) / 50.0f) + 1.0f, 1.0f);
        }

        /** Ticks of mining left before this block reaches its target. */
        private float ticksLeft() {
            float perTick = getPerTickDelta();
            if (perTick <= 0) return Float.MAX_VALUE;
            return (targetProgress() - rawProgress()) / perTick;
        }

        private double getProgress() {
            if (client.player == null || client.world == null || blockHardness < 0) return 0.0;

            float perTick = getPerTickDelta();
            if (perTick <= 0) return Integer.MAX_VALUE;

            // BREAK_SAFETY_MS holds us one tick behind our own estimate. The server breaks on
            // delta * (serverTicks + 1) >= threshold, and our wall-clock elapsed maps onto its integer tick
            // count only approximately — a tick of jitter is enough to put the STOP just under the boundary,
            // where the server rejects the break outright and we lose the whole block. Being one tick late
            // costs 50ms; being one tick early costs the block.
            float elapsedTicks = Math.max(((System.currentTimeMillis() - startTime - BREAK_SAFETY_MS) / 50.0f) + 1.0f, 1.0f);
            float currentProgress = perTick * elapsedTicks;

            return Math.min(currentProgress / targetProgress(), 1.0);
        }

        /** Per-tick break progress with the tool this block would be mined with; higher = faster. For sorting. */
        public float perTickDelta() {
            return getPerTickDelta(miningTool);
        }
    }

    /**
     * Per-tick break progress for {@code tool} on {@code state} at {@code pos} (>= 1.0 means it breaks in one
     * tick). Shared by {@link MineContext} and the standalone insta-break check so both predict identically.
     *
     * Mirrors vanilla's {@code PlayerEntity#getBlockBreakingSpeed} / {@code BlockState#calcBlockBreakingDelta},
     * but evaluated for an ARBITRARY tool instead of the held one, so silent-swap predicts against the tool the
     * break will actually happen with. That is why the base speed is read off {@code tool} directly: seeding it
     * from {@code player.getBlockBreakingSpeed()} and only overwriting it for tools faster than bare hand left
     * every environmental modifier below (haste, fatigue, submerged, airborne) applied TWICE on any block whose
     * predicted tool isn't faster than a fist — vanilla has already baked them into that value.
     */
    static float perTickDelta(BlockState state, BlockPos pos, ItemStack tool, float envFactor) {
        return perTickDelta(state, pos, tool, envFactor, efficiencyBonus(tool));
    }

    static float perTickDelta(BlockState state, BlockPos pos, ItemStack tool, float envFactor, float efficiency) {
        if (mc.player == null || mc.world == null) return 0f;
        float hardness = state.getHardness(mc.world, pos);
        int h = (!state.isToolRequired() || (tool != null && tool.isSuitableFor(state))) ? 30 : 100;

        // Base tool speed, exactly as PlayerInventory#getBlockBreakingSpeed reads it off the selected stack.
        float speed = (tool == null || tool.isEmpty()) ? 1.0f : tool.getMiningSpeedMultiplier(state);

        // Vanilla adds the MINING_EFFICIENCY attribute here, but that only reflects what is currently HELD; for
        // a predicted tool the enchantment has to be scored by hand. Same "> 1.0" gate as vanilla.
        if (speed > 1.0f) speed += efficiency;

        if (StatusEffectUtil.hasHaste(mc.player)) {
            speed *= 1.0F + (StatusEffectUtil.getHasteAmplifier(mc.player) + 1) * 0.2F;
        }

        if (mc.player.hasStatusEffect(StatusEffects.MINING_FATIGUE)) {
            float i = switch (mc.player.getStatusEffect(StatusEffects.MINING_FATIGUE).getAmplifier()) {
                case 0 -> 0.3F;
                case 1 -> 0.09F;
                case 2 -> 0.0027F;
                default -> 8.1E-4F;
            }; speed *= i;
        }

        speed *= (float) mc.player.getAttributeValue(EntityAttributes.BLOCK_BREAK_SPEED);
        speed *= envFactor;
        return speed / hardness / h;
    }

    static float perTickDelta(BlockState state, BlockPos pos, ItemStack tool) {
        return perTickDelta(state, pos, tool, environmentFactor());
    }

    private static float efficiencyBonus(ItemStack tool) {
        int level = tool == null || tool.isEmpty() ? 0 : Utils.getEnchantmentLevel(tool, EFFICIENCY);
        return level > 0 ? level * level + 1 : 0;
    }

    /**
     * {@link #perTickDelta} the way Grim rates a hotbar item. For a 1.21+ client that is with the
     * MINING_EFFICIENCY attribute, so the Efficiency of the HELD item counts for every slot. For an older client
     * (ViaFabricPlus) each item counts with its own.
     */
    private static float grimDelta(BlockState state, BlockPos pos, ItemStack stack, float env, float heldEfficiency) {
        return perTickDelta(state, pos, stack, env, ViaHelper.isBelow1_21() ? efficiencyBonus(stack) : heldEfficiency);
    }

    /**
     * Whether the server has us holding {@code held} with its Efficiency, going by the attribute it syncs. Older
     * versions have no such attribute: ViaVersion and ViaFabricPlus both make one up client-side, which adds up
     * to twice the real value and says nothing about the server, so there it can only be waited for.
     */
    private static boolean efficiencySynced(ItemStack held) {
        if (ViaHelper.isBelow1_21()) return true;
        return Math.abs((float) mc.player.getAttributeValue(EntityAttributes.MINING_EFFICIENCY) - efficiencyBonus(held)) < 0.5f;
    }

    /**
     * The water and airborne part of vanilla's break speed for this instant: the submerged-mining-speed
     * attribute while our eyes are under water (0.2, or 1.0 with aqua affinity) and a fifth while off the
     * ground. Split out because this is the part that flickers: swimming, or bobbing on the sea floor, flips
     * on-ground from tick to tick, so a break has to be predicted against the worst value it has seen.
     */
    static float environmentFactor() {
        if (mc.player == null) return 1.0f;
        float factor = 1.0f;
        if (mc.player.isSubmergedIn(FluidTags.WATER)) {
            float submerged = (float) mc.player.getAttributeValue(EntityAttributes.SUBMERGED_MINING_SPEED);
            // Emulated twice over below 1.21, see efficiencySynced; Aqua Affinity makes it 1.0 at most.
            factor *= ViaHelper.isBelow1_21() ? Math.min(submerged, 1.0f) : submerged;
        }
        if (!mc.player.isOnGround()) factor /= 5.0F;
        return factor;
    }

    /**
     * Whether the block at {@code pos} breaks in a single tick with our BEST usable tool (not necessarily the
     * one in hand). Used to detect insta-breakable blocks under silent-swap, where the held item isn't the tool
     * so vanilla's own held-item {@code canInstaBreak} would miss them and route the block to the slow path.
     */
    public static boolean bestToolInstaBreaks(BlockPos pos) {
        return instaBreaks(pos, false);
    }

    /** Whether the held item breaks the block at {@code pos} in a single tick, by our own rating of it. */
    public static boolean heldInstaBreaks(BlockPos pos) {
        return instaBreaks(pos, true);
    }

    private static boolean instaBreaks(BlockPos pos, boolean held) {
        if (mc.player == null || mc.world == null) return false;
        BlockState state = mc.world.getBlockState(pos);
        if (state.isAir()) return false;
        return perTickDelta(state, pos, held ? mc.player.getMainHandStack() : bestUsableTool(state)) >= 1.0f;
    }

    /**
     * Whether {@code stack} can actually harvest {@code state}. Blocks that require a tool (stone → pickaxe,
     * obsidian → diamond+ pickaxe) need a suitable tool to drop / break; blocks that don't (wool, leaves,
     * dirt) can be broken by anything, so the fastest tool wins even if it isn't "suitable" — e.g. shears on
     * wool report isSuitableFor == false yet are by far the fastest.
     */
    private static boolean canHarvest(ItemStack stack, BlockState state) {
        return !state.isToolRequired() || stack.isSuitableFor(state);
    }

    /** Best usable tool across hotbar + main inventory (never offhand/armor), without moving anything. */
    private static ItemStack bestUsableTool(BlockState state) {
        if (mc.player == null) return ItemStack.EMPTY;
        ItemStack hand = mc.player.getMainHandStack();
        ItemStack best = hand;
        // Only credit the hand's speed if it can actually harvest the block, so a fast-but-wrong-tier tool in
        // hand (e.g. a gold pick on obsidian) doesn't block a slower suitable tool from being chosen.
        float bestSpeed = canHarvest(hand, state) ? hand.getMiningSpeedMultiplier(state) : 0f;
        for (int i = 0; i < 36; i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (stack.isEmpty()) continue;
            if (kekStance.preventToolBreaking.get() && !isItemNotBrokenTool(stack)) continue;
            if (!canHarvest(stack, state)) continue;
            float speed = stack.getMiningSpeedMultiplier(state);
            if (speed > bestSpeed) {
                bestSpeed = speed;
                best = stack;
            }
        }
        return best;
    }

    /**
     * Whether the currently held tool is an effective tool for this block: it can harvest it AND mines it
     * faster than bare hand. Used by KekNuker's Efficient sort to group blocks by the tool in hand (e.g. a
     * shovel prioritizes dirt/sand/gravel) so we mine everything reachable with the current tool before swapping.
     */
    public static boolean heldToolEffectiveFor(BlockState state) {
        if (mc.player == null) return false;
        ItemStack hand = mc.player.getMainHandStack();
        return canHarvest(hand, state) && hand.getMiningSpeedMultiplier(state) > 1.0f;
    }

    /** True if the current main hand is already the tool we'd break this block with. */
    private boolean holdingBestTool(BlockState state) {
        if (mc.player == null) return true;
        ItemStack hand = mc.player.getMainHandStack();
        //if (!canHarvest(hand, state)) return false; // can't harvest with this — must swap to a suitable tool
        return hand.getMiningSpeedMultiplier(state) >= bestUsableTool(state).getMiningSpeedMultiplier(state);
    }

    /**
     * Selects the fastest harvesting tool for the block at {@code pos}, moving it into the hotbar if it's in
     * the main inventory. Uses the same {@link #canHarvest} selection as our prediction (so shears-on-wool and
     * similar are handled), unlike {@link InventoryManager#switchToBestTool} which requires strict suitability.
     */
    public void swapToBestTool(BlockPos pos) {
        if (mc.player == null || mc.world == null) return;
        int slot = getBestToolSlotInHotbar(mc.world.getBlockState(pos));
        selectHotbarSlot(slot);
    }

    /** The hotbar slot the SERVER currently has selected: our silent hold if one is active, else the real one. */
    private int selectedServerSlot() {
        if (mc.player == null) return 0;
        return holdRestoreSlot >= 0 && serverSlot >= 0 ? serverSlot : mc.player.getInventory().selectedSlot;
    }

    private ItemStack serverHeldStack() {
        return mc.player.getInventory().getStack(selectedServerSlot());
    }

    /** Whether the server has us holding {@code ctx}'s tool, with its Efficiency synced: what a decoy START needs. */
    private boolean toolSynced(MineContext ctx) {
        ItemStack held = serverHeldStack();
        return held.getItem() == ctx.miningTool.getItem() && efficiencySynced(held)
            && (!ViaHelper.isBelow1_21() || toolSettled());
    }

    /** Keeps {@link #serverSlotSince} up to date; called every tick and after every slot packet of ours. */
    private void trackServerSlot() {
        int slot = selectedServerSlot();
        if (slot == lastServerSlot) return;
        lastServerSlot = slot;
        serverSlotSince = tickCounter;
    }

    /** Whether the server has had its selected item long enough to rate a break with its Efficiency. */
    private boolean toolSettled() {
        trackServerSlot();
        int ticks = tickCounter - serverSlotSince;
        // Below 1.21 nothing tells us when the server got there, so leave it a tick more.
        if (ticks < MIN_SETTLED_TICKS + (ViaHelper.isBelow1_21() ? 1 : 0)) return false;
        return ticks >= SETTLE_TIMEOUT_TICKS || efficiencySynced(serverHeldStack());
    }

    /**
     * Whether a silent break of a block that breaks on its START still has to wait for the tool to settle
     * server-side, which this sets going. Never true for a block that has to be mined.
     */
    private boolean needsSilentSettle(BlockPos pos, BlockState state) {
        // Instant even without any Efficiency: whatever the server has us holding will do.
        if (perTickDelta(state, pos, serverHeldStack(), environmentFactor(), 0f) >= 1.0f) return false;
        if (perTickDelta(state, pos, bestUsableTool(state)) < 1.0f) return false;
        // A parked block is finishing right now with another tool: let it, instead of fighting over the slot.
        if (secondary != null && secondary.silent && !secondary.currentlyMining && !sameToolFor(state, secondary.state)) return true;
        holdTool(state);
        return !toolSettled();
    }

    /** Selects {@code slot} server-side only, to be given back by {@link #restoreAfterHold}. */
    private void silentSelect(int slot) {
        if (slot == selectedServerSlot()) return;
        if (holdRestoreSlot < 0) {
            holdRestoreSlot = mc.player.getInventory().selectedSlot;
            holdRestoreTick = tickCounter; // until restoreAfterHold says how long
        }
        sendSlotPacket(slot);
    }

    /** Ends a {@link #silentSelect}: back to the real slot after {@code hold-ticks}, or right away at 0. */
    private void restoreAfterHold() {
        if (holdRestoreSlot < 0) return;
        int hold = holdTicks.get();
        if (hold > 0) holdRestoreTick = Math.max(holdRestoreTick, tickCounter + hold);
        else restoreSlot();
    }

    private void restoreSlot() {
        if (holdRestoreSlot >= 0) sendSlotPacket(holdRestoreSlot);
        holdRestoreSlot = -1;
        serverSlot = -1;
    }

    /** True if {@code slot} holds a tool at least as fast on {@code state} as the one we'd pick for it. */
    private boolean slotHoldsBestTool(int slot, BlockState state) {
        if (mc.player == null || slot < 0 || slot > 8) return false;
        ItemStack stack = mc.player.getInventory().getStack(slot);
        return stack.getMiningSpeedMultiplier(state) >= bestUsableTool(state).getMiningSpeedMultiplier(state);
    }

    /**
     * Keeps the tool for {@code state} selected SERVER-SIDE for the next few ticks; called every tick for as
     * long as it is needed.
     *
     * A parked block is not completed by a packet of ours: the server re-derives its progress every tick from
     * the item the player is holding AT THAT MOMENT. So under silent-swap, where the real slot comes back a few
     * ticks after the break packets, a parked block would make no progress without this. A silent break that
     * is about to be hidden by a decoy needs it too: the decoy is only good once the tool is what the server
     * has us holding.
     */
    private void holdTool(BlockState state) {
        if (mc.player == null) return;
        if (!slotHoldsBestTool(selectedServerSlot(), state)) silentSelect(getBestToolSlotInHotbar(state));
        if (holdRestoreSlot >= 0) holdRestoreTick = Math.max(holdRestoreTick, tickCounter + PARK_HOLD_TICKS);
    }

    /**
     * Whether a manual click on {@code pos} should be handled by KekMine, according to the list filter.
     * Blocks that fail it are left to vanilla mining. Module-driven breaks (kek-nuker, echest-farmer, ...)
     * call {@link #handleBlockClick} directly and are intentionally not filtered here.
     */
    public boolean passesListFilter(BlockPos pos) {
        if (mc.world == null) return true;
        Block block = mc.world.getBlockState(pos).getBlock();
        return switch (listMode.get()) {
            case Whitelist -> whitelist.get().contains(block);
            case Blacklist -> !blacklist.get().contains(block);
            case Disabled -> true;
        };
    }

    public void onStartBreakingBlock(BlockPos pos) {
        if (mc.world == null) return;
        if (!BlockUtils.canBreak(pos, mc.world.getBlockState(pos))) return;

        if (notInRange(pos)) return;
        if (isMining(pos)) return;
        handleBlockClick(pos, mc.world.getBlockState(pos), canSilentSwap());
    }

    public boolean isMining(BlockPos pos) {
        if (primary != null && primary.pos.equals(pos)) return true;
        if (secondary != null && secondary.pos.equals(pos)) return true;
        for (MineContext ctx : awaiting) if (ctx.pos.equals(pos)) return true;
        return queue.contains(pos);
    }

    public boolean canBreak() {
        return primary == null && secondary == null && !queue.isEmpty();
    }

    public boolean idle() {
        return primary == null && secondary == null && queue.isEmpty() && awaiting.isEmpty();
    }

    /** True when a module (nuker / echest farmer) is driving breaks rather than a manual player click. */
    private boolean moduleDriving() {
        return Modules.get().get(KekNuker.class).isActive() || getIsEchestFarming() || currentlyEchestFarming;
    }

    /** Silent-swap is only ever allowed for manual clicks; module-driven breaks always hold the real tool. */
    public boolean canSilentSwap() {
        return silentSwap.get() && !moduleDriving();
    }

    /**
     * Whether the primary may be handed off into the secondary slot right now.
     *
     * The server tracks exactly ONE parked block (its {@code failedToMine} slot). The early STOP that parks a
     * block is guarded by {@code if (!this.failedToMine)} — if that slot is still occupied the STOP is
     * SILENTLY dropped (no rejection, no block update), and the START we send for the next block immediately
     * overwrites the mining slot. The block we thought we parked then has no server-side state at all and can
     * never break, however many STOPs we send for it later. So a handoff needs:
     *
     * <ul>
     *   <li>the previous secondary confirmed broken AND a server tick elapsed since the slot freed
     *       ({@link #secondarySlotFreeAt}) — the block reading air locally is not enough on its own;</li>
     *   <li>a primary that is still genuinely mining. A primary which already fired its break STOP and is
     *       sitting in {@code finishBlock}'s confirmation window has {@code currentlyMining == false}; parking
     *       it would send a SECOND STOP for a block the server is already destroying and burn the one parked
     *       slot on a corpse. At any ping above a tick that used to happen on every single cycle.</li>
     *   <li>a decoy, with the primary's tool selected server-side, to hide the park from Grim.</li>
     * </ul>
     */
    private boolean canOpenSecondary() {
        return secondary == null
            && System.currentTimeMillis() >= secondarySlotFreeAt
            && primary != null
            && primary.currentlyMining
            && primary.getProgress() < 1.0
            && primary.hidden()
            && toolSynced(primary);
    }

    /** Marks the secondary slot free, keeping it reserved for the grace period the server still needs. */
    private void releaseSecondarySlot(boolean confirmedBroken) {
        secondary = null;
        // A confirmed break clears the server's parked slot in the same tick it sends the update, so one tick
        // of grace is enough. A timeout means the block never broke — the server very likely still has it
        // parked, so hold the slot for a full cooldown rather than corrupting the next handoff.
        secondarySlotFreeAt = System.currentTimeMillis() + (confirmedBroken ? SECONDARY_SLOT_GRACE_MS : COOLDOWN_MS);
    }

    /** Whether two blocks resolve to the same best tool item (i.e. can be mined without a tool switch). */
    private boolean sameToolFor(BlockState a, BlockState b) {
        ItemStack ta = bestUsableTool(a);
        ItemStack tb = bestUsableTool(b);
        if (ta.isEmpty() && tb.isEmpty()) return true;
        return ta.getItem() == tb.getItem();
    }

    public static void instantKekBlock(BlockPos pos) {
        if (pos == null || mc.player == null) return;
        instantKekBlock(pos, kekStance.closestVisibleFace(pos), kekStance.canSilentSwap());
    }

    public static void instantKekBlock(BlockPos pos, Direction dir, boolean silent) {
        if (pos != null) kekStance.vanillaInstaBreak(pos, dir, silent);
    }

    /**
     * Breaks an insta-mineable block exactly the way vanilla {@code ClientPlayerInteractionManager} does: a
     * single sequenced START_DESTROY_BLOCK, with the block removed locally (full block-break lifecycle) inside
     * the packet creator. NONE of the fast-break machinery (decoys, break-threshold gating) touches insta
     * blocks — they must follow normal block-breaking rules. This is self-contained so
     * it works whether it's driven by the mixin, the module tick, or (later) the nuker, without routing back
     * through the vanilla input methods (which our own mixin cancels).
     */
    private void vanillaInstaBreak(BlockPos pos, Direction dir, boolean silent) {
        if (mc.world == null || mc.player == null || mc.interactionManager == null) return;
        if (isMining(pos)) return;
        BlockState state = mc.world.getBlockState(pos);
        if (state.isAir()) return;

        // Non-silent: vanilla breaks with the held item, so make sure a harvesting tool is actually in hand.
        // If not, swap this tick and let the next attack break it (don't drop the block).
        if (!silent && !holdingBestTool(state)) {
            swapToBestTool(pos);
            if (!queue.contains(pos)) queue.addFirst(pos);
            return;
        }

        // Silent: the tool has to be settled server-side by the time the START arrives. Until then the block
        // waits in the queue.
        if (silent && needsSilentSettle(pos, state)) {
            if (!queue.contains(pos)) queue.addFirst(pos.toImmutable());
            return;
        }

        // Vanilla insta-break: predict the removal locally inside the packet creator, exactly like
        // ClientPlayerInteractionManager#attackBlock, then send the single START_DESTROY_BLOCK.
        mc.interactionManager.sendSequencedPacket(mc.world, sequence -> {
            breakBlockLikeVanilla(pos, state);
            return new PlayerActionC2SPacket(PlayerActionC2SPacket.Action.START_DESTROY_BLOCK, pos, dir, sequence);
        });

        if (silent) restoreAfterHold();

        trackMinedStat(state);
        lastBlock = pos;
        // Counts as a break for the cooldown: like vanilla, the next block waits it out.
        lastBreakTime = System.currentTimeMillis();
    }

    /**
     * Mirrors {@code ClientPlayerInteractionManager#breakBlock}'s client-side prediction: run the block's
     * break lifecycle and replace it with its fluid state (air for non-waterlogged blocks). The server excludes
     * the breaking player from its own WorldEvent 2001 echo, so we fire it locally for the break particles/sound.
     */
    private void breakBlockLikeVanilla(BlockPos pos, BlockState state) {
        Block block = state.getBlock();
        state.onBlockBreakStart(mc.world, pos, mc.player);
        block.onBreak(mc.world, pos, state, mc.player);
        FluidState fluid = mc.world.getFluidState(pos);
        boolean removed = mc.world.setBlockState(pos, fluid.getBlockState(), Block.NOTIFY_ALL);
        if (removed) block.onBroken(mc.world, pos, state);
        mc.world.syncWorldEvent(2001, pos, Block.getRawIdFromState(state));
    }

    @Override
    public void onDeactivate() {
        restoreSlot();
        awaiting.clear();
        slotPackets.clear();
        lastInstantTick = -1;
        lastTickEnvFactor = thisTickEnvFactor = 1.0f;
        lastServerSlot = -1;
        serverSlotSince = 0;
        primary = null;
        secondary = null;
        queue.clear();
        lastBlock = null;
        holdRestoreTick = -1;
        tickCounter = 0;
        lastBreakTime = 0L;
        secondarySlotFreeAt = 0L;
        decoy = null;
        nextDecoyScan = nextDecoyUpgrade = lastDecoyAt = 0L;
        grimTarget = grimRemembered = null;
    }

    /**
     * Resolves the hotbar slot to hold for breaking {@code state}. Hotbar and inventory tools are treated
     * the same way: the fastest tool that can harvest the block is selected if it's already in the hotbar,
     * otherwise it's moved from the main inventory into the hotbar and that destination slot is returned.
     * Falls back to the current slot when nothing better exists. Uses {@link #canHarvest} (not raw
     * isSuitableFor) so fast non-"suitable" tools like shears on wool are still chosen.
     */
    private int getBestToolSlotInHotbar(BlockState state) {
        if (mc.player == null) return 0;
        float bestSpeed = 1.0f;
        int bestSlot = mc.player.getInventory().selectedSlot;

        // hotbar first, so we never move an item we could just select
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (preventToolBreaking.get() && !isItemNotBrokenTool(stack)) continue;
            if (!canHarvest(stack, state)) continue;
            float speed = stack.getMiningSpeedMultiplier(state);
            if (speed > bestSpeed) {
                bestSpeed = speed;
                bestSlot = i;
            }
        }

        // then the main inventory (9..35, never offhand/armor): if a strictly better harvesting tool lives
        // there, pull it into the hotbar and select its destination
        int bestInvSlot = -1;
        for (int i = 9; i < mc.player.getInventory().main.size(); i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (stack.isEmpty()) continue;
            if (preventToolBreaking.get() && !isItemNotBrokenTool(stack)) continue;
            if (!canHarvest(stack, state)) continue;
            float speed = stack.getMiningSpeedMultiplier(state);
            if (speed > bestSpeed) {
                bestSpeed = speed;
                bestInvSlot = i;
            }
        }
        if (bestInvSlot != -1) {
            int hotbarSlot = moveItemstackToHotbar(mc.player.getInventory().getStack(bestInvSlot));
            bestSlot = Math.max(0, Math.min(8, hotbarSlot));
        }

        return bestSlot;
    }

    public void handleBlockClick(BlockPos pos, BlockState state, boolean silent) {
        // Break from the face pointing toward our eyes, not a hardcoded UP — the server rejects digs against a
        // face it can't see us reaching, which was causing blocks to intermittently fail to break.
        handleBlockClick(pos, state, closestVisibleFace(pos), silent);
    }

    public void handleBlockClick(BlockPos pos, BlockState state, Direction dir, boolean silent) {
        if (isMining(pos)) return;
        if (isEating()) return;

        if (primary != null && !(doubleBreak.get() && canOpenSecondary())) {
            if (!queue.contains(pos)) queue.addLast(pos);
            return;
        }

        if (primary == null) {
            // Respect the inter-mine cooldown: a fresh block may not start breaking until it's expired. Keep the
            // block queued so it starts the moment the cooldown ends.
            if (!canStart()) {
                if (!queue.contains(pos)) queue.addLast(pos);
                return;
            }
            if (!silent && !holdingBestTool(state)) {
                // swap this tick, then break next tick with the tool actually held (don't drop the block)
                swapToBestTool(pos);
                if (!queue.contains(pos)) queue.addFirst(pos);
                return;
            }
            if (silent && needsSilentSettle(pos, state)) {
                if (!queue.contains(pos)) queue.addFirst(pos);
                return;
            }
            primary = new MineContext(pos, state, true, silent);
            sendStartPackets(pos, dir, primary);
        } else {
            park(pos, state, dir, silent);
        }
    }

    private void park(BlockPos pos, BlockState state, Direction dir, boolean silent) {
        trace("PARK", primary.pos);
        hideStop(primary.pos);
        sendSequencedAction(PlayerActionC2SPacket.Action.STOP_DESTROY_BLOCK, primary.pos, closestVisibleFace(primary.pos));
        secondary = primary.toSecondary();
        primary = new MineContext(pos, state, true, silent);
        // The new primary starts out holding the secondary's tool. If that isn't its own tool, mine it with
        // the held tool from the start so its predicted threshold matches what the server does.
        if (!sameToolFor(primary.state, secondary.state)) primary.initMiningTool(secondary.miningTool);
        sendStartPackets(primary.pos, dir, primary);
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null) return;
        tickCounter++;
        lastTickEnvFactor = thisTickEnvFactor;
        thisTickEnvFactor = environmentFactor();
        if (holdRestoreSlot >= 0 && tickCounter >= holdRestoreTick) restoreSlot();
        trackServerSlot();
        tickAwaiting();
        if (isEating() || mc.player.isUsingItem()) return;

        fillContextsFromQueue();

        // The secondary is the older break and owns the held tool, so it progresses with its own tool. When the
        // primary needs a DIFFERENT tool we can only hold one at a time, so the primary is mined (and predicted)
        // with the secondary's held tool until the secondary is gone, then switched back to its own tool. This
        // keeps our predicted threshold in sync with what the server actually does, avoiding rejected breaks.
        boolean toolConflict = primary != null && secondary != null && !sameToolFor(primary.state, secondary.state);

        if (secondary != null && secondary.getProgress() >= 1.0) {
            finishBlock(secondary);
        }

        // finishBlock above may have cleared the secondary this tick, so re-check it before relying on it.
        if (primary != null) {
            if (toolConflict && secondary != null) {
                // The secondary has tool priority (it existed first — it came from the previous primary), so it
                // owns the held tool. We can only hold one tool, so mine the new primary with that same held
                // tool and predict its speed / threshold accordingly, matching what the server actually does.
                // Its own-best-tool threshold would be wrong here and cause rejected / never-breaking blocks.
                primary.setMiningTool(secondary.miningTool);
                // A silent primary waits for its own tool instead: both would be selecting theirs server-side.
                if ((!primary.silent || !primary.currentlyMining) && readyToFinish(primary)) finishBlock(primary);
            } else if (!primary.silent && !holdingBestTool(primary.state)) {
                // Secondary just broke but we're still holding its tool. If the primary is already done with
                // that tool, finish it now; otherwise swap to the primary's own tool for the rest of the break.
                if (readyToFinish(primary)) finishBlock(primary);
                else swapToBestTool(primary.pos);
            } else {
                // Holding the primary's own tool: switch it back to its best tool (rebasing progress off any
                // conflict tool) and mine normally.
                primary.setMiningTool(bestUsableTool(primary.state));
                if (readyToFinish(primary)) finishBlock(primary);
            }
        }

        updateMiningContexts();

        // Handle rebreak if allowed and not busy breaking other blocks
        if (autoRebreak.get() && lastBlock != null && idle() && !notInRange(lastBlock)) {
            rebreakLastBlock(lastBlock, mc.world.getBlockState(lastBlock), canSilentSwap());
        }
    }

    /**
     * Whether the primary's STOP may go out now. A silent break first gets its tool selected server-side and
     * waits for it to settle, decoy or not. A break that is hidden from Grim also waits for its tool to be what
     * the server has us holding, with its Efficiency synced, because the decoy is rated with that.
     */
    private boolean readyToFinish(MineContext ctx) {
        // A finished context is only waiting for its confirmation (or timeout) in finishBlock.
        if (!ctx.currentlyMining) return true;
        boolean settle = ctx.silent && !ctx.isInstaBreakable;
        if (settle && ctx.ticksLeft() <= SETTLE_TICKS) holdTool(ctx.state);
        if (ctx.getProgress() < 1.0) return false;
        if (settle && !toolSettled()) return false;
        if (!ctx.hidden() || toolSynced(ctx)) return true;
        // Never synced: once the block is mined in full there is nothing left to hide.
        return ctx.rawProgress() >= 1.0f;
    }

    private void updateMiningContexts() {
        if (primary != null && isBlockGone(primary.pos)) primary = null;
        if (secondary != null && isBlockGone(secondary.pos)) releaseSecondarySlot(true);
        queue.removeIf(this::isBlockGone);
    }

    private boolean isBlockGone(BlockPos pos) {
        BlockState state = mc.world.getBlockState(pos);
        return state.isAir() || notInRange(pos);
    }

    private void fillContextsFromQueue() {
        if (queue.isEmpty()) return;

        if (primary == null) {
            // Respect the inter-mine cooldown before starting a fresh block (leave it queued until it expires).
            if (!canStart()) return;
            BlockPos pos = queue.pollFirst();
            BlockState state = mc.world.getBlockState(pos);
            boolean silent = canSilentSwap();
            if (!silent && !holdingBestTool(state)) {
                swapToBestTool(pos);
                queue.addFirst(pos); // don't drop the block while we spend this tick swapping tools
                return;
            }
            if (silent && needsSilentSettle(pos, state)) {
                queue.addFirst(pos); // it breaks on its START, so the tool has to be settled by then
                return;
            }
            primary = new MineContext(pos, state, true, silent);
            sendStartPackets(primary.pos, closestVisibleFace(primary.pos), primary);
            // Falls through to the handoff below ON PURPOSE: if more blocks are waiting, this one is parked in
            // the SAME tick it started and the next block becomes the primary. A park only registers while it
            // is still in the same batch as the START, so parking has to happen here, not several ticks later
            // once the slot happens to free up.
        }

        // The primary is gone already if it was finished in the tick it started.
        if (primary == null || queue.isEmpty() || !doubleBreak.get()) return;

        // A silent primary is parked with its tool selected server-side, which takes a tick or two to settle.
        if (primary.silent && primary.currentlyMining && secondary == null && primary.hidden()) holdTool(primary.state);

        if (canOpenSecondary()) {
            BlockPos nextPos = queue.pollFirst();
            park(nextPos, mc.world.getBlockState(nextPos), closestVisibleFace(nextPos), canSilentSwap());
        }
    }

    private void sendStartPackets(BlockPos pos, Direction dir) {
        BlockState state = mc.world.getBlockState(pos);
        sendSequencedAction(PlayerActionC2SPacket.Action.START_DESTROY_BLOCK, pos, dir);
        if (state.isAir()) return;
        // What Grim makes of this START: FastBreak times it unless the held item breaks the block at once,
        // WrongBreak remembers it unless some hotbar item does.
        float env = environmentFactor();
        float efficiency = (float) mc.player.getAttributeValue(EntityAttributes.MINING_EFFICIENCY);
        if (grimDelta(state, pos, serverHeldStack(), env, efficiency) < 1.0f) grimTarget = pos;
        boolean hotbarInstant = false;
        for (int i = 0; i < 9 && !hotbarInstant; i++) {
            hotbarInstant = grimDelta(state, pos, mc.player.getInventory().getStack(i), env, efficiency) >= 1.0f;
        }
        if (!hotbarInstant) grimRemembered = pos;
    }

    private void sendStop(BlockPos pos, Direction dir) {
        boolean hid = hideStop(pos);
        if (!hid) trace("NO-DECOY", pos);
        sendSequencedAction(PlayerActionC2SPacket.Action.STOP_DESTROY_BLOCK, pos, dir);
        grimRemembered = pos;
        if (!hid) lastBreakTime = System.currentTimeMillis();
    }

    // --- decoy ----------------------------------------------------------------------------------------------

    /** Whether a STOP for {@code pos}, sent while holding {@code tool}, can be hidden from Grim's FastBreak. */
    private boolean canHide(BlockPos pos, ItemStack tool) {
        if (!pos.equals(grimRemembered)) return false;
        BlockPos found = findDecoy(tool);
        return found != null && (slowFor(mc.world.getBlockState(found), found, tool, efficiencyBonus(tool)) || canSwitchSlots());
    }

    /** Whether the slot switch there and back that some decoys need still fits the slot packet budget. */
    private boolean canSwitchSlots() {
        long since = System.currentTimeMillis() - 1000;
        while (!slotPackets.isEmpty() && slotPackets.peekFirst() < since) slotPackets.pollFirst();
        return slotPackets.size() + 2 <= SLOT_PACKETS_PER_SECOND;
    }

    private boolean hideStop(BlockPos pos) {
        // After a decoy START this STOP is only one WrongBreak expects if the block it remembers is ours.
        if (!pos.equals(grimRemembered)) return false;
        if (grimTarget != null && !grimTarget.equals(pos) && System.currentTimeMillis() - lastDecoyAt < 1000) return true;
        return sendDecoyStart();
    }

    public boolean sendDecoyStart() {
        if (mc.player == null || mc.world == null) return false;
        ItemStack held = serverHeldStack();
        if (!efficiencySynced(held)) return false;
        BlockPos pos = findDecoy(held);
        if (pos == null) return false;

        BlockState state = mc.world.getBlockState(pos);
        float efficiency = efficiencyBonus(held);
        int from = selectedServerSlot(), slowSlot = -1;
        if (!slowFor(state, pos, held, efficiency)) {
            // The held item breaks it at once, so the START has to come from a slot that doesn't. Away and back
            // between two server ticks: the server never sees the tool leave the hand.
            for (int i = 0; i < 9 && slowSlot < 0; i++) {
                if (slowFor(state, pos, mc.player.getInventory().getStack(i), efficiency)) slowSlot = i;
            }
            if (slowSlot < 0 || !canSwitchSlots()) return false;
            slotPackets.addLast(System.currentTimeMillis());
            slotPackets.addLast(System.currentTimeMillis());
            mc.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(slowSlot));
        }
        // Grim's PositionBreakA rejects a face that points away from our eyes.
        sendSequencedAction(PlayerActionC2SPacket.Action.START_DESTROY_BLOCK, pos, KekNuker.closestFace(mc.player.getEyePos(), pos));
        if (slowSlot >= 0) mc.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(from));

        grimTarget = pos;
        lastDecoyAt = System.currentTimeMillis();
        trace("DECOY", pos);
        return true;
    }

    /** Not an instant break with {@code stack} even on the ground and out of water. */
    private static boolean slowFor(BlockState state, BlockPos pos, ItemStack stack, float efficiency) {
        return grimDelta(state, pos, stack, 1.0f, efficiency) < 1.0f;
    }

    private int decoyRating(BlockState state, BlockPos pos, ItemStack held) {
        // Air clears FastBreak's target instead of moving it, liquids flag AirLiquidBreak.
        if (state.isAir() || !state.getFluidState().isEmpty() || state.getHardness(mc.world, pos) < 0) return 0;
        // Instant for a hotbar item even at the slowest we may be rated at.
        float env = Math.min(environmentFactor(), lastTickEnvFactor), efficiency = efficiencyBonus(held);
        boolean instant = false, slow = false;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (grimDelta(state, pos, stack, env, efficiency) >= 1.0f) instant = true;
            if (slowFor(state, pos, stack, efficiency)) slow = true;
        }
        if (!instant) return 0;
        if (slowFor(state, pos, held, efficiency)) return DECOY_DIRECT;
        return slow ? DECOY_SWAP : 0;
    }

    private boolean farEnough(BlockPos pos) {
        return mc.player.getEyePos().squaredDistanceTo(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5)
            >= DECOY_MIN_DISTANCE * DECOY_MIN_DISTANCE;
    }

    private BlockPos findDecoy(ItemStack held) {
        if (mc.player == null || mc.world == null) return null;
        long now = System.currentTimeMillis();
        int rating = decoy != null && farEnough(decoy) ? decoyRating(mc.world.getBlockState(decoy), decoy, held) : 0;
        if (rating == 0) decoy = null;
        if (rating == DECOY_DIRECT || (rating == DECOY_SWAP && now < nextDecoyUpgrade)) return decoy;
        if (rating == 0 && now < nextDecoyScan) return null;
        nextDecoyUpgrade = now + DECOY_UPGRADE_MS;

        // How well a block suits depends on its state alone, so rate each state once.
        Map<BlockState, Integer> rated = new IdentityHashMap<>();
        BlockPos[] fallback = {decoy};
        BlockPos direct = null;
        int chunkX = mc.player.getBlockX() >> 4, chunkZ = mc.player.getBlockZ() >> 4;
        for (int ring = 0; ring <= DECOY_CHUNK_RADIUS && direct == null; ring++) {
            for (int dx = -ring; dx <= ring && direct == null; dx++) {
                for (int dz = -ring; dz <= ring && direct == null; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != ring) continue;
                    direct = findDecoyInChunk(chunkX + dx, chunkZ + dz, held, rated, fallback);
                }
            }
        }
        decoy = direct != null ? direct : fallback[0];
        if (decoy == null) nextDecoyScan = now + DECOY_SCAN_MS;
        return decoy;
    }

    /**
     * A {@link #DECOY_DIRECT} decoy in one chunk, or null. The first {@link #DECOY_SWAP} one goes into
     * {@code fallback} if that is still empty. Sections whose palette holds nothing of use are skipped unread.
     */
    private BlockPos findDecoyInChunk(int chunkX, int chunkZ, ItemStack held, Map<BlockState, Integer> rated, BlockPos[] fallback) {
        WorldChunk chunk = mc.world.getChunkManager().getWorldChunk(chunkX, chunkZ);
        if (chunk == null) return null;

        BlockPos.Mutable pos = new BlockPos.Mutable(chunkX << 4, chunk.getBottomY(), chunkZ << 4);
        ToIntFunction<BlockState> rate = state -> {
            Integer known = rated.get(state);
            if (known == null) rated.put(state, known = decoyRating(state, pos, held));
            return known;
        };
        ChunkSection[] sections = chunk.getSectionArray();
        for (int i = 0; i < sections.length; i++) {
            ChunkSection section = sections[i];
            if (section == null || section.isEmpty()) continue;
            int least = fallback[0] == null ? DECOY_SWAP : DECOY_DIRECT;
            if (!section.hasAny(state -> rate.applyAsInt(state) >= least)) continue;
            int baseY = chunk.getBottomY() + (i << 4);
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        int rating = rate.applyAsInt(section.getBlockState(x, y, z));
                        if (rating == 0 || (rating == DECOY_SWAP && fallback[0] != null)) continue;
                        pos.set((chunkX << 4) + x, baseY + y, (chunkZ << 4) + z);
                        if (!farEnough(pos)) continue;
                        if (rating == DECOY_DIRECT) return pos.toImmutable();
                        fallback[0] = pos.toImmutable();
                    }
                }
            }
        }
        return null;
    }

    /** Debug trace of the break packet sequence, so a failing chain can be read off the log directly. */
    private void trace(String what, BlockPos pos) {
        if (!debug.get()) return;
        info("Tick: %d %s %s [PRIM=%s SEC=%s Q=%d]".formatted(
            tickCounter, what, pos == null ? "-" : pos.toShortString(),
            primary == null ? "-" : primary.pos.toShortString(),
            secondary == null ? "-" : secondary.pos.toShortString(),
            queue.size()));
    }

    private boolean canStart() {
        return System.currentTimeMillis() - lastBreakTime > 275;
    }

    /**
     * Sends START for a context. A silent block that breaks on its START needs its tool settled server-side
     * already; the callers see to that with {@link #needsSilentSettle}, all that is left here is giving the
     * real slot back.
     */
    private void sendStartPackets(BlockPos pos, Direction dir, MineContext ctx) {
        trace("START", pos);
        sendStartPackets(pos, dir);
        ctx.hiddenTick = -1; // what Grim remembers just changed
        if (ctx.isInstaBreakable) {
            if (ctx.silent) restoreAfterHold();
        } else if (finishesOnStart(ctx)) {
            lastInstantTick = tickCounter;
            finishBlock(ctx);
        }
    }

    /**
     * Whether the STOP can go out together with the START: the server counts the tick the START arrives in, so
     * one tick of mining already reaching the threshold is enough (stone with an Efficiency V netherite pickaxe
     * is at 0.78). Only with a decoy, as no STOP comes earlier than this one.
     */
    private boolean finishesOnStart(MineContext ctx) {
        return ctx == primary
            && tickCounter != lastInstantTick
            && (secondary == null || sameToolFor(ctx.state, secondary.state))
            && ctx.getPerTickDelta() >= breakThreshold.get().floatValue()
            && ctx.hidden()
            && toolSynced(ctx)
            && (!ctx.silent || toolSettled());
    }

    private void rebreakLastBlock(BlockPos pos, BlockState state, boolean silent) {
        if (mc.world == null || mc.player == null) return;
        if (silent) holdTool(state); // the server checks progress against the held item
        if (!hideStop(pos)) return;
        sendSequencedAction(PlayerActionC2SPacket.Action.STOP_DESTROY_BLOCK, pos, closestVisibleFace(pos));

        // The rebreak is always instant, so predict the removal client-side (which also stops it from
        // re-firing every tick) unless we're trusting server validation.
        if (!validateBreak.get() && !state.isAir()) {
            mc.world.syncWorldEvent(2001, pos, Block.getRawIdFromState(state));
            mc.world.setBlockState(pos, Blocks.AIR.getDefaultState(), 3);
        }
    }

    private void finishBlock(MineContext ctx) {
        if (mc.world == null || mc.player == null) return;

        // The break itself may only be fired once per context. currentlyMining acts as the guard:
        // once we've reached the threshold we send the break, then keep the ctx alive until the
        // block is actually gone (see the clear check below) without re-running any of this.
        if (ctx.currentlyMining) {

            ctx.currentlyMining = false;
            ctx.finishedAtTick = tickCounter;
            trace(ctx.isPrimary ? "FINISH-P" : "FINISH-S", ctx.pos);

            Direction face = closestVisibleFace(ctx.pos);

            if (!ctx.isPrimary) {
                // PARKED BLOCK: send NOTHING. The server owns this one now — it finishes it on its own timer,
                // a full break duration after the park. A STOP here is not a break request, it is a CANCEL:
                // arriving before the server's own completion it drops the block from the parked slot and the
                // block never breaks at all. It only ever appeared to work for a block parked ~1 tick after it
                // started, where our (stale) prediction happened to land just after the real completion.
                // All we send is the tool: the server's own completion tick reads the HELD item (see
                // holdTool), so under silent-swap the parked block never progresses without it. Grim sees
                // no packet for this break, so it starts no cooldown either.
                if (ctx.silent) holdTool(ctx.state);
            } else if (ctx.silent && ctx.isInstaBreakable) {
                // silent + insta: the break already fired on the START packet with the tool held (see the
                // sendStartPackets overload). Sending another swap/STOP here would double-fire and desync, so
                // there's nothing to send — just fall through to the predicted removal below.
                lastBreakTime = System.currentTimeMillis();
            } else if (ctx.silent) {
                // silent non-insta: select the tool, send the break while holding it, then restore.
                silentSelect(getBestToolSlotInHotbar(ctx.state));
                sendStop(ctx.pos, face);
                restoreAfterHold();
            } else {
                // non-silent: hold the tool this block was actually mined with, then send the break. During a
                // tool conflict that's the secondary's held tool (already in hand), so we must NOT yank it away
                // to this block's "best" tool — the server mined it with the held tool and expects the STOP there.
                if (mc.player.getMainHandStack().getItem() != ctx.miningTool.getItem()) swapToBestTool(ctx.pos);
                if (!ctx.isInstaBreakable) sendStop(ctx.pos, face);
                else lastBreakTime = System.currentTimeMillis();
            }

            // validate-break ON: trust the server, don't predict the removal (avoids ghost blocks); the
            // clear check below then waits for the real air/timeout. OFF: predict client-side for an instant
            // feel, which also makes isBlockGone true so the slot frees this same tick.
            if (ctx.isInstaBreakable && !validateBreak.get()) {
                mc.world.syncWorldEvent(2001, ctx.pos, Block.getRawIdFromState(ctx.state));
                mc.world.setBlockState(ctx.pos, Blocks.AIR.getDefaultState(), 3);
            }

            lastBlock = ctx.pos;

            // The server handles our packets in order, so the next START may go out while this STOP is still
            // being confirmed. Free the slot now, or every block costs a round trip on top.
            if (ctx == primary) {
                awaiting.add(ctx);
                primary = null;
                return;
            }
        }

        // Only clear the slot once the block truly broke; a timeout fallback prevents a block that
        // never breaks (protected / packet rejected) from stalling the queue indefinitely.
        boolean broke = isBlockGone(ctx.pos);
        // The server finishes a parked block on its own timer, with whatever tool is held on that tick, so the
        // hold has to stay armed for the whole confirmation window — not just the tick we gave up on it.
        if (!broke && !ctx.isPrimary && ctx.silent) holdTool(ctx.state);
        int timeout = ctx.isPrimary ? FINISH_TIMEOUT_TICKS : SECONDARY_TIMEOUT_TICKS;
        if (broke || tickCounter - ctx.finishedAtTick >= timeout) {
            trace(broke ? "CONFIRMED" : "TIMEOUT", ctx.pos);
            if (ctx == primary) primary = null;
            else if (ctx == secondary) releaseSecondarySlot(broke);
            if (broke) onBroken(ctx);
        }
    }

    /** Follows the breaks whose slot was freed on their STOP, until the server confirms them or they time out. */
    private void tickAwaiting() {
        awaiting.removeIf(ctx -> {
            boolean broke = isBlockGone(ctx.pos);
            if (!broke && tickCounter - ctx.finishedAtTick < FINISH_TIMEOUT_TICKS) return false;
            trace(broke ? "CONFIRMED" : "TIMEOUT", ctx.pos);
            if (broke) onBroken(ctx);
            return true;
        });
    }

    /** Break sound and stats; only for a block that actually broke, never on a timeout or a rejected break. */
    private void onBroken(MineContext ctx) {
        BlockSoundGroup sg = ctx.state.getSoundGroup();
        VersionHelper.get().playSoundAtBlockCenter(ctx.pos, sg.getBreakSound(), SoundCategory.BLOCKS,
            (sg.getVolume() + 1.0F) / 2.0F, sg.getPitch() * 0.8F);
        trackMinedStat(ctx.state);
    }

    private void sendSlotPacket(int slot) {
        if (mc.getNetworkHandler() == null) return;
        serverSlot = slot;
        slotPackets.addLast(System.currentTimeMillis());
        trackServerSlot();
        mc.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(slot));
    }

    public void sendSequencedAction(PlayerActionC2SPacket.Action action, BlockPos pos) {
        sendSequencedAction(action, pos, closestVisibleFace(pos));
    }

    /**
     * Picks the face to dig against: the CLOSEST face of {@code pos} that the player can actually see. Each of
     * the six faces is line-of-sight tested from the eye (a ray to the face centre must land on that exact
     * face), and the nearest visible one wins — the server rejects a dig against an occluded / back face, which
     * is what made blocks intermittently fail to break. Only if NO face is visible (e.g. fully enclosed) do we
     * fall back to the plain geometric closest face so a packet still goes out.
     */
    public Direction closestVisibleFace(BlockPos pos) {
        if (mc.player == null || mc.world == null) return Direction.UP;
        Vec3d eye = mc.player.getEyePos();
        Direction best = null;
        double bestDist = Double.MAX_VALUE;
        for (Direction d : Direction.values()) {
            Vec3d faceCenter = Vec3d.ofCenter(pos)
                .add(d.getOffsetX() * 0.5, d.getOffsetY() * 0.5, d.getOffsetZ() * 0.5);
            double dist = eye.squaredDistanceTo(faceCenter);
            if (dist >= bestDist) continue;                 // already found a nearer visible face
            if (!faceVisible(eye, pos, d, faceCenter)) continue;
            bestDist = dist;
            best = d;
        }
        return best != null ? best : KekNuker.closestFace(eye, pos);
    }

    /** True if a ray from {@code eye} to {@code faceCenter} lands on face {@code d} of the block at {@code pos}. */
    private boolean faceVisible(Vec3d eye, BlockPos pos, Direction d, Vec3d faceCenter) {
        BlockHitResult hit = mc.world.raycast(new RaycastContext(
            eye, faceCenter, RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, mc.player));
        return hit != null && hit.getType() == HitResult.Type.BLOCK
            && hit.getBlockPos().equals(pos) && hit.getSide() == d;
    }

    public void sendSequencedAction(PlayerActionC2SPacket.Action action, BlockPos pos, Direction dir) {
        if (mc.interactionManager == null || mc.world == null) return;
        mc.interactionManager.sendSequencedPacket(mc.world, (sequence) ->
            new PlayerActionC2SPacket(action, pos, dir, sequence)
        );
    }

    public boolean notInRange(BlockPos pos) {
        if (pos == null) return false;
        return mc.player.getEyePos().distanceTo(pos.toCenterPos()) > Modules.get().get(KekNuker.class).range.get() + 1;
    }

    public BlockPos getPrimaryPos()   { return primary   != null ? primary.pos   : null; }
    public BlockPos getSecondaryPos() { return secondary != null ? secondary.pos : null; }

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (mc.player == null || mc.world == null) return;

        // Render queue blocks
        if (!Modules.get().get(KekNuker.class).isActive()) {
            if (globalRendering.get()) renderGroupedPositions(event, queue.stream().toList());
            else renderGroupedPositions(event, queue.stream().toList(), Color.WHITE, Color.WHITE, ShapeMode.Lines);
        }

        // Render last pos and primary / secondary progress
        if (secondary != null) {
            if (globalRendering.get()) renderProgress(event, secondary, Manager.renderSideColor.get(), Manager.renderLineColor.get(), Manager.renderShape.get());
            else renderProgress(event, secondary, renderColor.get(), renderColor.get(), ShapeMode.Lines);
        }
        if (primary != null) {
            if (globalRendering.get()) renderProgress(event, primary, Manager.renderSideColor.get(), Manager.renderLineColor.get(), Manager.renderShape.get());
            else renderProgress(event, primary, renderColor.get(), renderColor.get(), ShapeMode.Lines);
        }
        if (autoRebreak.get()) {
            if (lastBlock != null) {
                if (globalRendering.get())
                    renderSinglePosition(event, lastBlock, mc.world.getBlockState(lastBlock).getBlock());
                else renderSinglePosition(event, lastBlock, renderColor.get(), renderColor.get(), ShapeMode.Lines);
            }
        }
    }

    private void renderProgress(Render3DEvent event, MineContext ctx, Color side, Color line, ShapeMode shape) {
        double offset = (1.0 - ctx.getProgress()) / 2.0;

        Box box = new Box(
            ctx.pos.getX() + offset, ctx.pos.getY() + offset, ctx.pos.getZ() + offset,
            ctx.pos.getX() + 1.0 - offset, ctx.pos.getY() + 1.0 - offset, ctx.pos.getZ() + 1.0 - offset
        );

        event.renderer.box(box, side, line, shape, 0);
    }
}
