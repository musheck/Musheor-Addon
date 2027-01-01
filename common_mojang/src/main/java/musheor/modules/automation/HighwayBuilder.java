// SPDX-License-Identifier: GPL-3.0-or-later

/*
 * This file is part of the Musheor Addon (https://github.com/musheck/musheor-addon).
 * Copyright (c) musheck.
 *
 * Edited and maintained by musheck.
 */

package musheor.modules.automation;

import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.widgets.WWidget;
import meteordevelopment.meteorclient.gui.widgets.containers.WVerticalList;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.combat.KillAura;
import meteordevelopment.meteorclient.systems.modules.movement.AutoWalk;
import meteordevelopment.meteorclient.systems.modules.player.AutoEat;
import meteordevelopment.meteorclient.systems.modules.player.AutoGap;
import meteordevelopment.meteorclient.systems.modules.render.FreeLook;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.orbit.EventHandler;
import musheor.compat.VersionHelper;
import musheor.musheor;
import musheor.utils.BlockPositions;
import musheor.utils.WorldUtils.Direction8;
import musheor.utils.hud.screen.EchestConfigScreen;
import musheor.utils.internal.EchestSlotConfig;
import musheor.utils.internal.HighwayDetector;
import musheor.utils.internal.HighwayState;
import musheor.utils.internal.PathingHelper;
import musheor.utils.system.MusheorSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.state.BlockState;
import java.util.*;

import static musheor.utils.Handlers.*;
import static musheor.utils.manager.InventoryManager.*;
import static musheor.utils.PlayerUtils.*;
import static musheor.utils.RenderUtils.renderGroupedPositions;
import static musheor.utils.WorldUtils.*;
import static musheor.utils.system.MusheorSystem.Manager;
import static net.minecraft.core.component.DataComponents.FOOD;

public class HighwayBuilder extends Module {
    private final Minecraft mc = Minecraft.getInstance();
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgPlacement = settings.createGroup("Placement");
    private final SettingGroup sgRestocking = settings.createGroup("Restocking");
    private final SettingGroup sgAutoEat = settings.createGroup("Auto Eat");
    private final SettingGroup sgNuker = settings.createGroup("Nuker");
    private final SettingGroup sgKillAura = settings.createGroup("Kill Aura");
    private final SettingGroup sgSafety = settings.createGroup("Safety");
    private final SettingGroup sgInventory = settings.createGroup("Inventory");
    private final SettingGroup sgMisc = settings.createGroup("Miscellaneous");

