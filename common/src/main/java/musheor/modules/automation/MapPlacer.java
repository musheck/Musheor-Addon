// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.modules.automation;

import meteordevelopment.meteorclient.events.render.Render2DEvent;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.renderer.text.TextRenderer;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.ColorSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.render.NametagUtils;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import musheor.compat.VersionHelper;
import musheor.musheor;
import musheor.utils.internal.MapCanvas;
import musheor.utils.manager.InventoryManager;
import musheor.utils.manager.RotationManager;
import musheor.utils.system.MusheorSystem;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.decoration.ItemFrameEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.joml.Vector3d;

import java.util.List;

import static musheor.utils.system.MusheorSystem.Manager;

/**
 * Places maparts into a canvas of item frames.
 */
public class MapPlacer extends Module {

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgTiming  = settings.createGroup("Timing");
    private final SettingGroup sgRender  = settings.createGroup("Render");

    // ── general ───────────────────────────────────────────────────────────────

    private final Setting<Double> placementRange = sgGeneral.add(new DoubleSetting.Builder()
        .name("placement-range")
        .description("How close a frame's hitbox has to be to your eyes before we try to fill it. The server's own limit is 3.")
        .defaultValue(3.0)
        .min(1)
        .sliderRange(1, 6)
        .decimalPlaces(1)
        .build()
    );

    private final Setting<RotateMode> rotateMode = sgGeneral.add(new EnumSetting.Builder<RotateMode>()
        .name("rotate")
        .description("How to face the frame being filled. Packet keeps the camera still, Client turns it for real, None sends the interact as-is.")
        .defaultValue(RotateMode.Packet)
        .build()
    );

