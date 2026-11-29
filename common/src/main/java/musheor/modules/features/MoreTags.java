// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.modules.features;

import meteordevelopment.meteorclient.events.entity.EntityAddedEvent;
import meteordevelopment.meteorclient.events.render.Render2DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.Renderer2D;
import meteordevelopment.meteorclient.renderer.text.TextRenderer;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.render.Freecam;
import meteordevelopment.meteorclient.utils.render.NametagUtils;
import meteordevelopment.meteorclient.utils.render.RenderUtils;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import musheor.compat.VersionHelper;
import musheor.musheor;
import musheor.utils.PearlStore;
import musheor.utils.TagUtils;
import net.minecraft.block.TrapdoorBlock;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.ProjectileEntity;
import net.minecraft.entity.projectile.thrown.EnderPearlEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.joml.Vector3d;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.*;
import java.util.List;

public class MoreTags extends Module {

    private final SettingGroup sgPlayer = settings.createGroup("Player");
    private final SettingGroup sgPearl = settings.createGroup("Pearl");

    // ── Player settings ──────────────────────────────────────────────────────

    public final Setting<Boolean> playerTags = sgPlayer.add(new BoolSetting.Builder()
        .name("enabled")
        .description("Show custom nametags above players.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Double> playerTagScale = sgPlayer.add(new DoubleSetting.Builder()
        .name("scale")
        .description("Scale of the player nametag.")
        .defaultValue(1.0)
        .sliderRange(0.5, 3.0)
        .decimalPlaces(1)
        .visible(playerTags::get)
        .build()
    );

    private final Setting<Boolean> playerTagDistanceScaling = sgPlayer.add(new BoolSetting.Builder()
        .name("distance-scaling")
        .description("Scales the nametag based on distance from the player.")
        .defaultValue(false)
        .visible(playerTags::get)
        .build()
    );

    private final Setting<Boolean> ignoreSelf = sgPlayer.add(new BoolSetting.Builder()
        .name("ignore-self")
        .description("Don't render a nametag above your own player.")
        .defaultValue(true)
        .visible(playerTags::get)
        .build()
    );

    private final Setting<NameColorType> nameColorType = sgPlayer.add(new EnumSetting.Builder<NameColorType>()
        .name("name-color")
        .description("How to color the player's name.")
        .defaultValue(NameColorType.Default)
        .visible(playerTags::get)
        .build()
    );

    private final Setting<SettingColor> nameColor = sgPlayer.add(new ColorSetting.Builder()
        .name("name-color-value")
        .defaultValue(new SettingColor(255, 255, 255))
        .visible(() -> playerTags.get() && nameColorType.get() == NameColorType.Color)
        .build()
    );

    private final Setting<SettingColor> nameGradientStart = sgPlayer.add(new ColorSetting.Builder()
        .name("name-gradient-start")
        .defaultValue(new SettingColor(255, 100, 100))
        .visible(() -> playerTags.get() && nameColorType.get() == NameColorType.Gradient)
        .build()
    );

    private final Setting<SettingColor> nameGradientEnd = sgPlayer.add(new ColorSetting.Builder()
        .name("name-gradient-end")
        .defaultValue(new SettingColor(100, 100, 255))
        .visible(() -> playerTags.get() && nameColorType.get() == NameColorType.Gradient)
        .build()
    );

    private final Setting<SettingColor> friendColor = sgPlayer.add(new ColorSetting.Builder()
        .name("friend-color")
        .description("Name color for friends.")
        .defaultValue(new SettingColor(Color.GREEN))
        .visible(playerTags::get)
        .build()
    );

    private final Setting<Boolean> showBackground = sgPlayer.add(new BoolSetting.Builder()
        .name("background")
        .description("Show a background behind the nametag.")
        .defaultValue(true)
        .visible(playerTags::get)
        .build()
    );

    private final Setting<SettingColor> backgroundColor = sgPlayer.add(new ColorSetting.Builder()
        .name("background-color")
        .defaultValue(new SettingColor(0, 0, 0, 160))
        .visible(() -> playerTags.get() && showBackground.get())
        .build()
    );

    private final Setting<Double> backgroundPadding = sgPlayer.add(new DoubleSetting.Builder()
        .name("background-padding")
        .defaultValue(6.0)
        .sliderRange(0.0, 20.0)
        .decimalPlaces(1)
        .visible(() -> playerTags.get() && showBackground.get())
        .build()
    );

    private final Setting<OutlineType> outlineType = sgPlayer.add(new EnumSetting.Builder<OutlineType>()
        .name("outline")
        .defaultValue(OutlineType.Disabled)
        .visible(playerTags::get)
        .build()
    );

    private final Setting<SettingColor> outlineColorPlayer = sgPlayer.add(new ColorSetting.Builder()
        .name("outline-color")
        .defaultValue(new SettingColor(255, 255, 255, 200))
        .visible(() -> playerTags.get() && outlineType.get() == OutlineType.Color)
        .build()
    );

    private final Setting<Double> backgroundRounding = sgPlayer.add(new DoubleSetting.Builder()
        .name("outline-rounding")
        .defaultValue(3.0)
        .sliderRange(0.0, 10.0)
        .decimalPlaces(1)
        .visible(() -> playerTags.get() && outlineType.get() != OutlineType.Disabled)
        .build()
    );

    private final Setting<SettingColor> outlineGradientStart = sgPlayer.add(new ColorSetting.Builder()
        .name("outline-gradient-start")
        .defaultValue(new SettingColor(255, 100, 100))
        .visible(() -> playerTags.get() && outlineType.get() == OutlineType.Gradient)
        .build()
    );

    private final Setting<SettingColor> outlineGradientEnd = sgPlayer.add(new ColorSetting.Builder()
        .name("outline-gradient-end")
        .defaultValue(new SettingColor(100, 100, 255))
        .visible(() -> playerTags.get() && outlineType.get() == OutlineType.Gradient)
        .build()
    );

    private final Setting<DistanceType> distanceType = sgPlayer.add(new EnumSetting.Builder<DistanceType>()
        .name("distance")
        .defaultValue(DistanceType.Auto)
        .visible(playerTags::get)
        .build()
    );

    private final Setting<SettingColor> distanceColor = sgPlayer.add(new ColorSetting.Builder()
        .name("distance-color")
        .defaultValue(new SettingColor(Color.WHITE))
        .visible(() -> playerTags.get() && distanceType.get() == DistanceType.Color)
        .build()
    );

    private final Setting<Boolean> showPlayerSkin = sgPlayer.add(new BoolSetting.Builder()
        .name("show-skin")
        .description("Show the player's face icon next to their name.")
        .defaultValue(true)
        .visible(playerTags::get)
        .build()
    );

    private final Setting<Double> playerSkinScale = sgPlayer.add(new DoubleSetting.Builder()
        .name("skin-scale")
        .defaultValue(1.0)
        .sliderRange(0.5, 3.0)
        .decimalPlaces(1)
        .visible(() -> playerTags.get() && showPlayerSkin.get())
        .build()
    );

    private final Setting<Boolean> showItems = sgPlayer.add(new BoolSetting.Builder()
        .name("show-items")
        .description("Show armor and held items above the nametag.")
        .defaultValue(true)
        .visible(playerTags::get)
        .build()
    );

    private final Setting<Double> itemScale = sgPlayer.add(new DoubleSetting.Builder()
        .name("item-scale")
        .defaultValue(1.0)
        .sliderRange(0.5, 2.0)
        .decimalPlaces(1)
        .visible(() -> playerTags.get() && showItems.get())
        .build()
    );

    private final Setting<Double> rowSpacing = sgPlayer.add(new DoubleSetting.Builder()
        .name("row-spacing")
        .description("Vertical spacing between nametag rows.")
        .defaultValue(2.0)
        .sliderRange(0.0, 10.0)
        .decimalPlaces(1)
        .visible(playerTags::get)
        .build()
    );

    // ── Pearl settings ───────────────────────────────────────────────────────

    private final Setting<PearlRenderingType> renderPearl = sgPearl.add(new EnumSetting.Builder<PearlRenderingType>()
        .name("pearl-rendering")
        .description("Choose whether to render only pearls that have been assigned an owner or render all pearls.")
        .defaultValue(PearlRenderingType.Assigned)
        .build()
    );

    private final Setting<SettingColor> outlineColor = sgPearl.add(new ColorSetting.Builder()
        .name("assigned-rendering-color")
        .description("Outline color of a pearl whose owner has been resolved.")
        .defaultValue(new SettingColor(Color.MAGENTA))
        .visible(() -> renderPearl.get() == PearlRenderingType.Assigned || renderPearl.get() == PearlRenderingType.Both)
        .build()
    );

    private final Setting<SettingColor> unknownColor = sgPearl.add(new ColorSetting.Builder()
        .name("unknown-rendering-color")
        .description("Outline color of a pearl whose owner is still unresolved.")
        .defaultValue(new SettingColor(Color.WHITE))
        .visible(() -> renderPearl.get() == PearlRenderingType.Both)
        .build()
    );

    private final Setting<TagDisplayType> tagDisplay = sgPearl.add(new EnumSetting.Builder<TagDisplayType>()
        .name("tag-display")
        .description("What to display above the pearl.")
        .defaultValue(TagDisplayType.Both)
        .build()
    );

    private final Setting<Boolean> tagDistanceScaling = sgPearl.add(new BoolSetting.Builder()
        .name("tag-distance-scaling")
        .description("Scales the tag automatically based on the distance from the player.")
        .defaultValue(true)
        .visible(() -> tagDisplay.get() != TagDisplayType.Disabled)
        .build()
    );

    private final Setting<Boolean> lockTagPos = sgPearl.add(new BoolSetting.Builder()
        .name("lock-tag")
        .description("Locks the tag's position 1 block above the pearl (stops it from bobbing in stasis chambers).")
        .defaultValue(true)
        .build()
    );

    private final Setting<SettingColor> tagColor = sgPearl.add(new ColorSetting.Builder()
        .name("tag-color")
        .description("Color of the owner's tag rendered above a pearl.")
        .defaultValue(new SettingColor(Color.CYAN))
        .visible(() -> tagDisplay.get() != TagDisplayType.Disabled)
        .build()
    );

    private final Setting<Double> scale = sgPearl.add(new DoubleSetting.Builder()
        .name("tag-scale")
        .description("Scale of the nametag rendered above pearls.")
        .defaultValue(1.0)
        .decimalPlaces(1)
        .visible(() -> tagDisplay.get() != TagDisplayType.Disabled)
        .build()
    );

    private final Setting<Double> skinScale = sgPearl.add(new DoubleSetting.Builder()
        .name("skin-scale")
        .description("Scale of the player face icon rendered above a pearl.")
        .defaultValue(1.0)
        .decimalPlaces(1)
        .visible(() -> tagDisplay.get() == TagDisplayType.Skin || tagDisplay.get() == TagDisplayType.Both)
        .build()
    );

    // ── State ────────────────────────────────────────────────────────────────

    public static final Map<Integer, String> trackedPearls = new HashMap<>();
    private final Set<Integer> pendingIds = new HashSet<>();
    private final Map<Integer, Integer> pendingOwnerEntityIds = new HashMap<>();
    private final Map<String, Identifier> skinCache = new HashMap<>();
    private final Set<String> fetchingNames = new HashSet<>();

    public MoreTags() {
        super(musheor.MAIN, "kek-tags", "Enhanced nametags for players, pearls and items (WIP)");
    }

    // ── Lifecycle ────────────────────────────────────────────────────────────

    @Override
    public void onActivate() {
        PearlStore.load();
        if (mc.world == null) return;
        for (Entity entity : mc.world.getEntities()) {
            if (!(entity instanceof EnderPearlEntity pearl)) continue;

            Entity owner = pearl.getOwner();
            if (owner != null) {
                String name = owner.getName().getString();
                trackedPearls.put(pearl.getId(), name);
                BlockPos pos = findTrapdoorNear(pearl);
                if (pos != null) PearlStore.upsert(name, pos, pearl.getId());
                continue;
            }

            BlockPos pos = findTrapdoorNear(pearl);
            if (pos != null) {
                PearlStore.PearlRecord record = PearlStore.getByTrapdoor(pos);
                if (record != null) {
                    trackedPearls.put(pearl.getId(), record.ownerName);
                    PearlStore.updateEntityId(pos, pearl.getId());
                    continue;
                }
            }

            Integer ownerEntityId = pendingOwnerEntityIds.get(pearl.getId());
            if (ownerEntityId != null) {
                Entity ownerEntity = mc.world.getEntityById(ownerEntityId);
                if (ownerEntity instanceof PlayerEntity player) {
                    String name = player.getName().getString();
                    trackedPearls.put(pearl.getId(), name);
                    if (pos != null) PearlStore.upsert(name, pos, pearl.getId());
                    continue;
                }
            }

            for (PearlStore.PearlRecord record : PearlStore.getRecords()) {
                if (record.entityId == pearl.getId()) {
                    trackedPearls.put(pearl.getId(), record.ownerName);
                    PearlStore.updateEntityId(record.trapdoorPos, pearl.getId());
                    break;
                }
            }

            pendingIds.add(pearl.getId());
        }
    }

    @Override
    public void onDeactivate() {
        trackedPearls.clear();
        pendingIds.clear();
        // keep pendingOwnerEntityIds so re-enable can still resolve
        skinCache.forEach((name, id) -> mc.getTextureManager().destroyTexture(id));
        skinCache.clear();
        fetchingNames.clear();
    }

    // ── Events ───────────────────────────────────────────────────────────────

    @EventHandler(priority = EventPriority.LOWEST)
    private void onEntityAdded(EntityAddedEvent event) {
        if (mc.world == null || mc.player == null) return;
        if (event.entity instanceof EnderPearlEntity pearl) {
            tryResolve(pearl);
        } else if (event.entity instanceof PlayerEntity player) {
            String name = player.getName().getString();

            // Invalidate grayscale cache so skin re-fetches as colored
            if (skinCache.containsKey(name)) {
                mc.getTextureManager().destroyTexture(skinCache.get(name));
                skinCache.remove(name);
            }

            // Try matching this player's entity ID against cached pearl owner IDs
            pendingOwnerEntityIds.entrySet().removeIf(entry -> {
                if (entry.getValue() == player.getId()) {
                    int pearlId = entry.getKey();
                    trackedPearls.put(pearlId, player.getName().getString());
                    Entity pearlEntity = mc.world.getEntityById(pearlId);
                    if (pearlEntity instanceof EnderPearlEntity pearl2) {
                        BlockPos pos = findTrapdoorNear(pearl2);
                        if (pos != null) PearlStore.upsert(player.getName().getString(), pos, pearlId);
                    }
                    pendingIds.remove(pearlId);
                    return true;
                }
                return false;
            });
            resolvePending();
        }
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.world == null || pendingIds.isEmpty()) return;
        resolvePending();
    }