    private final Setting<BuildMode> buildMode = sgGeneral.add(new EnumSetting.Builder<BuildMode>()
        .name("build-mode")
        .description("Pave mode places blocks - Dig mode digs tunnels.")
        .defaultValue(BuildMode.Pave)
        .build());
    public final Setting<Mode> mode = sgGeneral.add(new EnumSetting.Builder<Mode>()
        .name("mode")
        .description("Which mode to run the highwaybuilder in; Auto = fully automatic alignment, width, etc... - Semi = Chosen highway type and other parameters - Manual = full manual control")
        .defaultValue(Mode.Auto)
        .build());
    private final Setting<HighwayType> highwayType = sgGeneral.add(new EnumSetting.Builder<HighwayType>()
        .name("highway-type")
        .description("Cardinal or diagonal highway type.")
        .defaultValue(HighwayType.Cardinal)
        .visible(() -> mode.get() != Mode.Auto)
        .build());
    private final Setting<Integer> pavementWidth = sgGeneral.add(new IntSetting.Builder()
        .name("pavement-width")
        .description("Width of the pavement below the player's feet.")
        .defaultValue(4)
        .sliderRange(3, 9)
        .visible(() -> mode.get() != Mode.Auto)
        .build());
    private final Setting<Boolean> autoBounce = sgGeneral.add(new BoolSetting.Builder()
        .name("auto-bounce")
        .description("Automatically start bouncing when no blockages or missing blocks can be found ahead")
        .defaultValue(true)
        .visible(() -> mode.get() != Mode.Manual)
        .build());
    private final Setting<Integer> bounceDistanceCheck = sgGeneral.add(new IntSetting.Builder()
        .name("bounce-distance-check")
        .description("How many blocks to scan ahead and check before allowing the paver to start bouncing")
        .defaultValue(24)
        .sliderRange(1, 64)
        .visible(() -> mode.get() != Mode.Manual && autoBounce.get())
        .build());
    private final Setting<Block> pavementBlock = sgPlacement.add(new BlockSetting.Builder()
        .name("pavement-block")
        .description("Block that is used to build highway pavement with.")
        .defaultValue(Blocks.OBSIDIAN)
        .visible(() -> buildMode.get() == BuildMode.Pave)
        .build());
    private final Setting<ScaffoldMode> scaffoldMode = sgPlacement.add(new EnumSetting.Builder<ScaffoldMode>()
        .name("scaffold-mode")
        .description("What type of scaffolding to use when going over caves and open area's.")
        .defaultValue(ScaffoldMode.Simple)
        .visible(() -> buildMode.get() == BuildMode.Tunnel)
        .build());
    private final Setting<Block> scaffoldBlock = sgPlacement.add(new BlockSetting.Builder()
        .name("scaffold-block")
        .description("Block that is used to fix the flooring with.")
        .defaultValue(Blocks.NETHERRACK)
        .visible(() -> buildMode.get() == BuildMode.Tunnel && scaffoldMode.get() != ScaffoldMode.Disabled)
        .build());
    private final Setting<Boolean> scaffoldLeftRail = sgPlacement.add(new BoolSetting.Builder()
        .name("scaffold-left-rail")
        .description("Places the railing on the left side of the player.")
        .defaultValue(true)
        .visible(() -> buildMode.get() == BuildMode.Tunnel)
        .build());
    private final Setting<Boolean> scaffoldRightRail = sgPlacement.add(new BoolSetting.Builder()
        .name("scaffold-right-rail")
        .description("Places the railing on the right side of the player.")
        .defaultValue(true)
        .visible(() -> buildMode.get() == BuildMode.Tunnel)
        .build());
    private final Setting<Boolean> placeRails = sgPlacement.add(new BoolSetting.Builder()
        .name("place-rails")
        .description("Places railings on both sides of the highway 1 block above the pavement.")
        .defaultValue(true)
        .visible(() -> buildMode.get() == BuildMode.Pave && mode.get() != Mode.Auto)
        .build());
    private final Setting<Boolean> placeLeftRails = sgPlacement.add(new BoolSetting.Builder()
        .name("place-left-rail")
        .description("Places railings on the left side sides of the highway 1 block above the pavement.")
        .defaultValue(true)
        .visible(() -> buildMode.get() == BuildMode.Pave && placeRails.get() && mode.get() != Mode.Auto)
        .build());
    private final Setting<Boolean> placeRightRails = sgPlacement.add(new BoolSetting.Builder()
        .name("place-right-rail")
        .description("Places railings on the right sides of the highway 1 block above the pavement.")
        .defaultValue(true)
        .visible(() -> buildMode.get() == BuildMode.Pave && placeRails.get() && mode.get() != Mode.Auto)
        .build());
    private final Setting<Boolean> replaceCryingObsidian = sgPlacement.add(new BoolSetting.Builder()
        .name("replace-crying-obsidian")
        .description("Mines and replaces crying obsidian if part of the pavement positions.")
        .defaultValue(false)
        .visible(() -> buildMode.get() == BuildMode.Pave)
        .build());
    private final Setting<Boolean> fillCeiling = sgPlacement.add(new BoolSetting.Builder()
        .name("fill-ceiling")
        .description("Fills the ceiling at Y level 123 with blocks.")
        .defaultValue(false)
        .visible(() -> buildMode.get() == BuildMode.Pave)
        .build());
    private final Setting<Boolean> allowEchestFarming = sgRestocking.add(new BoolSetting.Builder()
        .name("echest-farming")
        .description("Allow the player to farm obsidian by mining enderchests.")
        .defaultValue(true)
        .visible(() -> buildMode.get() == BuildMode.Pave && pavementBlock.get() == Blocks.OBSIDIAN)
        .build());
    private final Setting<Boolean> allowItemRestocking = sgRestocking.add(new BoolSetting.Builder()
        .name("enable-item-restocking")
        .description("Allow the restocking process to grab items from shulkers.")
        .defaultValue(false)
        .build());
    private final Setting<Boolean> storeBrokenPickaxes = sgRestocking.add(new BoolSetting.Builder()
        .name("swap-broken-pickaxes")
        .description("Swaps broken pickaxes with new ones when restocking these, allowing you to repair them later.")
        .defaultValue(true)
        .visible(allowItemRestocking::get)
        .build());
    private final Setting<Boolean> allowShulkerRestocking = sgRestocking.add(new BoolSetting.Builder()
        .name("shulker-restocking")
        .description("Allow the restocking process to grab shulkers from the player's enderchest.")
        .defaultValue(false)
        .build());
    private final Setting<Boolean> allowMaterialShulkerRestocking = sgRestocking.add(new BoolSetting.Builder()
        .name("material-shulker-restocking")
        .description("Allow the restocking process to grab shulkers with pavement material from the player's enderchest.")
        .defaultValue(false)
        .visible(allowShulkerRestocking::get)
        .build());
    private final Setting<Boolean> allowToolShulkerRestocking = sgRestocking.add(new BoolSetting.Builder()
        .name("tool-shulker-restocking")
        .description("Allow the restocking process to grab tool shulkers from the player's enderchest.")
        .defaultValue(false)
        .visible(allowShulkerRestocking::get)
        .build());
    private final Setting<Boolean> toggleAutoEat = sgAutoEat.add(new BoolSetting.Builder()
        .name("toggle-auto-eat")
        .description("Pauses the current task and automatically eats.")
        .defaultValue(true)
        .build());
    private final Setting<Boolean> toggleAutoGap = sgAutoEat.add(new BoolSetting.Builder()
        .name("toggle-auto-gap")
        .description("Allow the player to eat golden apples when required")
        .defaultValue(true)
        .build());
    public final Setting<Boolean> toggleKekNuker = sgNuker.add(new BoolSetting.Builder()
        .name("toggle-kek-nuker")
        .description("Allows the paver to use the nuker module.")
        .defaultValue(true)
        .build());
    private final Setting<Boolean> mineAboveRails = sgNuker.add(new BoolSetting.Builder()
        .name("mine-above-rails")
        .description("Cleans and removes blocks above rails")
        .defaultValue(false)
        .build());
    private final Setting<Boolean> toggleKillAura = sgKillAura.add(new BoolSetting.Builder()
        .name("toggle-kill-aura")
        .description("Automatically attack nearby hostile entities.")
        .defaultValue(false)
        .build());
    private final Setting<Boolean> disconnectOnLowMats = sgSafety.add(new BoolSetting.Builder()
        .name("disconnect-if-no-materials")
        .description("Automatically disconnect when materials are low (less than 8 Obsidian/E-Chests).")
        .defaultValue(false)
        .build());
    private final Setting<Boolean> toggleSourceFiller = sgSafety.add(new BoolSetting.Builder()
        .name("toggle-source-filler")
        .description("Automatically remove lava sources when you can reach them.")
        .defaultValue(true)
        .build());
    private final Setting<Boolean> removeAnnoyingLava = sgSafety.add(new BoolSetting.Builder()
        .name("advanced-source-filler")
        .description("Uses baritone to path to lava sources ahead of the player. Not recommended.")
        .defaultValue(false)
        .visible(null)
        .build());
    private final Setting<Boolean> autoReplenish = sgInventory.add(new BoolSetting.Builder()
        .name("toggle-auto-replenish")
        .description("Automatically move items from inventory to hotbar when slots are empty.")
        .defaultValue(true)
        .build());
    private final Setting<Boolean> inventoryCleaner = sgInventory.add(new BoolSetting.Builder()
        .name("toggle-inventory-cleaner")
        .description("Allow the paver to dispose of unwanted items.")
        .defaultValue(false)
        .build());
    private final Setting<Boolean> enableFreeLook = sgMisc.add(new BoolSetting.Builder()
        .name("enable-freelook")
        .description("Freelook when using the paver.")
        .defaultValue(false)
        .build());