    private final Setting<Boolean> restoreSlot = sgGeneral.add(new BoolSetting.Builder()
        .name("restore-slot")
        .description("Selects the hotbar slot you were on again once placing stops. The swap itself can never be hidden — the server reads the map out of the slot we select.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> autoScan = sgGeneral.add(new BoolSetting.Builder()
        .name("auto-scan")
        .description("Keeps picking up more frames of the canvas as you walk, so .mp scan only has to be run once.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> pauseOnScreen = sgGeneral.add(new BoolSetting.Builder()
        .name("pause-on-screen")
        .description("Stops placing while any screen or inventory is open.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> disableWhenDone = sgGeneral.add(new BoolSetting.Builder()
        .name("disable-when-done")
        .description("Turns the module off once every frame of the canvas holds a map.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> chatFeedback = sgGeneral.add(new BoolSetting.Builder()
        .name("chat-feedback")
        .description("Reports each placement in chat.")
        .defaultValue(true)
        .build()
    );

    // ── timing ────────────────────────────────────────────────────────────────

    private final Setting<Integer> placementDelay = sgTiming.add(new IntSetting.Builder()
        .name("placement-delay")
        .description("Ticks to wait between placements.")
        .defaultValue(1)
        .sliderRange(0, 20)
        .build()
    );

    private final Setting<Integer> swapDelay = sgTiming.add(new IntSetting.Builder()
        .name("swap-delay")
        .description("Ticks to wait after selecting a map before interacting. Raise this on high ping.")
        .defaultValue(1)
        .sliderRange(0, 10)
        .build()
    );

    private final Setting<Integer> scanInterval = sgTiming.add(new IntSetting.Builder()
        .name("scan-interval")
        .description("Ticks between rescans while auto-scan is on.")
        .defaultValue(50)
        .sliderRange(1, 100)
        .visible(autoScan::get)
        .build()
    );

    // ── render ────────────────────────────────────────────────────────────────

    private final Setting<Boolean> render = sgRender.add(new BoolSetting.Builder()
        .name("render")
        .description("Draws the canvas so you can check every coordinate before you start placing.")
        .defaultValue(true)
        .build()
    );

    private final Setting<ShapeMode> shapeMode = sgRender.add(new EnumSetting.Builder<ShapeMode>()
        .name("shape-mode")
        .description("How the frame outlines are drawn.")
        .defaultValue(ShapeMode.Lines)
        .visible(render::get)
        .build()
    );

    private final Setting<Double> renderDistance = sgRender.add(new DoubleSetting.Builder()
        .name("render-distance")
        .description("Only draw cells this close to you.")
        .defaultValue(32)
        .sliderRange(8, 128)
        .visible(render::get)
        .build()
    );

    private final Setting<Boolean> showPlaced = sgRender.add(new BoolSetting.Builder()
        .name("show-placed")
        .description("Keep drawing frames that already hold a map. Off by default, so the render empties out as the mapart fills in.")
        .defaultValue(false)
        .visible(render::get)
        .build()
    );

    private final Setting<LabelMode> labels = sgRender.add(new EnumSetting.Builder<LabelMode>()
        .name("labels")
        .description("What to write on each frame: its grid coordinate, its row-major index, both, or nothing.")
        .defaultValue(LabelMode.Both)
        .visible(render::get)
        .build()
    );

    private final Setting<Double> labelScale = sgRender.add(new DoubleSetting.Builder()
        .name("label-scale")
        .description("Size of the labels.")
        .defaultValue(2)
        .sliderRange(0.25, 3)
        .decimalPlaces(2)
        .visible(() -> render.get() && labels.get() != LabelMode.None)
        .build()
    );

    private final Setting<Boolean> labelDistanceScaling = sgRender.add(new BoolSetting.Builder()
        .name("label-distance-scaling")
        .description("Shrink labels with distance instead of keeping them one size on screen.")
        .defaultValue(true)
        .visible(() -> render.get() && labels.get() != LabelMode.None)
        .build()
    );

    private final Setting<SettingColor> readyColor = sgRender.add(new ColorSetting.Builder()
        .name("ready-color")
        .description("A frame whose map is in your inventory.")
        .defaultValue(new SettingColor(25, 225, 125, 180))
        .visible(render::get)
        .build()
    );

    private final Setting<SettingColor> missingColor = sgRender.add(new ColorSetting.Builder()
        .name("missing-color")
        .description("A frame whose map is NOT in your inventory.")
        .defaultValue(new SettingColor(225, 75, 50, 180))
        .visible(render::get)
        .build()
    );

    private final Setting<SettingColor> targetColor = sgRender.add(new ColorSetting.Builder()
        .name("target-color")
        .description("The frame being filled right now.")
        .defaultValue(new SettingColor(255, 210, 40, 220))
        .visible(render::get)
        .build()
    );

    private final Setting<SettingColor> placedColor = sgRender.add(new ColorSetting.Builder()
        .name("placed-color")
        .description("A frame that already holds a map.")
        .defaultValue(new SettingColor(120, 120, 120, 110))
        .visible(() -> render.get() && showPlaced.get())
        .build()
    );

    public enum RotateMode {
        /** Publish the aim through {@link RotationManager} — the camera never moves. */
        Packet,
        /** Turn the real camera. No packet/physics mismatch at all, but it fights the mouse. */
        Client,
        /** Send the interact with whatever rotation the player happens to have. */
        None
    }

    public enum LabelMode { Coords, Index, Both, None }

    /** What the module is doing — drives the chat status and {@code .mp}. */
    public enum Status { NoCanvas, NoFrames, Placing, Aiming, OutOfRange, NoMaps, Paused, Done }

    private static final MapCanvas canvas = MapCanvas.get();

    /** Sticky pause from {@code .mp pause}. Static so it survives the module being toggled. */
    private static boolean paused;

    private int tick;
    private int delay;
    private int swapTimer;
    private int scanTimer;

    /** Hotbar slot the player was on before we started swapping maps in. -1 when we owe them nothing. */
    private int restoreTo = -1;

    /** The aim published last tick — the one the server has by now. See {@link #aim}. */
    private float sentYaw;
    private float sentPitch;
    private int sentTick = Integer.MIN_VALUE;

    private MapCanvas.Cell target;
    private Status status = Status.NoCanvas;

    public MapPlacer() {
        super(musheor.AUTOMATION, "map-placer",
            "Places a mapart into a wall of item frames, reading each map's position out of its name. Set it up with .mp.");
    }

    public static MapPlacer get() { return Modules.get().get(MapPlacer.class); }

    public static boolean isPaused()            { return paused; }
    public static void setPaused(boolean value) { paused = value; }

    public Status status() { return status; }

    @Override
    public void onActivate() {
        tick = 0;
        delay = 0;
        swapTimer = 0;
        scanTimer = 0;
        restoreTo = -1;
        sentTick = Integer.MIN_VALUE;
        target = null;

        if (!canvas.isDefined()) {
            error("No canvas — look at the mapart's corner frame and run §b.mp origin topleft§r first.");
            toggle();
            return;
        }

        canvas.scan();
        canvas.clearAttempts();
        canvas.assignMaps();
        if (canvas.cellCount() == 0)
            warning("No item frames on the canvas yet. Walk closer so they load — auto-scan will pick them up.");
    }

    @Override
    public void onDeactivate() {
        RotationManager.release(RotationManager.INTERACT);
        restoreSelectedSlot();
        target = null;
        status = canvas.isDefined() ? Status.Paused : Status.NoCanvas;
    }

    // ── placing ───────────────────────────────────────────────────────────────

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null || mc.interactionManager == null) return;
        tick++;

        // Drop last tick's aim up front. Every path below that still wants one re-publishes it, so an aim
        // only ever stands while we are working toward a placement — holding it would keep steering the
        // player (the published rotation is what the server moves us by) long after the frame was filled.
        RotationManager.release(RotationManager.INTERACT);

        if (!canvas.isDefined()) {
            status = Status.NoCanvas;
            return;
        }

        if (paused || (pauseOnScreen.get() && mc.currentScreen != null)) {
            status = Status.Paused;
            target = null;
            restoreSelectedSlot();
            return;
        }

        if (autoScan.get() && --scanTimer <= 0) {
            scanTimer = scanInterval.get();
            canvas.scan();
        }
        canvas.refresh();
        canvas.assignMaps();

        if (canvas.cellCount() == 0) {
            status = Status.NoFrames;
            return;
        }

        if (canvas.complete()) {
            boolean announce = status != Status.Done;
            status = Status.Done;
            target = null;
            restoreSelectedSlot();
            if (announce) {
                if (chatFeedback.get()) info("Mapart complete — §b%d§r frames filled.", canvas.cellCount());
                if (disableWhenDone.get()) toggle();
            }
            return;
        }

        if (delay > 0) {
            delay--;
            return;
        }

        target = pickTarget();
        if (target == null) {
            // Nothing to work toward, so give the player their hotbar back rather than leaving them holding
            // a map. restoreSelectedSlot only acts once, so this is a no-op on every following idle tick.
            restoreSelectedSlot();
            return;
        }

        ItemFrameEntity frame = target.frame();
        if (frame == null) return;

        // Aim this tick, place next tick (see the class comment).
        if (!aim(frame)) {
            status = Status.Aiming;
            return;
        }

        int hotbarSlot = prepareSlot(target.slot());
        if (hotbarSlot < 0) return;   // prepareSlot set the status and started the swap timer

        if (swapTimer > 0) {
            swapTimer--;
            status = Status.Aiming;
            return;
        }

        place(frame, target);
    }

    /**
     * The frame to fill this tick: the nearest one in reach whose map we are carrying.
     * <p>
     * Cells we interacted with recently are skipped until the timeout runs out. The server's confirmation is
     * the frame's held stack turning up in the entity's tracked data, which takes a round trip, and
     * re-sending in the meantime would aim a second map at a frame that already took the first.
     */
    private MapCanvas.Cell pickTarget() {
        List<MapCanvas.Cell> pending = canvas.pending();
        boolean anyInRange = false;
        boolean anyCarried = false;

        for (MapCanvas.Cell cell : pending) {
            ItemFrameEntity frame = cell.frame();
            if (frame == null) continue;
            if (MapCanvas.reachDistance(frame) > placementRange.get()) continue;
            anyInRange = true;

            if (cell.slot() < 0) continue;
            anyCarried = true;

            if (cell.cooling(tick, Manager.placementTimeout.get())) continue;
            status = Status.Placing;
            return cell;
        }

        // Idle — and which of the two reasons it is matters, because they ask different things of the
        // player: walk along the wall, or go and fetch the maps that are not in the inventory.
        status = !anyInRange ? Status.OutOfRange : (anyCarried ? Status.Placing : Status.NoMaps);
        return null;
    }

    /**
     * Publishes the rotation that faces {@code frame} and reports whether the SERVER already has it.
     * <p>
     * The check is against the aim published on the PREVIOUS tick, because that is the one that has since
     * gone out with a movement packet — comparing against what we are publishing right now would pass every
     * time and defeat the gate entirely.
     * <p>
     * The 8° tolerance is there because the player keeps walking, which moves the angle to the frame out from
     * under a rotation that was correct when it was sent. Eight degrees is comfortably inside the angle a
     * one-block frame subtends at arm's length, so an aim that still points at the frame counts even after a
     * step sideways, while one that has swung off it does not.
     *
     * @return true when an interact sent now will be read against a rotation that faces the frame
     */
    private boolean aim(ItemFrameEntity frame) {
        if (rotateMode.get() == RotateMode.None) return true;

        Vec3d aimPoint = frame.getBoundingBox().getCenter();
        Vec3d eye = mc.player.getEyePos();
        double dx = aimPoint.x - eye.x;
        double dy = aimPoint.y - eye.y;
        double dz = aimPoint.z - eye.z;

        float yaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90f;
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));

        if (rotateMode.get() == RotateMode.Client) {
            // Here the camera IS the rotation, so it leaves with this tick's movement packet either way and
            // there is nothing to wait for.
            mc.player.setYaw(yaw);
            mc.player.setPitch(pitch);
            return true;
        }

        boolean onTheWire = sentTick == tick - 1
            && Math.abs(MathHelper.wrapDegrees(sentYaw - yaw)) <= 8f
            && Math.abs(sentPitch - pitch) <= 8f;

        if (RotationManager.setYaw(yaw, RotationManager.INTERACT)
            && RotationManager.setPitch(pitch, RotationManager.INTERACT)) {
            sentYaw = yaw;
            sentPitch = pitch;
            sentTick = tick;
        }

        return onTheWire;
    }

