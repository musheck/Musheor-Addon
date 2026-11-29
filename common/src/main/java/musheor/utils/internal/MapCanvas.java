// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils.internal;

import musheor.utils.WorldUtils;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.decoration.ItemFrameEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.Vec3i;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The item-frame grid a mapart gets placed into, plus the bookkeeping that turns the NAMES of the maps in
 * the inventory into positions on that grid.
 *
 * The canvas is defined by one frame — the mapart's (0,0) corner — and which corner that frame is
 * ({@link Origin}). Everything else is derived: the plane comes from the frame's facing, and the two grid
 * axes from the facing and the origin corner, so the user only ever has to point at one frame.
 *
 * Owned state is client-side only and deliberately NOT persisted: a canvas is a handful of frames in front
 * of the player for as long as they are standing there, and a stale one loaded from disk in the wrong world
 * would silently place maps into someone else's wall.
 *
 * This class is state and geometry only — {@code MapPlacer} does the placing and the rendering, and
 * {@code MapPlacerCommand} is what the user configures it through.
 */
public class MapCanvas {

    private static final MinecraftClient mc = MinecraftClient.getInstance();
    private static final MapCanvas INSTANCE = new MapCanvas();

    public static MapCanvas get() { return INSTANCE; }

    /** Which corner of the mapart the origin frame is, i.e. what direction row 1 lies in from row 0. */
    public enum Origin {
        /** (0,0) top-left — rows run DOWN, so higher y is lower on the wall. */
        TopLeft,
        /** (0,0) bottom-left — rows run UP, so higher y is higher on the wall. */
        BottomLeft
    }

    /** Sentinel for "this name does not land on any cell of the canvas". */
    private static final long NO_CELL = Long.MIN_VALUE;

    // ── canvas definition ─────────────────────────────────────────────────────

    private Origin origin = Origin.TopLeft;
    private BlockPos originPos;      // attachedBlockPos of the origin frame — the block cell it occupies
    private Direction facing;        // the way the frames face, i.e. out of the wall toward the viewer
    private Direction colDir;        // +1 column: to the viewer's right
    private Direction rowDir;        // +1 row: down for TopLeft, up for BottomLeft

    /** Mapart size in frames. 0 means "unbounded" — scan takes every aligned frame it can see. */
    private int width;
    private int height;

    /** What the first coordinate in a map's name counts from: 0 or 1. */
    private int indexBase;

    private final Map<Long, Cell> cells = new LinkedHashMap<>();

    /** Names of filled maps in the inventory that do not land on any cell — shown by {@code .mp list}. */
    private final List<String> unmatched = new ArrayList<>();

    // ── cells ─────────────────────────────────────────────────────────────────

    /** One frame of the canvas. Identified by its grid position, anchored to its block cell. */
    public static final class Cell {
        public final int col;
        public final int row;
        /** The frame's {@code attachedBlockPos} — stable while the entity itself comes and goes. */
        public final BlockPos pos;

        /** Entity id of the frame, refreshed by {@link MapCanvas#scan()}. -1 until one is seen. */
        private int entityId = -1;
        /** Whether the frame already holds something. Kept from the last time the frame was loaded. */
        private boolean filled;
        /** Inventory slot of the map that belongs here, or -1 when we are not carrying it. */
        private int slot = -1;
        /** Tick of the last interact we sent at this cell, or {@link #NEVER}. See {@link #cooling}. */
        private int attemptedAt = NEVER;

        /** No interact has ever been sent at this cell. */
        private static final int NEVER = Integer.MIN_VALUE;

        private Cell(int col, int row, BlockPos pos) {
            this.col = col;
            this.row = row;
            this.pos = pos;
        }

        public boolean filled() { return filled; }
        public int slot()       { return slot; }

        public void markAttempted(int tick) { attemptedAt = tick; }

        public void clearAttempt() { attemptedAt = NEVER; }

        /**
         * Whether this cell is still inside its retry cooldown, i.e. we have sent an interact at it and the
         * server has not had long enough to show the map in the frame yet.
         *
         * The comparison lives here rather than at the call site because {@link #NEVER} does not survive
         * being subtracted: {@code tick - Integer.MIN_VALUE} overflows for every tick >= 0 and lands on a
         * large NEGATIVE number, which reads as "attempted a moment ago" and silently skips the cell for
         * good. So the sentinel is tested for, never arithmetic'd.
         *
         * A negative elapsed is treated as not cooling for the same family of reasons: the module's tick
         * counter restarts from zero every time it is activated, which leaves marks from an earlier run
         * sitting in the future.
         */
        public boolean cooling(int tick, int timeout) {
            if (attemptedAt == NEVER) return false;
            int elapsed = tick - attemptedAt;
            return elapsed >= 0 && elapsed < timeout;
        }

