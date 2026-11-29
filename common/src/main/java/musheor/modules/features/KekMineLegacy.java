// SPDX-License-Identifier: GPL-3.0-or-later

///*
// * This file is part of the Musheor Addon (https://github.com/musheck/musheor-addon).
// * Copyright (c) musheck.
// *
// * Edited and maintained by musheck.
// *
// * ARCHIVED: superseded by {@link musheor.modules.features.KekMine} (registered in-game as "KekMine").
// * Kept for reference only — this source root ({@code common/src/archive}) is not wired into any Gradle
// * sourceSet, so it is never compiled into the released jars/builds. Left un-refactored on purpose.
// */
//
//package musheor.modules.features;
//
//import meteordevelopment.meteorclient.events.render.Render3DEvent;
//import meteordevelopment.meteorclient.events.world.TickEvent;
//import meteordevelopment.meteorclient.renderer.ShapeMode;
//import meteordevelopment.meteorclient.settings.*;
//import meteordevelopment.meteorclient.systems.modules.Module;
//import meteordevelopment.meteorclient.systems.modules.Modules;
//import meteordevelopment.meteorclient.utils.Utils;
//import meteordevelopment.meteorclient.utils.render.color.Color;
//import meteordevelopment.meteorclient.utils.render.color.SettingColor;
//import meteordevelopment.meteorclient.utils.world.BlockUtils;
//import meteordevelopment.orbit.EventHandler;
//import musheor.compat.VersionHelper;
//import musheor.modules.automation.KekNuker;
//import musheor.musheor;
//import musheor.utils.manager.InventoryManager;
//import net.minecraft.block.Block;
//import net.minecraft.block.BlockState;
//import net.minecraft.block.Blocks;
//import net.minecraft.client.MinecraftClient;
//import net.minecraft.entity.attribute.EntityAttributes;
//import net.minecraft.entity.effect.StatusEffectUtil;
//import net.minecraft.entity.effect.StatusEffects;
//import net.minecraft.item.ItemStack;
//import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
//import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
//import net.minecraft.registry.tag.FluidTags;
//import net.minecraft.sound.BlockSoundGroup;
//import net.minecraft.sound.SoundCategory;
//import net.minecraft.util.math.BlockPos;
//import net.minecraft.util.math.Box;
//import net.minecraft.util.math.Direction;
//
//import java.util.ArrayDeque;
//import java.util.Deque;
//
//import static musheor.modules.automation.HighwayBuilder.getIsEchestFarming;
//import static musheor.modules.automation.HighwayBuilder.isEating;
//import static musheor.modules.automation.HighwayBuilder.trackMinedStat;
//import static musheor.utils.manager.InventoryManager.*;
//import static musheor.utils.RenderUtils.renderGroupedPositions;
//import static musheor.utils.RenderUtils.renderSinglePosition;
//import static musheor.utils.system.MusheorSystem.Manager;
//import static net.minecraft.enchantment.Enchantments.EFFICIENCY;
//
//public class KekMineLegacy extends Module {
//    private static final MinecraftClient mc = MinecraftClient.getInstance();
//    private final SettingGroup sgRender = settings.createGroup("Render");
//
//    public final Setting<Boolean> autoRebreak = settings.getDefaultGroup().add(
//        new BoolSetting.Builder()
//            .name("auto-rebreak")
//            .description("Automatically rebreak the last block in case it gets replaced")
//            .defaultValue(false)
//            .build()
//    );
//
//    private final Setting<Boolean> silentSwap = settings.getDefaultGroup().add(
//        new BoolSetting.Builder()
//            .name("silent-swap")
//            .description("Breaks the block without holding the pickaxe")
//            .defaultValue(false)
//            .build()
//    );
//
//    private final Setting<Boolean> globalRendering = sgRender.add(new BoolSetting.Builder()
//        .name("global-rendering")
//        .defaultValue(true)
//        .description("Synchronize rendering with Musheor-Tab")
//        .build()
//    );
//
//    private final Setting<SettingColor> renderColor = sgRender.add(new ColorSetting.Builder()
//        .name("color")
//        .defaultValue(new SettingColor(java.awt.Color.cyan))
//        .description("Custom color for rendering (lines / wireframe)")
//        .visible(() -> !globalRendering.get())
//        .build()
//    );
//
//    public static KekMineLegacy kekStance;
//
//    public KekMineLegacy() {
//        super(musheor.MAIN, "KekMineLegacy", "Grim-safe packet miner with queue and double break.");
//        kekStance = this;
//    }
//
//    private MineContext primary;
//    private MineContext secondary;
//    public BlockPos lastBlock;
//    public final Deque<BlockPos> queue = new ArrayDeque<>();
//    private int holdRestoreSlot = -1;
//    private int holdRestoreTick = -1;
//    private int tickCounter = 0;
//    private static final int FINISH_TIMEOUT_TICKS = 20; // safety: force-clear a stuck ctx after ~1s so it can't stall the queue
//
//    public static class MineContext {
//        public final BlockPos pos;
//        public final BlockState state;
//        public long startTime; // wall-clock break start; rebased when the mining tool changes to preserve progress
//        public final float blockHardness;
//        public boolean currentlyMining = true;
//        public int finishedAtTick = -1; // tick finishBlock first ran on this ctx; drives the clear timeout
//        public final boolean isPrimary;
//        public final boolean silent;    // remembers whether THIS break should silent-swap
//        // The tool this block is actually being mined with server-side. Normally its own best tool, but while
//        // a different-tool secondary owns the held tool this becomes that held tool, so our predicted speed /
//        // threshold match what the server is doing. Insta flags follow it, so they can't be "technically wrong".
//        public ItemStack miningTool;
//        public boolean isInstaBreakable;
//        public boolean isAdvancedInstaBreakable;
//        // Whether the tool CURRENTLY in hand already breaks this block in one tick. If so, a silent break needs
//        // no tool swap at all (the plain START breaks it) — swapping anyway would race the single-tick break.
//        public final boolean heldInstaBreakable;
//        public final MinecraftClient client = MinecraftClient.getInstance();
//
//        public MineContext(BlockPos pos, BlockState state, boolean isPrimary) {
//            this(pos, state, isPrimary, false);
//        }
//
//        public MineContext(BlockPos pos, BlockState state, boolean isPrimary, boolean silent) {
//            this.pos = pos.toImmutable();
//            this.state = state;
//            this.blockHardness = state.getHardness(client.world, pos);
//            this.isPrimary = isPrimary;
//            this.silent = silent;
//            this.startTime = System.currentTimeMillis();
//            // Start out mining with the best tool reachable in hotbar + inventory (not the current main hand),
//            // so predictions and insta-break detection can't misfire.
//            this.miningTool = bestUsableTool(state);
//            recomputeInsta();
//            // Does the tool already in hand break this in one tick? (drives whether a silent break must swap)
//            this.heldInstaBreakable = getPerTickDelta(client.player.getMainHandStack()) >= 1.0f;
//        }
//
//        /** Recomputes the insta-break flags for the current {@link #miningTool}. */
//        private void recomputeInsta() {
//            float delta = getPerTickDelta(miningTool);
//            isInstaBreakable = delta >= 1.0f;                              // fully breaks in one tick with that tool
//            isAdvancedInstaBreakable = delta / Manager.breakThreshold.get() >= 1; // reaches the break threshold in one tick
//        }
//
//        /**
//         * Switches the tool this block is being mined with (e.g. from the secondary's held tool back to the
//         * primary's own tool once the secondary is gone). Accumulated progress is preserved across the change
//         * in mining rate by rebasing {@link #startTime}, so the block doesn't jump past — or fall behind — the
//         * server's actual progress.
//         */
//        public void setMiningTool(ItemStack tool) {
//            if (tool == null || (miningTool != null && miningTool.getItem() == tool.getItem())) return;
//
//            float oldPerTick = getPerTickDelta(miningTool);
//            float newPerTick = getPerTickDelta(tool);
//            if (Float.isFinite(oldPerTick) && oldPerTick > 0 && Float.isFinite(newPerTick) && newPerTick > 0) {
//                float elapsedTicks = Math.max(((System.currentTimeMillis() - startTime) / 50.0f) + 1.0f, 1.0f);
//                float rawProgress = oldPerTick * elapsedTicks;      // progress so far, before the threshold
//                float newElapsed = rawProgress / newPerTick;        // ticks to reach that same progress with the new tool
//                startTime = System.currentTimeMillis() - (long) ((newElapsed - 1.0f) * 50.0f);
//            }
//            miningTool = tool;
//            recomputeInsta();
//        }
//
//        /**
//         * Sets the initial mining tool with no rebase (progress restarts from now). Used when a block is
//         * created already mining with a non-best tool — e.g. a double-break primary that starts out holding
//         * the secondary's tool — so it never gets credited progress it didn't make.
//         */
//        public void initMiningTool(ItemStack tool) {
//            if (tool == null) return;
//            this.miningTool = tool;
//            this.startTime = System.currentTimeMillis();
//            recomputeInsta();
//        }
//
//        private float getPerTickDelta() {
//            return getPerTickDelta(miningTool);
//        }
//
//        // Break speed is predicted with the tool that will actually be selected server-side for this
//        // context. For non-silent breaks that's the tool we swap to before mining; for silent/insta it's
//        // the tool selected at the break instant.
//        private float getPerTickDelta(ItemStack bestTool) {
//            float hardness = state.getHardness(client.world, pos);
//            int h = (!state.isToolRequired() || (bestTool != null && bestTool.isSuitableFor(state))) ? 30 : 100;
//
//            // Base speed comes from bestTool, not from getBlockBreakingSpeed(): the latter already has haste,
//            // fatigue, submerged and airborne baked in, so using it as a seed applied all of them a second
//            // time whenever bestTool was no faster than bare hand. See KekMine#perTickDelta.
//            float speed = (bestTool == null || bestTool.isEmpty()) ? 1.0f : bestTool.getMiningSpeedMultiplier(state);
//
//            if (speed > 1.0f) {
//                int efficiency = Utils.getEnchantmentLevel(bestTool, EFFICIENCY);
//                if (efficiency > 0) speed += efficiency * efficiency + 1;
//            }
//
//            if(StatusEffectUtil.hasHaste(client.player)) {
//                speed *= 1.0F + (StatusEffectUtil.getHasteAmplifier(client.player) + 1) * 0.2F;
//            }
//
//            if (client.player.hasStatusEffect(StatusEffects.MINING_FATIGUE)) {
//                float i = switch (client.player.getStatusEffect(StatusEffects.MINING_FATIGUE).getAmplifier()) {
//                    case 0 -> 0.3F;
//                    case 1 -> 0.09F;
//                    case 2 -> 0.0027F;
//                    default -> 8.1E-4F;
//                }; speed *= i;
//            }
//
//            speed *= (float) client.player.getAttributeValue(EntityAttributes.BLOCK_BREAK_SPEED);
//
//            if (client.player.isSubmergedIn(FluidTags.WATER)) {
//                speed *= (float) client.player.getAttributeValue(EntityAttributes.SUBMERGED_MINING_SPEED);
//            }
//
//            if (!client.player.isOnGround()) speed /= 5.0F;
//            return speed / hardness / h;
//        }
//
//        private double getProgress() {
//            if (client.player == null || client.world == null || blockHardness < 0) return 0.0;
//
//            float perTick = getPerTickDelta();
//            if (perTick <= 0) return Integer.MAX_VALUE;
//
//            float elapsedTicks = Math.max(((System.currentTimeMillis() - startTime) / 50.0f) + 1.0f, 1.0f);
//            float currentProgress = perTick * elapsedTicks;
//
//            float targetProgress = isPrimary ? Manager.breakThreshold.get().floatValue() : 1.0f;
//
//            return Math.min(currentProgress / targetProgress, 1.0);
//        }
//
//        /** Per-tick break progress with the tool this block would be mined with; higher = faster. For sorting. */
//        public float perTickDelta() {
//            return getPerTickDelta(miningTool);
//        }
//    }
//
//    /**
//     * Whether {@code stack} can actually harvest {@code state}. Blocks that require a tool (stone → pickaxe,
//     * obsidian → diamond+ pickaxe) need a suitable tool to drop / break; blocks that don't (wool, leaves,
//     * dirt) can be broken by anything, so the fastest tool wins even if it isn't "suitable" — e.g. shears on
//     * wool report isSuitableFor == false yet are by far the fastest.
//     */
//    private static boolean canHarvest(ItemStack stack, BlockState state) {
//        return !state.isToolRequired() || stack.isSuitableFor(state);
//    }
//
//    /** Best usable tool across hotbar + main inventory (never offhand/armor), without moving anything. */
//    private static ItemStack bestUsableTool(BlockState state) {
//        if (mc.player == null) return ItemStack.EMPTY;
//        ItemStack hand = mc.player.getMainHandStack();
//        ItemStack best = hand;
//        // Only credit the hand's speed if it can actually harvest the block, so a fast-but-wrong-tier tool in
//        // hand (e.g. a gold pick on obsidian) doesn't block a slower suitable tool from being chosen.
//        float bestSpeed = canHarvest(hand, state) ? hand.getMiningSpeedMultiplier(state) : 0f;
//        for (int i = 0; i < 36; i++) {
//            ItemStack stack = mc.player.getInventory().getStack(i);
//            if (stack.isEmpty()) continue;
//            if (Manager.preventToolBreaking.get() && !isItemNotBrokenTool(stack)) continue;
//            if (!canHarvest(stack, state)) continue;
//            float speed = stack.getMiningSpeedMultiplier(state);
//            if (speed > bestSpeed) {
//                bestSpeed = speed;
//                best = stack;
//            }
//        }
//        return best;
//    }
//
//    /**
//     * Whether the currently held tool is an effective tool for this block: it can harvest it AND mines it
//     * faster than bare hand. Used by KekNuker's Efficient sort to group blocks by the tool in hand (e.g. a
//     * shovel prioritizes dirt/sand/gravel) so we mine everything reachable with the current tool before swapping.
//     */
//    public static boolean heldToolEffectiveFor(BlockState state) {
//        if (mc.player == null) return false;
//        ItemStack hand = mc.player.getMainHandStack();
//        return canHarvest(hand, state) && hand.getMiningSpeedMultiplier(state) > 1.0f;
//    }
//
//    /** True if the current main hand is already the tool we'd break this block with. */
//    private boolean holdingBestTool(BlockState state) {
//        if (mc.player == null) return true;
//        ItemStack hand = mc.player.getMainHandStack();
//        if (!canHarvest(hand, state)) return false; // can't harvest with this — must swap to a suitable tool
//        return hand.getMiningSpeedMultiplier(state) >= bestUsableTool(state).getMiningSpeedMultiplier(state);
//    }
//
//    /**
//     * Selects the fastest harvesting tool for the block at {@code pos}, moving it into the hotbar if it's in
//     * the main inventory. Uses the same {@link #canHarvest} selection as our prediction (so shears-on-wool and
//     * similar are handled), unlike {@link InventoryManager#switchToBestTool} which requires strict suitability.
//     */
//    public void swapToBestTool(BlockPos pos) {
//        if (mc.player == null || mc.world == null) return;
//        int slot = getBestToolSlotInHotbar(mc.world.getBlockState(pos));
//        selectHotbarSlot(slot);
//    }
//
//    public void onStartBreakingBlock(BlockPos pos) {
//        if (mc.world == null) return;
//        if (!BlockUtils.canBreak(pos, mc.world.getBlockState(pos))) return;
//
//        if (notInRange(pos)) return;
//        if (isMining(pos)) return;
//        handleBlockClick(pos, mc.world.getBlockState(pos), canSilentSwap());
//    }
//
//    public boolean isMining(BlockPos pos) {
//        if (primary != null && primary.pos.equals(pos)) return true;
//        if (secondary != null && secondary.pos.equals(pos)) return true;
//        return queue.contains(pos);
//    }
//
//    public boolean canBreak() {
//        return primary == null && secondary == null && !queue.isEmpty();
//    }
//
//    public boolean idle() {
//        return primary == null && secondary == null && queue.isEmpty();
//    }
//
//    /** True when a module (nuker / echest farmer) is driving breaks rather than a manual player click. */
//    private boolean moduleDriving() {
//        return Modules.get().get(KekNuker.class).isActive() || getIsEchestFarming() || currentlyEchestFarming;
//    }
//
//    /** Silent-swap is only ever allowed for manual clicks; module-driven breaks always hold the real tool. */
//    public boolean canSilentSwap() {
//        return silentSwap.get() && !moduleDriving();
//    }
//
//    /** Whether two blocks resolve to the same best tool item (i.e. can be mined without a tool switch). */
//    private boolean sameToolFor(BlockState a, BlockState b) {
//        ItemStack ta = bestUsableTool(a);
//        ItemStack tb = bestUsableTool(b);
//        if (ta.isEmpty() && tb.isEmpty()) return true;
//        return ta.getItem() == tb.getItem();
//    }
//
//    public static void instantKekBlock(BlockPos pos) {
//        instantKekBlock(pos, Direction.UP, kekStance.canSilentSwap());
//    }
//
//    public static void instantKekBlock(BlockPos pos, Direction dir, boolean silent) {
//        if (kekStance.isMining(pos)) return;
//        if (pos != null) {
//            BlockState state = mc.world.getBlockState(pos);
//            if (!silent && !kekStance.holdingBestTool(state)) {
//                // swap this tick, then break next tick with the tool actually held (don't drop the block)
//                kekStance.swapToBestTool(pos);
//                if (!kekStance.queue.contains(pos)) kekStance.queue.addFirst(pos);
//                return;
//            }
//            MineContext ctx = new MineContext(pos, state, true, silent);
//            kekStance.sendStartPackets(pos, dir, ctx);
//            kekStance.finishBlock(ctx);
//        }
//    }
//
//    @Override
//    public void onDeactivate() {
//        if (holdRestoreSlot >= 0) sendSlotPacket(holdRestoreSlot);
//        primary = null;
//        secondary = null;
//        queue.clear();
//        lastBlock = null;
//        holdRestoreSlot = -1;
//        holdRestoreTick = -1;
//        tickCounter = 0;
//    }
//
//    /**
//     * Resolves the hotbar slot to hold for breaking {@code state}. Hotbar and inventory tools are treated
//     * the same way: the fastest tool that can harvest the block is selected if it's already in the hotbar,
//     * otherwise it's moved from the main inventory into the hotbar and that destination slot is returned.
//     * Falls back to the current slot when nothing better exists. Uses {@link #canHarvest} (not raw
//     * isSuitableFor) so fast non-"suitable" tools like shears on wool are still chosen.
//     */
//    private int getBestToolSlotInHotbar(BlockState state) {
//        if (mc.player == null) return 0;
//        float bestSpeed = 1.0f;
//        int bestSlot = mc.player.getInventory().selectedSlot;
//
//        // hotbar first, so we never move an item we could just select
//        for (int i = 0; i < 9; i++) {
//            ItemStack stack = mc.player.getInventory().getStack(i);
//            if (Manager.preventToolBreaking.get() && !isItemNotBrokenTool(stack)) continue;
//            if (!canHarvest(stack, state)) continue;
//            float speed = stack.getMiningSpeedMultiplier(state);
//            if (speed > bestSpeed) {
//                bestSpeed = speed;
//                bestSlot = i;
//            }
//        }
//
//        // then the main inventory (9..35, never offhand/armor): if a strictly better harvesting tool lives
//        // there, pull it into the hotbar and select its destination
//        int bestInvSlot = -1;
//        for (int i = 9; i < mc.player.getInventory().main.size(); i++) {
//            ItemStack stack = mc.player.getInventory().getStack(i);
//            if (stack.isEmpty()) continue;
//            if (Manager.preventToolBreaking.get() && !isItemNotBrokenTool(stack)) continue;
//            if (!canHarvest(stack, state)) continue;
//            float speed = stack.getMiningSpeedMultiplier(state);
//            if (speed > bestSpeed) {
//                bestSpeed = speed;
//                bestInvSlot = i;
//            }
//        }
//        if (bestInvSlot != -1) {
//            int hotbarSlot = moveItemstackToHotbar(mc.player.getInventory().getStack(bestInvSlot));
//            bestSlot = Math.max(0, Math.min(8, hotbarSlot));
//        }
//
//        return bestSlot;
//    }
//
//    public void handleBlockClick(BlockPos pos, BlockState state, boolean silent) {
//        handleBlockClick(pos, state, Direction.UP, silent);
//    }
//
//    public void handleBlockClick(BlockPos pos, BlockState state, Direction dir, boolean silent) {
//        if (isMining(pos)) return;
//        if (isEating()) return;
//
//        if (primary != null && (secondary != null || !Manager.doubleBreak.get())) {
//            if (!queue.contains(pos)) queue.addLast(pos);
//            return;
//        }
//
//        if (primary == null) {
//            if (!silent && !holdingBestTool(state)) {
//                // swap this tick, then break next tick with the tool actually held (don't drop the block)
//                swapToBestTool(pos);
//                if (!queue.contains(pos)) queue.addFirst(pos);
//                return;
//            }
//            primary = new MineContext(pos, state, true, silent);
//            sendStartPackets(pos, dir, primary);
//            // new grim bypass allowing 0.7 mining: sendSequencedAction(PlayerActionC2SPacket.Action.START_DESTROY_BLOCK, new BlockPos(pos.withY(1337)));
//        } else if (Manager.doubleBreak.get() && secondary == null) {
//            sendSequencedAction(PlayerActionC2SPacket.Action.STOP_DESTROY_BLOCK, primary.pos,
//                KekNuker.closestFace(mc.player.getEyePos(), primary.pos));
//            long savedStartTime = primary.startTime;
//            secondary = new MineContext(primary.pos, primary.state, false, primary.silent);
//            secondary.startTime = savedStartTime;
//            primary = new MineContext(pos, state, true, silent);
//            // The new primary starts out holding the secondary's tool. If that isn't its own tool, mine it with
//            // the held tool from the start so its predicted threshold matches what the server does.
//            if (!sameToolFor(primary.state, secondary.state)) primary.initMiningTool(secondary.miningTool);
//            sendStartPackets(primary.pos, dir, primary);
//        }
//    }
//
//    @EventHandler
//    private void onTick(TickEvent.Pre event) {
//        if (mc.player == null || mc.world == null) return;
//        tickCounter++;
//        if (holdRestoreSlot >= 0 && tickCounter >= holdRestoreTick) {
//            sendSlotPacket(holdRestoreSlot);
//            holdRestoreSlot = -1;
//        }
//        if (isEating() || mc.player.isUsingItem()) return;
//
//        // Handle rebreak if allowed
//        if(lastBlock != null && autoRebreak.get() && primary == null && secondary == null) {
//            if (!mc.world.getBlockState(lastBlock).isAir()) {
//                rebreakLastBlock(new MineContext(lastBlock, mc.world.getBlockState(lastBlock), false), canSilentSwap());
//                return;
//            }
//        }
//
//        fillContextsFromQueue();
//
//        // The secondary is the older break and owns the held tool, so it progresses with its own tool. When the
//        // primary needs a DIFFERENT tool we can only hold one at a time, so the primary is mined (and predicted)
//        // with the secondary's held tool until the secondary is gone, then switched back to its own tool. This
//        // keeps our predicted threshold in sync with what the server actually does, avoiding rejected breaks.
//        boolean toolConflict = primary != null && secondary != null && !sameToolFor(primary.state, secondary.state);
//
//        if (secondary != null && secondary.getProgress() >= 1.0) {
//            finishBlock(secondary);
//        }
//
//        // finishBlock above may have cleared the secondary this tick, so re-check it before relying on it.
//        if (primary != null) {
//            if (toolConflict && secondary != null) {
//                // The secondary has tool priority (it existed first — it came from the previous primary), so it
//                // owns the held tool. We can only hold one tool, so mine the new primary with that same held
//                // tool and predict its speed / threshold accordingly, matching what the server actually does.
//                // Its own-best-tool threshold would be wrong here and cause rejected / never-breaking blocks.
//                primary.setMiningTool(secondary.miningTool);
//                if (primary.getProgress() >= 1.0) finishBlock(primary);
//            } else if (!primary.silent && !holdingBestTool(primary.state)) {
//                // Secondary just broke but we're still holding its tool. If the primary is already done with
//                // that tool, finish it now; otherwise swap to the primary's own tool for the rest of the break.
//                if (primary.getProgress() >= 1.0) finishBlock(primary);
//                else swapToBestTool(primary.pos);
//            } else {
//                // Holding the primary's own tool: switch it back to its best tool (rebasing progress off any
//                // conflict tool) and mine normally.
//                primary.setMiningTool(bestUsableTool(primary.state));
//                if (primary.getProgress() >= 1.0) finishBlock(primary);
//            }
//        }
//
//        updateMiningContexts();
//    }
//
//    private void updateMiningContexts() {
//        if (primary != null && isBlockGone(primary.pos)) primary = null;
//        if (secondary != null && isBlockGone(secondary.pos)) secondary = null;
//        queue.removeIf(this::isBlockGone);
//    }
//
//    private boolean isBlockGone(BlockPos pos) {
//        BlockState state = mc.world.getBlockState(pos);
//        return state.isAir() || notInRange(pos);
//    }
//
//    private void fillContextsFromQueue() {
//        if (queue.isEmpty()) return;
//
//        if (primary == null) {
//            BlockPos pos = queue.pollFirst();
//            BlockState state = mc.world.getBlockState(pos);
//            boolean silent = canSilentSwap();
//            if (!silent && !holdingBestTool(state)) {
//                swapToBestTool(pos);
//                queue.addFirst(pos); // don't drop the block while we spend this tick swapping tools
//                return;
//            }
//            primary = new MineContext(pos, state, true, silent);
//            sendStartPackets(primary.pos, KekNuker.closestFace(mc.player.getEyePos(), primary.pos), primary);
//        }
//
//        else if (Manager.doubleBreak.get() && secondary == null) {
//            // IMPORTANT, THIS TELLS THE SERVER: WE ARE DONE, IT ALLOWS US TO DOUBLE-MINE
//            sendSequencedAction(PlayerActionC2SPacket.Action.STOP_DESTROY_BLOCK, primary.pos,
//                KekNuker.closestFace(mc.player.getEyePos(), primary.pos));
//
//            BlockPos nextPos = queue.pollFirst();
//            BlockState nextState = mc.world.getBlockState(nextPos);
//            long savedStartTime = primary.startTime;
//            secondary = new MineContext(primary.pos, primary.state, false, primary.silent);
//            secondary.startTime = savedStartTime;
//            primary = new MineContext(nextPos, nextState, true, canSilentSwap());
//            // The new primary starts out holding the secondary's tool. If that isn't its own tool, mine it with
//            // the held tool from the start so its predicted threshold matches what the server does.
//            if (!sameToolFor(primary.state, secondary.state)) primary.initMiningTool(secondary.miningTool);
//            sendStartPackets(primary.pos, KekNuker.closestFace(mc.player.getEyePos(), primary.pos), primary);
//        }
//    }
//
//    private void sendStartPackets(BlockPos pos, Direction dir) {
//        if (Manager.grimBypass.get()) {
//            sendSequencedAction(PlayerActionC2SPacket.Action.STOP_DESTROY_BLOCK, pos, dir);
//        }
//        sendSequencedAction(PlayerActionC2SPacket.Action.START_DESTROY_BLOCK, pos, dir);
//    }
//
//    /**
//     * Sends START for a context. When the block breaks on START (silent + instant-breakable) the START is
//     * wrapped in a silent tool swap, so the correct tool is selected server-side at the exact moment the
//     * server processes the break. Without this the server sees the wrong tool, never breaks the block, and
//     * the client-side prediction leaves a ghost.
//     *
//     * The swap is skipped when the tool already in hand breaks the block in one tick ({@code heldInstaBreakable}):
//     * no swap is needed, and swapping anyway would race the single-tick break and leave a ghost.
//     */
//    private void sendStartPackets(BlockPos pos, Direction dir, MineContext ctx) {
//        if (!ctx.silent || !ctx.isInstaBreakable || ctx.heldInstaBreakable) {
//            sendStartPackets(pos, dir);
//            return;
//        }
//
//        int prevSlot = holdRestoreSlot >= 0 ? holdRestoreSlot : mc.player.getInventory().selectedSlot;
//        int bestSlot = getBestToolSlotInHotbar(ctx.state);
//        boolean needSwap = bestSlot != prevSlot;
//
//        if (needSwap) sendSlotPacket(bestSlot);
//        sendStartPackets(pos, dir); // START breaks the block server-side while the tool is held
//        if (needSwap) {
//            int hold = Manager.holdTicks.get();
//            if (hold > 0) {
//                holdRestoreSlot = prevSlot;
//                holdRestoreTick = tickCounter + hold;
//            } else {
//                sendSlotPacket(prevSlot);
//                holdRestoreSlot = -1;
//            }
//        }
//    }
//
//    private void rebreakLastBlock(MineContext ctx, boolean silent) {
//        if (mc.world == null || mc.player == null) return;
//        Direction dir = KekNuker.closestFace(mc.player.getEyePos(), ctx.pos);
//        int prevSlot = holdRestoreSlot >= 0 ? holdRestoreSlot : mc.player.getInventory().selectedSlot;
//        int bestSlot = silent ? getBestToolSlotInHotbar(ctx.state) : prevSlot;
//        boolean needSwap = silent && bestSlot != prevSlot;
//
//        if (needSwap) sendSlotPacket(bestSlot);
//        // A single STOP is enough to rebreak: a block we're allowed to rebreak is one the server still
//        // considers mid-destroy, so it always breaks instantly regardless of its hardness. No START needed.
//        sendSequencedAction(PlayerActionC2SPacket.Action.STOP_DESTROY_BLOCK, ctx.pos, dir);
//        if (needSwap) {
//            int hold = Manager.holdTicks.get();
//            if (hold > 0) {
//                holdRestoreSlot = prevSlot;
//                holdRestoreTick = tickCounter + hold;
//            } else {
//                sendSlotPacket(prevSlot);
//                holdRestoreSlot = -1;
//            }
//        }
//
//        // Since the rebreak is always instant, predict the removal client-side for an instant feel (and to
//        // stop re-firing every tick) unless we're trusting server validation.
//        if (!Manager.validateBreak.get()) {
//            mc.world.syncWorldEvent(2001, ctx.pos, Block.getRawIdFromState(ctx.state));
//            mc.world.setBlockState(ctx.pos, Blocks.AIR.getDefaultState(), 3);
//        }
//    }
//
//    private void finishBlock(MineContext ctx) {
//        if (mc.world == null || mc.player == null) return;
//
//        // The break itself may only be fired once per context. currentlyMining acts as the guard:
//        // once we've reached the threshold we send the break, then keep the ctx alive until the
//        // block is actually gone (see the clear check below) without re-running any of this.
//        if (ctx.currentlyMining) {
//            ctx.currentlyMining = false;
//            ctx.finishedAtTick = tickCounter;
//
//            trackMinedStat(ctx.state);
//
//            Direction face = KekNuker.closestFace(mc.player.getEyePos(), ctx.pos);
//
//            if (ctx.silent && ctx.isInstaBreakable) {
//                // silent + insta: the break already fired on the START packet with the tool held (see the
//                // sendStartPackets overload). Sending another swap/STOP here would double-fire and desync, so
//                // there's nothing to send — just fall through to the predicted removal below.
//            } else if (ctx.silent) {
//                // silent non-insta: select the tool, send the break while holding it, then restore.
//                int prevSlot = holdRestoreSlot >= 0 ? holdRestoreSlot : mc.player.getInventory().selectedSlot;
//                int bestSlot = getBestToolSlotInHotbar(ctx.state);
//                boolean needSwap = bestSlot != prevSlot;
//
//                if (needSwap) sendSlotPacket(bestSlot);
//                sendSequencedAction(PlayerActionC2SPacket.Action.STOP_DESTROY_BLOCK, ctx.pos, face);
//                if (needSwap) {
//                    int hold = Manager.holdTicks.get();
//                    if (hold > 0) {
//                        holdRestoreSlot = prevSlot;
//                        holdRestoreTick = tickCounter + hold;
//                    } else {
//                        sendSlotPacket(prevSlot);
//                        holdRestoreSlot = -1;
//                    }
//                }
//            } else {
//                // non-silent: hold the tool this block was actually mined with, then send the break. During a
//                // tool conflict that's the secondary's held tool (already in hand), so we must NOT yank it away
//                // to this block's "best" tool — the server mined it with the held tool and expects the STOP there.
//                if (mc.player.getMainHandStack().getItem() != ctx.miningTool.getItem()) swapToBestTool(ctx.pos);
//                if (!ctx.isInstaBreakable) sendSequencedAction(PlayerActionC2SPacket.Action.STOP_DESTROY_BLOCK, ctx.pos, face);
//            }
//
//            // validate-break ON: trust the server, don't predict the removal (avoids ghost blocks); the
//            // clear check below then waits for the real air/timeout. OFF: predict client-side for an instant
//            // feel, which also makes isBlockGone true so the slot frees this same tick.
//            if ((ctx.isInstaBreakable || ctx.isAdvancedInstaBreakable) && !Manager.validateBreak.get()) {
//                mc.world.syncWorldEvent(2001, ctx.pos, Block.getRawIdFromState(ctx.state));
//                mc.world.setBlockState(ctx.pos, Blocks.AIR.getDefaultState(), 3);
//            }
//
//            lastBlock = ctx.pos;
//        }
//
//        // Only clear the slot once the block truly broke; a timeout fallback prevents a block that
//        // never breaks (protected / packet rejected) from stalling the queue indefinitely.
//        boolean broke = isBlockGone(ctx.pos);
//        if (broke || tickCounter - ctx.finishedAtTick >= FINISH_TIMEOUT_TICKS) {
//            if (ctx == primary) primary = null;
//            else if (ctx == secondary) secondary = null;
//            // break sound: only when the block actually broke — never on a timeout/rejected break, which
//            // was previously firing the sound early even though nothing was destroyed.
//            if (broke) {
//                BlockSoundGroup sg = ctx.state.getSoundGroup();
//                VersionHelper.get().playSoundAtBlockCenter(ctx.pos, sg.getBreakSound(), SoundCategory.BLOCKS,
//                    (sg.getVolume() + 1.0F) / 2.0F, sg.getPitch() * 0.8F);
//            }
//        }
//    }
//
//    private void sendSlotPacket(int slot) {
//        if (mc.getNetworkHandler() == null) return;
//        mc.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(slot));
//    }
//
//    public void sendSequencedAction(PlayerActionC2SPacket.Action action, BlockPos pos) {
//        sendSequencedAction(action, pos, Direction.UP);
//    }
//
//    public void sendSequencedAction(PlayerActionC2SPacket.Action action, BlockPos pos, Direction dir) {
//        if (mc.interactionManager == null || mc.world == null) return;
//        mc.interactionManager.sendSequencedPacket(mc.world, (sequence) ->
//            new PlayerActionC2SPacket(action, pos, dir, sequence)
//        );
//    }
//
//    public boolean notInRange(BlockPos pos) {
//        return mc.player.getEyePos().distanceTo(pos.toCenterPos()) > Modules.get().get(KekNuker.class).range.get() + 1;
//    }
//
//    public BlockPos getPrimaryPos()   { return primary   != null ? primary.pos   : null; }
//    public BlockPos getSecondaryPos() { return secondary != null ? secondary.pos : null; }
//
//    @EventHandler
//    private void onRender(Render3DEvent event) {
//        if (mc.player == null || mc.world == null) return;
//
//        // Render queue blocks
//        if (!Modules.get().get(KekNuker.class).isActive()) {
//            if (globalRendering.get()) renderGroupedPositions(event, queue.stream().toList());
//            else renderGroupedPositions(event, queue.stream().toList(), Color.WHITE, Color.WHITE, ShapeMode.Lines);
//        }
//
//        // Render last pos and primary / secondary progress
//        if (secondary != null) {
//            if (globalRendering.get()) renderProgress(event, secondary, Manager.renderSideColor.get(), Manager.renderLineColor.get(), Manager.renderShape.get());
//            else renderProgress(event, secondary, renderColor.get(), renderColor.get(), ShapeMode.Lines);
//        }
//        if (primary != null) {
//            if (globalRendering.get()) renderProgress(event, primary, Manager.renderSideColor.get(), Manager.renderLineColor.get(), Manager.renderShape.get());
//            else renderProgress(event, primary, renderColor.get(), renderColor.get(), ShapeMode.Lines);
//        }
//        if (lastBlock != null && autoRebreak.get()) {
//            if (!mc.world.getBlockState(lastBlock).isAir()) {
//                if (globalRendering.get()) renderSinglePosition(event, lastBlock, mc.world.getBlockState(lastBlock).getBlock());
//                else renderSinglePosition(event, lastBlock, renderColor.get(), renderColor.get(), ShapeMode.Lines );
//            }
//        }
//    }
//
//    private void renderProgress(Render3DEvent event, MineContext ctx, Color side, Color line, ShapeMode shape) {
//        double offset = (1.0 - ctx.getProgress()) / 2.0;
//
//        Box box = new Box(
//            ctx.pos.getX() + offset, ctx.pos.getY() + offset, ctx.pos.getZ() + offset,
//            ctx.pos.getX() + 1.0 - offset, ctx.pos.getY() + 1.0 - offset, ctx.pos.getZ() + 1.0 - offset
//        );
//
//        event.renderer.box(box, side, line, shape, 0);
//    }
//}