    /**
     * Gets the map in {@code slot} selected in the hotbar.
     * <p>
     * A map in the main inventory has to be moved down first, and selecting it costs the swap delay, so this
     * returns -1 while either is still settling and the caller backs off for the tick. The move is not
     * followed up on here: the next tick's {@code assignMaps} finds the map in its new slot by itself.
     *
     * @return the selected hotbar slot, or -1 when the map is not usable yet
     */
    private int prepareSlot(int slot) {
        int selected = mc.player.getInventory().selectedSlot;

        if (slot > 8) {
            ItemStack stack = mc.player.getInventory().getStack(slot);
            InvUtils.move().from(slot).to(hotbarSlotFor());
            if (chatFeedback.get()) info("Moved §b%s§r into the hotbar.", stack.getName().getString());
            swapTimer = Math.max(1, swapDelay.get());
            status = Status.Aiming;
            return -1;
        }

        if (selected != slot) {
            // Remembered before the first swap only: a run of placements out of different slots still has to
            // come back to where the player actually was, not to the last map we happened to hold.
            if (restoreTo < 0) restoreTo = selected;
            InventoryManager.selectHotbarSlot(slot);
            swapTimer = swapDelay.get();
            if (swapTimer > 0) {
                status = Status.Aiming;
                return -1;
            }
        }

        return slot;
    }

