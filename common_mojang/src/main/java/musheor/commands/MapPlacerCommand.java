// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.commands;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.commands.Command;
import meteordevelopment.meteorclient.events.entity.player.InteractEntityEvent;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.player.ChatUtils;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import musheor.modules.automation.MapPlacer;
import musheor.modules.features.CoordHider;
import musheor.utils.internal.MapCanvas;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.decoration.ItemFrame;
import java.util.List;

/**
 * Sets up the {@link MapPlacer} canvas — {@code .mp}, for mapplacer.
 *
 * The whole configuration is one frame and two numbers: which frame is the mapart's (0,0) corner, and how
 * many frames wide and tall the mapart is. Everything else the module needs it works out from those, so the
 * commands here are deliberately thin — they poke {@link MapCanvas} and print what it now believes.
 */
public class MapPlacerCommand extends Command {

    private static final MapCanvas canvas = MapCanvas.get();

    /** The corner being picked while origin pick mode is armed, or null when it is not. */
    private static MapCanvas.Origin picking;

    public MapPlacerCommand() {
        super("mp", "Sets up the map-placer canvas for hanging a mapart.", "mapplacer");
    }

    @Override
    public void build(LiteralArgumentBuilder<ClientSuggestionProvider> builder) {
        builder.executes(this::status);

        builder.then(literal("origin")
            .then(literal("topleft").executes(ctx -> origin(MapCanvas.Origin.TopLeft)))
            .then(literal("tl").executes(ctx -> origin(MapCanvas.Origin.TopLeft)))
            .then(literal("bottomleft").executes(ctx -> origin(MapCanvas.Origin.BottomLeft)))
            .then(literal("bl").executes(ctx -> origin(MapCanvas.Origin.BottomLeft)))
        );

        builder.then(literal("size")
            .then(argument("width", IntegerArgumentType.integer(0, 128))
                .then(argument("height", IntegerArgumentType.integer(0, 128))
                    .executes(this::size)
                )
            )
        );

        builder.then(literal("base")
            .then(argument("base", IntegerArgumentType.integer(0, 1))
                .executes(this::base)
            )
        );

        builder.then(literal("scan").executes(this::scan));
        builder.then(literal("list").executes(this::list));
        builder.then(literal("place").executes(this::place));
        builder.then(literal("pause").executes(this::pause));
        builder.then(literal("resume").executes(this::resume));
        builder.then(literal("stop").executes(this::stop));
        builder.then(literal("clear").executes(this::clear));

        builder.then(literal("name")
            .then(argument("name", StringArgumentType.greedyString())
                .executes(this::name)
            )
        );
    }

    // ── status / usage ────────────────────────────────────────────────────────

    private int status(CommandContext<ClientSuggestionProvider> context) {
        if (!canvas.isDefined()) {
            info("No canvas set. Look at the mapart's §b0,0§r frame and run:");
            info("  §b1. .mp origin topleft§r §7(or bottomleft) — anchors the grid and shows the preview");
            info("  §b2. .mp size <w> <h>§r §7— only needed for maps named with a single index");
            info("  §b3. .mp place§r §7— starts placing; you walk along the wall yourself");
            return SINGLE_SUCCESS;
        }

        MapPlacer module = MapPlacer.get();
        info("Canvas: §b%s§r, origin §b%s§r, facing §b%s§r, base §b%d§r",
            canvas.width() > 0 && canvas.height() > 0 ? canvas.width() + "x" + canvas.height() : "auto-size",
            canvas.origin(), canvas.facing(), canvas.indexBase());
        info("Status: %s%s", module.statusLine(), module.isActive() ? "" : " §7[module off]");
        info("Maps in inventory: §b%d§r%s", MapPlacer.mapsInInventory(),
            canvas.unmatched().isEmpty() ? "" : String.format(" §7(%d unplaceable — see .mp list)", canvas.unmatched().size()));
        info("§7.mp scan | list | place | pause | resume | stop | clear | name <text>");
        return SINGLE_SUCCESS;
    }

    // ── origin ────────────────────────────────────────────────────────────────

    /**
     * Sets the mapart's (0,0) corner.
     *
     * Looking at the frame is the fast path and the one to reach for, because the frame is right there. When
     * nothing is under the crosshair — a frame that already holds a map is still targetable, but a player
     * standing back from the wall targets nothing — pick mode arms instead and the next frame the player
     * right-clicks becomes the origin, with the click itself swallowed so no map goes into it by accident.
     */
    private int origin(MapCanvas.Origin corner) {
        if (mc.player == null) {
            error("You must be in a world.");
            return SINGLE_SUCCESS;
        }

        if (mc.crosshairPickEntity instanceof ItemFrame frame) {
            apply(frame, corner);
            return SINGLE_SUCCESS;
        }

        picking = corner;
        if (!MeteorClient.EVENT_BUS.isListening(PickListener.class))
            MeteorClient.EVENT_BUS.subscribe(PickListener.INSTANCE);

        info("Right-click the §b%s§r frame of the mapart to make it §b0,0§r. §7(.mp clear cancels)", corner);
        return SINGLE_SUCCESS;
    }