    public static HighwayBuilder HWB;
    private boolean pendingInitialization = false;

    // Failsafe: how many restock cycles we'll attempt before concluding restocking can't resolve
    // the shortage, then disabling (and optionally disconnecting).
    private static final int MAX_RESTOCK_ATTEMPTS = 6;
    private int restockAttempts = 0;

    public HighwayBuilder() {
        super(musheor.AUTOMATION, "HighwayBuilder",
            "Automated highway builder for 2b2t.");
        HWB = this;
    }

    @Override
    public WWidget getWidget(GuiTheme theme) {
        WVerticalList list = theme.verticalList();
        list.add(theme.button("Configure E-Chest slots")).widget().action =
            () -> mc.gui.setScreen(new EchestConfigScreen(mc.gui.screen()));
        return list;
    }

    // Persist the E-Chest restock slot config alongside the module's settings, as NBT.
    private static final String ECHEST_SLOT_TAG = "echestSlotBlacklist";

    @Override
    public CompoundTag toTag() {
        CompoundTag tag = super.toTag();
        tag.putInt(ECHEST_SLOT_TAG, EchestSlotConfig.toBitmask());
        return tag;
    }

    @Override
    public Module fromTag(CompoundTag tag) {
        Module module = super.fromTag(tag);
        EchestSlotConfig.loadFromBitmask(VersionHelper.get().getInt(tag, ECHEST_SLOT_TAG, 0));
        return module;
    }