        /** The live frame entity, or null while it is out of entity-tracking range. */
        public ItemFrameEntity frame() {
            if (mc.world == null || entityId < 0) return null;
            Entity entity = mc.world.getEntityById(entityId);
            return entity instanceof ItemFrameEntity frame && frame.isAlive() ? frame : null;
        }

        /** "0,4" — the grid position as the user wrote it in the map's name, i.e. with the index base back on. */
        public String label(int indexBase) {
            return (col + indexBase) + "," + (row + indexBase);
        }

        /** Row-major index of this cell, or -1 when the canvas has no width to lay rows out with. */
        public int index(int width, int indexBase) {
            return width > 0 ? row * width + col + indexBase : -1;
        }
    }

    // ── definition ────────────────────────────────────────────────────────────

    public boolean isDefined() { return originPos != null && facing != null; }

    /**
     * Makes {@code frame} the mapart's (0,0) corner and derives the grid axes from it.
     *
     * For a frame on a wall the axes fall out of the facing alone: the viewer looks along the facing's
     * opposite, so their right hand points {@code facing.rotateYCounterclockwise()}, and rows run down the
     * wall (or up, for a bottom-left origin).
     *
     * A frame lying flat — a floor or ceiling mapart — has no such "up", so the direction the player is
     * facing when they set the origin stands in for it: rows run away from them, columns to their right.
     * That is why the origin has to be set while standing at the mapart rather than from across the world.
     *
     * Any previously scanned cells are dropped: they were positions on a different grid.
     */
    public void setOrigin(ItemFrameEntity frame, Origin origin, float playerYaw) {
        this.origin = origin;
        this.originPos = frame.getAttachedBlockPos();
        this.facing = frame.getHorizontalFacing();

        if (facing.getAxis().isVertical()) {
            Direction away = WorldUtils.getFacingDirection(playerYaw, 0f);
            this.rowDir = origin == Origin.TopLeft ? away : away.getOpposite();
            this.colDir = rowDir.rotateYClockwise();
            // A ceiling mapart is read from below, which mirrors the columns the same way a mirror does.
            if (facing == Direction.DOWN) this.colDir = colDir.getOpposite();
        } else {
            this.colDir = facing.rotateYCounterclockwise();
            this.rowDir = origin == Origin.TopLeft ? Direction.DOWN : Direction.UP;
        }

        cells.clear();
        unmatched.clear();
    }

    public void clear() {
        originPos = null;
        facing = null;
        colDir = null;
        rowDir = null;
        cells.clear();
        unmatched.clear();
    }

    public Origin origin()     { return origin; }
    public BlockPos originPos(){ return originPos; }
    public Direction facing()  { return facing; }
    public Direction colDir()  { return colDir; }
    public Direction rowDir()  { return rowDir; }
    public int width()         { return width; }
    public int height()        { return height; }
    public int indexBase()     { return indexBase; }

    /** Constrains the scan to a {@code width} x {@code height} mapart. 0 for either axis lifts that limit. */
    public void setSize(int width, int height) {
        this.width = Math.max(0, width);
        this.height = Math.max(0, height);
        // Cells outside the new bounds are no longer ours to place into.
        cells.values().removeIf(cell ->
            (this.width  > 0 && cell.col >= this.width) ||
            (this.height > 0 && cell.row >= this.height));
    }

    public void setIndexBase(int indexBase) { this.indexBase = indexBase; }

    // ── scanning ──────────────────────────────────────────────────────────────

    /**
     * Collects every loaded item frame that lies on the canvas — same facing, same plane, at or past the
     * origin along both grid axes — and refreshes the entity id and fill state of the ones already known.
     *
     * Frames outside entity-tracking range simply are not there yet, so this is safe (and worth) calling
     * repeatedly as the player walks the wall: cells already found keep their position and their last known
     * fill state, and new ones join as they load.
     *
     * @return how many cells the canvas holds afterwards
     */
    public int scan() {
        if (!isDefined() || mc.world == null) return cells.size();

        for (Entity entity : mc.world.getEntities()) {
            if (!(entity instanceof ItemFrameEntity frame)) continue;
            if (frame.getHorizontalFacing() != facing) continue;

            Vec3i delta = frame.getAttachedBlockPos().subtract(originPos);
            if (dot(delta, facing) != 0) continue;   // a parallel wall behind or in front of ours

            int col = dot(delta, colDir);
            int row = dot(delta, rowDir);
            if (col < 0 || row < 0) continue;
            if (width  > 0 && col >= width ) continue;
            if (height > 0 && row >= height) continue;

            Cell cell = cells.computeIfAbsent(key(col, row), k -> new Cell(col, row, frame.getAttachedBlockPos()));
            cell.entityId = frame.getId();
            cell.filled = !frame.getHeldItemStack().isEmpty();
        }

        return cells.size();
    }

