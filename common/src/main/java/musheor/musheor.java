// SPDX-License-Identifier: GPL-3.0-or-later

package musheor;

import com.mojang.logging.LogUtils;
import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.addons.GithubRepo;
import meteordevelopment.meteorclient.addons.MeteorAddon;
import meteordevelopment.meteorclient.commands.Commands;
import meteordevelopment.meteorclient.events.render.Render2DEvent;
import meteordevelopment.meteorclient.gui.tabs.Tabs;
import meteordevelopment.meteorclient.systems.Systems;
import meteordevelopment.meteorclient.systems.hud.Hud;
import meteordevelopment.meteorclient.systems.hud.HudGroup;
import meteordevelopment.meteorclient.systems.modules.Category;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.orbit.EventHandler;
import musheor.commands.*;
import musheor.compat.BaritoneHelper;
import musheor.compat.LitematicaHelper;
import musheor.compat.VersionHelper;
import musheor.compat.XearoHelper;
import musheor.modules.automation.*;
import musheor.modules.tech.*;
import musheor.utils.DiscordRPC;
import musheor.utils.ServerStatsTracker;
import net.fabricmc.loader.api.FabricLoader;
import musheor.modules.features.*;
import musheor.modules.hud.DimensionalPosition;
import musheor.modules.hud.DubCounter;
import musheor.modules.hud.HudInfoPlus;
import musheor.modules.hud.StatsViewer;
import musheor.utils.manager.InventoryManager;
import musheor.utils.hud.HudEditorKeybind;
import musheor.utils.system.MusheorSystem;
import musheor.utils.system.MusheorTab;
import org.slf4j.Logger;

public class musheor extends MeteorAddon {
    public static final Logger LOG = LogUtils.getLogger();
    public static final Category MAIN = new Category("Musheor");
    public static final Category AUTOMATION = new Category("Automation");
    public static final Category PLUS = new Category("Musheor+");
    public static final HudGroup MUSHEOR_HUD = new HudGroup("Musheor");