    @Override
    public void onActivate() {
        // Defer real initialization to onTick so we don't run material checks
        // before the server has sent us our actual gamemode (e.g. while in queue).
        pendingInitialization = true;
        restockAttempts = 0;
        HighwayState.get().setTickCounter(0);
    }

    private void initializeFromTick() {
        HighwayState state = HighwayState.get();
        state.reset();

        boolean noPavementBlockPresent = pavementBlock.get() == Blocks.OBSIDIAN && countNormalItems(getPavementBlock().asItem()) < 1;
        boolean noPickaxePresent = countUsablePickaxes(false) < 1;
        if (buildMode.get() == BuildMode.Pave) {
            if (noPavementBlockPresent || noPickaxePresent) {
                if (noPavementBlockPresent) error("No pavement material found in inventory...");
                if (noPickaxePresent) error("No non-silk touch pickaxe found in inventory...!");
                disableHighwayBuilder();
                return;
            }
        }

        boolean noNonSilkPickaxePresent = countUsablePickaxes(true) < 1;
        if (buildMode.get() == BuildMode.Tunnel) {
            if (noNonSilkPickaxePresent) error("No pickaxe found in inventory...!");
            disableHighwayBuilder();
            return;
        }

        pendingInitialization = false;
        state.setPlayerCenterPos(mc.player.blockPosition());
        state.setTickCounter(0);
        resetRestockingVariables(false);
        if (!initializeRequiredVariables()) {
            disableHighwayBuilder();
            return;
        }
        setModuleSetting(KekNuker.class, "nuker-mode", KekNuker.NukerMode.Highway);
        setModuleSetting(KekNuker.class, "range", 5.5);
        enableModules();

        state.getPlacementAttempts().clear();
        state.getPlacementAttempts().add(mc.player.blockPosition());
        state.getRecentPlacementAttempts().clear();

        setModuleSetting(AutoWalk.class, "mode", AutoWalk.Mode.Simple);
        setModuleSetting(AutoWalk.class, "simple-direction", AutoWalk.Direction.Forwards);
    }

    @Override
    public void onDeactivate() {
        pendingInitialization = false;
        resetBounceState();
        toggleAutoWalk(false);
        PathingHelper.cancel();
        disableModules();
        HighwayState.get().reset();
        info("Deactivated.");
    }