    /**
     * Forgets every retry cooldown.
     *
     * Called when the module starts, because its tick counter restarts from zero there and marks left over
     * from an earlier run would otherwise sit in the future of the new one.
     */
    public void clearAttempts() {
        for (Cell cell : cells.values()) cell.clearAttempt();
    }

    /** Re-reads the fill state of every loaded cell. Cheap enough to run every tick. */
    public void refresh() {
        for (Cell cell : cells.values()) {
            ItemFrameEntity frame = cell.frame();
            if (frame != null) cell.filled = !frame.getHeldItemStack().isEmpty();
        }
    }

    public Collection<Cell> cells() { return cells.values(); }

    public int cellCount()  { return cells.size(); }
    public long placedCount(){ return cells.values().stream().filter(c -> c.filled).count(); }
    public boolean complete() { return !cells.isEmpty() && cells.values().stream().allMatch(c -> c.filled); }

    /** Cells still waiting for a map, nearest to the player first. */
    public List<Cell> pending() {
        List<Cell> pending = new ArrayList<>();
        for (Cell cell : cells.values()) if (!cell.filled) pending.add(cell);
        if (mc.player != null) {
            Vec3d eye = mc.player.getEyePos();
            pending.sort(Comparator.comparingDouble(cell -> Vec3d.ofCenter(cell.pos).squaredDistanceTo(eye)));
        }
        return pending;
    }

    // ── map names -> cells ────────────────────────────────────────────────────

