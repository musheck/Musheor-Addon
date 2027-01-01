// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.modules.automation;

import net.minecraft.world.level.block.entity.BlockEntityTypes;
import meteordevelopment.meteorclient.events.entity.EntityAddedEvent;
import meteordevelopment.meteorclient.events.entity.EntityRemovedEvent;
import meteordevelopment.meteorclient.events.world.ChunkDataEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.player.ChatUtils;
import meteordevelopment.orbit.EventHandler;
import musheor.compat.VersionHelper;
import musheor.compat.XearoHelper;
import musheor.modules.features.CoordHider;
import musheor.musheor;
import musheor.utils.system.MusheorSystem;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.TheEndGatewayBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import javax.net.ssl.HttpsURLConnection;
import java.io.OutputStream;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.UnknownServiceException;
import java.util.*;
import java.util.concurrent.LinkedBlockingQueue;


public class Dispatcher extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgVisualRange = settings.createGroup("Visual Range");
    private final SettingGroup sgStashes = settings.createGroup("Stashes");
    private final SettingGroup sgPearls = settings.createGroup("Ender Pearls");

    private final Setting<NotificationType> type = sgGeneral.add(new EnumSetting.Builder<NotificationType>()
        .name("notification-type")
        .description("How notifications are being handled")
        .defaultValue(NotificationType.Both)
        .build()
    );

    private final Setting<Integer> minimumDistance = sgGeneral.add(new IntSetting.Builder()
        .name("minimum-distance")
        .description("Minimum distance away from spawn before alerts are sent")
        .defaultValue(1000)
        .sliderRange(0, 10000)
        .build()
    );

    private final Setting<Boolean> allowWebhook = sgGeneral.add(new BoolSetting.Builder()
        .name("webhook")
        .description("Sends notifications over a discord webhook")
        .defaultValue(true)
        .visible(() -> type.get() == NotificationType.Both || type.get() == NotificationType.Webhook)
        .build()
    );

    public final Setting<String> webhookLink = sgGeneral.add(new StringSetting.Builder()
        .name("webhook-link")
        .defaultValue("")
        .visible(() -> (type.get() == NotificationType.Both || type.get() == NotificationType.Webhook) && allowWebhook.get())
        .build()
    );

    public final Setting<Integer> webhookTimeoutMS = sgGeneral.add(new IntSetting.Builder()
        .name("webhook-timeout-MS")
        .description("Timeout for webhook requests in ms, set to 0 to disable, increase when getting rate-limited")
        .defaultValue(350)
        .sliderRange(0, 5000)
        .visible(() -> (type.get() == NotificationType.Both || type.get() == NotificationType.Webhook) && allowWebhook.get())
        .build()
    );

    private final Setting<Boolean> webhookCoords = sgGeneral.add(new BoolSetting.Builder()
        .name("webhook-coords")
        .description("Includes coordinates in webhook message")
        .defaultValue(true)
        .visible(() -> (type.get() == NotificationType.Both || type.get() == NotificationType.Webhook) && allowWebhook.get())
        .build()
    );

    private final Setting<Boolean> allowPing = sgGeneral.add(new BoolSetting.Builder()
        .name("allow-ping")
        .description("Pings a role when a notification is sent")
        .defaultValue(false)
        .visible(() -> (type.get() == NotificationType.Both || type.get() == NotificationType.Webhook) && allowWebhook.get())
        .build()
    );

    public final Setting<String> roleID = sgGeneral.add(new StringSetting.Builder()
        .name("role-ID")
        .defaultValue("")
        .visible(() -> (type.get() == NotificationType.Both || type.get() == NotificationType.Webhook) && allowWebhook.get() && allowPing.get())
        .build()
    );

    private final Setting<Boolean> allowCreateWaypoints = sgGeneral.add(new BoolSetting.Builder()
        .name("create-waypoints")
        .description("Creates xaeros minimap waypoints")
        .defaultValue(false)
        .onChanged(value -> { if (XearoHelper.isLoaded()) XearoHelper.get().updateWaypointSettings(); })
        .visible(XearoHelper::isLoaded)
        .build()
    );

    // will fuck around with this later
    private final Setting<Boolean> trackSigns = sgGeneral.add(new BoolSetting.Builder()
        .name("record-signs")
        .description("Alerts and records signs and their text")
        .defaultValue(true)
        .visible(() -> false)
        .build()
    );

    private final Setting<Boolean> playSound = sgGeneral.add(new BoolSetting.Builder()
        .name("play-sound")
        .description("Plays a sound when dispatch event is triggered")
        .defaultValue(true)
        .visible(() -> type.get() == NotificationType.Both || type.get() == NotificationType.Chat)
        .build()
    );

    // Visual Range
    private final Setting<Boolean> visualRangeAlerts = sgVisualRange.add(new BoolSetting.Builder()
        .name("visual-range-alerts")
        .description("Sends an alert when a player enters or leaves visual range")
        .defaultValue(true)
        .build()
    );

    private final Setting<VisualRangeType> visualRangeType = sgVisualRange.add(new EnumSetting.Builder<VisualRangeType>()
        .name("visual-range-type")
        .description("Choose what type of visual range alerts you want to receive")
        .defaultValue(VisualRangeType.Enter)
        .visible(visualRangeAlerts::get)
        .build()
    );

    private final Setting<Boolean> webhookVisualRange = sgVisualRange.add(new BoolSetting.Builder()
        .name("webhook-visual-range")
        .description("Sends visual range alerts over discord webhook")
        .defaultValue(true)
        .visible(() -> (type.get() == NotificationType.Both || type.get() == NotificationType.Webhook) && allowWebhook.get() && visualRangeAlerts.get())
        .build()
    );

    private final Setting<Boolean> waypointVisualRange = sgVisualRange.add(new BoolSetting.Builder()
        .name("waypoint-visual-range")
        .description("Creates a xaero waypoint when a player enters or leaves visual range")
        .defaultValue(true)
        .visible(() -> visualRangeAlerts.get() && allowCreateWaypoints.get())
        .build()
    );

    private final Setting<Boolean> pingVisualRange = sgVisualRange.add(new BoolSetting.Builder()
        .name("ping-visual-range")
        .description("Pings a discord role when a player enters or leaves visual range")
        .defaultValue(false)
        .visible(() -> (type.get() == NotificationType.Both || type.get() == NotificationType.Webhook) && allowWebhook.get() && visualRangeAlerts.get() && allowPing.get())
        .build()
    );

    // Stashes and POI tracking
    private final Setting<Boolean> stashAlerts = sgStashes.add(new BoolSetting.Builder()
        .name("stash-alerts")
        .description("Sends an alert when a stash or unnatural blocks are found")
        .defaultValue(true)
        .build()
    );

    private final Setting<List<BlockEntityType<?>>> containerTypes = sgStashes.add(new StorageBlockListSetting.Builder()
        .name("container-list")
        .description("List of container blocks to track or search for")
        .defaultValue(StorageBlockListSetting.STORAGE_BLOCKS)
        .visible(stashAlerts::get)
        .build()
    );

    private final Setting<Integer> containerThreshold = sgStashes.add(new IntSetting.Builder()
        .name("container-threshold")
        .description("How many containers need to be in visual range before an alert is sent")
        .defaultValue(8)
        .sliderRange(1, 64)
        .visible(stashAlerts::get)
        .build()
    );

    private final Setting<List<BlockEntityType<?>>> singleContainerType = sgStashes.add(new StorageBlockListSetting.Builder()
        .name("instant-hit-list")
        .description("List of container blocks to track or search for, when a single one is found it will alert")
        .defaultValue(BlockEntityTypes.SHULKER_BOX)
        .visible(stashAlerts::get)
        .build()
    );

    private final Setting<Boolean> webhookStash = sgStashes.add(new BoolSetting.Builder()
        .name("webhook-stash-alerts")
        .description("Sends visual range alerts over discord webhook")
        .defaultValue(true)
        .visible(() -> (type.get() == NotificationType.Both || type.get() == NotificationType.Webhook) && allowWebhook.get() && stashAlerts.get())
        .build()
    );

    private final Setting<Boolean> waypointStash = sgStashes.add(new BoolSetting.Builder()
        .name("waypoint-stash")
        .description("Creates a xaero waypoint when a stash is found")
        .defaultValue(true)
        .visible(() -> stashAlerts.get() && allowCreateWaypoints.get())
        .build()
    );

    private final Setting<Boolean> pingStash = sgStashes.add(new BoolSetting.Builder()
        .name("ping-stash-alerts")
        .description("Pings a discord role when a player enters or leaves visual range")
        .defaultValue(false)
        .visible(() -> (type.get() == NotificationType.Both || type.get() == NotificationType.Webhook) && allowWebhook.get() && stashAlerts.get() && allowPing.get())
        .build()
    );

    private final Setting<Boolean> illegalBedrockAlerts = sgStashes.add(new BoolSetting.Builder()
        .name("illegal-bedrock")
        .description("Sends an alert when illegal bedrock is found")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> waypointIllegalBedrock = sgStashes.add(new BoolSetting.Builder()
        .name("waypoint-illegal-bedrock")
        .description("Creates a xaero waypoint when illegal bedrock is found")
        .defaultValue(true)
        .visible(() -> illegalBedrockAlerts.get() && allowCreateWaypoints.get())
        .build()
    );

    // Pearls and stasis chambers
    private final Setting<Boolean> pearlAlerts = sgPearls.add(new BoolSetting.Builder()
        .name("pearl-alerts")
        .description("Sends an alert when an enderpearl or stasis-chamber is found")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> webhookPearl = sgPearls.add(new BoolSetting.Builder()
        .name("webhook-pearl-alerts")
        .description("Sends a pearl alerts over discord webhook")
        .defaultValue(true)
        .visible(() -> (type.get() == NotificationType.Both || type.get() == NotificationType.Webhook) && allowWebhook.get() && pearlAlerts.get())
        .build()
    );

    private final Setting<Boolean> waypointPearl = sgPearls.add(new BoolSetting.Builder()
        .name("waypoint-pearl")
        .description("Creates a xaero waypoint when an enderpearl is found")
        .defaultValue(true)
        .visible(() -> pearlAlerts.get() && allowCreateWaypoints.get())
        .build()
    );

    private final Setting<Boolean> pingPearl = sgPearls.add(new BoolSetting.Builder()
        .name("ping-pearl-alerts")
        .description("Pings a discord role when a pearl or stasis chamber is found")
        .defaultValue(false)
        .visible(() -> (type.get() == NotificationType.Both || type.get() == NotificationType.Webhook) && allowWebhook.get() && pearlAlerts.get() && allowPing.get())
        .build()
    );

    private final Map<Integer, Vec3> pearlPosMap = new HashMap<>();
    private final Map<Long, List<Vec3>> pendingPearls = new HashMap<>(); // chunkKey -> positions
    private final Set<Long> scannedChunks = new HashSet<>();
    private long pearlFlushTime = 0;
    private static final long PEARL_DEBOUNCE_MS = 2000; // wait 1.5s after last pearl before sending
    private Object lastWaypointSetHandle = null; // opaque handle saved/restored via XearoHelper
    private final LinkedBlockingQueue<String> webhookQueue = new LinkedBlockingQueue<>();
    private Thread webhookWorker;

    public Dispatcher() {
        super(musheor.AUTOMATION, "dispatcher", "Records specific data and notifies the player in chat or through a discord webhook");
    }

    @Override
    public void onActivate() {
        if (mc.player == null || mc.level == null) return;
        if (XearoHelper.isLoaded()) {
            lastWaypointSetHandle = XearoHelper.get().getCurrentWaypointSetHandle();
            if (lastWaypointSetHandle != null) XearoHelper.get().setWaypointSet("Dispatcher");
        }
        webhookWorker = new Thread(() -> {
            while (!Thread.currentThread().isInterrupted()) {
                try {
                    String json = webhookQueue.take();
                    sendWebhookRequest(webhookLink.get(), json);
                    int timeout = webhookTimeoutMS.get();
                    if (timeout > 0) Thread.sleep(timeout);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        });
        webhookWorker.setDaemon(true);
        webhookWorker.start();
    }

    @Override
    public void onDeactivate() {
        scannedChunks.clear();
        pendingPearls.clear();
        pearlPosMap.clear();
        webhookQueue.clear();
        if (webhookWorker != null) {
            webhookWorker.interrupt();
            webhookWorker = null;
        }
        if (XearoHelper.isLoaded()) XearoHelper.get().restoreWaypointSet(lastWaypointSetHandle);
    }

    @EventHandler
    private void onChunkLoad(ChunkDataEvent event) {
        if (mc.player == null || mc.level == null) return;
        if (!stashAlerts.get()) return;
        Vec3 playerPos = VersionHelper.get().getPlayerPos();
        if (Math.abs(playerPos.x) < minimumDistance.get() || Math.abs(playerPos.z) < minimumDistance.get()) return;

        LevelChunk chunk = event.chunk();
        long chunkKey = ChunkPos.pack(chunk.getPos().x(), chunk.getPos().z());

        if (!scannedChunks.add(chunkKey)) return;

        scanChunk(chunk.getPos());
    }

    @EventHandler
    private void onEnterVisualRange(EntityAddedEvent event) {
        if (mc.player == null || mc.level == null) return;
        Vec3 playerPos = VersionHelper.get().getPlayerPos();
        if (Math.abs(playerPos.x) < minimumDistance.get() || Math.abs(playerPos.z) < minimumDistance.get()) return;

        if (visualRangeAlerts.get() && visualRangeType.get() != VisualRangeType.Leave && event.entity.getUUID() != mc.player.getUUID()) {
            if (event.entity instanceof Player player) {
                if (type.get() == NotificationType.Both || type.get() == NotificationType.Chat) {
                    if (Modules.get().get(CoordHider.class).isActive()) {
                        ChatUtils.sendMsg(player.getId() + 100, ChatFormatting.GRAY, "(highlight)%s(default) has entered visual range!", player.getName().getString());
                    } else
                        ChatUtils.sendMsg(player.getId() + 100, ChatFormatting.GRAY, "(highlight)%s(default) has entered visual range at %d, %d, %d!", player.getName().getString(), player.getBlockX(), player.getBlockY(), player.getBlockZ());
                }

                if (allowWebhook.get() && webhookVisualRange.get() && !webhookLink.get().isEmpty()) {
                    String pos = webhookCoords.get() ? String.format("||%d, %d, %d||", player.getBlockX(), player.getBlockY(), player.getBlockZ()) : "";
                    sendWebhookEmbed("Visual Range", player.getName().getString() + " has entered visual range!\n" +
                        pos, 0xFF5555, pingVisualRange.get() && allowPing.get());
                }

                if (allowCreateWaypoints.get() && waypointVisualRange.get() && XearoHelper.isLoaded()) {
                    XearoHelper.get().addWaypointToCurrent("VisualRange E: " + player.getName().getString(), "P", VersionHelper.get().getPlayerPos(), XearoHelper.WaypointColorHint.WHITE);
                }

                if (playSound.get()) mc.level.playSound(mc.player, mc.player, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.AMBIENT, 3.0F, 1.0F);
            }
        }

        if (pearlAlerts.get() && event.entity instanceof ThrownEnderpearl pearlEntity) {
            if (!pearlPosMap.containsKey(pearlEntity.getId())) {
                Vec3 pos = new Vec3(pearlEntity.getX(), pearlEntity.getY(), pearlEntity.getZ());
                pearlPosMap.put(pearlEntity.getId(), pos);

                // Group by chunk
                long chunkKey = ((int)(pearlEntity.getX()) >> 4) * 1000000L + ((int)(pearlEntity.getZ()) >> 4);
                pendingPearls.computeIfAbsent(chunkKey, k -> new java.util.ArrayList<>()).add(pos);
                pearlFlushTime = System.currentTimeMillis() + PEARL_DEBOUNCE_MS;
            }
        }
    }

    @EventHandler
    private void onLeaveVisualRange(EntityRemovedEvent event) {
        if (mc.player == null || mc.level == null) return;
        Vec3 playerPos = VersionHelper.get().getPlayerPos();
        if (Math.abs(playerPos.x) < minimumDistance.get() || Math.abs(playerPos.z) < minimumDistance.get()) return;

        if (visualRangeAlerts.get() && visualRangeType.get() != VisualRangeType.Enter && event.entity.getUUID() != mc.player.getUUID()) {
            if (event.entity instanceof Player player) {
                if (type.get() == NotificationType.Both || type.get() == NotificationType.Chat) {
                    if (Modules.get().get(CoordHider.class).isActive()) {
                        ChatUtils.sendMsg(player.getId() + 100, ChatFormatting.GRAY, "(highlight)%s(default) has left visual range!", player.getName().getString());
                    } else
                        ChatUtils.sendMsg(player.getId() + 100, ChatFormatting.GRAY, "(highlight)%s(default) has left visual range at %d, %d, %d!", player.getName().getString(), player.getBlockX(), player.getBlockY(), player.getBlockZ());
                }
                if (allowWebhook.get() && webhookVisualRange.get() && !webhookLink.get().isEmpty()) {
                    String pos = webhookCoords.get() ? String.format("||%d, %d, %d||", player.getBlockX(), player.getBlockY(), player.getBlockZ()) : "";
                    sendWebhookEmbed("Visual Range", player.getName().getString() + " has left visual range!\n" + pos, 0x822B2B, pingVisualRange.get() && allowPing.get());
                }

                if (allowCreateWaypoints.get() && waypointVisualRange.get() && XearoHelper.isLoaded()) {
                    XearoHelper.get().addWaypointToCurrent("VisualRange L: " + player.getName().getString(), "P", VersionHelper.get().getPlayerPos(), XearoHelper.WaypointColorHint.WHITE);
                }

                if (playSound.get()) mc.level.playSound(mc.player, mc.player, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.AMBIENT, 3.0F, 1.0F);
            }
        }
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (pendingPearls.isEmpty() || System.currentTimeMillis() < pearlFlushTime) return;

        for (Map.Entry<Long, List<Vec3>> entry : pendingPearls.entrySet()) {
            List<Vec3> pearls = entry.getValue();
            Vec3 first = pearls.getFirst();
            int count = pearls.size();

            if (count == 1) {
                if (type.get() == NotificationType.Both || type.get() == NotificationType.Chat) {
                    if (Modules.get().get(CoordHider.class).isActive()) {
                        ChatUtils.sendMsg(0, ChatFormatting.BLUE, "Found an Enderpearl!");
                    } else ChatUtils.sendMsg(0, ChatFormatting.BLUE, "Enderpearl %sfound at [%s%d, %d, %d%s]",
                        ChatFormatting.WHITE, ChatFormatting.GRAY, (int) first.x, (int) first.y, (int) first.z, ChatFormatting.WHITE);
                }
            } else {
                if (Modules.get().get(CoordHider.class).isActive()) {
                    ChatUtils.sendMsg(0, ChatFormatting.BLUE, "Found %d Enderpearls!", count);
                } else ChatUtils.sendMsg(0, ChatFormatting.BLUE, "%d Enderpearls %sfound at [%s%d, %d, %d%s]",
                    count, ChatFormatting.WHITE, ChatFormatting.GRAY, (int) first.x, (int) first.y, (int) first.z, ChatFormatting.WHITE);
            }

            if (allowWebhook.get() && webhookPearl.get() && !webhookLink.get().isEmpty()) {
                String pos = webhookCoords.get() ? String.format("||%d, %d, %d||", (int)first.x, (int)first.y, (int)first.z) : "";
                sendWebhookEmbed("Pearl Detected",
                    "Found " + count + " enderpearls!\n" + pos,
                    0x5555FF,
                    pingPearl.get() && allowPing.get()
                );
            }

            if (allowCreateWaypoints.get() && waypointPearl.get() && XearoHelper.isLoaded()) {
                XearoHelper.get().addWaypointToCurrent("Pearls: " + count, "P", first, XearoHelper.WaypointColorHint.BLUE);
            }
        }
        pendingPearls.clear();
    }

    private void scanChunk(net.minecraft.world.level.ChunkPos chunkPos) {
        if (mc.level == null || mc.player == null) return;
        Vec3 playerPos = VersionHelper.get().getPlayerPos();
        if (Math.abs(playerPos.x) < minimumDistance.get() || Math.abs(playerPos.z) < minimumDistance.get()) return;

        LevelChunk chunk = mc.level.getChunk(chunkPos.x(), chunkPos.z());
        MusheorSystem.debug("[DEBUG] Scanning chunk " + chunkPos.x() + ", " + chunkPos.z() + " - block entities: " + chunk.getBlockEntities().size());

        // --- Container scanning ---
        Map<BlockEntityType<?>, Integer> foundContainers = new HashMap<>();
        boolean foundSingleAlert = false;
        BlockPos firstContainerPos = null;

        for (Map.Entry<BlockPos, BlockEntity> entry : chunk.getBlockEntities().entrySet()) {
            BlockEntity be = entry.getValue();
            BlockPos pos = entry.getKey();

            boolean isThresholdContainer = containerTypes.get().contains(be.getType());
            boolean isSingleContainer = singleContainerType.get().contains(be.getType());

            if (isThresholdContainer || isSingleContainer) {
                foundContainers.merge(be.getType(), 1, Integer::sum);
                if (firstContainerPos == null) firstContainerPos = pos;
            }

            if (isSingleContainer) foundSingleAlert = true;
        }

        int totalThresholdContainers = containerTypes.get().isEmpty() ? 0 :
            foundContainers.entrySet().stream()
                .filter(e -> containerTypes.get().contains(e.getKey()))
                .mapToInt(Map.Entry::getValue)
                .sum();

        boolean thresholdMet = !containerTypes.get().isEmpty() && totalThresholdContainers >= containerThreshold.get();

        if ((thresholdMet || foundSingleAlert) && firstContainerPos != null) {
            // Build a summary of what was found
            StringBuilder summary = new StringBuilder();
            for (Map.Entry<BlockEntityType<?>, Integer> entry : foundContainers.entrySet()) {
                String name = net.minecraft.core.registries.BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(entry.getKey()).toString().replace("minecraft:", "");
                summary.append("**[").append(entry.getValue()).append("x]** ").append(name).append("\n");
            }

            int totalContainers = foundContainers.values().stream().mapToInt(Integer::intValue).sum();
            String blockCoords = String.format("|%d, %d, %d|", firstContainerPos.getX(), firstContainerPos.getY(), firstContainerPos.getZ());
            String description = summary.toString().trim() + "\n||" + blockCoords + "||";

            if (type.get() == NotificationType.Both || type.get() == NotificationType.Chat) {
                if (Modules.get().get(CoordHider.class).isActive()) {
                    ChatUtils.sendMsg(0, ChatFormatting.WHITE, "Stash found! %s- %s%d containers", ChatFormatting.WHITE, ChatFormatting.AQUA, totalContainers);
                } else ChatUtils.sendMsg(0, ChatFormatting.WHITE, "Stash found at %s%d, %d, %d %s- %s%d containers",
                    ChatFormatting.GRAY, firstContainerPos.getX(), firstContainerPos.getY(), firstContainerPos.getZ(),
                    ChatFormatting.WHITE, ChatFormatting.AQUA, totalContainers);
            }

            if (allowWebhook.get() && webhookStash.get() && !webhookLink.get().isEmpty()) {
                sendWebhookEmbed("GOLD GOLD GOLD", description, 0xFFBB33, pingStash.get() && allowPing.get());
            }

            if (allowCreateWaypoints.get() && waypointStash.get() && XearoHelper.isLoaded()) {
                XearoHelper.get().addWaypointToCurrent("Stash: " + totalContainers, "S", Vec3.atLowerCornerOf(firstContainerPos), XearoHelper.WaypointColorHint.GOLD);
            }
        }

        // --- Illegal bedrock scanning ---
        if (!illegalBedrockAlerts.get()) return;

        boolean isOverworld = mc.level.dimension() == Level.OVERWORLD;
        boolean isNether = mc.level.dimension() == Level.NETHER;
        boolean isEnd = mc.level.dimension() == Level.END;

        // Check for end gateways in this chunk first — if present, skip bedrock check entirely
        if (isEnd) {
            for (BlockEntity be : chunk.getBlockEntities().values()) {
                if (be instanceof TheEndGatewayBlockEntity) return;
            }
        }

        BlockPos illegalPos = null;

        for (int x = chunkPos.getMinBlockX(); x <= chunkPos.getMaxBlockX(); x++) {
            for (int z = chunkPos.getMinBlockZ(); z <= chunkPos.getMaxBlockZ(); z++) {
                int minY = mc.level.getMinY();
                int maxY = mc.level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                for (int y = minY; y < maxY; y++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (mc.level.getBlockState(pos).getBlock() != Blocks.BEDROCK) continue;

                    boolean illegal = false;
                    if (isOverworld && y > 5) illegal = true;
                    else if (isNether && y > 5 && y < 122) illegal = true;
                    else if (isEnd) illegal = true; // gateways already filtered above

                    if (illegal) {
                        illegalPos = pos;
                        break;
                    }
                }
                if (illegalPos != null) break;
            }
            if (illegalPos != null) break;
        }

        if (illegalPos != null) {
            String pos = webhookCoords.get() ? String.format("|%d, %d, %d|", illegalPos.getX(), illegalPos.getY(), illegalPos.getZ()) : "";
            if (type.get() == NotificationType.Both || type.get() == NotificationType.Chat) {
                if (Modules.get().get(CoordHider.class).isActive()) {
                    ChatUtils.sendMsg(0, ChatFormatting.RED, "Illegal bedrock found!");
                } else
                    ChatUtils.sendMsg(0, ChatFormatting.RED, "Illegal bedrock found at %s%d, %d, %d", ChatFormatting.GRAY, illegalPos.getX(), illegalPos.getY(), illegalPos.getZ());
            }

            if (allowWebhook.get() && webhookStash.get() && !webhookLink.get().isEmpty()) {
                sendWebhookEmbed("Illegal Bedrock", "**Found illegal bedrock**!!\n" + pos, 0xFF00FF, pingStash.get() && allowPing.get());
            }

            if (allowCreateWaypoints.get() && waypointIllegalBedrock.get() && XearoHelper.isLoaded()) {
                XearoHelper.get().addWaypointToCurrent("Illegal Bedrock", "B", Vec3.atLowerCornerOf(illegalPos), XearoHelper.WaypointColorHint.RED);
            }
        }
    }

    private void sendWebhookEmbed(String title, String description, int color, boolean pingRole) {
        String content = (pingRole && allowPing.get() && !roleID.get().isEmpty())
            ? "\"content\": \"<@&" + roleID.get() + ">\","
            : "";
        String json = "{" + content + "\"embeds\": [{" +
            "\"title\": \"" + title.replace("\"", "\\\"") + "\"," +
            "\"description\": \"" + description.replace("\"", "\\\"").replace("\n", "\\n") + "\"," +
            "\"color\": " + color +
            "}]}";
        webhookQueue.offer(json);
    }

    private static void sendWebhookRequest(String webhookURL, String json) {
        try {
            URL url = new URL(webhookURL);
            HttpsURLConnection connection = (HttpsURLConnection) url.openConnection();
            connection.addRequestProperty("Content-Type", "application/json");
            connection.addRequestProperty("User-Agent", "Mozilla");
            connection.setDoOutput(true);
            connection.setRequestMethod("POST");
            OutputStream stream = connection.getOutputStream();
            stream.write(json.getBytes());
            stream.flush();
            stream.close();
            connection.getInputStream().close();
            connection.disconnect();
        }
        catch (MalformedURLException | UnknownServiceException ignored) {}
        catch (Exception e) { e.printStackTrace(); }
    }

    private enum NotificationType {
        Chat,
        Webhook,
        Both
    }

    private enum VisualRangeType {
        Enter,
        Leave,
        Both
    }
}