    // ── Pearl resolution ─────────────────────────────────────────────────────

    private void tryResolve(EnderPearlEntity pearl) {
        Entity owner = pearl.getOwner();
        if (owner != null) {
            String name = owner.getName().getString();
            trackedPearls.put(pearl.getId(), name);
            BlockPos pos = findTrapdoorNear(pearl);
            if (pos != null) PearlStore.upsert(name, pos, pearl.getId());
            return;
        }

        BlockPos pos = findTrapdoorNear(pearl);
        if (pos != null) {
            PearlStore.PearlRecord record = PearlStore.getByTrapdoor(pos);
            if (record != null) {
                trackedPearls.put(pearl.getId(), record.ownerName);
                PearlStore.updateEntityId(pos, pearl.getId());
                return;
            }
        }

        pendingIds.add(pearl.getId());
    }

    private void resolvePending() {
        pendingIds.removeIf(id -> {
            Entity entity = mc.world.getEntityById(id);
            if (entity == null) return true;
            if (!(entity instanceof EnderPearlEntity pearl)) return true;

            UUID ownerUuid = getPearlOwnerUuid(pearl);
            if (ownerUuid == null) return false;

            PlayerEntity owner = mc.world.getPlayers()
                .stream()
                .filter(p -> p.getUuid().equals(ownerUuid))
                .findFirst()
                .orElse(null);

            if (owner == null) return false;

            String name = owner.getName().getString();
            trackedPearls.put(id, name);
            BlockPos pos = findTrapdoorNear(pearl);
            if (pos != null) PearlStore.upsert(name, pos, id);
            return true;
        });
    }