    @EventHandler
    public void onTick(TickEvent.Pre event) {
        HighwayState state = HighwayState.get();
        if (mc.player == null || mc.level == null || mc.gameMode == null) {
            state.setTickCounter(0);
            return;
        }

        if (mc.player.isSpectator()) {
            info("Player is likely in queue, waiting to proceed with highwaybuilder state checks...");
            state.setTickCounter(0);
            return;
        }

        if (pendingInitialization) {
            initializeFromTick();
            return;
        }

        state.incrementTickCounter();
        cleanupRecentPlacements(state.getTickCounter(), getPavementBlock());

        if (state.getFluidPos() != null) toggleAutoWalk(false);

        Module BetterEChestFarmer = Modules.get().get(EchestFarmer.class);

        boolean isGapEating = Modules.get().get(AutoGap.class).isEating();

        if (isEating() || isGapEating || getIsEchestFarming() || isAttacking() || isGatheringItems() || state.isProcessingEchestFarmer()) {
            toggleAutoWalk(false);
            return;
        }

        int enderChestCount = (pavementBlock.get() == Blocks.OBSIDIAN) ? countNormalItems(Items.ENDER_CHEST) : 64;
        int obsidianCount = countNormalItems(pavementBlock.get().asItem());
        state.setNonSilkPickaxeCount(countUsablePickaxes(false));
        state.setPickaxeCount(countUsablePickaxes(true));

        if (buildMode.get() == BuildMode.Pave) state.setLowOnMaterials((enderChestCount <= 8 && obsidianCount <= 8) || state.getNonSilkPickaxeCount() < 1 || !hasFoodInInventory());
        if (buildMode.get() == BuildMode.Tunnel) state.setLowOnMaterials(state.getPickaxeCount() < 1 || !hasFoodInInventory());

        if (state.isPostRestocking()) {
            handlePostRestocking();
            return;
        }
        if (state.isShulkerRestocking()) {
            restockShulkerFromEchest(state.getRestockingType(), restockAmount);
            MusheorSystem.debug("Restocking shulker from echest %s; Amount: %s", state.getRestockingType(), restockAmount);
            return;
        }

        if (state.isItemRestocking()) {
            restockItemFromShulker(state.getRestockingType(), restockAmount);
            MusheorSystem.debug("Restocking %s; Amount: %s", state.getRestockingType(), restockAmount);
            return;
        }

        if (state.isWasEchestFarmerActive() && !BetterEChestFarmer.isActive() && allowEchestFarming.get()) {
            handlePostEchestFarming();
            MusheorSystem.debug("Running post-echest farmer...");
            return;
        }

        if (startEchestFarming(obsidianCount, enderChestCount) && allowEchestFarming.get() && buildMode.get() == BuildMode.Pave) {
            handleEchestFarming();
            MusheorSystem.debug("Running echest farmer...");
            return;
        }

        if (state.isLowOnMaterials()) {
            // Nothing can resolve this: restocking fully disabled, or manual mode → give up.
            if ((!allowItemRestocking.get() && !allowShulkerRestocking.get()) || mode.get() == Mode.Manual) {
                failLowOnMaterials(enderChestCount, obsidianCount);
                return;
            }

            // A restock is already in progress — let it run to completion.
            if (currentlyRestocking || currentlyPostRestocking) return;

            // We keep returning here still low after several restock cycles → restocking isn't
            // actually replenishing what we need. Bail instead of looping forever.
            if (restockAttempts >= MAX_RESTOCK_ATTEMPTS) {
                failLowOnMaterials(enderChestCount, obsidianCount);
                return;
            }

            restockingStartPosition = mc.player.blockPosition();
            toggleAutoWalk(false);

            // verifyRestockingType sets currentlyRestocking only when it finds a usable source.
            verifyRestockingType();
            if (!currentlyRestocking) {
                // No shulker/enderchest source available for what we're missing → give up.
                failLowOnMaterials(enderChestCount, obsidianCount);
                return;
            }
            restockAttempts++;
            return;
        }
        // Materials are sufficient — clear the failed-restock counter.
        restockAttempts = 0;

        if (buildMode.get() == BuildMode.Pave) {
            if (mode.get() == Mode.Auto) handleAutomatedPaving();
            else {
                switch (highwayType.get()) {
                    case Cardinal -> handleCardinalPaving();
                    case Diagonal -> handleDiagonalPaving();
                }
            }
        }

        if (buildMode.get() == BuildMode.Tunnel) {
            switch (highwayType.get()) {
                case Cardinal -> handleCardinalDigging();
                case Diagonal -> handleDiagonalDigging();
            }
        }
    }