    /**
     * Sends the interact that puts the map into the frame.
     * <p>
     * Vanilla's rightclick on an entity is INTERACT_AT followed by INTERACT, and both go out here for the
     * same reason: the server routes INTERACT_AT to {@code Entity#interactAt}, which {@code ItemFrameEntity}
     * does not override, so INTERACT_AT alone does nothing to a frame — the INTERACT is what fills it. Sending
     * the pair is what a real click looks like on the wire.
     */
    private void place(ItemFrameEntity frame, MapCanvas.Cell cell) {
        String name = mc.player.getMainHandStack().getName().getString();

        VersionHelper.get().interactEntityAt(frame, Hand.MAIN_HAND);
        mc.interactionManager.sendSequencedPacket(mc.world, sequence ->
            PlayerInteractEntityC2SPacket.interact(frame, mc.player.isSneaking(), Hand.MAIN_HAND));

        cell.markAttempted(tick);
        delay = placementDelay.get();

        if (chatFeedback.get()) info("Placed §b%s§r at §b%s§r.", name, cell.label(canvas.indexBase()));
    }

    /**
     * Where to park a map that has to come down from the main inventory.
     * <p>
     * An empty slot when there is one. Otherwise, a slot holding another filled map, because a move into an
     * occupied slot is a SWAP and swapping map-for-map only ever reshuffles maps we are here to place anyway
     * — where {@code findEmptyHotbarSlot}'s fallback picks a random slot and would just as happily fling the
     * player's pickaxe into the inventory.
     */
    private int hotbarSlotFor() {
        for (int slot = 0; slot < 9; slot++)
            if (mc.player.getInventory().getStack(slot).isEmpty()) return slot;

        for (int slot = 0; slot < 9; slot++)
            if (mc.player.getInventory().getStack(slot).getItem() == Items.FILLED_MAP) return slot;

        return InventoryManager.findEmptyHotbarSlot();
    }