    private BlockPos findTrapdoorNear(EnderPearlEntity pearl) {
        if (mc.world == null) return null;
        BlockPos base = pearl.getBlockPos();
        for (BlockPos candidate : new BlockPos[]{base.down(), base}) {
            if (mc.world.getBlockState(candidate).getBlock() instanceof TrapdoorBlock) {
                return candidate;
            }
        }
        return null;
    }

    public void cachePendingOwnerEntityId(int pearlId, int ownerEntityId) {
        pendingOwnerEntityIds.put(pearlId, ownerEntityId);
    }

    private UUID getPearlOwnerUuid(EnderPearlEntity pearl) {
        try {
            Field f = ProjectileEntity.class.getDeclaredField("ownerUuid");
            f.setAccessible(true);
            return (UUID) f.get(pearl);
        } catch (Exception e) {
            return null;
        }
    }

    // ── Pearl render ─────────────────────────────────────────────────────────

    @EventHandler
    private void onRender2D(Render2DEvent event) {
        if (tagDisplay.get() == TagDisplayType.Disabled || mc.world == null || trackedPearls.isEmpty()) return;

        boolean showSkin = tagDisplay.get() == TagDisplayType.Skin || tagDisplay.get() == TagDisplayType.Both;
        boolean showName = tagDisplay.get() == TagDisplayType.NameTag || tagDisplay.get() == TagDisplayType.Both;

        for (Map.Entry<Integer, String> entry : trackedPearls.entrySet()) {
            Entity entity = mc.world.getEntityById(entry.getKey());
            if (!(entity instanceof EnderPearlEntity pearl)) continue;

            String playerName = entry.getValue();

            if (showSkin) fetchSkinAsync(playerName);

            Vec3d lerpedPos = pearl.getLerpedPos(event.tickDelta);
            double lerpedY = lerpedPos.y + pearl.getHeight() + 0.5;
            Vector3d pos = new Vector3d(lerpedPos.x, !lockTagPos.get() ? lerpedY : Math.ceil(lerpedY), lerpedPos.z);

            if (!NametagUtils.to2D(pos, scale.get(), tagDistanceScaling.get())) continue;

            NametagUtils.begin(pos);
            TextRenderer textRenderer = TextRenderer.get();

            float iconSize = (float)(8 * skinScale.get() * 2);
            boolean hasSkin = showSkin && skinCache.containsKey(playerName);

            if (hasSkin) {
                Identifier skinId = skinCache.get(playerName);
                float x0 = showName ? -iconSize - 2 : -iconSize / 2f;
                float y0 = -iconSize / 2f;
                VersionHelper.get().drawSkinTexture(skinId, x0, y0, iconSize, iconSize);
            }

            if (showName) {
                textRenderer.beginBig();
                double w = textRenderer.getWidth(playerName);
                float nameX = hasSkin ? 2 : (float)(-w / 2.0);
                textRenderer.render(playerName, nameX, -textRenderer.getHeight() / 2f, tagColor.get());
                textRenderer.end();
            }

            NametagUtils.end();
        }
    }