    /**
     * Anchors the canvas to {@code frame} and brings up the preview.
     *
     * The preview is the module itself, running paused: the render lives in {@link MapPlacer} and meteor only
     * dispatches a module's events while it is active, so checking the grid before committing to it means
     * having the module ON and placing nothing. {@code .mp place} is then the single deliberate step that
     * starts maps going into frames.
     */
    private static void apply(ItemFrame frame, MapCanvas.Origin corner) {
        canvas.setOrigin(frame, corner, mc.player.getYRot());
        int found = canvas.scan();
        canvas.assignMaps();

        ChatUtils.info("Origin set: §b%s§r at §b%s§r, facing §b%s§r.",
            corner, posLabel(canvas.originPos()), canvas.facing());
        ChatUtils.info("Columns run §b%s§r, rows run §b%s§r. Scanned §b%d§r frames.",
            canvas.colDir(), canvas.rowDir(), found);

        if (canvas.facing().getAxis().isVertical()) {
            ChatUtils.warning("Flat mapart — the axes were taken from the way you are facing right now. " +
                "Re-run this while standing at the mapart's corner if they come out wrong.");
        }
        if (found <= 1) {
            ChatUtils.warning("Only the origin frame is loaded. Walk along the wall to pick the rest up " +
                "(auto-scan does it for you, or run §b.mp scan§r).");
        }

        MapPlacer.setPaused(true);
        MapPlacer module = MapPlacer.get();
        if (!module.isActive()) module.toggle();

        ChatUtils.info("Preview on, §epaused§r — check the labels on the frames, then run §b.mp place§r.");
    }

    /**
     * A world position for chat, blanked to {@code ? ? ?} while coord-hider is on.
     *
     * Only WORLD positions go through this. The grid coordinates the rest of the command prints — the labels
     * on the frames, the rows of {@code .mp list}, "placed X at 0,4" — are positions within the mapart and
     * say nothing about where in the world it is, so they stay readable: blanking them would cost the user
     * the one thing they are checking and hide nothing.
     */
    private static String posLabel(BlockPos pos) {
        CoordHider hider = Modules.get().get(CoordHider.class);
        if (hider != null && hider.isActive()) return "? ? ?";
        return pos.getX() + " " + pos.getY() + " " + pos.getZ();
    }

    /** Listens for the right-click that picks the origin frame. Armed only while {@link #picking} is set. */
    private static class PickListener {
        private static final PickListener INSTANCE = new PickListener();

        @EventHandler(priority = EventPriority.HIGHEST)
        private void onInteractEntity(InteractEntityEvent event) {
            if (picking == null) return;
            if (!(event.entity instanceof ItemFrame frame)) return;

            MapCanvas.Origin corner = picking;
            disarm();
            apply(frame, corner);

            // The click was for us, not for the frame — letting it through would put whatever the player is
            // holding into the very frame they just designated as the origin.
            event.cancel();
        }
    }

    private static void disarm() {
        picking = null;
        if (MeteorClient.EVENT_BUS.isListening(PickListener.class))
            MeteorClient.EVENT_BUS.unsubscribe(PickListener.INSTANCE);
    }

    // ── size / base ───────────────────────────────────────────────────────────

    private int size(CommandContext<ClientSuggestionProvider> context) {
        int width = IntegerArgumentType.getInteger(context, "width");
        int height = IntegerArgumentType.getInteger(context, "height");

        canvas.setSize(width, height);
        canvas.scan();
        canvas.assignMaps();

        if (width == 0 && height == 0) {
            info("Size cleared — the canvas takes every aligned frame it can see.");
            warning("Maps named with a single index cannot be placed without a width to wrap rows at.");
        } else {
            info("Size set to §b%d§r wide x §b%d§r tall (§b%d§r frames scanned so far).",
                width, height, canvas.cellCount());
        }
        return SINGLE_SUCCESS;
    }

    private int base(CommandContext<ClientSuggestionProvider> context) {
        int base = IntegerArgumentType.getInteger(context, "base");
        canvas.setIndexBase(base);
        canvas.assignMaps();
        info("Coordinates in map names now count from §b%d§r. §7(\"Clown 0 4\" is base 0, \"Clown 1 5\" base 1)", base);
        return SINGLE_SUCCESS;
    }

    // ── scan / list ───────────────────────────────────────────────────────────

    private int scan(CommandContext<ClientSuggestionProvider> context) {
        if (!requireCanvas()) return SINGLE_SUCCESS;

        int before = canvas.cellCount();
        int found = canvas.scan();
        canvas.assignMaps();

        info("Scanned §b%d§r frames (§b+%d§r new), §b%d§r already filled.",
            found, found - before, canvas.placedCount());
        return SINGLE_SUCCESS;
    }