    /** Puts the player back on the hotbar slot they were on before we started swapping maps in. */
    private void restoreSelectedSlot() {
        if (restoreTo < 0) return;
        if (restoreSlot.get()) InventoryManager.selectHotbarSlot(restoreTo);
        restoreTo = -1;
    }

    // ── render ────────────────────────────────────────────────────────────────

    /**
     * Draws the canvas: an outline per frame, coloured by whether we are carrying its map.
     * <p>
     * This is how the user checks that every frame got the coordinate they expected BEFORE any map goes up,
     * so it has to be visible during setup — but meteor only dispatches a module's events while the module
     * is active, so a render that only ran when we were placing would be useless for checking. That is why
     * {@code .mp origin} turns the module on with {@link #paused} set: the canvas draws, nothing is placed,
     * and {@code .mp place} is the one step that starts it moving.
     */
    @EventHandler
    private void onRender3D(Render3DEvent event) {
        if (!render.get() || !canvas.isDefined() || mc.player == null || mc.options.hudHidden) return;

        Direction facing = canvas.facing();
        double maxDistSq = renderDistance.get() * renderDistance.get();
        Vec3d eye = mc.player.getEyePos();

        for (MapCanvas.Cell cell : canvas.cells()) {
            if (cell.filled() && !showPlaced.get()) continue;
            if (Vec3d.ofCenter(cell.pos).squaredDistanceTo(eye) > maxDistSq) continue;

            Color lines = colorFor(cell);
            Color sides = new Color(lines.r, lines.g, lines.b, lines.a / 3);

            // A 1/16-thick plaque on the face the frame hangs on, rather than an outline of the whole block:
            // the frame is flat, and a cube around it reads as the block BEHIND the frame instead of the frame.
            BlockPos pos = cell.pos;
            Vec3d front = MapCanvas.facePoint(pos, facing, 0.0625);
            Vec3d back = MapCanvas.facePoint(pos, facing, 0);
            double inset = 0.0625;

            boolean onX = facing.getAxis() == Direction.Axis.X;
            boolean onY = facing.getAxis() == Direction.Axis.Y;
            boolean onZ = facing.getAxis() == Direction.Axis.Z;

            event.renderer.box(
                onX ? Math.min(front.x, back.x) : pos.getX() + inset,
                onY ? Math.min(front.y, back.y) : pos.getY() + inset,
                onZ ? Math.min(front.z, back.z) : pos.getZ() + inset,
                onX ? Math.max(front.x, back.x) : pos.getX() + 1 - inset,
                onY ? Math.max(front.y, back.y) : pos.getY() + 1 - inset,
                onZ ? Math.max(front.z, back.z) : pos.getZ() + 1 - inset,
                lines, sides, shapeMode.get(), 0);
        }
    }