    // ── Player nametag render ────────────────────────────────────────────────

    @EventHandler
    private void onRenderPlayerTags(Render2DEvent event) {
        if (!playerTags.get() || mc.world == null) return;

        for (PlayerEntity player : mc.world.getPlayers()) {
            boolean noSpecialView = !Modules.get().get(Freecam.class).isActive() && mc.options.getPerspective().isFirstPerson();
            if (player == mc.player && (ignoreSelf.get() || noSpecialView)) continue;
            //if (player.isInvisible()) continue; <- CLAUDE WHAT THE HELL DO U MEAN, NO CHEATING?!?!?!

            String name = player.getName().getString();
            boolean friend = TagUtils.isFriend(player);
            double distance = TagUtils.distanceTo(player);

            if (showPlayerSkin.get()) fetchSkinAsync(name);

            Vec3d headPos = player.getLerpedPos(event.tickDelta)
                .add(0, player.getEyeHeight(player.getPose()) + 0.6, 0);
            Vector3d pos = new Vector3d(headPos.x, headPos.y, headPos.z);
            if (!NametagUtils.to2D(pos, playerTagScale.get(), playerTagDistanceScaling.get())) continue;

            NametagUtils.begin(pos);

            TextRenderer tr = TextRenderer.get();
            float pad = backgroundPadding.get().floatValue();
            float spacing = rowSpacing.get().floatValue();
            float iconSize = (float)(8 * playerSkinScale.get() * 2);
            boolean hasSkin = showPlayerSkin.get() && skinCache.containsKey(name);

            // Measure name line
            tr.beginBig();
            float nameW = (float) tr.getWidth(name);
            float nameH = (float) tr.getHeight();
            tr.end();

            float skinW = hasSkin ? iconSize + 2 : 0;
            float totalNameLineW = nameW + skinW;
            float totalNameLineH = Math.max(nameH, hasSkin ? iconSize : 0);

            float bgX = -(totalNameLineW / 2f) - pad;
            float bgY = -(totalNameLineH / 2f) - pad;
            float bgW = totalNameLineW + pad * 2;
            float bgH = totalNameLineH + pad * 2;

            // Background (drawn first so outline renders on top)
            if (showBackground.get()) {
                Renderer2D.COLOR.begin();
                Renderer2D.COLOR.quad(bgX, bgY, bgW, bgH, backgroundColor.get());
                VersionHelper.get().renderColorRenderer();
            }

            // Outline (drawn on top of background)
            if (outlineType.get() != OutlineType.Disabled) {
                int colA, colB;
                if (outlineType.get() == OutlineType.Gradient) {
                    colA = settingColorToInt(outlineGradientStart.get());
                    colB = settingColorToInt(outlineGradientEnd.get());
                } else {
                    colA = settingColorToInt(outlineColorPlayer.get());
                    colB = colA;
                }
                drawRoundedRectOutline(bgX, bgY, bgW, bgH, backgroundRounding.get().floatValue(), colA, colB);
            }

            // Skin icon
            if (hasSkin) {
                Identifier skinId = skinCache.get(name);
                float skinX = -(totalNameLineW / 2f);
                float skinY = -iconSize / 2f;
                VersionHelper.get().drawSkinTexture(skinId, skinX, skinY, iconSize, iconSize);
            }

            // Name text
            tr.beginBig();
            float textX = hasSkin ? -(totalNameLineW / 2f) + skinW : -(nameW / 2f);
            float textY = -(nameH / 2f);

            if (friend) {
                tr.render(name, textX, textY, friendColor.get());
            } else if (nameColorType.get() == NameColorType.Gradient) {
                drawGradientText(tr, name, textX, textY, nameGradientStart.get(), nameGradientEnd.get());
            } else if (nameColorType.get() == NameColorType.Color) {
                tr.render(name, textX, textY, nameColor.get());
            } else {
                tr.render(name, textX, textY, new SettingColor(255, 255, 255));
            }
            tr.end();

            // Distance
            if (distanceType.get() != DistanceType.Disabled) {
                String distStr = String.format("[%dm]", (int) distance);
                tr.begin();
                float distW = (float) tr.getWidth(distStr);
                float distY = totalNameLineH / 2f + spacing;

                int distCol;
                if (distanceType.get() == DistanceType.Auto) {
                    distCol = TagUtils.distanceColor(distance);
                } else {
                    SettingColor dc = distanceColor.get();
                    distCol = (dc.r << 16) | (dc.g << 8) | dc.b;
                }
                int dr = (distCol >> 16) & 0xFF;
                int dg = (distCol >> 8) & 0xFF;
                int db = distCol & 0xFF;
                tr.render(distStr, -(distW / 2f), distY, new SettingColor(dr, dg, db, 255));
                tr.end();
            }

            // Items
            if (showItems.get() && TagUtils.hasAnyItems(player)) {
                List<ItemStack> items = new ArrayList<>();
                items.add(TagUtils.getMainHandStack(player));
                items.addAll(TagUtils.getArmorStacks(player));
                items.add(TagUtils.getOffHandStack(player));
                items.removeIf(ItemStack::isEmpty);

                float itemSz = (float)(16 * itemScale.get());
                float itemGap = 2f;
                float totalItemW = items.size() * (itemSz + itemGap) - itemGap;
                float itemStartX = -totalItemW / 2f;
                float itemY = -(totalNameLineH / 2f) - pad - itemSz - spacing;

                for (ItemStack stack : items) {
                    RenderUtils.drawItem(event.drawContext, stack, (int) itemStartX, (int) itemY, itemScale.get().floatValue(), false);

                    if (stack.getCount() > 1) {
                        String countStr = String.valueOf(stack.getCount());
                        tr.begin(0.5, false, true);
                        float countW = (float) tr.getWidth(countStr);
                        tr.render(countStr, itemStartX + itemSz - countW - 1, itemY + itemSz - (float) tr.getHeight(), new SettingColor(255, 255, 255));
                        tr.end();
                    }

                    itemStartX += itemSz + itemGap;
                }
            }

            NametagUtils.end();
        }
    }