    /**
     * Prints the canvas as a grid, one character per cell, so the whole mapart's readiness fits in a few
     * chat lines — which a cell-by-cell list of a 16x16 mapart very much does not.
     */
    private int list(CommandContext<ClientSuggestionProvider> context) {
        if (!requireCanvas()) return SINGLE_SUCCESS;

        canvas.refresh();
        canvas.assignMaps();

        if (canvas.cellCount() == 0) {
            warning("No frames scanned yet. Walk to the mapart and run §b.mp scan§r.");
            return SINGLE_SUCCESS;
        }

        // Fall back to the extent of what was actually scanned when no size was configured.
        int width = canvas.width();
        int height = canvas.height();
        for (MapCanvas.Cell cell : canvas.cells()) {
            width = Math.max(width, cell.col + 1);
            height = Math.max(height, cell.row + 1);
        }

        info("§a#§r placed  §b#§r ready  §c#§r map missing  §8.§r no frame");
        for (int row = 0; row < height; row++) {
            StringBuilder line = new StringBuilder();
            for (int col = 0; col < width; col++) {
                MapCanvas.Cell cell = cellAt(col, row);
                if (cell == null) line.append("§8.");
                else if (cell.filled()) line.append("§a#");
                else if (cell.slot() >= 0) line.append("§b#");
                else line.append("§c#");
            }
            info("§7%2d§r %s", row + canvas.indexBase(), line);
        }

        info("§b%d§r/§b%d§r frames filled, §b%d§r maps in inventory.",
            canvas.placedCount(), canvas.cellCount(), MapPlacer.mapsInInventory());

        List<String> unmatched = canvas.unmatched();
        if (!unmatched.isEmpty()) {
            warning("§b%d§r map(s) do not land on this canvas:", unmatched.size());
            for (String name : unmatched.stream().distinct().limit(10).toList())
                info("  §7%s §8-> %s", name, canvas.describeName(name));
            if (unmatched.size() > 10) info("  §7...and %d more", unmatched.size() - 10);
        }
        return SINGLE_SUCCESS;
    }

    private MapCanvas.Cell cellAt(int col, int row) {
        for (MapCanvas.Cell cell : canvas.cells()) if (cell.col == col && cell.row == row) return cell;
        return null;
    }

    // ── run control ───────────────────────────────────────────────────────────

    private int place(CommandContext<ClientSuggestionProvider> context) {
        if (!requireCanvas()) return SINGLE_SUCCESS;

        MapPlacer.setPaused(false);
        MapPlacer module = MapPlacer.get();
        if (!module.isActive()) module.toggle();
        else info("Already placing — %s", module.statusLine());
        return SINGLE_SUCCESS;
    }

    private int pause(CommandContext<ClientSuggestionProvider> context) {
        MapPlacer.setPaused(true);
        info("Paused. §7The preview stays up — .mp resume carries on where it left off.");
        return SINGLE_SUCCESS;
    }

    private int resume(CommandContext<ClientSuggestionProvider> context) {
        if (!requireCanvas()) return SINGLE_SUCCESS;

        MapPlacer.setPaused(false);
        MapPlacer module = MapPlacer.get();
        if (!module.isActive()) module.toggle();
        info("Resumed — %s", module.statusLine());
        return SINGLE_SUCCESS;
    }

    private int stop(CommandContext<ClientSuggestionProvider> context) {
        MapPlacer module = MapPlacer.get();
        if (module.isActive()) module.toggle();
        info("Stopped — preview off. §7The canvas is kept, so .mp place picks it straight back up.");
        return SINGLE_SUCCESS;
    }

    private int clear(CommandContext<ClientSuggestionProvider> context) {
        disarm();
        MapPlacer module = MapPlacer.get();
        if (module.isActive()) module.toggle();

        canvas.clear();
        MapPlacer.setPaused(false);
        info("Canvas cleared.");
        return SINGLE_SUCCESS;
    }

    // ── name debugging ────────────────────────────────────────────────────────

    /**
     * Explains where a given map name would land, without needing the map in hand.
     *
     * Naming conventions are the one part of this the user cannot see into — it is their mapart artist's
     * convention, not ours — so this is the escape hatch for "why is that one red".
     */
    private int name(CommandContext<ClientSuggestionProvider> context) {
        String name = StringArgumentType.getString(context, "name");
        info("§7%s §8-> §r%s", name, canvas.describeName(name));
        return SINGLE_SUCCESS;
    }

    private boolean requireCanvas() {
        if (canvas.isDefined()) return true;
        error("No canvas — look at the mapart's corner frame and run §b.mp origin topleft§r.");
        return false;
    }
}