    @EventHandler
    private void onRender2D(Render2DEvent event) {
        if (!render.get() || labels.get() == LabelMode.None) return;
        if (!canvas.isDefined() || mc.player == null || mc.options.hudHidden) return;

        Direction facing = canvas.facing();
        double maxDistSq = renderDistance.get() * renderDistance.get();
        Vec3d eye = mc.player.getEyePos();
        TextRenderer textRenderer = TextRenderer.get();

        for (MapCanvas.Cell cell : canvas.cells()) {
            if (cell.filled() && !showPlaced.get()) continue;
            if (Vec3d.ofCenter(cell.pos).squaredDistanceTo(eye) > maxDistSq) continue;

            String text = labelFor(cell);
            if (text.isEmpty()) continue;

            // Nudged out of the wall so the billboard is not swallowed by the block the frame hangs on.
            Vec3d world = MapCanvas.facePoint(cell.pos, facing, 0.1);
            Vector3d pos = new Vector3d(world.x, world.y, world.z);
            if (!NametagUtils.to2D(pos, labelScale.get(), labelDistanceScaling.get())) continue;

            NametagUtils.begin(pos);
            textRenderer.begin();
            double width = textRenderer.getWidth(text);
            textRenderer.render(text, -width / 2.0, -textRenderer.getHeight() / 2.0, colorFor(cell));
            textRenderer.end();
            NametagUtils.end();
        }
    }

    private Color colorFor(MapCanvas.Cell cell) {
        if (cell.filled()) return placedColor.get();
        if (cell == target) return targetColor.get();
        return cell.slot() >= 0 ? readyColor.get() : missingColor.get();
    }

    private String labelFor(MapCanvas.Cell cell) {
        int base = canvas.indexBase();
        int index = cell.index(canvas.width(), base);
        return switch (labels.get()) {
            case Coords -> cell.label(base);
            // Without a width there are no rows to index along, so fall back rather than print nothing.
            case Index -> index < 0 ? cell.label(base) : String.valueOf(index);
            case Both  -> index < 0 ? cell.label(base) : cell.label(base) + " #" + index;
            case None  -> "";
        };
    }

    // ── status ────────────────────────────────────────────────────────────────

    /** One-line summary for {@code .mp}. */
    public String statusLine() {
        if (!canvas.isDefined()) return "§7no canvas";
        String state = switch (status) {
            case NoCanvas   -> "§7no canvas";
            case NoFrames   -> "§eno frames scanned";
            case Placing    -> "§aplacing";
            case Aiming     -> "§aaiming";
            case OutOfRange -> "§ewalk closer";
            case NoMaps     -> "§cmaps missing";
            case Paused     -> "§epaused";
            case Done       -> "§adone";
        };
        return String.format("%s §7(%d/%d frames)", state, canvas.placedCount(), canvas.cellCount());
    }

    @Override
    public String getInfoString() {
        return canvas.isDefined() ? canvas.placedCount() + "/" + canvas.cellCount() : "no canvas";
    }

    /** How many filled maps are in the main inventory right now — for {@code .mp list}. */
    public static int mapsInInventory() {
        var player = MinecraftClient.getInstance().player;
        if (player == null) return 0;
        int count = 0;
        for (int slot = 0; slot < 36; slot++) {
            if (player.getInventory().getStack(slot).getItem() == Items.FILLED_MAP) count++;
        }
        return count;
    }
}