    // ── Pearl outline ────────────────────────────────────────────────────────

    public boolean shouldOutline(EnderPearlEntity pearl) {
        if (!isActive() || renderPearl.get() == PearlRenderingType.Disabled) return false;
        int id = pearl.getId();
        return switch (renderPearl.get()) {
            case Assigned -> trackedPearls.containsKey(id);
            case Both -> true;
            default -> false;
        };
    }

    public int getOutlineColorValue(EnderPearlEntity pearl) {
        SettingColor color = trackedPearls.containsKey(pearl.getId())
            ? outlineColor.get()
            : unknownColor.get();
        return (color.r << 16) | (color.g << 8) | color.b;
    }

    // ── Skin fetching ────────────────────────────────────────────────────────

    private void fetchSkinAsync(String playerName) {
        if (skinCache.containsKey(playerName) || fetchingNames.contains(playerName)) return;
        fetchingNames.add(playerName);

        Thread thread = new Thread(() -> {
            try {
                URL url = new URL("https://mc-heads.net/avatar/" + playerName + "/64");
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(5000);
                conn.setRequestProperty("User-Agent", "musheor-addon");

                BufferedImage img = ImageIO.read(conn.getInputStream());
                if (img == null) {
                    fetchingNames.remove(playerName);
                    return;
                }

                boolean online = isPlayerOnline(playerName);
                if (!online) img = toGrayscale(img);

                NativeImage nativeImage = toNativeImage(img);
                Identifier id = Identifier.of("musheor", "pearl_skin_" + playerName.toLowerCase());

                mc.execute(() -> {
                    VersionHelper.get().registerSkinTexture(nativeImage, playerName, id);
                    skinCache.put(playerName, id);
                    fetchingNames.remove(playerName);
                });
            } catch (Exception e) {
                fetchingNames.remove(playerName);
            }
        });
        thread.setDaemon(true);
        thread.start();
    }