    /**
     * Terminal handler for the low-materials failsafe: restocking is either impossible (disabled /
     * manual) or has repeatedly failed to replenish. Builds a reason describing what's missing,
     * disables the paver, and disconnects if the safety setting is enabled.
     */
    private void failLowOnMaterials(int enderChestCount, int obsidianCount) {
        HighwayState state = HighwayState.get();
        String reason = "Low on materials and restocking failed or is unavailable. Missing: ";
        if (enderChestCount < 8) reason += "Enderchest count: " + enderChestCount + "/8 ";
        if (obsidianCount < 1) reason += "Obsidian count: " + obsidianCount + "/8 ";
        if (!hasFoodInInventory()) reason += "Food - golden apples blacklisted in auto-eat module? ";
        if (getHighwayMode() == BuildMode.Pave && state.getPickaxeCount() < 1) reason += "Non SilkTouch pickaxe.";
        if (getHighwayMode() == BuildMode.Tunnel && state.getNonSilkPickaxeCount() < 1) reason += "Pickaxe.";

        restockAttempts = 0;
        disableHighwayBuilder();
        if (disconnectOnLowMats.get()) disconnect(reason);
        else error(reason);
    }

    private boolean startEchestFarming(int obsidianCount, int echestCount) {
        HighwayState state = HighwayState.get();
        if (state.isItemRestocking() || state.isShulkerRestocking() || state.isPostRestocking() || isGatheringItems()) return false;
        if (pavementBlock.get() != Blocks.OBSIDIAN) return false;

        return echestCount > 8 && countEmptySlots() > 0 && obsidianCount <= 8;
    }

    private boolean initializeRequiredVariables() {
        assert mc.player != null;
        HighwayState state = HighwayState.get();

        state.setPlayerDirection(getDirection());
        state.setPlacementType(Manager.placementType.get());
        state.setPlayerStartX(mc.player.getBlockX());
        state.setPlayerStartZ(mc.player.getBlockZ());
        state.setAlignmentX(VersionHelper.get().getPlayerPos().x());
        state.setAlignmentZ(VersionHelper.get().getPlayerPos().z());
        state.setPlayerX(mc.player.getBlockX());
        state.setPlayerY(mc.player.getBlockY());
        state.setPlayerZ(mc.player.getBlockZ());

        if (mode.get() == Mode.Auto) {
            HighwayDetector.DetectedHighway detected = HighwayDetector.detect(
                mc.player.getBlockX(), mc.player.getBlockZ(), mc.player.getBlockY(),
                state.getPlayerDirection()
            );
            if (detected == null) {
                error("Auto mode could not detect a highway. Stand on a highway or use Semi mode.");
                return false;
            }
            state.setDetectedHighway(detected);
            state.setPlayerStartX(detected.startX);
            state.setPlayerStartZ(detected.startZ);
            state.setAlignmentX(detected.alignX);
            state.setAlignmentZ(detected.alignZ);
            // Snap the paving anchor to the on-diagonal axis point, not the raw player
            // block pos. Raw pos may be 1 block off the diagonal, which would shift every
            // block lane and break the |dx|==|dz| per-tick anchor update.
            state.setPlayerX(detected.startX);
            state.setPlayerZ(detected.startZ);
            info("Detected: §b" + detected.label + "§r | Width: §e" + detected.width + "§r | Dir: §a" + detected.direction);
        }

        return true;
    }

    private void enableModules() {
        Module KekNuker = Modules.get().get(KekNuker.class);
        Module AutoEat = Modules.get().get(AutoEat.class);
        Module AutoGap = Modules.get().get(AutoGap.class);
        Module KillAura = Modules.get().get(KillAura.class);
        Module SourceRemover = Modules.get().get(SourceRemover.class);
        Module InventoryCleaner = Modules.get().get(InventoryCleaner.class);
        Module HotbarReplenish = Modules.get().get(HotbarReplenish.class);
        Module FreeLook = Modules.get().get(FreeLook.class);

        if (toggleKekNuker.get() && !KekNuker.isActive()) KekNuker.toggle();
        if (toggleAutoEat.get() && !AutoEat.isActive()) AutoEat.toggle();
        if (toggleAutoGap.get() && !AutoGap.isActive()) AutoGap.toggle();
        if (toggleKillAura.get() && !KillAura.isActive()) KillAura.toggle();
        if (inventoryCleaner.get() && !InventoryCleaner.isActive()) InventoryCleaner.toggle();
        if (enableFreeLook.get() && !FreeLook.isActive()) startFreeLook();
        if (autoReplenish.get() && !HotbarReplenish.isActive()) HotbarReplenish.toggle();
        if (toggleSourceFiller.get() && !SourceRemover.isActive()) {
            SourceRemover.toggle();
        }
    }

