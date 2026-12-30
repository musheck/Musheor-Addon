// SPDX-License-Identifier: GPL-3.0-or-later

/*
 * This file is part of the Musheor Addon (https://github.com/musheck/musheor-addon).
 * Copyright (c) musheck.
 *
 * Edited and maintained by musheck.
 */

package musheor.modules.automation;

import it.unimi.dsi.fastutil.Pair;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.widgets.WWidget;
import meteordevelopment.meteorclient.gui.widgets.containers.WVerticalList;
import meteordevelopment.meteorclient.gui.widgets.pressable.WButton;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.combat.AutoTotem;
import meteordevelopment.meteorclient.systems.modules.combat.KillAura;
import meteordevelopment.meteorclient.systems.modules.player.AutoEat;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.orbit.EventHandler;
import musheor.compat.LitematicaHelper;
import musheor.compat.VersionHelper;
import musheor.mixin.AxeItemAccessor;
import musheor.musheor;
import musheor.utils.manager.InventoryManager;
import musheor.utils.manager.RotationManager;
import musheor.utils.internal.HighwayState;
import musheor.utils.internal.PlacementEngine;
import musheor.utils.internal.PathingHelper;
import musheor.utils.internal.StateInteraction;
import net.minecraft.block.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundOpenSignEditorPacket;
import net.minecraft.network.protocol.game.ServerboundSignUpdatePacket;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.AirBlock;
import net.minecraft.world.level.block.BannerBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CeilingHangingSignBlock;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.RedstoneTorchBlock;
import net.minecraft.world.level.block.RedstoneWallTorchBlock;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.SkullBlock;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.TorchBlock;
import net.minecraft.world.level.block.TripWireHookBlock;
import net.minecraft.world.level.block.WallBannerBlock;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.WallSkullBlock;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import java.util.*;

import static musheor.commands.RestockConfig.*;
import static musheor.utils.internal.RateController.canClickSlot;
import static musheor.utils.internal.RateController.canInteract;
import static musheor.utils.manager.InventoryManager.*;
import static musheor.utils.PlayerUtils.cancelBaritone;
import static musheor.utils.RenderUtils.*;
import static musheor.utils.WorldUtils.*;
import musheor.utils.system.MusheorSystem;
import static musheor.utils.system.MusheorSystem.Manager;