    /**
     * Matches the filled maps in the inventory against the canvas, writing the slot each cell's map sits in.
     *
     * Only the 36 main-inventory slots are considered: the map has to reach the hand for the placement, and
     * anything inside a shulker would have to be unpacked first, which is not this module's job.
     */
    public void assignMaps() {
        for (Cell cell : cells.values()) cell.slot = -1;
        unmatched.clear();
        if (mc.player == null) return;

        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = mc.player.getInventory().getStack(slot);
            if (stack.isEmpty() || stack.getItem() != Items.FILLED_MAP) continue;

            String name = stack.getName().getString();
            NameTarget target = parseName(name);
            long key = target == null ? NO_CELL : resolve(target);
            Cell cell = key == NO_CELL ? null : cells.get(key);

            // A map with no cell is worth telling the user about — a typo in the name, a missing .mp size
            // for index-named maps, or simply a map from a different mapart in the same inventory.
            if (cell == null || cell.filled || cell.slot >= 0) {
                if (cell == null) unmatched.add(name);
                continue;
            }
            cell.slot = slot;
        }
    }

    public List<String> unmatched() { return unmatched; }

    /** Where a name says its map goes: an explicit grid position, or a row-major index into the mapart. */
    public sealed interface NameTarget {
        record Grid(int x, int y) implements NameTarget {}
        record Linear(int index) implements NameTarget {}
    }

    // Four digits is more than any mapart needs and keeps a stray id or a year from parsing as a coordinate.
    private static final Pattern NUMBER = Pattern.compile("\\d{1,4}");
    private static final Pattern BRACKETED = Pattern.compile("[(\\[{]([^)\\]}]*)[)\\]}]");

    /**
     * Reads the grid position a mapart's item name encodes.
     *
     * Naming conventions in the wild are not one convention, so the numbers are looked for in order of how
     * much the shape of the name commits to them:
     *
     * <ol>
     *   <li>a bracketed pair — {@code "Bear by musheck, (1, 4)"} -> (1,4). Brackets are only ever there to
     *       set the coordinates apart, so they win over anything else in the name.</li>
     *   <li>a bracketed single — {@code "(4) Hatsune Mike - Mike"} -> index 4. Same reasoning, and it is what
     *       keeps the {@code 2} in {@code "(4) Song 2"} from being read as the second half of a pair.</li>
     *   <li>the LAST two bare numbers — {@code "Clown 0 4"} -> (0,4). Taking them from the end rather than
     *       the start lets the title carry numbers of its own.</li>
     *   <li>a lone bare number -> an index.</li>
     * </ol>
     *
     * A hyphen is never a minus here ({@code "Mike - Mike"}), and mapart coordinates are never negative.
     *
     * @return where the name points, or null when it carries no numbers at all (an unnamed map included)
     */
    public static NameTarget parseName(String name) {
        if (name == null || name.isBlank()) return null;

        Integer bracketedIndex = null;
        Matcher groups = BRACKETED.matcher(name);
        while (groups.find()) {
            List<Integer> nums = numbers(groups.group(1));
            if (nums.size() >= 2) return new NameTarget.Grid(nums.get(0), nums.get(1));
            if (nums.size() == 1 && bracketedIndex == null) bracketedIndex = nums.getFirst();
        }
        if (bracketedIndex != null) return new NameTarget.Linear(bracketedIndex);

        List<Integer> nums = numbers(name);
        if (nums.size() >= 2) return new NameTarget.Grid(nums.get(nums.size() - 2), nums.getLast());
        if (nums.size() == 1) return new NameTarget.Linear(nums.getFirst());
        return null;
    }

    private static List<Integer> numbers(String text) {
        List<Integer> nums = new ArrayList<>();
        Matcher matcher = NUMBER.matcher(text);
        while (matcher.find()) nums.add(Integer.parseInt(matcher.group()));
        return nums;
    }

    /**
     * Turns a parsed name into the key of the cell it belongs in, applying the index base and — for an
     * index-named map — laying the index out row-major across the configured width.
     */
    private long resolve(NameTarget target) {
        int col;
        int row;

        if (target instanceof NameTarget.Grid grid) {
            col = grid.x() - indexBase;
            row = grid.y() - indexBase;
        } else {
            // An index means nothing without a row length to wrap it at, which is what .mp size provides.
            if (width <= 0) return NO_CELL;
            int index = ((NameTarget.Linear) target).index() - indexBase;
            if (index < 0) return NO_CELL;
            col = index % width;
            row = index / width;
        }

        if (col < 0 || row < 0) return NO_CELL;
        if (width  > 0 && col >= width ) return NO_CELL;
        if (height > 0 && row >= height) return NO_CELL;
        return key(col, row);
    }

    /** Describes where {@code name} would place its map, for {@code .mp name}. */
    public String describeName(String name) {
        NameTarget target = parseName(name);
        if (target == null) return "no numbers in the name";
        if (target instanceof NameTarget.Grid grid) return "grid " + grid.x() + "," + grid.y();
        int index = ((NameTarget.Linear) target).index();
        if (width <= 0) return "index " + index + " (needs .mp size to resolve)";
        int n = index - indexBase;
        return "index " + index + " -> grid " + (n % width + indexBase) + "," + (n / width + indexBase);
    }

    // ── geometry ──────────────────────────────────────────────────────────────

    private static long key(int col, int row) {
        return ((long) col << 32) | (row & 0xFFFFFFFFL);
    }

    private static int dot(Vec3i vec, Direction dir) {
        return vec.getX() * dir.getOffsetX() + vec.getY() * dir.getOffsetY() + vec.getZ() * dir.getOffsetZ();
    }

    /**
     * A point on the visible face of a frame in block cell {@code pos}, {@code out} blocks in front of the
     * wall it hangs on.
     *
     * A frame's entity sits 0.46875 from the centre of its cell, pressed against the wall behind it, so
     * {@code out = 0} is the frame itself and anything larger comes toward the viewer.
     */
    public static Vec3d facePoint(BlockPos pos, Direction facing, double out) {
        double depth = 0.46875 - out;
        return Vec3d.ofCenter(pos).add(
            -facing.getOffsetX() * depth,
            -facing.getOffsetY() * depth,
            -facing.getOffsetZ() * depth);
    }

    /**
     * Distance from the player's eye to the nearest point of {@code frame}'s hitbox.
     *
     * The server's own reach check is against the hitbox, not the entity's centre, so measuring it the same
     * way is what keeps the module from sending interacts it knows will be refused — and from holding back
     * on a frame that is actually in reach.
     */
    public static double reachDistance(ItemFrameEntity frame) {
        if (mc.player == null) return Double.MAX_VALUE;
        Vec3d eye = mc.player.getEyePos();
        Box box = frame.getBoundingBox();
        double x = Math.max(box.minX, Math.min(eye.x, box.maxX));
        double y = Math.max(box.minY, Math.min(eye.y, box.maxY));
        double z = Math.max(box.minZ, Math.min(eye.z, box.maxZ));
        return eye.distanceTo(new Vec3d(x, y, z));
    }
}