    private boolean isPlayerOnline(String playerName) {
        return VersionHelper.get().onSameServer(playerName);
    }

    private BufferedImage toGrayscale(BufferedImage img) {
        BufferedImage gray = new BufferedImage(img.getWidth(), img.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int x = 0; x < img.getWidth(); x++) {
            for (int y = 0; y < img.getHeight(); y++) {
                int argb = img.getRGB(x, y);
                int a = (argb >> 24) & 0xff;
                int r = (argb >> 16) & 0xff;
                int g = (argb >> 8) & 0xff;
                int b = argb & 0xff;
                int lum = (int)(0.299 * r + 0.587 * g + 0.114 * b);
                gray.setRGB(x, y, (a << 24) | (lum << 16) | (lum << 8) | lum);
            }
        }
        return gray;
    }

    private NativeImage toNativeImage(BufferedImage img) {
        NativeImage nativeImage = new NativeImage(img.getWidth(), img.getHeight(), false);
        for (int x = 0; x < img.getWidth(); x++) {
            for (int y = 0; y < img.getHeight(); y++) {
                nativeImage.setColorArgb(x, y, img.getRGB(x, y));
            }
        }
        return nativeImage;
    }

    // ── Draw helpers ─────────────────────────────────────────────────────────

    private void drawRoundedRectOutline(float x, float y, float w, float h, float r, int colA, int colB) {
        if (r < 0) r = 0;
        int n = 10; // sub-segments per arc and per straight edge
        float[][] ctr = {
            {x + r,     y + r},
            {x + w - r, y + r},
            {x + w - r, y + h - r},
            {x + r,     y + h - r}
        };
        double[] arcStart = {Math.PI, Math.PI * 1.5, 0.0, Math.PI * 0.5};

        Renderer2D.COLOR.begin();
        float prevX = 0, prevY = 0;
        boolean first = true;

        for (int c = 0; c < 4; c++) {
            // Corner arc
            for (int i = 0; i <= n; i++) {
                double a = arcStart[c] + i * (Math.PI / 2.0) / n;
                float vx = ctr[c][0] + (float)(Math.cos(a) * r);
                float vy = ctr[c][1] + (float)(Math.sin(a) * r);
                if (!first) drawOutlineSegment(prevX, prevY, vx, vy, x, w, colA, colB);
                first = false;
                prevX = vx; prevY = vy;
            }
            // Straight edge to next corner's arc start, subdivided for smooth gradient
            int nextC = (c + 1) % 4;
            float ex = ctr[nextC][0] + (float)(Math.cos(arcStart[nextC]) * r);
            float ey = ctr[nextC][1] + (float)(Math.sin(arcStart[nextC]) * r);
            float dx = (ex - prevX) / n;
            float dy = (ey - prevY) / n;
            for (int i = 0; i < n; i++) {
                float nx = prevX + dx;
                float ny = prevY + dy;
                drawOutlineSegment(prevX, prevY, nx, ny, x, w, colA, colB);
                prevX = nx; prevY = ny;
            }
        }
        VersionHelper.get().renderColorRenderer();
    }

