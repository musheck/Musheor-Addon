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

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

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
    private static final int OFFSET_Y = 1337;
    private static final long COOLDOWN_MS = 290;
    private static final int OFFSET_BURST = 22;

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
            .description("Logs the break packet sequence (start / burst / park / stop / confirm) to chat")
            .defaultValue(false)
            .visible(() -> false)
            .build()
    );

    public final Setting<Boolean> grimBypass = sgGrim.add(
        new BoolSetting.Builder()
            .name("grim-bypass")
            .description("Old Grim V3 bypass, no longer works on 2b2t or other Grim V2 servers.")
            .defaultValue(false)
            .build()
    );

    public final Setting<Double> breakThreshold = sgGrim.add(
        new DoubleSetting.Builder()
            .name("break-threshold")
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
            .defaultValue(true)
            .build()
    );

    public final Setting<Boolean> alternate = sgGrim.add(
        new BoolSetting.Builder()
            .name("alternate")
            .description("Alternate between a single and a double break to trick grim's break timeout (prevents you from mine-failing).")
            .defaultValue(true)
            .visible(doubleBreak::get)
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
        super(musheor.MAIN, "KekMine", "Grim-safe packet miner with START-offset fast break.");
        kekStance = this;
    }

    private MineContext primary;
    private MineContext secondary;
    public BlockPos lastBlock;
    public final Deque<BlockPos> queue = new ArrayDeque<>();
    private int holdRestoreSlot = -1;
    private int holdRestoreTick = -1;
    /** Last hotbar slot we told the SERVER to select; only meaningful while a silent hold is active. */
    private int serverSlot = -1;
    private int tickCounter = 0;
    private long lastBreakTime = 0L;
    private boolean lastBreakBurst = false;
    private long secondarySlotFreeAt = 0L;
    /**
     * Alternation state for the {@code alternate} setting, scoped to the break CYCLE.
     *
     * A cycle is one fresh primary and everything that happens before the primary slot empties again — so a
     * double-break is a single cycle handling two blocks (one parked, one primary), and a lone break is a
     * cycle handling one. {@code alternate} makes those take turns, which means the state has to outlive the
     * primary: it is read on the tick a new cycle opens and must still be there from the cycle before.
     *
     * Scoping this to the current primary instead does nothing at all. Every park fires in the SAME tick as
     * the fresh primary it parks (see {@link #fillContextsFromQueue()} — a park only registers while it is
     * still in the same batch as the START), so a per-primary flag is always freshly cleared by the time the
     * park asks about it, and on any later tick {@code secondary != null} blocks the park anyway.
     *
     * Only a park whose new primary is a FAST block ({@link #burstPaced}) sets this. A slow block rides its
     * offset burst past the break threshold and never contends for the parked slot, so there is nothing for
     * alternation to protect and a field of obsidian double-breaks straight through.
     */
    private boolean parkedLastCycle = false;
    /** Whether the cycle currently open is allowed to park. Decided once, in {@link #beginCycle()}. */
    private boolean parkAllowed = true;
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
    /** How long after its START a block may still be parked. Effectively "the same tick", plus slack. */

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
        public boolean initialOffsetSent = false;
        public boolean burstSent = false;
        public ItemStack miningTool;
        public boolean isInstaBreakable;
        public final boolean heldInstaBreakable;
        public final MinecraftClient client = MinecraftClient.getInstance();
        private float worstEnvFactor;

        public MineContext(BlockPos pos, BlockState state, boolean isPrimary) {
            this(pos, state, isPrimary, false);
        }

        public MineContext(BlockPos pos, BlockState state, boolean isPrimary, boolean silent) {
            // Seeded with the previous tick too: that is the state the server will still be judging by.
            this.worstEnvFactor = Math.min(environmentFactor(), lastTickEnvFactor);
            this.pos = pos.toImmutable();
            this.state = state;
            this.blockHardness = state.getHardness(client.world, pos);
            this.isPrimary = isPrimary;
            this.silent = silent;
            this.startTime = System.currentTimeMillis();
            this.miningTool = bestUsableTool(state);
            recomputeInsta();
            this.heldInstaBreakable = getPerTickDelta(client.player.getMainHandStack()) >= 1.0f;
        }

        /**
         * Hands this (primary) context over to the secondary slot, carrying ALL accumulated break state with
         * it: the original start time, the tool it is actually being mined with, and whether its offset burst
         * already went out. Rebuilding the context from scratch here used to silently reset {@link #burstSent}
         * and re-resolve {@link #miningTool}, so the handed-over block was predicted against a different tool
         * than the server was mining it with — and {@code lastBreakBurst} always read false afterwards, making
         * every chained break eat the full cooldown.
         *
         * Note the target threshold flips with {@code isPrimary}: a primary breaks at
         * {@code breakThreshold} (the server's 0.7 STOP path), a parked secondary must reach a full 1.0
         * because the server finishes it on its own timer.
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
            s.initialOffsetSent = initialOffsetSent; // the offset already went out while it was primary
            s.burstSent = burstSent;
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
         * The worst water / airborne factor seen since this break started. The server judges a STOP with the
         * conditions of the last movement packet it has, which can be a tick behind ours, so predicting with
         * the instantaneous value let one on-ground tick while swimming jump progress 5x and fire the STOP
         * long before the server agreed, losing the block. Being late costs a little time; early costs the block.
         */
        private float envFactor() {
            worstEnvFactor = Math.min(worstEnvFactor, environmentFactor());
            return worstEnvFactor;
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

            float targetProgress = isPrimary ? kekStance.breakThreshold.get().floatValue() : 1.0f;

            return Math.min(currentProgress / targetProgress, 1.0);
        }

        /** Per-tick break progress with the tool this block would be mined with; higher = faster. For sorting. */
        public float perTickDelta() {
            return getPerTickDelta(miningTool);
        }

        /**
         * Predicted wall-clock time, in ms, this block takes to mine from full to its break threshold with the
         * current tool. Derived from the same model as {@link #getProgress()}: the threshold is reached at
         * {@code target/perTick} ticks, and the first tick already counts as progress (the {@code +1} in the
         * progress model), so the elapsed time is {@code (target/perTick - 1) * 50 ms}. Drives the decision of
         * whether a block is "slow" (> COOLDOWN_MS, gets the offset burst) or "fast" (respects the cooldown).
         */
        public long predictedBreakMillis() {
            if (client.player == null || client.world == null) return Long.MAX_VALUE;
            float perTick = getPerTickDelta();
            if (perTick <= 0) return Long.MAX_VALUE;
            float target = isPrimary ? kekStance.breakThreshold.get().floatValue() : 1.0f;
            float ticks = target / perTick;
            return (long) (Math.max(ticks - 1.0f, 0.0f) * 50.0f);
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
     * predicted tool isn't faster than a fist — vanilla has already baked them into that value. Underwater that
     * squared the 0.2 submerged penalty into 0.04, under-predicting the break by 5x, which pushed those blocks
     * past the {@link #COOLDOWN_MS} bar in {@link #needsBurst} and handed them a cooldown-bypassing offset
     * burst they hadn't earned.
     */
    static float perTickDelta(BlockState state, BlockPos pos, ItemStack tool, float envFactor) {
        if (mc.player == null || mc.world == null) return 0f;
        float hardness = state.getHardness(mc.world, pos);
        int h = (!state.isToolRequired() || (tool != null && tool.isSuitableFor(state))) ? 30 : 100;

        // Base tool speed, exactly as PlayerInventory#getBlockBreakingSpeed reads it off the selected stack.
        float speed = (tool == null || tool.isEmpty()) ? 1.0f : tool.getMiningSpeedMultiplier(state);

        // Vanilla adds the MINING_EFFICIENCY attribute here, but that only reflects what is currently HELD; for
        // a predicted tool the enchantment has to be scored by hand. Same "> 1.0" gate as vanilla.
        if (speed > 1.0f) {
            int efficiency = Utils.getEnchantmentLevel(tool, EFFICIENCY);
            if (efficiency > 0) speed += efficiency * efficiency + 1;
        }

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
            factor *= (float) mc.player.getAttributeValue(EntityAttributes.SUBMERGED_MINING_SPEED);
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
        if (mc.player == null || mc.world == null) return false;
        BlockState state = mc.world.getBlockState(pos);
        if (state.isAir()) return false;
        return perTickDelta(state, pos, bestUsableTool(state)) >= 1.0f;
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

    /** True if {@code slot} holds a tool at least as fast on {@code state} as the one we'd pick for it. */
    private boolean slotHoldsBestTool(int slot, BlockState state) {
        if (mc.player == null || slot < 0 || slot > 8) return false;
        ItemStack stack = mc.player.getInventory().getStack(slot);
        return stack.getMiningSpeedMultiplier(state) >= bestUsableTool(state).getMiningSpeedMultiplier(state);
    }

    /**
     * Keeps the parked (secondary) block's tool selected SERVER-SIDE while we wait for the server to finish it.
     *
     * Unlike every other break here, a parked block is not completed by a packet of ours: the server re-derives
     * its progress every tick in {@code ServerPlayerInteractionManager#update} ->
     * {@code continueMining}, and that recomputes {@code calcBlockBreakingDelta} from the item the player is
     * holding AT THAT MOMENT — nothing about the break is accumulated. So under silent-swap, where the real
     * (non-tool) slot is restored a few ticks after the break packets, the parked block makes essentially no
     * progress and just sits there: it only pops the instant the player physically selects the pickaxe, because
     * by then the elapsed tick count is enormous and {@code delta * (i + 1)} clears 1.0 in a single tick. That is
     * exactly the "second block won't break until I swap" symptom, and it is why the old code got away with
     * wrapping the parked block's (pointless) STOP in a silent swap — the swap, not the STOP, was doing the work.
     *
     * Re-armed every tick until the break is confirmed, so it survives the round trip at any ping.
     */
    private void holdParkedTool(MineContext ctx) {
        if (mc.player == null || ctx == null) return;

        int selected = selectedServerSlot();
        if (slotHoldsBestTool(selected, ctx.state)) {
            // Already the right tool server-side: just make sure a pending restore can't yank it away mid-break.
            if (holdRestoreSlot >= 0) holdRestoreTick = Math.max(holdRestoreTick, tickCounter + PARK_HOLD_TICKS);
            return;
        }

        int realSlot = holdRestoreSlot >= 0 ? holdRestoreSlot : mc.player.getInventory().selectedSlot;
        int bestSlot = getBestToolSlotInHotbar(ctx.state);
        if (bestSlot == selected) return; // nothing better to hold

        sendSlotPacket(bestSlot);
        holdRestoreSlot = realSlot;
        holdRestoreTick = tickCounter + PARK_HOLD_TICKS;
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
        return queue.contains(pos);
    }

    public boolean canBreak() {
        return primary == null && secondary == null && !queue.isEmpty();
    }

    public boolean idle() {
        return primary == null && secondary == null && queue.isEmpty();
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
     * </ul>
     */
    private boolean canOpenSecondary() {
        // Grim will not let us park twice back to back for a block that breaks slower than an instant but
        // faster than a cooldown: the second park's block reliably fails to break. Alternating park / lone
        // primary keeps every break landing, and measures out faster than eating the failures and retries.
        if (alternate.get() && !parkAllowed) return false;
        return secondary == null
            && System.currentTimeMillis() >= secondarySlotFreeAt
            && primary != null
            && primary.currentlyMining
            && primary.getProgress() < 1.0;
    }

    /**
     * Opens a new break cycle, deciding up front whether it may double-break.
     *
     * Called wherever a primary is started from nothing. Reading {@link #parkedLastCycle} here and consuming
     * it is what makes the alternation land on cycles rather than on blocks: only a cycle that ACTUALLY
     * parked blocks the next one, so a run of lone breaks never needlessly forbids a double.
     */
    private void beginCycle() {
        parkAllowed = !parkedLastCycle;
        parkedLastCycle = false;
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
     * the packet creator. NONE of the fast-break machinery (START offset, grim double-packet, break-threshold
     * gating) touches insta blocks — they must follow normal block-breaking rules. This is self-contained so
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

        // Silent: select the best tool server-side for the break instant, then restore afterwards.
        int prevSlot = holdRestoreSlot >= 0 ? holdRestoreSlot : mc.player.getInventory().selectedSlot;
        int bestSlot = silent ? getBestToolSlotInHotbar(state) : prevSlot;
        boolean needSwap = silent && bestSlot != prevSlot;
        if (needSwap) sendSlotPacket(bestSlot);

        // Vanilla insta-break: predict the removal locally inside the packet creator, exactly like
        // ClientPlayerInteractionManager#attackBlock, then send the single START_DESTROY_BLOCK.
        mc.interactionManager.sendSequencedPacket(mc.world, sequence -> {
            breakBlockLikeVanilla(pos, state);
            return new PlayerActionC2SPacket(PlayerActionC2SPacket.Action.START_DESTROY_BLOCK, pos, dir, sequence);
        });

        if (needSwap) {
            int hold = holdTicks.get();
            if (hold > 0) {
                holdRestoreSlot = prevSlot;
                holdRestoreTick = tickCounter + hold;
            } else {
                sendSlotPacket(prevSlot);
                holdRestoreSlot = -1;
            }
        }

        trackMinedStat(state);
        lastBlock = pos;
        // Counts as a break for the cooldown: like vanilla, the next block waits out COOLDOWN_MS (insta breaks
        // never burst, so they don't bypass it).
        lastBreakTime = System.currentTimeMillis();
        lastBreakBurst = false;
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
        if (holdRestoreSlot >= 0) sendSlotPacket(holdRestoreSlot);
        primary = null;
        secondary = null;
        queue.clear();
        lastBlock = null;
        holdRestoreSlot = -1;
        holdRestoreTick = -1;
        serverSlot = -1;
        tickCounter = 0;
        lastBreakTime = 0L;
        lastBreakBurst = false;
        secondarySlotFreeAt = 0L;
        parkedLastCycle = false;
        parkAllowed = true;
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
            primary = new MineContext(pos, state, true, silent);
            beginCycle();
            sendStartPackets(pos, dir, primary);
        } else {
            // Double-break handoff (gated by canOpenSecondary above): the early STOP parks the current primary
            // in the server's failedToMine slot so it lets us start the next dig while that one keeps
            // progressing. This is a protocol signal, not a real break, so it must NOT stamp the cooldown
            // (use the raw send, not sendStop).
            trace("PARK", primary.pos);
            sendSequencedAction(PlayerActionC2SPacket.Action.STOP_DESTROY_BLOCK, primary.pos, closestVisibleFace(primary.pos));
            secondary = primary.toSecondary();
            primary = new MineContext(pos, state, true, silent);
            // The new primary starts out holding the secondary's tool. If that isn't its own tool, mine it with
            // the held tool from the start so its predicted threshold matches what the server does.
            if (!sameToolFor(primary.state, secondary.state)) primary.initMiningTool(secondary.miningTool);
            // Does the NEXT cycle have to be a lone break? Only if this cycle's new primary is a FAST block.
            // A slow block's offset burst inflates its server-side progress enough that its own STOP lands
            // above the break threshold, so it never falls back on the single parked slot this park is
            // occupying — obsidian and friends can double-break every cycle with nothing to alternate around.
            // Read off the new primary because that is the block which sends a real STOP, and read it here
            // rather than at creation because a tool conflict changes how long it will take.
            parkedLastCycle = !burstPaced(primary);
            sendStartPackets(primary.pos, dir, primary);
        }
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null) return;
        tickCounter++;
        lastTickEnvFactor = thisTickEnvFactor;
        thisTickEnvFactor = environmentFactor();
        if (holdRestoreSlot >= 0 && tickCounter >= holdRestoreTick) {
            sendSlotPacket(holdRestoreSlot);
            holdRestoreSlot = -1;
        }
        if (isEating() || mc.player.isUsingItem()) return;

        fillContextsFromQueue();

        // Fast break: send the offset burst for any SLOW context (predicted break time > COOLDOWN_MS) once the
        // cooldown has elapsed since the last break — this is what lets us immediately start the next block when
        // this one finishes. Fast blocks don't burst; they're paced by the cooldown in finishBlock instead.
        pumpOffset(primary);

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
                if (primary.getProgress() >= 1.0) finishBlock(primary);
            } else if (!primary.silent && !holdingBestTool(primary.state)) {
                // Secondary just broke but we're still holding its tool. If the primary is already done with
                // that tool, finish it now; otherwise swap to the primary's own tool for the rest of the break.
                if (primary.getProgress() >= 1.0) finishBlock(primary);
                else swapToBestTool(primary.pos);
            } else {
                // Holding the primary's own tool: switch it back to its best tool (rebasing progress off any
                // conflict tool) and mine normally.
                primary.setMiningTool(bestUsableTool(primary.state));
                if (primary.getProgress() >= 1.0) finishBlock(primary);
            }
        }

        updateMiningContexts();

        // Handle rebreak if allowed and not busy breaking other blocks
        if (autoRebreak.get() && lastBlock != null && primary == null && secondary == null && queue.isEmpty() && !notInRange(lastBlock)) {
            rebreakLastBlock(new MineContext(lastBlock, mc.world.getBlockState(lastBlock), true), canSilentSwap());
        }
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
            primary = new MineContext(pos, state, true, silent);
            beginCycle();
            sendStartPackets(primary.pos, closestVisibleFace(primary.pos), primary);
            // Falls through to the handoff below ON PURPOSE: if more blocks are waiting, this one is parked in
            // the SAME tick it started and the next block becomes the primary. A park only registers while it
            // is still in the same batch as the START, so parking has to happen here, not several ticks later
            // once the slot happens to free up.
        }

        if (!queue.isEmpty() && doubleBreak.get() && canOpenSecondary()) {
            // IMPORTANT, THIS TELLS THE SERVER: WE ARE DONE, IT ALLOWS US TO DOUBLE-MINE — it parks the block
            // in the server's single failedToMine slot, which is why canOpenSecondary() must confirm that slot
            // is actually free first. It's a protocol signal, not a real break, so it must NOT stamp the
            // cooldown (raw send, not sendStop).
            trace("PARK", primary.pos);
            sendSequencedAction(PlayerActionC2SPacket.Action.STOP_DESTROY_BLOCK, primary.pos, closestVisibleFace(primary.pos));

            BlockPos nextPos = queue.pollFirst();
            BlockState nextState = mc.world.getBlockState(nextPos);
            secondary = primary.toSecondary();
            primary = new MineContext(nextPos, nextState, true, canSilentSwap());
            // The new primary starts out holding the secondary's tool. If that isn't its own tool, mine it with
            // the held tool from the start so its predicted threshold matches what the server does.
            if (!sameToolFor(primary.state, secondary.state)) primary.initMiningTool(secondary.miningTool);
            // Does the NEXT cycle have to be a lone break? Only if this cycle's new primary is a FAST block.
            // A slow block's offset burst inflates its server-side progress enough that its own STOP lands
            // above the break threshold, so it never falls back on the single parked slot this park is
            // occupying — obsidian and friends can double-break every cycle with nothing to alternate around.
            // Read off the new primary because that is the block which sends a real STOP, and read it here
            // rather than at creation because a tool conflict changes how long it will take.
            parkedLastCycle = !burstPaced(primary);
            sendStartPackets(primary.pos, closestVisibleFace(primary.pos), primary);
        }
    }

    private void sendStartPackets(BlockPos pos, Direction dir) {
        if (grimBypass.get()) {
            sendSequencedAction(PlayerActionC2SPacket.Action.STOP_DESTROY_BLOCK, pos, dir);
        }
        sendSequencedAction(PlayerActionC2SPacket.Action.START_DESTROY_BLOCK, pos, dir);
    }

    /** "START offset": an extra START_DESTROY_BLOCK at the fake Y=1337 position (same X/Z) — the fast-break bypass. */
    private void sendStartOffset(BlockPos pos, Direction dir) {
        sendSequencedAction(PlayerActionC2SPacket.Action.START_DESTROY_BLOCK, new BlockPos(pos.getX(), OFFSET_Y, pos.getZ()), dir);
    }

    /** STOP for a break, also stamping {@link #lastBreakTime} so the COOLDOWN_MS gate resets from this break. */
    private void sendStop(BlockPos pos, Direction dir) {
        sendSequencedAction(PlayerActionC2SPacket.Action.STOP_DESTROY_BLOCK, pos, dir);
        lastBreakTime = System.currentTimeMillis();
    }

    /**
     * Sends the {@link #OFFSET_BURST}-packet offset burst for {@code ctx} — but ONLY for blocks that take
     * longer than {@link #COOLDOWN_MS} to mine. A slow block's burst (fired once the cooldown has elapsed since
     * the last break) bypasses the inter-mine cooldown, letting us start the next primary/secondary the instant
     * this one finishes. Fast blocks never burst; instead they impose the cooldown on the NEXT start (see
     * {@link #canStart()}). Insta-break blocks are vanilla-handled and never reach here.
     */
    private void pumpOffset(MineContext ctx) {
        if (needsBurst(ctx) && System.currentTimeMillis() - ctx.startTime > COOLDOWN_MS) fireOffsetBurst(ctx);
    }

    /** Debug trace of the break packet sequence, so a failing chain can be read off the log directly. */
    private void trace(String what, BlockPos pos) {
        if (!debug.get()) return;
        info("Tick: %d %s %s [PRIM=%s SEC=%s Q=%d]".formatted(
            tickCounter, what, pos == null ? "-" : pos.toShortString(),
            primary == null ? "-" : primary.pos.toShortString() + (primary.burstSent ? "*" : ""),
            secondary == null ? "-" : secondary.pos.toShortString() + (secondary.burstSent ? "*" : ""),
            queue.size()));
    }

    /** Whether {@code ctx} is a block that still owes an offset burst. */
    private boolean needsBurst(MineContext ctx) {
        return ctx != null && !ctx.burstSent && burstPaced(ctx);
    }

    /**
     * Whether {@code ctx} is slow enough to be carried by an offset burst rather than by the inter-mine
     * cooldown — the {@link #COOLDOWN_MS} split that {@link #pumpOffset} paces on, asked without regard to
     * whether the burst has gone out yet.
     */
    private boolean burstPaced(MineContext ctx) {
        if (ctx == null || ctx.isInstaBreakable) return false;
        return ctx.predictedBreakMillis() >= COOLDOWN_MS; // below this a block gets no burst, just the cooldown
    }

    /**
     * Fires the burst immediately, ignoring the {@link #COOLDOWN_MS} pacing gate in {@link #pumpOffset}.
     *
     * The gate exists to pace bursts, but it must never swallow one entirely: a block only ever gets its burst
     * while it is the PRIMARY (pumpOffset is never called for the secondary), so a primary that gets parked
     * into the secondary slot before the gate opens can never catch up — it stays un-burst for the rest of its
     * life and simply never breaks. That is exactly what happened to the third block of a four-block chain: the
     * first two start while lastBreakTime is still 0 and burst for free, then the first real break stamps
     * lastBreakTime and muzzles the next primary for a full cooldown — longer than the ~50-100ms that primary
     * survives before the freed secondary slot claims it.
     */
    private void fireOffsetBurst(MineContext ctx) {
        if (ctx == null || mc.player == null) return;
        // The burst targets the out-of-reach y=OFFSET_Y position, so the face is irrelevant — no need for the
        // (raycast-backed) visible-face lookup here; the cheap geometric face is fine.
        Direction dir = KekNuker.closestFace(mc.player.getEyePos(), ctx.pos);
        for (int i = 0; i < OFFSET_BURST; i++) sendStartOffset(ctx.pos, dir);
        ctx.burstSent = true;
        trace("BURST", ctx.pos);
    }

    /**
     * Whether a NEW block is allowed to START breaking yet. After a break we honour the vanilla inter-mine
     * cooldown ({@link #COOLDOWN_MS}) — the next block can't start until it elapses — UNLESS the finished block
     * sent an offset burst, which bypasses the cooldown and lets the next block start immediately. So slow
     * blocks (which burst) chain with no gap, while fast blocks make the next block wait out the cooldown.
     */
    private boolean canStart() {
        return System.currentTimeMillis() - lastBreakTime > 275;
    }

    /**
     * Sends START for a context. When the block breaks on START (silent + instant-breakable) the START is
     * wrapped in a silent tool swap, so the correct tool is selected server-side at the exact moment the
     * server processes the break. Without this the server sees the wrong tool, never breaks the block, and
     * the client-side prediction leaves a ghost.
     *
     * The swap is skipped when the tool already in hand breaks the block in one tick ({@code heldInstaBreakable}):
     * no swap is needed, and swapping anyway would race the single-tick break and leave a ghost.
     *
     * For non-insta breaks the START is immediately followed by a single "START offset" (fake Y=1337) — the
     * first step of the fast-break sequence.
     */
    private void sendStartPackets(BlockPos pos, Direction dir, MineContext ctx) {
        trace("START", pos);
        if (!ctx.silent || !ctx.isInstaBreakable || ctx.heldInstaBreakable) {
            sendStartPackets(pos, dir);
            if (!ctx.isInstaBreakable && !ctx.initialOffsetSent) {
                sendStartOffset(pos, dir);
                ctx.initialOffsetSent = true;
            }
            return;
        }

        int prevSlot = holdRestoreSlot >= 0 ? holdRestoreSlot : mc.player.getInventory().selectedSlot;
        int bestSlot = getBestToolSlotInHotbar(ctx.state);
        boolean needSwap = bestSlot != prevSlot;

        if (needSwap) sendSlotPacket(bestSlot);
        sendStartPackets(pos, dir); // START breaks the block server-side while the tool is held
        if (needSwap) {
            int hold = holdTicks.get();
            if (hold > 0) {
                holdRestoreSlot = prevSlot;
                holdRestoreTick = tickCounter + hold;
            } else {
                sendSlotPacket(prevSlot);
                holdRestoreSlot = -1;
            }
        }
    }

    private void rebreakLastBlock(MineContext ctx, boolean silent) {
        if (mc.world == null || mc.player == null) return;
        Direction dir = closestVisibleFace(ctx.pos);
        int prevSlot = holdRestoreSlot >= 0 ? holdRestoreSlot : mc.player.getInventory().selectedSlot;
        int bestSlot = silent ? getBestToolSlotInHotbar(ctx.state) : prevSlot;
        boolean needSwap = silent && bestSlot != prevSlot;

        if (needSwap) sendSlotPacket(bestSlot);
        // A single STOP is enough to rebreak: a block we're allowed to rebreak is one the server still
        // considers mid-destroy, so it always breaks instantly regardless of its hardness. No START needed.
        // Raw send, not sendStop: this fires every idle tick, and stamping lastBreakTime each time would keep
        // canStart() false forever and stall the queue. Only a STOP that actually hits a block counts as a break.
        sendSequencedAction(PlayerActionC2SPacket.Action.STOP_DESTROY_BLOCK, ctx.pos, dir);
        if (!ctx.state.isAir()) lastBreakTime = System.currentTimeMillis();
        if (needSwap) {
            int hold = holdTicks.get();
            if (hold > 0) {
                holdRestoreSlot = prevSlot;
                holdRestoreTick = tickCounter + hold;
            } else {
                sendSlotPacket(prevSlot);
                holdRestoreSlot = -1;
            }
        }

        // Since the rebreak is always instant, predict the removal client-side for an instant feel (and to
        // stop re-firing every tick) unless we're trusting server validation.
        if (!validateBreak.get() && !ctx.state.isAir()) {
            mc.world.syncWorldEvent(2001, ctx.pos, Block.getRawIdFromState(ctx.state));
            mc.world.setBlockState(ctx.pos, Blocks.AIR.getDefaultState(), 3);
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
            lastBreakBurst = ctx.burstSent;
            trace(ctx.isPrimary ? "FINISH-P" : "FINISH-S", ctx.pos);

            Direction face = closestVisibleFace(ctx.pos);

            if (!ctx.isPrimary) {
                // PARKED BLOCK: send NOTHING. The server owns this one now — it finishes it on its own timer,
                // a full break duration after the park. A STOP here is not a break request, it is a CANCEL:
                // arriving before the server's own completion it drops the block from the parked slot and the
                // block never breaks at all. It only ever appeared to work for a block parked ~1 tick after it
                // started, where our (stale) prediction happened to land just after the real completion.
                // All we send is the tool: the server's own completion tick reads the HELD item (see
                // holdParkedTool), so under silent-swap the parked block never progresses without it.
                if (ctx.silent) holdParkedTool(ctx);
                lastBreakTime = System.currentTimeMillis();
            } else if (ctx.silent && ctx.isInstaBreakable) {
                // silent + insta: the break already fired on the START packet with the tool held (see the
                // sendStartPackets overload). Sending another swap/STOP here would double-fire and desync, so
                // there's nothing to send — just fall through to the predicted removal below.
                lastBreakTime = System.currentTimeMillis();
            } else if (ctx.silent) {
                // silent non-insta: select the tool, send the break while holding it, then restore.
                int prevSlot = holdRestoreSlot >= 0 ? holdRestoreSlot : mc.player.getInventory().selectedSlot;
                int bestSlot = getBestToolSlotInHotbar(ctx.state);
                boolean needSwap = bestSlot != prevSlot;

                if (needSwap) sendSlotPacket(bestSlot);
                sendStop(ctx.pos, face);
                if (needSwap) {
                    int hold = holdTicks.get();
                    if (hold > 0) {
                        holdRestoreSlot = prevSlot;
                        holdRestoreTick = tickCounter + hold;
                    } else {
                        sendSlotPacket(prevSlot);
                        holdRestoreSlot = -1;
                    }
                }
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
        }

        // Only clear the slot once the block truly broke; a timeout fallback prevents a block that
        // never breaks (protected / packet rejected) from stalling the queue indefinitely.
        boolean broke = isBlockGone(ctx.pos);
        // The server finishes a parked block on its own timer, with whatever tool is held on that tick, so the
        // hold has to stay armed for the whole confirmation window — not just the tick we gave up on it.
        if (!broke && !ctx.isPrimary && ctx.silent) holdParkedTool(ctx);
        int timeout = ctx.isPrimary ? FINISH_TIMEOUT_TICKS : SECONDARY_TIMEOUT_TICKS;
        if (broke || tickCounter - ctx.finishedAtTick >= timeout) {
            trace(broke ? "CONFIRMED" : "TIMEOUT", ctx.pos);
            if (ctx == primary) primary = null;
            else if (ctx == secondary) releaseSecondarySlot(broke);
            // break sound: only when the block actually broke — never on a timeout/rejected break, which
            // was previously firing the sound early even though nothing was destroyed.
            if (broke) {
                BlockSoundGroup sg = ctx.state.getSoundGroup();
                VersionHelper.get().playSoundAtBlockCenter(ctx.pos, sg.getBreakSound(), SoundCategory.BLOCKS,
                    (sg.getVolume() + 1.0F) / 2.0F, sg.getPitch() * 0.8F);
                trackMinedStat(ctx.state);
            }
        }
    }

    private void sendSlotPacket(int slot) {
        if (mc.getNetworkHandler() == null) return;
        serverSlot = slot;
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