    public static void disableModules() {
        Module[] alwaysDisableModules = {
            Modules.get().get(EchestFarmer.class),
            Modules.get().get(KekNuker.class),
            Modules.get().get(AutoWalk.class),
            Modules.get().get(HotbarReplenish.class),
            Modules.get().get(FreeLook.class),
            Modules.get().get(SourceRemover.class),
            Modules.get().get(InventoryCleaner.class),
            Modules.get().get(KekBounce.class),
        };

        for (Module module : alwaysDisableModules) {
            if (module.isActive()) module.toggle();
        }

        Module KillAura = Modules.get().get(KillAura.class);
        Module AutoEat = Modules.get().get(AutoEat.class);
        Module AutoGap = Modules.get().get(AutoGap.class);

        if (HWB.toggleKillAura.get() && KillAura.isActive()) KillAura.toggle();
        if (HWB.toggleAutoEat.get() && AutoEat.isActive()) AutoEat.toggle();
        if (HWB.toggleAutoGap.get() && AutoGap.isActive()) AutoGap.toggle();
    }

    // Check if the player has food in the inventory that it's allowed to eat
    public static boolean hasFoodInInventory() {
        List<Item> blacklistedFood = Modules.get().get(AutoEat.class).blacklist.get();
        for (int i = 0; i < Objects.requireNonNull(Minecraft.getInstance().player).getInventory().items.size(); i++) {
            ItemStack stack = Minecraft.getInstance().player.getInventory().getItem(i);

            if (stack.getComponents().has(FOOD) && !(stack.getComponents() instanceof ShulkerBoxBlock)) {
                if (!blacklistedFood.contains(stack.getItem())) return true;
            }
            if (stack.getItem() == Items.ENCHANTED_GOLDEN_APPLE && !blacklistedFood.contains(stack.getItem()))
                return true;
        }
        return false;
    }

    public static void trackMinedStat(BlockState s) {
        HighwayState state = HighwayState.get();
        if (s.getBlock() == Blocks.OBSIDIAN) {
            state.incrementObsidianMined();
        }
        if (s.getBlock() == Blocks.NETHERRACK) {
            state.incrementNetherrackMined();
        }
        if (s.getBlock() == Blocks.ENDER_CHEST) {
            state.incrementEchestsBroken();
        }
    }

    public static boolean isEating() {
        return Modules.get().get(AutoEat.class).eating || Modules.get().get(AutoGap.class).isEating();
    }

    public static boolean isAttacking() {
        return Modules.get().get(KillAura.class).attacking;
    }

    public static Direction8 getPlayerInitialDirection() {
        return HighwayState.get().getPlayerDirection();
    }

    public static boolean getIsEchestFarming() {
        return EchestFarmer.instance.isActive();
    }

    public static BuildMode getHighwayMode() {
        return HWB.buildMode.get();
    }

    public static Mode getMode() {
        return HWB.mode.get();
    }

    public static HighwayType getHighwayType() {
        if (HWB.mode.get() == Mode.Auto) {
            HighwayDetector.DetectedHighway d = HighwayState.get().getDetectedHighway();
            if (d != null) return d.type;
        }
        return HWB.highwayType.get();
    }

    public static int getPavementWidth() {
        if (HWB.mode.get() == Mode.Auto) {
            HighwayDetector.DetectedHighway d = HighwayState.get().getDetectedHighway();
            if (d != null) return d.width;
        }
        return HWB.pavementWidth.get();
    }

    public static boolean getRemoveAboveRails() {
        return HWB.mineAboveRails.get();
    }

    public static boolean getReplaceCryingObsidian() {
        return HWB.replaceCryingObsidian.get();
    }