    private void drawOutlineSegment(float x1, float y1, float x2, float y2, float bx, float bw, int colA, int colB) {
        float t = Math.max(0, Math.min(1, ((x1 + x2) / 2f - bx) / bw));
        int col = TagUtils.lerpColor(colA, colB, t);
        Renderer2D.COLOR.line(x1, y1, x2, y2, new SettingColor((col >> 16) & 0xFF, (col >> 8) & 0xFF, col & 0xFF, 255));
    }

    private void drawGradientText(TextRenderer tr, String text, float x, float y, SettingColor start, SettingColor end) {
        float cursor = x;
        float totalW = (float) tr.getWidth(text);
        for (int i = 0; i < text.length(); i++) {
            String ch = String.valueOf(text.charAt(i));
            float t = totalW > 0 ? (cursor - x) / totalW : 0;
            int col = TagUtils.lerpColor(settingColorToInt(start), settingColorToInt(end), t);
            SettingColor c = new SettingColor((col >> 16) & 0xFF, (col >> 8) & 0xFF, col & 0xFF, 255);
            tr.render(ch, cursor, y, c);
            cursor += (float) tr.getWidth(ch);
        }
    }

    private int settingColorToInt(SettingColor c) {
        return (c.r << 16) | (c.g << 8) | c.b;
    }

    // ── Enums ────────────────────────────────────────────────────────────────

    private enum PearlRenderingType { Disabled, Assigned, Both }
    private enum TagDisplayType { Disabled, NameTag, Skin, Both }
    private enum NameColorType { Default, Color, Gradient }
    private enum OutlineType { Disabled, Color, Gradient }
    private enum DistanceType { Disabled, Color, Auto }
}