public class Printer extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgPlacement = settings.createGroup("Placement");
    private final SettingGroup sgBehaviour = settings.createGroup("Behaviour");
    private final SettingGroup sgRotation = settings.createGroup("Rotation");
    private final SettingGroup sgPathfinding = settings.createGroup("Pathfinding/Restocking");
    private final SettingGroup sgRender = settings.createGroup("Render");
    private final SettingGroup sgLitematica = settings.createGroup("Litematica");
    private final Minecraft mc = Minecraft.getInstance();

    private final Long2ObjectMap<Map<BlockPos, BlockState>> chunkPositions = new Long2ObjectOpenHashMap<>();
    private final List<Pair<BlockPos, BlockState>> posAndBlocks = new ArrayList<>();
    private final List<Pair<BlockPos, BlockState>> renderBlockList = new ArrayList<>();
    private int currentTick;
    private int delay = 0;
    private int openDelay = 0;
    private int swap = 0;
    private int amountTaken = 0;
    private boolean itemOnCursor;
    private int cursorTicks;
    private final Set<BlockPos> triedContainers = new HashSet<>();
    private Item lastRestockItem = null;
    private final List<Item> restockQueue = new ArrayList<>();
    private boolean showSetting = false;
    private int rotationTimer = 0;
    private PlacementStrategy pendingStrategyFor = null;

    private Map<Block, Integer> remainingCounts = new HashMap<>();
    private int remainingRefreshTimer = 0;
    /** observers-last: other placeable blocks remain, so observers wait. Recomputed every tick. */
    private boolean holdObservers = false;
    private int chunkScanRadius = -1;
    private int chunkScanRingIndex = 0;
    private BlockPos chunkScanGoal = null;
    private BlockPos chunkScanRingBest = null;
    private boolean wasPlacing = false;

    // Refill restock state
    private boolean refillTriggered = false;

    // --- State-setting (interaction) state ---

    // How long we stop touching a position after clicking it, waiting for the server to tell us what the
    // block actually ended up as. Only used when the interactions were batched (set-state-delay == 0);
    // with a delay configured the delay itself is the gap.
    private static final int STATE_CONFIRM_TICKS = 5;
    // Rounds in a row that failed to reduce the remaining click count before we give up on a position.
    private static final int STATE_FAILURE_LIMIT = 3;

    private final Map<BlockPos, Integer> stateWaitUntil = new HashMap<>();
    private final Map<BlockPos, Integer> stateLastNeeded = new HashMap<>();
    private final Map<BlockPos, Integer> stateFailures = new HashMap<>();
    private final Set<BlockPos> stateBlacklist = new HashSet<>();
    private int stateDelayTimer = 0;
    private boolean warnedNoAxe = false;

    // Stripped block -> the block an axe strips into it (stripped_oak_log -> oak_log, stripped_crimson_hyphae
    // -> crimson_hyphae, ...). The inverse of AxeItem's own table, so every wood type the game can strip is
    // covered without listing them. Built lazily: the accessor is only usable once mixins have applied.
    private static Map<Block, Block> unstrippedBlocks;

    // Placements this tick that use the unstripped block for a stripped schematic target, so the remaining
    // count is booked against the schematic's block rather than the one we actually put down.
    private final Map<BlockPos, Block> substitutedTargets = new HashMap<>();

    // Double slabs go down as two placements: a half into the air, then a second click on that half's open
    // face, which merges them. doubleSlabTargets holds this tick's air positions whose schematic wants a
    // double slab (placed as the first half); slabCompletions the ones already holding a half.
    private final Set<BlockPos> doubleSlabTargets = new HashSet<>();
    private final Set<BlockPos> slabCompletions = new HashSet<>();

    // Signs we placed, and whether their schematic text has gone out yet. The server answers a sign placement
    // with an open-editor packet; for these positions we swallow it instead of showing the screen.
    private static final int SIGN_EDITOR_TIMEOUT = 200;
    private final Map<BlockPos, PlacedSign> placedSigns = new java.util.concurrent.ConcurrentHashMap<>();
    private static final class PlacedSign {
        final int tick;
        volatile boolean textSent;
        PlacedSign(int tick) { this.tick = tick; }
    }

    // --- Placement simulation ---

    // The orientation-relevant block state properties we compare during simulation.
    private static final Set<net.minecraft.world.level.block.state.properties.Property<?>> ORIENTATION_PROPS = new HashSet<>(Arrays.asList(
        BlockStateProperties.FACING, BlockStateProperties.HORIZONTAL_FACING,
        BlockStateProperties.HALF, BlockStateProperties.SLAB_TYPE,
        BlockStateProperties.AXIS, BlockStateProperties.FACING_HOPPER
    ));

    // Cardinal yaws, three pitches (up / level / down), two y-offsets for slab/stair half.
    //
    // The pitches are the exact axes, not 89° near-misses: we only ever SEND one of the six axis rotations
    // (see #publishRotation), so simulating anything else would be simulating a rotation we never use. The
    // two agree for every vanilla block anyway — what decides an orientation is the dominant axis of the
    // look vector, and at exactly ±90 that axis is Y by the widest possible margin.
    private static final Direction[] SIM_YAWS   = {Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST};
    private static final float[]    SIM_PITCHES = {-90f, 0f, 90f};
    private static final double[]   SIM_Y_OFFSETS = {0.25, 0.75};

    // Cached per BlockState — BlockState objects are singletons so identity equality is correct.
    private final Map<BlockState, PlacementStrategy> strategyCache = new HashMap<>();

    // Reflection handle for Block.getPlacedState(ItemPlacementContext) — cached once, looked up by
    // signature so the name is resilient to Yarn remapping differences across MC versions.
    private static java.lang.reflect.Method GET_PLACED_STATE_METHOD = null;

    private static BlockState invokeGetPlacedState(Block block, BlockPlaceContext ctx) {
        try {
            if (GET_PLACED_STATE_METHOD == null) {
                // getMethods() returns all public methods declared by Block and inherited from its
                // parents — critically, this includes methods declared on Block itself, which
                // AbstractBlock.class.getMethods() would NOT return (it only covers AbstractBlock
                // and its parents, not its subclasses).
                for (java.lang.reflect.Method m : Block.class.getMethods()) {
                    if (m.getParameterCount() == 1
                            && BlockState.class.isAssignableFrom(m.getReturnType())
                            && m.getParameterTypes()[0].isAssignableFrom(BlockPlaceContext.class)) {
                        GET_PLACED_STATE_METHOD = m;
                        break;
                    }
                }
                // Fallback: walk the hierarchy via getDeclaredMethods to catch protected declarations.
                if (GET_PLACED_STATE_METHOD == null) {
                    Class<?> clazz = Block.class;
                    outer:
                    while (clazz != null && clazz != Object.class) {
                        for (java.lang.reflect.Method m : clazz.getDeclaredMethods()) {
                            if (m.getParameterCount() == 1
                                    && BlockState.class.isAssignableFrom(m.getReturnType())
                                    && m.getParameterTypes()[0].isAssignableFrom(BlockPlaceContext.class)) {
                                m.setAccessible(true);
                                GET_PLACED_STATE_METHOD = m;
                                break outer;
                            }
                        }
                        clazz = clazz.getSuperclass();
                    }
                }
            }
            // invoke() dispatches polymorphically — a FurnaceBlock override is called even when the
            // Method object was resolved at the Block level.
            return GET_PLACED_STATE_METHOD != null ? (BlockState) GET_PLACED_STATE_METHOD.invoke(block, ctx) : null;
        } catch (Exception e) {
            return null;
        }
    }

    private record PlacementStrategy(
        Direction hitDir,
        double hitFracY,
        Direction yawRequired,  // null = no horizontal rotation needed
        Float pitchRequired,    // null = pitch doesn't affect this block's facing
        boolean orientationFree, // true = hit geometry is irrelevant, free to maximize range
        Direction support,      // non-null = click the face of the neighbour this side, the block hangs off it
        Float exactYaw          // non-null = 16-step ROTATION blocks (signs, banners, skulls): this exact yaw
    ) {
        PlacementStrategy(Direction hitDir, double hitFracY, Direction yawRequired, Float pitchRequired, boolean orientationFree) {
            this(hitDir, hitFracY, yawRequired, pitchRequired, orientationFree, null, null);
        }

        boolean needsRotation() {
            return yawRequired != null || pitchRequired != null || exactYaw != null;
        }

        boolean sameRotation(PlacementStrategy other) {
            return yawRequired == other.yawRequired
                && java.util.Objects.equals(pitchRequired, other.pitchRequired)
                && java.util.Objects.equals(exactYaw, other.exactYaw);
        }
    }

    private final Setting<SelectionType> selectionType = sgGeneral.add(new EnumSetting.Builder<SelectionType>()
        .name("selection-type")
        .description("Get selection from litematica or baritone")
        .defaultValue(SelectionType.Litematica)
        .build()
    );

    private final Setting<Boolean> pauseOnEat = sgGeneral.add(new BoolSetting.Builder()
        .name("pause-when-eating")
        .description("Pauses the printing process when the player eats (only when using meteor's auto-eat)")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> pauseOnAura = sgGeneral.add(new BoolSetting.Builder()
        .name("pause-on-aura")
        .description("Pauses the printing process when the player is killing mobs using killaura")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> fixInvDesyncs = sgGeneral.add(new BoolSetting.Builder()
        .name("fix-desync")
        .description("Attempts to fix your offhand / inventory desyncs from getting you stuck")
        .defaultValue(false)
        .build()
    );

    private final Setting<LayerType> layerType = sgPlacement.add(new EnumSetting.Builder<LayerType>()
        .name("layer-type")
        .description("Choose how layering is handled when printing")
        .defaultValue(LayerType.All)
        .build()
    );

    private final Setting<List<Block>> ignoredBlocks = sgPlacement.add(new BlockListSetting.Builder()
        .name("ignored-block-list")
        .description("Avoids placing blocks configured in this list")
        .defaultValue()
        .build()
    );

    private final Setting<Block> block = sgPlacement.add(new BlockSetting.Builder()
        .name("block")
        .description("What block to place (used for Baritone mode).")
        .defaultValue(Blocks.OBSIDIAN)
        .visible(() -> selectionType.get() == SelectionType.Baritone)
        .build()
    );

    private final Setting<Boolean> onlyAir = sgPlacement.add(new BoolSetting.Builder()
        .name("only-air")
        .description("Places blocks only when the desired location is an air block (meaning it doesn't replace non-solid blocks)")
        .defaultValue(true)
        .build()
    );

    // Behaviour
    private final Setting<Boolean> gravityCheck = sgBehaviour.add(new BoolSetting.Builder()
        .name("gravity-check")
        .description("Skip gravity-affected blocks (sand, gravel, etc.) if there is no solid block below them to prevent unwanted falling.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> observersLast = sgBehaviour.add(new BoolSetting.Builder()
        .name("observers-last")
        .description("Holds observers back while you still carry other blocks the schematic needs, so they can't set off pistons or other redstone mid-build")
        .defaultValue(false)
        .visible(() -> selectionType.get() == SelectionType.Litematica)
        .build()
    );

    private final Setting<Boolean> noSignEditor = sgBehaviour.add(new BoolSetting.Builder()
        .name("no-sign-editor")
        .description("Keeps the sign editor from opening on printed signs and writes the schematic's text instead")
        .defaultValue(true)
        .onChanged(v -> placedSigns.clear())
        .build()
    );

    private final Setting<Boolean> stripLogs = sgBehaviour.add(new BoolSetting.Builder()
        .name("strip-logs")
        .description("Places normal logs / wood for stripped ones in the schematic (when you have no stripped ones) and strips them with an axe afterwards. Litematica only.")
        .defaultValue(false)
        .visible(() -> selectionType.get() == SelectionType.Litematica)
        .build()
    );

    private final Setting<Boolean> setCorrectStates = sgBehaviour.add(new BoolSetting.Builder()
        .name("set-correct-states")
        .description("Sets the correct states of a block by interacting with it (e.g: opening trapdoors, setting repeater ticks...)")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> setStateDelay = sgBehaviour.add(new IntSetting.Builder()
        .name("set-state-delay")
        .description("Ticks to wait between interacting with a block to achieve the desired state.")
        .defaultValue(0)
        .sliderRange(0, 10)
        .visible(() -> setCorrectStates.get() || stripLogs.get())
        .build()
    );

    private final Setting<List<Block>> ignoreStatesList = sgBehaviour.add(new BlockListSetting.Builder()
        .name("ignored-blockstates-list")
        .description("Which blocks to ignore or avoid setting the correct state for (e.g: note blocks, doors...)")
        .defaultValue()
        .visible(setCorrectStates::get)
        .build()
    );

    // Rotation
    private final Setting<RotationType> rotationType = sgRotation.add(new EnumSetting.Builder<RotationType>()
        .name("rotation-type")
        .description("Automatically rotate the camera to the correct direction when placing directional blocks.")
        .defaultValue(RotationType.Forced)
        .build()
    );

    private final Setting<Integer> rotationDelay = sgRotation.add(new IntSetting.Builder()
        .name("rotation-delay")
        .description("Ticks to wait after rotating before attempting placement (allows rotation to settle server-side).")
        .defaultValue(0)
        .min(0)
        .sliderMax(10)
        .visible(() -> rotationType.get() == RotationType.Forced)
        .build()
    );

    private final Setting<Boolean> pathfind = sgPathfinding.add(new BoolSetting.Builder()
        .name("auto-pathfinding")
        .description("Basically baritone building but better...")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> pathfindRange = sgPathfinding.add(new IntSetting.Builder()
        .name("pathfind-chunk-range")
        .description("The maximum distance in chunks to search for a block to pathfind to and place")
        .defaultValue(8)
        .visible(pathfind::get)
        .build()
    );

    private final Setting<RestockType> restockType = sgPathfinding.add(new EnumSetting.Builder<RestockType>()
        .name("auto-restock")
        .description("Automatically restock more materials from either configured containers or from shulkers you have on you")
        .defaultValue(RestockType.Disabled)
        .visible(pathfind::get)
        .build()
    );

    private final Setting<Boolean> finishedSound = sgPathfinding.add(new BoolSetting.Builder()
        .name("play-sound")
        .description("Plays a sound when its finished building or failed")
        .defaultValue(true)
        .visible(pathfind::get)
        .build()
    );

    private final Setting<Boolean> debugMode = sgPathfinding.add(new BoolSetting.Builder()
        .name("debug-mode")
        .description("Logs why each nearby candidate is rejected from placement, once per second")
        .defaultValue(false)
        .build()
    );

    private int debugTimer = 0;

    private final Setting<Boolean> render = sgRender.add(new BoolSetting.Builder()
        .name("render")
        .description("Renders placement positions")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> renderPlaceable = sgRender.add(new BoolSetting.Builder()
        .name("render-placeable-only")
        .description("Only renders blocks that are placeable or stuff that can be replaced")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> renderRadius = sgRender.add(new IntSetting.Builder()
        .name("render-radius")
        .description("Only renders placeable blocks in a specified radius (lower if you experience FPS drops)")
        .defaultValue(16)
        .sliderMin(2)
        .sliderMax(128)
        .visible(Manager.placeRender::get)
        .build()
    );

    private final Setting<Integer> renderMaxResults = sgRender.add(new IntSetting.Builder()
        .name("render-max-results")
        .description("How many blocks are allowed to be rendered at once (increasing can cause lag)")
        .defaultValue(2000)
        .sliderRange(50, 10000)
        .build()
    );

    private final Setting<String> schematicName = sgLitematica.add(new StringSetting.Builder()
        .name("schematic-name")
        .description("The name of the schematic you want to place")
        .visible(() -> LitematicaHelper.isLoaded() && selectionType.get() == SelectionType.Litematica)
        .defaultValue("")
        .build()
    );

    private final Setting<BlockPos> schematicPos = sgLitematica.add(new BlockPosSetting.Builder()
        .name("schematic-pos")
        .description("The position of the schematic you want to place")
        .visible(() -> LitematicaHelper.isLoaded() && selectionType.get() == SelectionType.Litematica && showSetting)
        .defaultValue(new BlockPos(0, 0, 0))
        .build()
    );

    public Printer() {
        super(musheor.AUTOMATION, "kek-printer",
            "Places blocks from schematics or fills baritone selections pretty damn fast");
    }

    @Override
    public WWidget getWidget(GuiTheme theme)
    {
        WVerticalList list = theme.verticalList();
        WButton loadAndPlaceSchematic = list.add(theme.button("Load and place schematic")).widget();
        loadAndPlaceSchematic.action = () -> {
            if (mc.player == null || mc.level == null) return;
            if (!LitematicaHelper.isLoaded()) { error("Litematica is not installed"); return; }
            String name = schematicName.get();
            BlockPos pos = schematicPos.get();

            if (name.isEmpty()) {
                error("No schematic name specified");
                return;
            }

            if (LitematicaHelper.get().ensureSchematicAt(name, pos)) {
                info("Loaded schematic: §b%s", name);
            }
        };

        WButton clearPlacement = list.add(theme.button("Remove placement")).widget();
        clearPlacement.action = () -> { if (LitematicaHelper.isLoaded()) LitematicaHelper.get().clearAllPlacements(); };

        WButton toggleSettingVisibility = list.add(theme.button("Toggle BlockPos visibility")).widget();
        toggleSettingVisibility.action = () -> {
            showSetting = !showSetting;
            toggleSettingVisibility.set(showSetting ? "Hide Coordinates" : "Show Coordinates");
            schematicPos.onChanged();
        };
        return list;
    }

    private void addPosition(BlockPos pos, BlockState targetState) {
        long chunkKey = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
        chunkPositions.computeIfAbsent(chunkKey, k -> new HashMap<>()).put(pos, targetState);
    }

    private void processBaritoneSelection(BlockPos[] selection) {
        if (selection == null || mc.level == null) return;

        BlockPos min = selection[0];
        BlockPos max = selection[1];

        for (int x = min.getX(); x <= max.getX(); x++) {
            for (int y = min.getY(); y <= max.getY(); y++) {
                for (int z = min.getZ(); z <= max.getZ(); z++) {
                    BlockPos pos = new BlockPos(x, y, z);

                    if (onlyAir.get()) {
                        if (!(mc.level.getBlockState(pos).getBlock() instanceof AirBlock)) continue;
                    } else {
                        if (!BlockUtils.canPlace(pos, false)) continue;
                    }
                    addPosition(pos, block.get().defaultBlockState());
                }
            }
        }
    }

    private boolean rotatePlace() {
        return rotationType.get() == RotationType.Forced;
    }

    @Override
    public void onActivate() {
        chunkPositions.clear();
        restockQueue.clear();
        HighwayState.get().getRecentPlacementAttempts().clear();
        currentTick = 0;
        swap = 0;
        rotationTimer = 0;
        pendingStrategyFor = null;
        strategyCache.clear();
        placedSigns.clear();
        amountTaken = 0;
        cursorTicks = 0;
        itemOnCursor = false;
        remainingCounts = new HashMap<>();
        remainingRefreshTimer = 0;
        chunkScanRadius = -1;
        chunkScanRingIndex = 0;
        chunkScanGoal = null;
        chunkScanRingBest = null;
        wasPlacing = false;
        refillTriggered = false;
        clearStateTracking();

        if (selectionType.get() == SelectionType.Baritone) {
            if (!PathingHelper.isAvailable()) {
                error("Baritone is not installed. Install Baritone or switch to Litematica mode.");
                toggle();
                return;
            }

            List<BlockPos[]> selections = PathingHelper.getSelections();
            if (selections.isEmpty()) {
                error("No Baritone selection found.");
                toggle();
                return;
            }

            for (BlockPos[] selection : selections) {
                processBaritoneSelection(selection);
            }
        }

        if (selectionType.get() == SelectionType.Litematica) {
            if (!LitematicaHelper.isLoaded()) {
                error("Litematica is not installed. Install Litematica or switch to Baritone mode.");
                toggle();
                return;
            }
            if (!LitematicaHelper.get().verifySchematic()) {
                error("Invalid or missing schematic");
                toggle();
                return;
            }
            remainingCounts = LitematicaHelper.get().getRemainingMaterialCounts(ignoredBlocks.get(), onlyAir.get());
            int total = remainingCounts.values().stream().mapToInt(Integer::intValue).sum();
            info("Schematic ready — §b" + total + "§r blocks remaining to place");
        }
    }

    @Override
    public void onDeactivate() {
        cancelBaritone();
        RotationManager.release(RotationManager.INTERACT);
        renderBlockList.clear();
        remainingCounts.clear();
        remainingRefreshTimer = 0;
        chunkScanRadius = -1;
        chunkScanRingIndex = 0;
        chunkScanGoal = null;
        chunkScanRingBest = null;
        wasPlacing = false;
        refillTriggered = false;
        clearStateTracking();
        delay = 0;
        swap = 0;
        openDelay = 0;
    }

    private void clearStateTracking() {
        stateWaitUntil.clear();
        stateLastNeeded.clear();
        stateFailures.clear();
        stateBlacklist.clear();
        stateDelayTimer = 0;
        warnedNoAxe = false;
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.level == null) return;
        HighwayState state = HighwayState.get();
        currentTick++;
        placedSigns.values().removeIf(sign -> currentTick - sign.tick > SIGN_EDITOR_TIMEOUT);

        // Drop last tick's placement rotation up front — every path below that still wants one re-publishes
        // it. Holding it while we are not placing would keep steering the player (the rotation is what the
        // server moves us by) long after the block that needed it was placed, and would keep the flight
        // modules locked out. release() only drops OUR claim, so a flight yaw published earlier this tick
        // survives untouched.
        RotationManager.release(RotationManager.INTERACT);

        // observers-last decides from these counts too, so they have to stay fresh without pathfinding as well.
        // While it holds observers back, refresh every second so they are let through soon after the last
        // other block goes down, not up to ten seconds later.
        if (selectionType.get() == SelectionType.Litematica && (pathfind.get() || observersLast.get())) {
            if (++remainingRefreshTimer >= (holdObservers ? 20 : 200)) {
                remainingRefreshTimer = 0;
                refreshRemainingCounts();
            }
        }
        holdObservers = observersHeldBack();

        HighwayState.get().getRecentPlacementAttempts().entrySet().removeIf(entry ->
            currentTick - entry.getValue() > Manager.placementTimeout.get()
        );

        if (pauseOnEat.get() && Modules.get().get(AutoEat.class).eating) return;
        if (pauseOnAura.get() && Modules.get().get(KillAura.class).attacking) return;

        if (fixInvDesyncs.get()) {
            if (itemOnCursor) {
                itemOnCursor = false;
                VersionHelper.get().syncInventory();
            } else if (mc.player.getOffhandItem().getItem() != Items.TOTEM_OF_UNDYING && Modules.get().get(AutoTotem.class).isActive()) {
                cursorTicks++;
                if (cursorTicks >= 20) {
                    itemOnCursor = true;
                    cursorTicks = 0;
                }
            }
        }

        posAndBlocks.clear();
        substitutedTargets.clear();
        doubleSlabTargets.clear();
        slabCompletions.clear();

        if (selectionType.get() == SelectionType.Litematica) {
            // --- Placement tier: query only within arm's reach ---
            BlockPos playerPos = mc.player.blockPosition();
            int pRange = (int) Math.ceil(Manager.placementRange.get()) + 1;
            Map<BlockPos, BlockState> placementCandidates = LitematicaHelper.get().getBlocksInBox(
                playerPos.offset(-pRange, -pRange, -pRange),
                playerPos.offset(pRange, pRange, pRange),
                onlyAir.get(), ignoredBlocks.get(), 1500
            );

            boolean doDebug = debugMode.get() && (++debugTimer >= 20);
            if (doDebug) debugTimer = 0;
            if (doDebug && placementCandidates.isEmpty()) info("[DBG] No schematic candidates in box (pRange=%d)", pRange);

            BlockPos playerFeet = mc.player.blockPosition();
            for (Map.Entry<BlockPos, BlockState> entry : placementCandidates.entrySet()) {
                BlockPos pos = entry.getKey();
                BlockState schematicState = entry.getValue();
                if (isStripPending(pos, schematicState)) continue; // already placed, the state pass strips it
                // From here on targetState is what we PLACE: the unstripped log for a stripped one under strip-logs.
                BlockState targetState = placementStateFor(schematicState);
                if (isDoubleSlab(targetState)) {
                    targetState = firstSlabHalf(pos, targetState);
                    doubleSlabTargets.add(pos);
                }
                String blockName = BuiltInRegistries.BLOCK.getKey(targetState.getBlock()).getPath();
                if (countNormalItems(targetState.getBlock().asItem()) <= 0) {
                    if (doDebug) info("[DBG] %s @ %s — skip: no items in inventory", blockName, pos.toShortString());
                    continue;
                }
                if (holdObservers && targetState.getBlock() == Blocks.OBSERVER) {
                    if (doDebug) info("[DBG] %s @ %s — skip: observers-last, other blocks still to place", blockName, pos.toShortString());
                    continue;
                }
                if (!BlockUtils.canPlace(pos, true)) {
                    if (doDebug) info("[DBG] %s @ %s — skip: BlockUtils.canPlace=false", blockName, pos.toShortString());
                    continue;
                }
                if (layerType.get() == LayerType.OnlyBelowFeet && pos.getY() >= Math.floor(mc.player.getY())) {
                    if (doDebug) info("[DBG] %s @ %s — skip: above feet layer", blockName, pos.toShortString());
                    continue;
                }
                if (layerType.get() == LayerType.LitematicaLayer && !LitematicaHelper.get().isPositionInRenderLayer(pos)) {
                    if (doDebug) info("[DBG] %s @ %s — skip: not in render layer", blockName, pos.toShortString());
                    continue;
                }
                if (state.getRecentPlacementAttempts().containsKey(pos)) {
                    if (doDebug) info("[DBG] %s @ %s — skip: recent attempt (tick %d, now %d)", blockName, pos.toShortString(), state.getRecentPlacementAttempts().get(pos), currentTick);
                    continue;
                }
                if (pos.equals(playerFeet) || pos.equals(playerFeet.above())) {
                    if (doDebug) info("[DBG] %s @ %s — skip: player standing here", blockName, pos.toShortString());
                    continue;
                }
                PlacementStrategy strat = resolveStrategy(targetState);
                if (!hitWithinRange(pos, strat)) {
                    if (doDebug) info("[DBG] %s @ %s — skip: not in placement range (hitDist=%.2f, range=%.1f)", blockName, pos.toShortString(), Math.sqrt(mc.player.getEyePosition().distanceToSqr(buildPlacementHit(pos, strat, isFreeHit(strat)).getLocation())), Manager.placementRange.get());
                    continue;
                }
                if (doDebug) info("[DBG] %s @ %s — ADDED to posAndBlocks", blockName, pos.toShortString());
                posAndBlocks.add(Pair.of(pos, targetState));
                if (targetState != schematicState) substitutedTargets.put(pos, schematicState.getBlock());
            }

            // Half slabs whose schematic wants a double: the box query above skips them as already placed.
            collectSlabCompletions(playerPos.offset(-pRange, -pRange, -pRange), playerPos.offset(pRange, pRange, pRange));

            // --- Render tier: rebuild every tick, same radius/shape as before ---
            if (render.get()) {
                int rRange = renderRadius.get();
                Map<BlockPos, BlockState> renderCandidates = LitematicaHelper.get().getBlocksInBox(
                    playerPos.offset(-rRange, -rRange, -rRange),
                    playerPos.offset(rRange, rRange, rRange),
                    onlyAir.get(), ignoredBlocks.get(), renderMaxResults.get()
                );
                renderBlockList.clear();
                for (Map.Entry<BlockPos, BlockState> entry : renderCandidates.entrySet()) {
                    if (!hasItemFor(entry.getValue().getBlock())) continue;
                    if (layerType.get() == LayerType.OnlyBelowFeet && entry.getKey().getY() >= Math.floor(mc.player.getY())) continue;
                    if (layerType.get() == LayerType.LitematicaLayer && !LitematicaHelper.get().isPositionInRenderLayer(entry.getKey())) continue;
                    if (inRangeOf(entry.getKey(), rRange))
                        renderBlockList.add(Pair.of(entry.getKey(), entry.getValue()));
                }
            }
        } else {
            // --- Baritone mode: existing chunk-based iteration ---
            renderBlockList.clear();
            ChunkPos playerChunk = mc.player.chunkPosition();
            int chunkRange = pathfindRange.get();

            for (int cx = playerChunk.x - chunkRange; cx <= playerChunk.x + chunkRange; cx++) {
                for (int cz = playerChunk.z - chunkRange; cz <= playerChunk.z + chunkRange; cz++) {
                    long key = ChunkPos.asLong(cx, cz);
                    Map<BlockPos, BlockState> posMap = chunkPositions.get(key);

                    if (posMap == null || posMap.isEmpty()) continue;

                    Iterator<Map.Entry<BlockPos, BlockState>> iterator = posMap.entrySet().iterator();
                    while (iterator.hasNext()) {
                        Map.Entry<BlockPos, BlockState> entry = iterator.next();
                        BlockPos pos = entry.getKey();
                        BlockState currentState = mc.level.getBlockState(pos);
                        BlockState targetState = entry.getValue();
                        if (isDoubleSlab(targetState)) {
                            targetState = firstSlabHalf(pos, targetState);
                            doubleSlabTargets.add(pos);
                        }

                        if (countNormalItems(targetState.getBlock().asItem()) <= 0) continue;
                        if (!BlockUtils.canPlace(pos, true)) continue;

                        if (layerType.get() == LayerType.OnlyBelowFeet && pos.getY() >= Math.floor(mc.player.getY())) continue;
                        if (layerType.get() == LayerType.LitematicaLayer) {
                            if (!LitematicaHelper.isLoaded() || !LitematicaHelper.get().isPositionInRenderLayer(pos)) continue;
                        }

                        if (!(currentState.getBlock() instanceof AirBlock) && onlyAir.get()) continue;
                        if (render.get() && inRangeOf(pos, renderRadius.get())) renderBlockList.add(Pair.of(pos, targetState));
                        if (state.getRecentPlacementAttempts().containsKey(pos)) continue;
                        if (!hitWithinRange(pos, resolveStrategy(targetState))) continue;
                        if (posAndBlocks.stream().noneMatch(pair -> pair.first().equals(pos))) posAndBlocks.add(Pair.of(pos, targetState));
                    }
                    if (posMap.isEmpty()) {
                        chunkPositions.remove(key);
                    }
                }
            }
        }

        // Sort closest -> furthest
        posAndBlocks.sort(Comparator.comparingDouble(pair ->
            mc.player.distanceToSqr(pair.first().getX(), pair.first().getY(), pair.first().getZ())));

        // Clicking already-placed blocks into their schematic state runs alongside placing: it needs no
        // item in hand and no rotation, so it has no reason to hold up (or be held up by) the placement
        // path below. It sits here rather than further down because everything below can return early —
        // restocking, pathfinding to the next chunk — and states near us should still get fixed then.
        handleStateInteractions();

        // Handle restocking
        if (restockType.get() != RestockType.Disabled && pathfind.get()) {
            Block neededBlock = getNextNeededBlock();
            if (neededBlock == null) {
                boolean nothingLeft = selectionType.get() == SelectionType.Litematica
                    ? posAndBlocks.isEmpty()
                    : (posAndBlocks.isEmpty() && chunkPositions.isEmpty());
                if (nothingLeft) {
                    info("All blocks placed!");
                    if (finishedSound.get()) VersionHelper.get().playSoundPlayer(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE);
                    this.toggle();
                    return;
                }
                if (selectionType.get() == SelectionType.Baritone) {
                    info("Cannot reach or find more blocks to place");
                    if (finishedSound.get()) VersionHelper.get().playSoundPlayer(SoundEvents.VILLAGER_NO);
                    this.toggle();
                    return;
                }
            }

            if (!hasItemFor(neededBlock) && restockQueue.isEmpty()) {
                if (selectionType.get() == SelectionType.Litematica
                        && remainingCounts.getOrDefault(neededBlock, 0) == 0) {
                    remainingCounts.remove(neededBlock);
                    return;
                }
                buildRestockQueue(neededBlock);
            }

            if (restockType.get() == RestockType.Refill) {
                if (!restockQueue.isEmpty()) {
                    if (PathingHelper.isPathing()) PathingHelper.cancel();

                    Refill refill = Modules.get().get(Refill.class);

                    // Wait for refill to finish
                    if (refill.isActive()) return;

                    // Refill just completed — resume printing
                    if (refillTriggered) {
                        refillTriggered = false;
                        restockQueue.clear();
                        delay = 0;
                        return;
                    }

                    // Advance past any items we don't have a shulker for
                    while (!restockQueue.isEmpty() && InventoryManager.countItemsInInventory(restockQueue.getFirst()) <= 0) {
                        restockQueue.removeFirst();
                    }

                    if (restockQueue.isEmpty()) {
                        info("No shulkers found for needed blocks, disabling...");
                        if (finishedSound.get()) VersionHelper.get().playSoundPlayer(SoundEvents.VILLAGER_NO);
                        this.toggle();
                        return;
                    }

                    // Delay before triggering to avoid accidental double-fire
                    if (delay <= INV.delayAfterPlacingContainerSetting.get()) {
                        delay++;
                        return;
                    }

                    refill.item.set(restockQueue.getFirst());
                    refill.toggle();
                    refillTriggered = true;
                    return;
                }
            } else {
                if (!restockQueue.isEmpty() && posAndBlocks.isEmpty()) {
                    Item neededItem = restockQueue.getFirst();
                    int amount = restockAmount(neededItem);

                    if (lastRestockItem != neededItem) {
                        triedContainers.clear();
                        lastRestockItem = neededItem;
                        amountTaken = 0;
                        info("Restocking %s", getItemName(neededItem));
                    }

                    if (!hasContainersForItem(neededItem)) {
                        if (neededItem == restockItemFor(neededBlock)) {
                            info("Cannot find container for %s, disabling...", getItemName(neededItem));
                            if (finishedSound.get())
                                VersionHelper.get().playSoundPlayer(SoundEvents.VILLAGER_NO);
                            restockQueue.clear();
                            this.toggle();
                            return;
                        }

                        restockQueue.removeFirst();
                        return;
                    }

                    BlockPos container = getNextUntried(neededItem);
                    if (container == null) {
                        if (neededItem == restockItemFor(neededBlock)) {
                            info("All containers for %s are empty, disabling...", getItemName(neededItem));
                            if (finishedSound.get())
                                VersionHelper.get().playSoundPlayer(SoundEvents.VILLAGER_NO);
                            triedContainers.clear();
                            restockQueue.clear();
                            this.toggle();
                            return;
                        }
                        restockQueue.removeFirst();
                        return;
                    }

                    if (!inRange(container)) {
                        if (!PathingHelper.isPathing()) {
                            PathingHelper.pathNear(container, 2);
                        }
                        return;
                    } else cancelBaritone();

                    if (!isContainerOpen() && openDelay == 0) {
                        lookAtBlock(container);
                        openContainer(container);
                        openDelay = 3;
                        return;
                    } else if (openDelay > 0) {
                        openDelay--;
                        return;
                    }

                    if (delay <= INV.delayAfterOpeningContainerSetting.get()) {
                        delay++;
                        return;
                    }

                    if (!canClickSlot()) return;

                    AbstractContainerMenu handler = mc.player.containerMenu;
                    int containerSize = handler.slots.size() - 36;
                    for (int i = 0; i < containerSize; i++) {
                        ItemStack currentStack = handler.getSlot(i).getItem();
                        if (currentStack.isEmpty()) continue;
                        if (currentStack.getItem() == neededItem) {
                            amountTaken += currentStack.getCount();
                            mc.gameMode.handleInventoryMouseClick(handler.containerId, i, 0, ClickType.QUICK_MOVE, mc.player);
                        }
                        if (amountTaken >= amount || countEmptySlots() <= 0 || !canClickSlot()) break;
                    }

                    if (amountTaken == 0) {
                        triedContainers.add(container);
                    } else if (amountTaken < amount && countEmptySlots() > 0) {
                        triedContainers.add(container);
                    } else if (countEmptySlots() > 0) {
                        triedContainers.clear();
                        restockQueue.removeFirst();
                    }

                    delay = 0;
                    openDelay = 0;
                    mc.player.clientSideCloseContainer();

                    if (restockQueue.isEmpty() || countEmptySlots() <= 0) {
                        restockQueue.clear();
                    }
                    return;
                }
            }
        }

        if (pathfind.get()) {
            if (posAndBlocks.isEmpty()) {
                if (wasPlacing) {
                    chunkScanRadius = -1;
                    chunkScanRingIndex = 0;
                    chunkScanGoal = null;
                    chunkScanRingBest = null;
                    wasPlacing = false;
                }

                if (selectionType.get() == SelectionType.Litematica) {
                    if (chunkScanGoal != null) {
                        double distToGoal = mc.player.distanceToSqr(
                            chunkScanGoal.getX() + 0.5, chunkScanGoal.getY() + 0.5, chunkScanGoal.getZ() + 0.5);
                        if (debugMode.get()) info("[DBG-PF] goal=%s dist=%.1f pathing=%b radius=%d ringIdx=%d",
                            chunkScanGoal.toShortString(), Math.sqrt(distToGoal), PathingHelper.isPathing(), chunkScanRadius, chunkScanRingIndex);
                        if (!PathingHelper.isPathing()) {
                            if (distToGoal <= 16) {
                                // Arrived (or goal block was placed under us) — re-scan from here
                                if (debugMode.get()) info("[DBG-PF] arrived at goal, clearing and re-scanning");
                                chunkScanGoal = null;
                                chunkScanRingBest = null;
                                chunkScanRadius = -1;
                                chunkScanRingIndex = 0;
                            } else {
                                PathingHelper.pathNear(chunkScanGoal, 2);
                            }
                        }
                        return;
                    }

                    if (chunkScanRadius == -1) {
                        Block priorityBlock = getNextNeededBlock();
                        if (priorityBlock != null
                                && hasItemFor(priorityBlock)
                                && remainingCounts.getOrDefault(priorityBlock, 0) == 0) {
                            remainingCounts.remove(priorityBlock);
                            return;
                        }
                        chunkScanRadius = 0;
                        chunkScanRingIndex = 0;
                    }

                    int maxChunkRadius = pathfindRange.get();
                    if (chunkScanRadius > maxChunkRadius) {
                        refreshRemainingCounts();
                        Block exhaustedBlock = getNextNeededBlock();
                        if (exhaustedBlock != null && remainingCounts.getOrDefault(exhaustedBlock, 0) == 0) {
                            remainingCounts.remove(exhaustedBlock);
                            chunkScanRadius = -1;
                            chunkScanRingIndex = 0;
                            chunkScanGoal = null;
                            chunkScanRingBest = null;
                            return;
                        }
                        if (exhaustedBlock == null) {
                            info("All blocks placed!");
                            if (finishedSound.get()) VersionHelper.get().playSoundPlayer(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE);
                            toggle();
                        } else {
                            info("Cannot reach any blocks to place, disabling...");
                            if (finishedSound.get()) VersionHelper.get().playSoundPlayer(SoundEvents.VILLAGER_NO);
                            toggle();
                        }
                        return;
                    }

                    ChunkPos playerChunk = mc.player.chunkPosition();
                    int currentRingSize = chunkScanRadius == 0 ? 1 : 8 * chunkScanRadius;
                    int chunksThisTick = Math.max(1, (currentRingSize + 3) / 4);

                    for (int bi = 0; bi < chunksThisTick && chunkScanGoal == null && chunkScanRadius <= maxChunkRadius; bi++) {
                        ChunkPos toScan = getChunkInRing(playerChunk, chunkScanRadius, chunkScanRingIndex);
                        BlockPos candidate = scanChunkForCandidate(toScan);

                        if (candidate != null) {
                            if (chunkScanRingBest == null || mc.player.distanceToSqr(
                                    candidate.getX() + 0.5, candidate.getY() + 0.5, candidate.getZ() + 0.5)
                                    < mc.player.distanceToSqr(
                                    chunkScanRingBest.getX() + 0.5, chunkScanRingBest.getY() + 0.5, chunkScanRingBest.getZ() + 0.5)) {
                                chunkScanRingBest = candidate;
                            }
                        }

                        int ringSize = chunkScanRadius == 0 ? 1 : 8 * chunkScanRadius;
                        chunkScanRingIndex++;
                        if (chunkScanRingIndex >= ringSize) {
                            chunkScanRingIndex = 0;
                            chunkScanRadius++;
                            if (chunkScanRingBest != null) {
                                chunkScanGoal = chunkScanRingBest;
                                chunkScanRingBest = null;
                                if (debugMode.get()) info("[DBG-PF] new goal from ring %d: %s (dist=%.1f)",
                                    chunkScanRadius - 1, chunkScanGoal.toShortString(),
                                    Math.sqrt(mc.player.distanceToSqr(chunkScanGoal.getX() + 0.5, chunkScanGoal.getY() + 0.5, chunkScanGoal.getZ() + 0.5)));
                                PathingHelper.pathNear(chunkScanGoal, 2);
                                return;
                            }
                            currentRingSize = chunkScanRadius == 0 ? 1 : 8 * chunkScanRadius;
                            chunksThisTick = Math.max(1, (currentRingSize + 3) / 4);
                        }
                    }
                } else if (!chunkPositions.isEmpty()) {
                    BlockPos closest = findClosestBlockFromMap(chunkPositions);
                    if (closest != null) {
                        if (getEuclideanDistance(mc.player.blockPosition(), closest) > 2.5) {
                            PathingHelper.pathNear(closest, 2);
                            return;
                        } else {
                            cancelBaritone();
                        }
                        if (mc.player.blockPosition() == closest) {
                            PathingHelper.pathTo(closest.east());
                        }
                    }
                }
                // Blocks are empty - we reset the chunk ring scanning
            } else wasPlacing = true;
        }

        if (swap > 0) {
            swap--;
            return;
        }

        if (!posAndBlocks.isEmpty()) {
            // Skip blocks that can't yet be placed safely (e.g. unsupported lanterns/gravity blocks)
            // so they don't hold up placement of other valid blocks in the list.
            Pair<BlockPos, BlockState> firstPair = null;
            for (Pair<BlockPos, BlockState> candidate : posAndBlocks) {
                if (canPlaceSafely(candidate.first(), candidate.second())) {
                    firstPair = candidate;
                    break;
                }
            }
            if (debugMode.get()) {
                if (firstPair == null) info("[DBG] posAndBlocks has %d entries but all failed canPlaceSafely", posAndBlocks.size());
                else info("[DBG] firstPair=%s, swap=%d, rotationTimer=%d, hand=%s", firstPair.first().toShortString(), swap, rotationTimer, mc.player.getMainHandItem().getItem());
            }
            if (firstPair != null) {
                BlockState firstState = firstPair.second();
                Block firstBlock = firstState.getBlock();
                PlacementStrategy firstStrat = resolveStrategy(firstState);

                // -- Rotation timer: hold the published rotation every tick until it settles server-side --
                if (rotationTimer > 0) {
                    rotationTimer--;
                    if (rotatePlace() && pendingStrategyFor != null) publishRotation(pendingStrategyFor);
                    return;
                }

                // Timer just expired — rotation is settled. Save which strategy was applied so the
                // inner loop can detect mismatches; the camera is never turned, so mc.player.getYaw()
                // still reads wherever the player is looking rather than what we published.
                PlacementStrategy appliedStrategy = pendingStrategyFor;
                pendingStrategyFor = null;
                boolean rotationApplied = appliedStrategy != null;

                boolean needsRotation = rotatePlace() &&
                    firstStrat.needsRotation();

                if (needsRotation) {
                    if (rotatePlace()) {
                        if (!rotationApplied) {
                            publishRotation(firstStrat);
                            pendingStrategyFor = firstStrat;
                            rotationTimer = rotationDelay.get();
                            if (debugMode.get()) info("[DBG] Waiting for rotation: yaw=%s pitch=%s", firstStrat.yawRequired(), firstStrat.pitchRequired());
                            return;
                        }
                        // Settled — keep publishing it through the placing tick as well, or this tick's
                        // movement packet would carry the camera rotation again and the server would read
                        // the placement against a rotation we already moved off.
                        publishRotation(firstStrat);
                    } else if (!isStrategyFacingCorrect(firstStrat)) {
                        if (debugMode.get()) info("[DBG] Wrong facing for %s — waiting (yaw=%s pitch=%s)", BuiltInRegistries.BLOCK.getKey(firstBlock).getPath(), firstStrat.yawRequired(), firstStrat.pitchRequired());
                        swap = Manager.swapDelay.get();
                        return;
                    }
                }

                // The hand, the offhand dance and the rotation are the placement engine's job: the batch
                // puts the block in hand (silently when silent-place is on) and restores everything when it
                // closes. We keep ownership of WHERE and WHAT we click, because the hit geometry is what
                // makes stairs / slabs / hoppers land facing the right way.
                try (PlacementEngine.Batch batch = PlacementEngine.beginBatch(firstBlock, state.getPlacementType())) {
                    if (!batch.ready()) {
                        if (debugMode.get()) info("[DBG] Wrong item in hand (%s), switching to %s", mc.player.getMainHandItem().getItem(), firstBlock.asItem());
                        swap = Manager.swapDelay.get();
                        return;
                    }

                    for (Pair<BlockPos, BlockState> pair : posAndBlocks) {
                        boolean completion = slabCompletions.contains(pair.first());
                        if (completion ? !canCompleteSlab(pair.first()) : !BlockUtils.canPlace(pair.first(), true)) {
                            if (debugMode.get()) info("[DBG] %s @ %s — inner skip: canPlace=false", BuiltInRegistries.BLOCK.getKey(pair.second().getBlock()).getPath(), pair.first().toShortString());
                            continue;
                        }
                        PlacementStrategy pairStrat = resolveStrategy(pair.second());
                        if (completion ? !slabHitInRange(pair.first()) : !hitWithinRange(pair.first(), pairStrat)) {
                            if (debugMode.get()) info("[DBG] %s @ %s — inner skip: out of range (hitDist=%.2f, range=%.1f)", BuiltInRegistries.BLOCK.getKey(pair.second().getBlock()).getPath(), pair.first().toShortString(), Math.sqrt(mc.player.getEyePosition().distanceToSqr(buildPlacementHit(pair.first(), pairStrat, isFreeHit(pairStrat)).getLocation())), Manager.placementRange.get());
                            continue;
                        }
                        if (pair.second().getBlock() != firstBlock) {
                            if (debugMode.get()) info("[DBG] %s @ %s — inner skip: wrong block type (want %s)", BuiltInRegistries.BLOCK.getKey(pair.second().getBlock()).getPath(), pair.first().toShortString(), BuiltInRegistries.BLOCK.getKey(firstBlock).getPath());
                            continue;
                        }
                        if (!canPlaceSafely(pair.first(), pair.second())) {
                            if (debugMode.get()) info("[DBG] %s @ %s — inner skip: canPlaceSafely=false", BuiltInRegistries.BLOCK.getKey(firstBlock).getPath(), pair.first().toShortString());
                            continue;
                        }

                        boolean pairNeedsRotation = rotatePlace() &&
                            pairStrat.needsRotation();

                        if (pairNeedsRotation) {
                            boolean mismatch;
                            if (rotatePlace() && rotationApplied) {
                                mismatch = !pairStrat.sameRotation(appliedStrategy);
                            } else {
                                mismatch = !isStrategyFacingCorrect(pairStrat);
                            }
                            if (mismatch) {
                                if (!rotatePlace()) swap = Manager.swapDelay.get();
                                break;
                            }
                        }

                        if (canInteract()) {
                            boolean freeHit = !completion && isFreeHit(pairStrat);
                            BlockHitResult hit = completion
                                ? slabCompletionHit(pair.first(), mc.level.getBlockState(pair.first()).getValue(BlockStateProperties.SLAB_TYPE))
                                : buildPlacementHit(pair.first(), pairStrat, freeHit);
                            // Rotate-place only where the placed state cannot depend on where we look. For an
                            // orientation-sensitive block the strategy's yaw/pitch is load-bearing and already
                            // applied above, so looking at the hit instead would turn the block the wrong way.
                            // False = nothing was sent (Rotate places once per tick), so stop instead of
                            // booking this position as attempted.
                            if (!batch.place(pair.first(), hit, freeHit)) break;
                            if (pair.second().getBlock() instanceof SignBlock) onSignPlaced(pair.first(), state.getPlacementType());
                            // Merge the second half in the same tick: the server applies the clicks in order,
                            // so this one lands on the half just placed. If that placement failed, it hits air
                            // and simply places a half there instead. Not with Rotate, whose placement is sent
                            // later in the tick and would arrive after this one.
                            if (!completion && doubleSlabTargets.contains(pair.first())
                                && state.getPlacementType() != MusheorSystem.PlacementType.Rotate && canInteract()) {
                                batch.place(pair.first(), slabCompletionHit(pair.first(), pair.second().getValue(BlockStateProperties.SLAB_TYPE)), false);
                            }
                            if (pair.second().getBlock() == Blocks.OBSIDIAN) HighwayState.get().incrementObsidianPlaced();
                            state.getRecentPlacementAttempts().put(pair.first(), currentTick);
                            if (selectionType.get() == SelectionType.Litematica) {
                                Block counted = substitutedTargets.getOrDefault(pair.first(), pair.second().getBlock());
                                remainingCounts.computeIfPresent(counted, (k, v) -> v <= 1 ? null : v - 1);
                            }
                        } else {
                            if (debugMode.get()) info("[DBG] canInteract()=false, skipping placement this tick");
                            break;
                        }
                    }
                }
            }
        }
    }

    private void buildRestockQueue(Block primaryBlock) {
        restockQueue.clear();
        restockQueue.add(restockItemFor(primaryBlock));

        Set<Item> seen = new HashSet<>();
        seen.add(restockItemFor(primaryBlock));

        List<Map.Entry<Item, Integer>> others = new ArrayList<>();
        if (selectionType.get() == SelectionType.Litematica) {
            for (Map.Entry<Block, Integer> entry : remainingCounts.entrySet()) {
                if (entry.getValue() <= 0) continue;
                Item item = restockItemFor(entry.getKey());
                if (seen.contains(item)) continue;
                seen.add(item);
                if (hasItemFor(entry.getKey())) continue;
                if (!hasContainersForItem(item)) continue;
                others.add(Map.entry(item, restockAmount(item)));
            }
        } else {
            for (Map<BlockPos, BlockState> posMap : chunkPositions.values()) {
                for (BlockState blockState : posMap.values()) {
                    Item item = blockState.getBlock().asItem();
                    if (seen.contains(item)) continue;
                    seen.add(item);
                    if (countNormalItems(item) > 0) continue;
                    if (!hasContainersForItem(item)) continue;
                    others.add(Map.entry(item, getBlockTypeCount(blockState.getBlock())));
                }
            }
        }

        others.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
        for (Map.Entry<Item, Integer> entry : others) {
            restockQueue.add(entry.getKey());
        }
    }

    private BlockPos getNextUntried(Item item) {
        List<BlockPos> containers = getContainersForItem(item);
        BlockPos playerPos = mc.player.blockPosition();
        BlockPos closest = null;
        double closestDist = Double.MAX_VALUE;

        for (BlockPos pos : containers) {
            if (triedContainers.contains(pos)) continue;
            double dist = playerPos.distSqr(pos);
            if (dist < closestDist) {
                closestDist = dist;
                closest = pos;
            }
        }

        return closest;
    }

    private int getBlockTypeCount(Block block) {
        if (selectionType.get() == SelectionType.Litematica) {
            return remainingCounts.getOrDefault(block, 0);
        }
        int count = 0;
        for (Map<BlockPos, BlockState> posMap : chunkPositions.values()) {
            for (BlockState blockState : posMap.values()) {
                if (blockState.getBlock() == block) count++;
            }
        }
        return count;
    }

    private Block getNextNeededBlock() {
        Block firstInInventory = null;
        String firstInInventoryName = null;
        Block firstOverall = null;
        String firstOverallName = null;

        Iterable<Block> blockSource;
        if (selectionType.get() == SelectionType.Litematica) {
            blockSource = remainingCounts.keySet();
        } else {
            Set<Block> fromMap = new HashSet<>();
            for (Map<BlockPos, BlockState> posMap : chunkPositions.values()) {
                for (BlockState s : posMap.values()) fromMap.add(s.getBlock());
            }
            blockSource = fromMap;
        }

        for (Block b : blockSource) {
            String name = BuiltInRegistries.BLOCK.getKey(b).getPath();
            if (firstOverall == null || name.compareTo(firstOverallName) < 0) {
                firstOverall = b;
                firstOverallName = name;
            }
            if (hasItemFor(b)) {
                if (firstInInventory == null || name.compareTo(firstInInventoryName) < 0) {
                    firstInInventory = b;
                    firstInInventoryName = name;
                }
            }
        }

        if (firstInInventory != null) return firstInInventory;
        if (firstOverall != null) return firstOverall;
        return selectionType.get() == SelectionType.Baritone ? block.get() : null;
    }

    /**
     * observers-last: true while the schematic still wants some other block we carry. Once every other block is
     * down, or all we have left is observers, they are let through.
     */
    private boolean observersHeldBack() {
        if (!observersLast.get() || selectionType.get() != SelectionType.Litematica) return false;
        for (Map.Entry<Block, Integer> entry : remainingCounts.entrySet()) {
            if (entry.getKey() == Blocks.OBSERVER || entry.getValue() <= 0) continue;
            if (hasItemFor(entry.getKey())) return true;
        }
        return false;
    }

    private void refreshRemainingCounts() {
        if (!LitematicaHelper.isLoaded() || selectionType.get() != SelectionType.Litematica) return;
        Map<Block, Integer> fresh = LitematicaHelper.get().getRemainingMaterialCounts(ignoredBlocks.get(), onlyAir.get());
        fresh.entrySet().removeIf(e -> e.getValue() <= 0);
        remainingCounts = fresh;
    }

    private BlockState getCurrentTargetState(BlockPos pos) {
        long chunkKey = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
        Map<BlockPos, BlockState> posMap = chunkPositions.get(chunkKey);

        if (posMap == null) return null;

        return posMap.get(pos);
    }

    // ---------------------------------------------------------------------------
    // Placement simulation
    // ---------------------------------------------------------------------------

    /** Returns a cached PlacementStrategy, computing it on the first call per unique BlockState. */
    private PlacementStrategy resolveStrategy(BlockState targetState) {
        return strategyCache.computeIfAbsent(targetState, this::simulateStrategy);
    }

    /**
     * Enumerates all combinations of hit direction × y-offset × yaw × pitch and calls
     * Block.getPlacedState() with a synthetic ItemPlacementContext to find the combination
     * whose orientation properties match the target state.
     * Falls back to hitDir=DOWN / no rotation if nothing matches.
     */
    private PlacementStrategy simulateStrategy(BlockState targetState) {
        if (mc.player == null || mc.level == null)
            return new PlacementStrategy(Direction.DOWN, 0.5, null, null, true);

        // Blocks that hang off a neighbour get their own strategy: what decides their state is which block we
        // click, and simulating an air click at our own position says nothing about the target's neighbours.
        Direction support = supportDirection(targetState);
        if (support != null) {
            Direction yaw = null;
            // Floor and ceiling buttons and levers take their facing from the player.
            if (targetState.hasProperty(BlockStateProperties.ATTACH_FACE) && targetState.getValue(BlockStateProperties.ATTACH_FACE) != AttachFace.WALL)
                yaw = targetState.getValue(BlockStateProperties.HORIZONTAL_FACING);
            Float exactYaw = targetState.hasProperty(BlockStateProperties.ROTATION_16) ? simulateRotationYaw(targetState, support) : null;
            return new PlacementStrategy(support.getOpposite(), 0.5, yaw, null, false, support, exactYaw);
        }

        boolean hasOrientation = ORIENTATION_PROPS.stream().anyMatch(targetState::hasProperty);
        if (!hasOrientation) return new PlacementStrategy(Direction.DOWN, 0.5, null, null, true);

        Item item = targetState.getBlock().asItem();
        if (item == Items.AIR) return new PlacementStrategy(Direction.DOWN, 0.5, null, null, true);
        ItemStack stack = new ItemStack(item);

        BlockPos simPos = mc.player.blockPosition();
        float savedYaw   = mc.player.getYRot();
        float savedPitch = mc.player.getXRot();

        try {
            // Pass 1: check if a hit direction alone is sufficient — i.e. the placed state matches
            // the target for ALL yaw/pitch combos tested (player rotation is irrelevant).
            // Chains, hoppers, end rods, etc. fall into this category.
            for (Direction hitDir : Direction.values()) {
                double[] yFracs = hitDir.getAxis() == Direction.Axis.Y
                    ? new double[]{ hitDir == Direction.UP ? 1.0 : 0.0 }
                    : SIM_Y_OFFSETS;

                for (double hitFracY : yFracs) {
                    Vec3 hitVec = new Vec3(
                        simPos.getX() + 0.5 + hitDir.getStepX() * 0.5,
                        simPos.getY() + hitFracY,
                        simPos.getZ() + 0.5 + hitDir.getStepZ() * 0.5);
                    BlockHitResult hit = new BlockHitResult(hitVec, hitDir, simPos, false);

                    boolean anyMatch = false;
                    boolean mismatchFound = false;

                    outer1:
                    for (Direction yawDir : SIM_YAWS) {
                        mc.player.setYRot(getYawForFacing(yawDir));
                        for (float pitch : SIM_PITCHES) {
                            mc.player.setXRot(pitch);
                            BlockPlaceContext ctx = new BlockPlaceContext(
                                mc.level, mc.player, InteractionHand.MAIN_HAND, stack, hit) {};
                            BlockState placed = invokeGetPlacedState(targetState.getBlock(), ctx);
                            if (placed == null) continue;
                            if (orientationMatches(placed, targetState)) {
                                anyMatch = true;
                            } else {
                                mismatchFound = true;
                                break outer1;
                            }
                        }
                    }

                    if (anyMatch && !mismatchFound) {
                        // hitDir/hitFracY are load-bearing here (they set the facing), so NOT free.
                        return new PlacementStrategy(hitDir, hitFracY, null, null, false);
                    }
                }
            }

            // Pass 2: player rotation matters — find the yaw/pitch that produces the target state.
            for (Direction hitDir : Direction.values()) {
                double[] yFracs = hitDir.getAxis() == Direction.Axis.Y
                    ? new double[]{ hitDir == Direction.UP ? 1.0 : 0.0 }
                    : SIM_Y_OFFSETS;

                for (double hitFracY : yFracs) {
                    Vec3 hitVec = new Vec3(
                        simPos.getX() + 0.5 + hitDir.getStepX() * 0.5,
                        simPos.getY() + hitFracY,
                        simPos.getZ() + 0.5 + hitDir.getStepZ() * 0.5);
                    BlockHitResult hit = new BlockHitResult(hitVec, hitDir, simPos, false);

                    for (Direction yawDir : SIM_YAWS) {
                        mc.player.setYRot(getYawForFacing(yawDir));
                        for (float pitch : SIM_PITCHES) {
                            mc.player.setXRot(pitch);
                            BlockPlaceContext ctx = new BlockPlaceContext(
                                mc.level, mc.player, InteractionHand.MAIN_HAND, stack, hit) {};
                            BlockState placed = invokeGetPlacedState(targetState.getBlock(), ctx);
                            if (placed != null && orientationMatches(placed, targetState)) {
                                boolean needsH = targetState.hasProperty(BlockStateProperties.HORIZONTAL_FACING) ||
                                    (targetState.hasProperty(BlockStateProperties.FACING) &&
                                        targetState.getValue(BlockStateProperties.FACING).getAxis().isHorizontal());
                                // Determine if pitch actually matters: try the other pitches with the
                                // same yaw — if any of them breaks the match, pitch is load-bearing.
                                boolean pitchMatters = false;
                                for (float otherPitch : SIM_PITCHES) {
                                    if (otherPitch == pitch) continue;
                                    mc.player.setXRot(otherPitch);
                                    BlockPlaceContext ctx2 = new BlockPlaceContext(
                                        mc.level, mc.player, InteractionHand.MAIN_HAND, stack, hit) {};
                                    BlockState placed2 = invokeGetPlacedState(targetState.getBlock(), ctx2);
                                    if (placed2 == null || !orientationMatches(placed2, targetState)) {
                                        pitchMatters = true;
                                        break;
                                    }
                                }
                                mc.player.setXRot(pitch); // restore to the winning pitch
                                Direction reqYaw  = needsH ? yawDir : null;
                                Float reqPitch    = pitchMatters ? pitch : null;
                                return new PlacementStrategy(hitDir, hitFracY, reqYaw, reqPitch, false);
                            }
                        }
                    }
                }
            }
        } finally {
            mc.player.setYRot(savedYaw);
            mc.player.setXRot(savedPitch);
        }

        // Orientation exists but no combination matched — keep a fixed conservative hit (NOT free)
        // so we don't aim arbitrarily and risk placing the block in the wrong orientation.
        return new PlacementStrategy(Direction.DOWN, 0.5, null, null, false);
    }

    /**
     * The side of {@code state}'s position its support block is on, for blocks whose placed state is decided
     * by which neighbour gets clicked: torches, signs, banners, heads, buttons, levers, ladders, tripwire hooks.
     * Null for everything else. Wall variants face away from their wall, so the support is behind the facing.
     */
    private static Direction supportDirection(BlockState state) {
        Block block = state.getBlock();
        if (state.hasProperty(BlockStateProperties.ATTACH_FACE) && state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
            return switch (state.getValue(BlockStateProperties.ATTACH_FACE)) {
                case FLOOR -> Direction.DOWN;
                case CEILING -> Direction.UP;
                case WALL -> state.getValue(BlockStateProperties.HORIZONTAL_FACING).getOpposite();
            };
        }
        if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING) && (block instanceof WallTorchBlock
            || block instanceof RedstoneWallTorchBlock || block instanceof WallSignBlock
            || block instanceof WallBannerBlock || block instanceof WallSkullBlock
            || block instanceof LadderBlock || block instanceof TripWireHookBlock))
            return state.getValue(BlockStateProperties.HORIZONTAL_FACING).getOpposite();
        if (block instanceof TorchBlock || block instanceof RedstoneTorchBlock || block instanceof StandingSignBlock
            || block instanceof BannerBlock || block instanceof SkullBlock)
            return Direction.DOWN;
        if (block instanceof CeilingHangingSignBlock) return Direction.UP;
        return null;
    }

    /**
     * The yaw that places a ROTATION block (standing sign, banner, head) at the target's rotation. Simulated
     * against the block's own placement code at each of the 16 steps, since the blocks don't agree on whether
     * they face toward or away from the player.
     */
    private Float simulateRotationYaw(BlockState targetState, Direction support) {
        int want = targetState.getValue(BlockStateProperties.ROTATION_16);
        Item item = targetState.getBlock().asItem();
        if (item != Items.AIR) {
            ItemStack stack = new ItemStack(item);
            BlockPos simPos = mc.player.blockPosition();
            BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(simPos).add(Vec3.atLowerCornerOf(support.getUnitVec3i()).scale(0.5)),
                support.getOpposite(), simPos.relative(support), false);
            float savedYaw = mc.player.getYRot();
            try {
                for (int step = 0; step < 16; step++) {
                    float yaw = step * 22.5f - 180f;
                    mc.player.setYRot(yaw);
                    BlockPlaceContext ctx = new BlockPlaceContext(mc.level, mc.player, InteractionHand.MAIN_HAND, stack, hit) {};
                    BlockState placed = invokeGetPlacedState(targetState.getBlock(), ctx);
                    if (placed != null && placed.hasProperty(BlockStateProperties.ROTATION_16) && placed.getValue(BlockStateProperties.ROTATION_16) == want) return yaw;
                }
            } finally {
                mc.player.setYRot(savedYaw);
            }
        }
        // Signs and banners: rotation = fromYaw(yaw + 180).
        return want * 22.5f - 180f;
    }

    /** Compares only the orientation-relevant properties between two states of the same block. */
    private boolean orientationMatches(BlockState placed, BlockState target) {
        if (placed.getBlock() != target.getBlock()) return false;
        for (net.minecraft.world.level.block.state.properties.Property<?> prop : ORIENTATION_PROPS) {
            if (placed.hasProperty(prop) && target.hasProperty(prop) && !placed.getValue(prop).equals(target.getValue(prop)))
                return false;
        }
        return true;
    }

    /** Checks whether the rotation the SERVER sees satisfies the strategy's requirements. */
    private boolean isStrategyFacingCorrect(PlacementStrategy strat) {
        if (mc.player == null) return false;
        // The published rotation, not the camera's: the block lands according to what the server believes
        // we face, and we never turn the camera. yawOr/pitchOr fall back to the real look when nothing is
        // published, which is the manual-rotation case this check exists for.
        float effYaw   = RotationManager.yawOr(mc.player.getYRot());
        float effPitch = RotationManager.pitchOr(mc.player.getXRot());
        if (strat.yawRequired() != null && horizontalFacing(effYaw) != strat.yawRequired()) return false;
        // ROTATION rounds the yaw to the nearest of 16 steps, so anything within half a step lands the same.
        if (strat.exactYaw() != null && Math.abs(net.minecraft.util.Mth.wrapDegrees(effYaw - strat.exactYaw())) >= 11.0f) return false;
        if (strat.pitchRequired() != null) {
            float actual   = effPitch;
            float required = strat.pitchRequired();
            // Match by bucket: up = pitch < -45, level = -45..45, down = pitch > 45
            boolean reqUp    = required < -45f;
            boolean reqDown  = required >  45f;
            boolean isUp     = actual   < -45f;
            boolean isDown   = actual   >  45f;
            if (reqUp   && !isUp)   return false;
            if (reqDown && !isDown) return false;
            if (!reqUp && !reqDown && (isUp || isDown)) return false;
        }
        return true;
    }

    private float getYawForFacing(Direction facing) {
        return switch (facing) {
            case SOUTH -> 0f;
            case WEST  -> 90f;
            case NORTH -> 180f;
            case EAST  -> -90f;
            default    -> mc.player.getYRot();
        };
    }

    /** Inverse of {@link #getYawForFacing} — which cardinal a yaw counts as. */
    private static Direction horizontalFacing(float yaw) {
        float normalized = (yaw % 360f + 360f) % 360f;
        if (normalized >= 315f || normalized < 45f) return Direction.SOUTH;
        if (normalized < 135f) return Direction.WEST;
        if (normalized < 225f) return Direction.NORTH;
        return Direction.EAST;
    }

    /**
     * Publishes the rotation this placement needs — and ONLY what it needs.
     *
     * Two things follow from that. An axis the block does not care about is left unpublished, so the
     * player (or a fly module) keeps steering it: printing plain building blocks, which is most of a
     * schematic, never touches the rotation at all. And what we do publish is one of the six exact axes,
     * never an angled "look at the hit point" aim — the strategy's yaw is already a cardinal and the pitch
     * is snapped to straight up / level / straight down.
     *
     * It goes through {@link RotationManager} rather than meteor's Rotations because Rotations spoofs only
     * the outgoing packet: the client would keep walking and gliding on the camera yaw while the server
     * simulated us in the placement rotation, which is a mismatch Grim sets us back for on every tick we
     * are moving. The manager drives the packet, the physics, the model and the movement input together,
     * so the keys keep meaning the direction the player pressed (see RotationManager#rewriteInput).
     */
    private void publishRotation(PlacementStrategy strat) {
        if (strat.exactYaw() != null)
            RotationManager.setYaw(strat.exactYaw(), RotationManager.INTERACT);
        else if (strat.yawRequired() != null)
            RotationManager.setYaw(getYawForFacing(strat.yawRequired()), RotationManager.INTERACT);
        if (strat.pitchRequired() != null)
            RotationManager.setPitch(RotationManager.snapPitch(strat.pitchRequired()), RotationManager.INTERACT);
    }

    // ---------------------------------------------------------------------------
    // State setting — the interaction half of the simulation
    //
    // Placing a block correctly gets its orientation right, and for most of a schematic that is the whole
    // job. The rest of it carries a state the player has to click the block into: a trapdoor has to be
    // opened, a repeater stepped to the right delay, a comparator put into subtract mode. {@link
    // StateInteraction} works out how many clicks that takes (or that it takes none, because the state
    // needs redstone or particular neighbours instead); this is what spends them.
    // ---------------------------------------------------------------------------

    /**
     * Clicks already-placed blocks into the state the schematic wants.
     *
     * With {@code set-state-delay} at 0 every click a position needs goes out in one tick, and the
     * position is then left alone for {@link #STATE_CONFIRM_TICKS} so the server has room to tell us what
     * the block actually became — our own click is predicted client-side, so without that window we would
     * be reading our own optimism back and clicking a block that the server had in fact refused. With a
     * delay configured we send a single click and wait out the delay instead, re-reading the world each
     * time; the delay is the gap, so there is no separate confirmation window on top of it.
     *
     * Never blocks: it sends what the interaction rate limit allows and returns, so placement carries on
     * in the same tick.
     */
    private void handleStateInteractions() {
        if (!setCorrectStates.get() && !stripLogs.get()) return;
        if (selectionType.get() != SelectionType.Litematica || !LitematicaHelper.isLoaded()) return;
        if (mc.player == null || mc.level == null) return;
        // Sneaking makes the server skip onUse entirely and run the held item instead — we would be
        // placing a block against the face we meant to click. A screen open means our clicks are going
        // somewhere else anyway (restocking has one open while it drains a shulker).
        if (mc.player.isShiftKeyDown() || mc.screen != null) return;

        // A long build would otherwise accumulate one bookkeeping entry per block ever clicked. Positions
        // we have walked away from can never come up again this pass, so drop them; the blacklist is kept,
        // since that is the one thing we do want to remember if we come back round.
        if (currentTick % 200 == 0) {
            stateWaitUntil.entrySet().removeIf(e -> currentTick >= e.getValue());
            stateLastNeeded.keySet().removeIf(this::farFromPlayer);
            stateFailures.keySet().removeIf(this::farFromPlayer);
        }

        if (stateDelayTimer > 0) {
            stateDelayTimer--;
            return;
        }

        BlockPos playerPos = mc.player.blockPosition();
        int range = (int) Math.ceil(stateRange()) + 1;
        BlockPos boxMin = playerPos.offset(-range, -range, -range);
        BlockPos boxMax = playerPos.offset(range, range, range);
        Map<BlockPos, BlockState> mismatched = new LinkedHashMap<>();
        if (setCorrectStates.get()) {
            mismatched.putAll(LitematicaHelper.get().getMismatchedStatesInBox(boxMin, boxMax, ignoredBlocks.get(), 512));
        }
        // A log waiting to be stripped is a different block as far as the schematic goes, so the state query
        // above never reports it — pick those out of the wrong-block positions instead.
        if (stripLogs.get()) {
            for (Map.Entry<BlockPos, BlockState> e : LitematicaHelper.get().getBlocksInBox(boxMin, boxMax, false, ignoredBlocks.get(), 512).entrySet()) {
                if (isStripPending(e.getKey(), e.getValue())) mismatched.put(e.getKey(), e.getValue());
            }
        }
        if (mismatched.isEmpty()) return;

        List<Map.Entry<BlockPos, BlockState>> targets = new ArrayList<>(mismatched.entrySet());
        targets.sort(Comparator.comparingDouble(e ->
            mc.player.distanceToSqr(e.getKey().getX() + 0.5, e.getKey().getY() + 0.5, e.getKey().getZ() + 0.5)));

        boolean batched = setStateDelay.get() == 0;

        for (Map.Entry<BlockPos, BlockState> entry : targets) {
            BlockPos pos = entry.getKey();
            BlockState target = entry.getValue();

            if (stateBlacklist.contains(pos)) continue;
            boolean strip = isStripPending(pos, target);
            if (!strip && ignoreStatesList.get().contains(target.getBlock())) continue;
            if (layerType.get() == LayerType.OnlyBelowFeet && pos.getY() >= Math.floor(mc.player.getY())) continue;
            if (layerType.get() == LayerType.LitematicaLayer && !LitematicaHelper.get().isPositionInRenderLayer(pos)) continue;

            Integer waitUntil = stateWaitUntil.get(pos);
            if (waitUntil != null) {
                if (currentTick < waitUntil) continue;
                stateWaitUntil.remove(pos);
            }

            // Stripping is always exactly one axe click: log -> stripped log, axis kept.
            int needed = strip ? 1 : StateInteraction.interactionsNeeded(mc.level.getBlockState(pos), target);
            if (needed == StateInteraction.IMPOSSIBLE || needed == 0) {
                // Either the block was never ours to click, or the last round already landed it.
                stateLastNeeded.remove(pos);
                stateFailures.remove(pos);
                continue;
            }

            if (!stateHitInRange(pos)) continue;
            if (!canInteract()) break;

            // Checked before the failure bookkeeping: having no axe is not the server refusing the click.
            if (strip && !findAxe().found()) {
                if (!warnedNoAxe) {
                    warning("strip-logs: no axe in your inventory, logs are left unstripped.");
                    warnedNoAxe = true;
                }
                continue;
            }

            // A round that did not bring the remaining click count down is a round the server rejected —
            // out of reach, protected region, a block entity that refused. Give up on the position after a
            // few of those rather than clicking at it forever.
            Integer lastNeeded = stateLastNeeded.get(pos);
            if (lastNeeded != null && needed >= lastNeeded) {
                if (stateFailures.merge(pos, 1, Integer::sum) >= STATE_FAILURE_LIMIT) {
                    stateBlacklist.add(pos);
                    if (debugMode.get()) info("[DBG-STATE] %s @ %s — giving up, %d rounds changed nothing",
                        BuiltInRegistries.BLOCK.getKey(target.getBlock()).getPath(), pos.toShortString(), STATE_FAILURE_LIMIT);
                    continue;
                }
            } else {
                stateFailures.remove(pos);
            }
            stateLastNeeded.put(pos, needed);

            BlockHitResult hit = buildInteractionHit(pos);
            Runnable click = strip
                ? () -> withAxe(() -> BlockUtils.interact(hit, InteractionHand.MAIN_HAND, true))
                : () -> BlockUtils.interact(hit, InteractionHand.MAIN_HAND, true);
            int sent = 0;

            if (batched) {
                while (sent < needed && canInteract()) {
                    click.run();
                    sent++;
                }
                stateWaitUntil.put(pos, currentTick + STATE_CONFIRM_TICKS);
            } else {
                click.run();
                sent = 1;
                stateDelayTimer = setStateDelay.get();
                stateWaitUntil.put(pos, currentTick + setStateDelay.get());
            }

            if (debugMode.get()) info("[DBG-STATE] %s @ %s — sent %d/%d interactions",
                BuiltInRegistries.BLOCK.getKey(target.getBlock()).getPath(), pos.toShortString(), sent, needed);

            // Batched mode keeps walking the list to fill the tick's remaining interaction budget; with a
            // delay configured the point is one click at a time, so we stop here.
            if (!batched || sent < needed) break;
        }
    }

    // ---------------------------------------------------------------------------
    // strip-logs — place the plain log/wood for a stripped schematic block, then strip it with an axe
    // ---------------------------------------------------------------------------

    /** The block an axe strips into {@code stripped}, or null if {@code stripped} is not a stripped block. */
    private static Block unstrippedOf(Block stripped) {
        if (unstrippedBlocks == null) {
            Map<Block, Block> inverse = new HashMap<>();
            AxeItemAccessor.getStrippedBlocks().forEach((log, strippedLog) -> inverse.put(strippedLog, log));
            unstrippedBlocks = inverse;
        }
        return unstrippedBlocks.get(stripped);
    }

    private boolean stripLogsActive() {
        return stripLogs.get() && selectionType.get() == SelectionType.Litematica;
    }

    /** The unstripped variant to place for {@code block} under strip-logs, or null when it does not apply. */
    private Block stripSource(Block block) {
        return stripLogsActive() ? unstrippedOf(block) : null;
    }

    /**
     * What to actually place for a schematic state. Stripped logs we have on us are placed as they are;
     * only when we have none does strip-logs fall back to the plain log, carrying the axis over (stripping
     * keeps it, so the log has to go down facing the way the stripped one should end up).
     */
    private BlockState placementStateFor(BlockState target) {
        Block source = stripSource(target.getBlock());
        if (source == null || countNormalItems(target.getBlock().asItem()) > 0) return target;
        BlockState state = source.defaultBlockState();
        if (target.hasProperty(BlockStateProperties.AXIS) && state.hasProperty(BlockStateProperties.AXIS))
            state = state.setValue(BlockStateProperties.AXIS, target.getValue(BlockStateProperties.AXIS));
        return state;
    }

    // ---------------------------------------------------------------------------
    // Signs — write the schematic's text without the editor screen ever opening
    // ---------------------------------------------------------------------------

    /**
     * Placing a sign makes us its editor server-side, and the server applies our packets in order, so the text
     * can follow the placement straight away instead of waiting for the editor packet. Rotate is the exception:
     * its placement goes out later in the tick, so that path sends the text when the editor packet arrives.
     */
    private void onSignPlaced(BlockPos pos, MusheorSystem.PlacementType type) {
        if (!noSignEditor.get()) return;
        PlacedSign sign = new PlacedSign(currentTick);
        placedSigns.put(pos.immutable(), sign);
        if (type != MusheorSystem.PlacementType.Rotate) sign.textSent = sendSignText(pos, true);
    }

    /** Sends the schematic's lines for the sign at {@code pos}. False when there was no schematic text to send. */
    private boolean sendSignText(BlockPos pos, boolean front) {
        if (mc.getConnection() == null || !LitematicaHelper.isLoaded()) return false;
        String[] lines = LitematicaHelper.get().getSignText(pos);
        if (lines == null) return false;
        mc.getConnection().send(new ServerboundSignUpdatePacket(pos, front, lines[0], lines[1], lines[2], lines[3]));
        return true;
    }

    /** Runs on the netty thread; the text itself goes out from the main thread. */
    @EventHandler
    private void onPacketReceive(PacketEvent.Receive event) {
        if (!(event.packet instanceof ClientboundOpenSignEditorPacket packet)) return;
        PlacedSign sign = placedSigns.remove(packet.getPos());
        if (sign == null) return;

        event.cancel();
        if (!sign.textSent) mc.execute(() -> sendSignText(packet.getPos(), packet.isFrontText()));
    }

    // ---------------------------------------------------------------------------
    // Double slabs — no single placement produces one, so it goes down as a half and then a merge click
    // ---------------------------------------------------------------------------

    private static boolean isDoubleSlab(BlockState state) {
        return state.hasProperty(BlockStateProperties.SLAB_TYPE) && state.getValue(BlockStateProperties.SLAB_TYPE) == SlabType.DOUBLE;
    }

    /**
     * The half to put down first. The merge click goes on that half's open face (the top of a bottom slab, the
     * underside of a top slab), so pick the one whose open face points at our eyes. The server's face checks
     * would refuse a click on a face we are on the wrong side of.
     */
    private BlockState firstSlabHalf(BlockPos pos, BlockState doubleSlab) {
        SlabType half = mc.player.getEyeY() >= pos.getY() + 0.5 ? SlabType.BOTTOM : SlabType.TOP;
        return doubleSlab.setValue(BlockStateProperties.SLAB_TYPE, half).setValue(BlockStateProperties.WATERLOGGED, false);
    }

    /**
     * The click that merges a second slab into the half at {@code pos}. SlabBlock#canReplace only accepts it
     * on the half's open face, with the hit's block being the slab itself, so the placement lands in place
     * instead of next to it. In the face, the point is slid toward the eye for reach.
     */
    private BlockHitResult slabCompletionHit(BlockPos pos, SlabType existing) {
        Vec3 eye = mc.player.getEyePosition();
        double x = Math.max(pos.getX(), Math.min(eye.x, pos.getX() + 1.0));
        double z = Math.max(pos.getZ(), Math.min(eye.z, pos.getZ() + 1.0));
        Direction side = existing == SlabType.TOP ? Direction.DOWN : Direction.UP;
        return new BlockHitResult(new Vec3(x, pos.getY() + 0.5, z), side, pos, false);
    }

    /** A half slab is at {@code pos} and the full block would not end up inside an entity (us included). */
    private boolean canCompleteSlab(BlockPos pos) {
        BlockState current = mc.level.getBlockState(pos);
        if (!current.hasProperty(BlockStateProperties.SLAB_TYPE) || current.getValue(BlockStateProperties.SLAB_TYPE) == SlabType.DOUBLE) return false;
        return mc.level.isUnobstructed(current.setValue(BlockStateProperties.SLAB_TYPE, SlabType.DOUBLE), pos, CollisionContext.empty());
    }

    private boolean slabHitInRange(BlockPos pos) {
        BlockState current = mc.level.getBlockState(pos);
        if (!current.hasProperty(BlockStateProperties.SLAB_TYPE)) return false;
        double range = Manager.placementRange.get();
        return mc.player.getEyePosition().distanceToSqr(slabCompletionHit(pos, current.getValue(BlockStateProperties.SLAB_TYPE)).getLocation()) <= range * range;
    }

    /** Queues the merge click for every half slab in the box whose schematic wants a double slab there. */
    private void collectSlabCompletions(BlockPos boxMin, BlockPos boxMax) {
        HighwayState state = HighwayState.get();
        for (Map.Entry<BlockPos, BlockState> entry : LitematicaHelper.get().getMismatchedStatesInBox(boxMin, boxMax, ignoredBlocks.get(), 256).entrySet()) {
            BlockPos pos = entry.getKey();
            BlockState target = entry.getValue();
            if (!isDoubleSlab(target) || !canCompleteSlab(pos)) continue;
            // The same slab block, so the same item; a different slab type is the nuker's problem.
            if (mc.level.getBlockState(pos).getBlock() != target.getBlock()) continue;
            if (countNormalItems(target.getBlock().asItem()) <= 0) continue;
            if (layerType.get() == LayerType.OnlyBelowFeet && pos.getY() >= Math.floor(mc.player.getY())) continue;
            if (layerType.get() == LayerType.LitematicaLayer && !LitematicaHelper.get().isPositionInRenderLayer(pos)) continue;
            if (state.getRecentPlacementAttempts().containsKey(pos)) continue;
            if (!slabHitInRange(pos)) continue;
            posAndBlocks.add(Pair.of(pos, target));
            slabCompletions.add(pos);
        }
    }

    /** True when we hold something we can put down for this schematic block, the strip-logs log included. */
    private boolean hasItemFor(Block block) {
        if (countNormalItems(block.asItem()) > 0) return true;
        Block source = stripSource(block);
        return source != null && countNormalItems(source.asItem()) > 0;
    }

    /** The item restocking fetches for a schematic block — the plain log for a stripped one under strip-logs. */
    private Item restockItemFor(Block block) {
        Block source = stripSource(block);
        return source != null ? source.asItem() : block.asItem();
    }

    /** How many of {@code item} the remaining schematic still needs, across every block it is fetched for. */
    private int restockAmount(Item item) {
        if (selectionType.get() != SelectionType.Litematica) return getBlockTypeCount(Block.byItem(item));
        int amount = 0;
        for (Map.Entry<Block, Integer> entry : remainingCounts.entrySet()) {
            if (restockItemFor(entry.getKey()) == item) amount += entry.getValue();
        }
        return amount;
    }

    /** The world holds the plain log, on the right axis, where the schematic wants its stripped variant. */
    private boolean isStripPending(BlockPos pos, BlockState target) {
        Block source = stripSource(target.getBlock());
        if (source == null) return false;
        BlockState current = mc.level.getBlockState(pos);
        if (current.getBlock() != source) return false;
        return !target.hasProperty(BlockStateProperties.AXIS) || !current.hasProperty(BlockStateProperties.AXIS)
            || current.getValue(BlockStateProperties.AXIS) == target.getValue(BlockStateProperties.AXIS);
    }

    private FindItemResult findAxe() {
        return InvUtils.find(stack -> stack.getItem() instanceof AxeItem);
    }

    /**
     * Runs {@code action} with an axe in the main hand and puts the previous slot back straight after, so
     * the placement batch later in the tick finds the hand where it left it.
     */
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

    /** Well outside anything the state pass could reach, so its bookkeeping is safe to forget. */
    private boolean farFromPlayer(BlockPos pos) {
        return mc.player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > 32 * 32;
    }

    /** Clicks are bound by the server's block interaction range, which the placement range cannot exceed. */
    private double stateRange() {
        return Math.min(Manager.placementRange.get(), mc.player.blockInteractionRange());
    }

    /** True when the point we would click to fix {@code pos} is inside interaction range. */
    private boolean stateHitInRange(BlockPos pos) {
        double range = stateRange();
        return mc.player.getEyePosition().distanceToSqr(buildInteractionHit(pos).getLocation()) <= range * range;
    }

    /**
     * Aims a click at the point of the block's own outline nearest the eye.
     *
     * Unlike a placement hit this carries no meaning for the resulting state — every block we click cycles
     * the same property whichever face is hit — so the only thing the geometry has to do is survive the
     * server's reach check, and the nearest point of the real shape is what maximizes that. The outline
     * rather than the unit cube matters here because the blocks with clickable states are mostly the thin
     * ones: a trapdoor is three pixels deep, and aiming at the cube's face would be aiming at air.
     */
    private BlockHitResult buildInteractionHit(BlockPos pos) {
        Vec3 eye = mc.player.getEyePosition();
        BlockState state = mc.level.getBlockState(pos);

        double minX = pos.getX(), minY = pos.getY(), minZ = pos.getZ();
        double maxX = pos.getX() + 1.0, maxY = pos.getY() + 1.0, maxZ = pos.getZ() + 1.0;

        net.minecraft.world.phys.shapes.VoxelShape shape = state.getShape(mc.level, pos);
        if (!shape.isEmpty()) {
            net.minecraft.world.phys.AABB box = shape.bounds();
            minX = pos.getX() + box.minX; maxX = pos.getX() + box.maxX;
            minY = pos.getY() + box.minY; maxY = pos.getY() + box.maxY;
            minZ = pos.getZ() + box.minZ; maxZ = pos.getZ() + box.maxZ;
        }

        Vec3 hit = new Vec3(
            Math.max(minX, Math.min(eye.x, maxX)),
            Math.max(minY, Math.min(eye.y, maxY)),
            Math.max(minZ, Math.min(eye.z, maxZ)));
        return new BlockHitResult(hit, KekNuker.closestFace(eye, pos), pos, false);
    }

    // ---------------------------------------------------------------------------
    // AABB placement range — mirror of KekNuker's break-range trick, adapted for placing.
    //
    // Instead of gating on the distance to the block *center*, we gate on the distance to the
    // actual point we aim the placement at. For a block whose orientation does not depend on the
    // click (plain building blocks, or when ignore-rotations is on) that point is the corner/face
    // of the block's AABB nearest the eye, which lets the player place blocks a good chunk further
    // out than a center check would allow. For orientation-sensitive blocks the strategy's hit
    // direction and y-fraction are load-bearing, so those are preserved and only the free in-face
    // axes are slid toward the eye.
    // ---------------------------------------------------------------------------

    /** We are free to aim anywhere on the block when its placed state can't depend on the click. */
    private boolean isFreeHit(PlacementStrategy strat) {
        return !rotatePlace() && strat.orientationFree();
    }

    /**
     * Builds the placement {@link BlockHitResult} for {@code pos}, aimed to maximize reach.
     * The block always lands at {@code pos} because {@code pos} is replaceable (air), so for a
     * free hit the {@code side} is purely cosmetic, and we point it at the eye.
     */
    private BlockHitResult buildPlacementHit(BlockPos pos, PlacementStrategy strat, boolean freeHit) {
        Vec3 eye = mc.player.getEyePosition();

        if (strat.support() != null) {
            // Click the support's face that borders the target, so the server attaches the block to exactly that
            // neighbour. Clicking the target's own (air) position instead lets the server choose the support from
            // our look direction, which is how torches and buttons ended up on the wrong face or a corner.
            Direction support = strat.support();
            BlockPos supportPos = pos.relative(support);
            double hx = Math.max(pos.getX() + 0.05, Math.min(eye.x, pos.getX() + 0.95));
            double hy = Math.max(pos.getY() + 0.05, Math.min(eye.y, pos.getY() + 0.95));
            double hz = Math.max(pos.getZ() + 0.05, Math.min(eye.z, pos.getZ() + 0.95));
            switch (support) {
                case DOWN  -> hy = pos.getY();
                case UP    -> hy = pos.getY() + 1.0;
                case NORTH -> hz = pos.getZ();
                case SOUTH -> hz = pos.getZ() + 1.0;
                case WEST  -> hx = pos.getX();
                case EAST  -> hx = pos.getX() + 1.0;
            }
            return new BlockHitResult(new Vec3(hx, hy, hz), support.getOpposite(), supportPos, false);
        }

        if (freeHit) {
            // Nearest point on the unit-block AABB to the eye — same clamp KekNuker uses for breaking.
            double hx = Math.max(pos.getX(), Math.min(eye.x, pos.getX() + 1.0));
            double hy = Math.max(pos.getY(), Math.min(eye.y, pos.getY() + 1.0));
            double hz = Math.max(pos.getZ(), Math.min(eye.z, pos.getZ() + 1.0));
            return new BlockHitResult(new Vec3(hx, hy, hz), KekNuker.closestFace(eye, pos), pos, false);
        }

        // Orientation-sensitive: keep the strategy's face + y-fraction exactly (they determine the
        // placed state), but slide the two in-face horizontal axes toward the eye — horizontal hit
        // position never affects vanilla block orientation, so this reclaims reach for free.
        Direction dir = strat.hitDir();
        double hx = pos.getX() + 0.5 + dir.getStepX() * 0.5;
        double hy = pos.getY() + strat.hitFracY();
        double hz = pos.getZ() + 0.5 + dir.getStepZ() * 0.5;
        if (dir.getAxis() != Direction.Axis.X)
            hx = Math.max(pos.getX() + 0.05, Math.min(eye.x, pos.getX() + 0.95));
        if (dir.getAxis() != Direction.Axis.Z)
            hz = Math.max(pos.getZ() + 0.05, Math.min(eye.z, pos.getZ() + 0.95));
        return new BlockHitResult(new Vec3(hx, hy, hz), dir, pos, false);
    }

    /** True when the point we would actually aim at to place {@code pos} is within placement range. */
    private boolean hitWithinRange(BlockPos pos, PlacementStrategy strat) {
        Vec3 eye = mc.player.getEyePosition();
        Vec3 hit = buildPlacementHit(pos, strat, isFreeHit(strat)).getLocation();
        double range = Manager.placementRange.get();
        return eye.distanceToSqr(hit) <= range * range;
    }

    private boolean canPlaceSafely(BlockPos pos, BlockState targetState) {
        // An attached block needs its support in place first; it is clicked, so it can't be air or replaceable.
        Direction support = supportDirection(targetState);
        if (support != null && mc.level.getBlockState(pos.relative(support)).canBeReplaced()) return false;
        if (targetState.getBlock() instanceof LanternBlock) {
            boolean hanging = targetState.getValue(BlockStateProperties.HANGING);
            BlockPos attach = hanging ? pos.above() : pos.below();
            return !mc.level.getBlockState(attach).isAir();
        }
        if (targetState.getBlock() instanceof RedStoneWireBlock)
            return !mc.level.getBlockState(pos.below()).isAir();
        if (gravityCheck.get() && targetState.getBlock() instanceof FallingBlock)
            return !mc.level.getBlockState(pos.below()).isAir();
        return true;
    }

    private ChunkPos getChunkInRing(ChunkPos center, int radius, int index) {
        if (radius == 0) return center;
        int cx = center.x, cz = center.z;
        if (index < 2 * radius + 1)
            return new ChunkPos(cx - radius + index, cz - radius);
        index -= 2 * radius + 1;
        if (index < 2 * radius)
            return new ChunkPos(cx + radius, cz - radius + 1 + index);
        index -= 2 * radius;
        if (index < 2 * radius)
            return new ChunkPos(cx + radius - 1 - index, cz + radius);
        index -= 2 * radius;
        return new ChunkPos(cx - radius, cz + radius - 1 - index);
    }

    private BlockPos scanChunkForCandidate(ChunkPos chunk) {
        if (mc.level == null || mc.player == null) return null;
        if (!mc.level.hasChunk(chunk.x, chunk.z)) return null;

        int minX = chunk.getMinBlockX(), minZ = chunk.getMinBlockZ();
        int maxX = chunk.getMaxBlockX(),   maxZ = chunk.getMaxBlockZ();
        int minY = mc.level.getMinY();
        int maxY = mc.level.getMinY() + mc.level.getHeight() - 1;

        Map<BlockPos, BlockState> candidates = LitematicaHelper.get().getBlocksInBox(
            new BlockPos(minX, minY, minZ),
            new BlockPos(maxX, maxY, maxZ),
            onlyAir.get(), ignoredBlocks.get(), 512
        );
        if (candidates.isEmpty()) return null;

        BlockPos playerFeet = mc.player.blockPosition();
        BlockPos closest = null;
        double closestDist = Double.MAX_VALUE;

        for (Map.Entry<BlockPos, BlockState> entry : candidates.entrySet()) {
            BlockPos pos = entry.getKey();
            BlockState targetState = entry.getValue();
            if (!hasItemFor(targetState.getBlock())) continue;
            if (holdObservers && targetState.getBlock() == Blocks.OBSERVER) continue; // don't walk to one we won't place
            if (isStripPending(pos, targetState)) continue;
            if (layerType.get() == LayerType.OnlyBelowFeet && pos.getY() >= Math.floor(mc.player.getY())) continue;
            if (layerType.get() == LayerType.LitematicaLayer && !LitematicaHelper.get().isPositionInRenderLayer(pos)) continue;
            if (pos.equals(playerFeet) || pos.equals(playerFeet.above())) continue;
            double dist = mc.player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
            if (dist < closestDist) { closestDist = dist; closest = pos; }
        }
        return closest;
    }

    private BlockPos findClosestBlockFromMap(Long2ObjectMap<Map<BlockPos, BlockState>> chunkPositions) {
        if (mc.player == null || mc.level == null) return null;

        double px = mc.player.getX();
        double py = mc.player.getY();
        double pz = mc.player.getZ();

        // Collect chunks sorted by distance to player (closest first)
        List<Map.Entry<Long, Map<BlockPos, BlockState>>> chunks = new ArrayList<>();
        for (var entry : chunkPositions.long2ObjectEntrySet()) {
            chunks.add(Map.entry(entry.getLongKey(), entry.getValue()));
        }

        chunks.sort(Comparator.comparingDouble(e -> {
            int cx = ChunkPos.getX(e.getKey());
            int cz = ChunkPos.getZ(e.getKey());
            double centerX = (cx << 4) + 8.0;
            double centerZ = (cz << 4) + 8.0;
            return (centerX - px) * (centerX - px) + (centerZ - pz) * (centerZ - pz);
        }));

        // For each chunk (closest first), find the closest valid block within it
        for (var chunk : chunks) {
            Map<BlockPos, BlockState> posMap = chunk.getValue();
            if (posMap == null || posMap.isEmpty()) continue;

            BlockPos bestPos = null;
            double bestDist = Double.MAX_VALUE;

            for (Map.Entry<BlockPos, BlockState> entry : posMap.entrySet()) {
                BlockPos pos = entry.getKey();
                BlockState targetState = entry.getValue();

                if (mc.level.getBlockState(pos).getBlock() == targetState.getBlock()) continue;
                if (!(mc.level.getBlockState(pos).getBlock() instanceof AirBlock)) continue;
                if (!BlockUtils.canPlaceBlock(pos, true, targetState.getBlock())) continue;
                if (countNormalItems(targetState.getBlock().asItem()) <= 0) continue;

                double dx = pos.getX() + 0.5 - px;
                double dy = pos.getY() + 0.5 - py;
                double dz = pos.getZ() + 0.5 - pz;
                double distSq = dx * dx + dy * dy + dz * dz;

                if (distSq < bestDist) {
                    bestDist = distSq;
                    bestPos = pos;
                }
            }

            // Return first valid block from the closest chunk that has one
            if (bestPos != null) return bestPos;
        }

        return null;
    }


    private enum SelectionType {
        Baritone,
        Litematica
    }

    public enum LayerType {
        All,
        OnlyBelowFeet,
        LitematicaLayer
    }

    private enum RestockType {
        Disabled,
        RestockConfig,
        Refill
    }

    private enum RotationType {
        Ignored,
        Forced
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (mc.player == null || mc.level == null) return;
        if (!Manager.placeRender.get() || !render.get()) return;
        if (renderBlockList.isEmpty()) return;

        // Convert BlockState list to Block list for rendering
        List<Pair<BlockPos, Block>> renderBlocks = new ArrayList<>();
        for (Pair<BlockPos, BlockState> pair : renderBlockList) {
            if (renderPlaceable.get() && !BlockUtils.canPlace(pair.first())) continue;
            renderBlocks.add(Pair.of(pair.first(), pair.second().getBlock()));
        }
        renderGroupedBlocks(event, renderBlocks);
    }
}