    public static Block getPavementBlock() {
        return HWB.pavementBlock.get();
    }

    public static boolean getPlaceRails() {
        return HWB.placeRails.get();
    }

    public static boolean getPlaceLeftRails() {
        return HWB.placeLeftRails.get();
    }

    public static boolean getPlaceRightRails() {
        return HWB.placeRightRails.get();
    }

    public static Block getScaffoldBlock() {
        return HWB.scaffoldBlock.get();
    }

    public static ScaffoldMode getScaffoldMode() {
        return HWB.scaffoldMode.get();
    }

    public static boolean getScaffoldLeftRail() {
        return HWB.scaffoldLeftRail.get();
    }

    public static boolean getScaffoldRightRail() {
        return HWB.scaffoldRightRail.get();
    }

    public static boolean getAdvancedSourceRemover() {
        return HWB.removeAnnoyingLava.get();
    }

    public static boolean getPaveCeiling() {
        return HWB.fillCeiling.get();
    }

    public static boolean getAllowItemRestocking() {
        return HWB.allowItemRestocking.get();
    }

    public static boolean getStoreBrokenPickaxes() {
        return HWB.storeBrokenPickaxes.get();
    }

    public static boolean getAllowShulkerRestocking() {
        return HWB.allowShulkerRestocking.get();
    }

    public static boolean getAllowEchestShulkerRestocking() {
        return HWB.allowMaterialShulkerRestocking.get();
    }

    public static boolean getAllowToolShulkerRestocking() {
        return HWB.allowToolShulkerRestocking.get();
    }

    public static boolean getAutoBounce() {
        return HWB.autoBounce.get() && HWB.buildMode.get() == BuildMode.Pave;
    }

    public static int getBounceDistanceCheck() {
        return HWB.bounceDistanceCheck.get();
    }

    public enum BuildMode {
        Pave,
        Tunnel,
    }

    public enum Mode {
        Auto,
        Semi,
        Manual
    }

    public enum HighwayType {
        Cardinal,
        Diagonal
    }

    public enum ScaffoldMode {
        Disabled,
        Simple,
        Full
    }

    @EventHandler
    private void onRender3D(Render3DEvent event) {
        HighwayState state = HighwayState.get();
        assert mc.player != null;
        if (state.getPlayerDirection() == null) return;
        if (state.getPlayerX() == null || state.getPlayerY() == null || state.getPlayerZ() == null) return;
        if (state.getAlignmentX() == null || state.getAlignmentZ() == null) return;

        if (!Manager.placeRender.get()) return;

        // Semi / Manual: existing behaviour
        if (buildMode.get() == BuildMode.Pave) {
            // Detect any crossing highway so we can hide suppressed rail slots —
            // positions that isRailSuppressed would skip should not be highlighted.
            HighwayDetector.DetectedHighway detected = HighwayDetector.detect(
                mc.player.getBlockX(), mc.player.getBlockZ(), mc.player.getBlockY(),
                getPlayerInitialDirection());
            int railY = state.getPlayerY();

            List<BlockPos> cardinalPositions = new ArrayList<>();
            for (BlockPos pos : BlockPositions.getCardinalPositions(3, 2, getPlaceLeftRails(), getPlaceRightRails())) {
                if (detected != null && pos.getY() == railY && HighwayDetector.isRailSuppressed(pos, detected)) continue;
                if (BlockUtils.canPlace(pos, true)) cardinalPositions.add(pos);
            }
            List<BlockPos> diagonalPositions = new ArrayList<>();
            for (BlockPos pos : BlockPositions.getDiagonalPositions(2, 2, getPlaceLeftRails(), getPlaceRightRails())) {
                if (detected != null && pos.getY() == railY && HighwayDetector.isRailSuppressed(pos, detected)) continue;
                if (BlockUtils.canPlace(pos, true)) diagonalPositions.add(pos);
            }
            if (getHighwayType() == HighwayType.Cardinal)
                renderGroupedPositions(event, cardinalPositions, getPavementBlock());
            if (getHighwayType() == HighwayType.Diagonal)
                renderGroupedPositions(event, diagonalPositions, getPavementBlock());
        }
    }
}