    @Override
    public void onInitialize() {
        LOG.info("Musheor initializing");

        // Initialize version-specific helper (each version has its own VersionHelperImpl)
        try {
            Class.forName("musheor.compat.VersionHelperImpl")
                .getMethod("init")
                .invoke(null);
            LOG.info("VersionHelper initialized");
        } catch (Exception e) {
            LOG.error("Failed to initialize VersionHelper", e);
        }

        // System and tab registration
        Systems.add(new MusheorSystem());
        Tabs.add(new MusheorTab());

        // Plus-only modules (not present in regular builds)
        try {
            Class.forName("musheor.plus.PlusInitializer")
                .getMethod("register")
                .invoke(null);
            LOG.info("Plus modules registered");
        } catch (ClassNotFoundException ignored) {
            // Regular build — plus modules not included
        } catch (Exception e) {
            LOG.error("Failed to register Plus modules", e);
        }

        // Initialize XearoHelper (optional dep — xaerominimap + xaeroplus)
        if (FabricLoader.getInstance().isModLoaded("xaerominimap")) {
            try {
                XearoHelper.setInstance(
                    (XearoHelper) Class.forName("musheor.compat.XearoHelperImpl")
                        .getDeclaredConstructor()
                        .newInstance()
                );
                LOG.info("XearoHelper initialized");
            } catch (Exception e) {
                LOG.error("Failed to initialize XearoHelper — is XaeroPlus also installed?", e);
            }
        } else {
            LOG.warn("Xaero's Minimap not found — waypoint and navigation features will be unavailable.");
        }

        // Initialize LitematicaHelper (optional dep — litematica + malilib)
        if (FabricLoader.getInstance().isModLoaded("litematica")) {
            try {
                LitematicaHelper.setInstance(
                    (LitematicaHelper) Class.forName("musheor.compat.LitematicaHelperImpl")
                        .getDeclaredConstructor()
                        .newInstance()
                );
                LOG.info("LitematicaHelper initialized");
            } catch (Exception e) {
                LOG.error("Failed to initialize LitematicaHelper — is Malilib also installed?", e);
            }
        } else {
            LOG.warn("Litematica not found — Printer (Litematica mode) and KekNuker (Litematica mode) will warn if selected.");
        }

        // Initialize BaritoneHelper (optional dep — standalone Baritone or Meteor's Baritone build)
        if (FabricLoader.getInstance().isModLoaded("baritone") || FabricLoader.getInstance().isModLoaded("baritone-meteor")) {
            try {
                BaritoneHelper.setInstance(
                    (BaritoneHelper) Class.forName("musheor.compat.BaritoneHelperImpl")
                        .getDeclaredConstructor()
                        .newInstance()
                );
                LOG.info("BaritoneHelper initialized");
            } catch (Throwable e) {
                LOG.error("Failed to initialize BaritoneHelper", e);
            }
        } else {
            LOG.warn("Baritone not found — pathing is disabled, and Printer (Baritone mode) and KekNuker (Baritone selection mode) will warn if selected.");
        }

        // Automation (litematica-mode self-validates on activate)
        Modules.get().add(new Printer());

        // Testing
        //Modules.get().add(new TestModule());

        // Main
        Modules.get().add(new AirPlace());
        Modules.get().add(new GrimScaffold());
        Modules.get().add(new AntiCheat());
        Modules.get().add(new LogoutGoal());
        Modules.get().add(new KekMine());
        Modules.get().add(new AxisViewer());
        Modules.get().add(new PortalSpawnESP());
        Modules.get().add(new KekFly());
        Modules.get().add(new CreativeFly());
        Modules.get().add(new HorseFly());
        Modules.get().add(new GrimRocketBoost());
        Modules.get().add(new NoMoreJumpDelay());
        Modules.get().add(new CoordHider());
        Modules.get().add(new MoreTags());
        Modules.get().add(new Dispatcher());

        // Automation
        Modules.get().add(new HotbarReplenish());
        Modules.get().add(new HighwayBuilder());
        Modules.get().add(new EchestFarmer());
        Modules.get().add(new GatherItem());
        Modules.get().add(new SourceRemover());
        Modules.get().add(new InventoryCleaner());
        Modules.get().add(new InventoryManager());
        Modules.get().add(new KekNuker());
        Modules.get().add(new Refill());
        Modules.get().add(new IceRailBuilder());
        Modules.get().add(new AutoBreeder());
        Modules.get().add(new ElytraTweakz());
        Modules.get().add(new KekBounce());
        Modules.get().add(new ReKit());
        Modules.get().add(new Stripper());
        Modules.get().add(new MapPlacer());
        Modules.get().add(new MapDuper());

        if (XearoHelper.isLoaded()) Modules.get().add(new WaypointFollower());
        else LOG.warn("Xaero not found — WaypointFollower module will not be available.");

        // Hunting
        Modules.get().add(new PortalSkipDetection());
        Modules.get().add(new AutoPortal());

        // Trading tools
        Modules.get().add(new ContainerTweaks());
        Modules.get().add(new Whisper());
        Modules.get().add(new MessageInteract());
        Modules.get().add(new AntiInteract());

        //Commands
        Commands.add(new WhisperCommand());
        Commands.add(new FindItem());
        Commands.add(new CountItems());
        Commands.add(new RestockConfig());
        Commands.add(new Execute());
        Commands.add(new XaeroUtilsCommand());
        Commands.add(new PearlStoreCommand());
        Commands.add(new FolderCommand());
        Commands.add(new KitCommand());
        Commands.add(new EchestConfigCommand());
        Commands.add(new ItemIdCommand());
        Commands.add(new MapPlacerCommand());

        // HUD
        Hud.get().register(StatsViewer.INFO);
        Hud.get().register(HudInfoPlus.INFO);
        Hud.get().register(DimensionalPosition.POSITION);
        Hud.get().register(DubCounter.INFO);

        // Subscribe to event bus for global tick
        MeteorClient.EVENT_BUS.subscribe(this);
        MeteorClient.EVENT_BUS.subscribe(new ServerStatsTracker());
        MeteorClient.EVENT_BUS.subscribe(new DiscordRPC());

        if (VersionHelper.get().supportsHudButtons()) MeteorClient.EVENT_BUS.subscribe(new HudEditorKeybind());

    }

    @EventHandler
    private void onRender(Render2DEvent event) {
        HudInfoPlus.tick();
    }

    @Override
    public void onRegisterCategories() {
        Modules.registerCategory(MAIN);
        Modules.registerCategory(AUTOMATION);
        Modules.registerCategory(PLUS);
    }

    @Override
    public String getPackage() {
        return "musheor";
    }

    @Override
    public GithubRepo getRepo() {
        return new GithubRepo("musheck", "musheor");
    }

    @Override
    public String getWebsite() {
        return "https://musheck.dev";
    }
}
