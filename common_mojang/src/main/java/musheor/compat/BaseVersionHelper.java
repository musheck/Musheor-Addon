// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.compat;

import org.joml.Matrix3x2fStack;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.brigadier.context.CommandContext;
import it.unimi.dsi.fastutil.ints.Int2ObjectMaps;
import meteordevelopment.meteorclient.commands.arguments.PlayerListEntryArgumentType;
import meteordevelopment.meteorclient.renderer.Renderer2D;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.HashedStack;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.Set;
import java.util.UUID;

/**
 * The parts of VersionHelper that are identical on every 26.x version.
 */
public abstract class BaseVersionHelper implements VersionHelper {

    private static final Gson GSON_INSTANCE = new GsonBuilder()
        .setPrettyPrinting()
        .create();

    @Override
    public Gson getGson() {
        return GSON_INSTANCE;
    }

    protected static final Minecraft mc = Minecraft.getInstance();

    @Override
    public Vec3 getPlayerPos() {
        return mc.player.position();
    }

    @Override
    public Vec3 getVelocity(ClientboundSetEntityMotionPacket packet) {
        return packet.movement();
    }

    @Override
    public void playSoundPlayer(SoundEvent sound) {
        mc.player.playSound(sound, 1.0f, 1.0f);
    }

    @Override
    public boolean isPickaxe(ItemStack stack) { return stack.is(ItemTags.PICKAXES); }

    @Override
    public boolean isTool(ItemStack stack) { return stack.getComponents().has(DataComponents.TOOL); }

    @Override
    public void playSoundAtBlockCenter(BlockPos pos, SoundEvent sound, SoundSource category, float volume, float pitch) {
        mc.level.playLocalSound(pos, sound, category, volume, pitch, false);
    }

    @Override
    public CompoundTag getCompound(CompoundTag tag, String string) {
        return tag.getCompoundOrEmpty(string);
    }

    @Override
    public ListTag getList(CompoundTag tag, String key, int type) {
        return tag.getList(key).orElse(new ListTag());
    }

    @Override
    public String getName(CommandContext<?> context) {
        return PlayerListEntryArgumentType.get(context).getProfile().name();
    }

    @Override
    public UUID getUUID(PlayerInfo entry) {
        return entry.getProfile().id();
    }

    @Override
    public boolean onSameServer(String ign) {
        return mc.getConnection() != null &&
            mc.getConnection().getOnlinePlayers().stream()
                .anyMatch(p -> p.getProfile().name().equalsIgnoreCase(ign));
    }

    @Override
    public void syncInventory() {
        if (mc.player == null || mc.gameMode == null) return;

        mc.getConnection().send(new ServerboundContainerClickPacket(
            mc.player.containerMenu.containerId,
            Integer.MAX_VALUE,
            (short) 0,
            (byte) 3,
            ContainerInput.PICKUP,
            Int2ObjectMaps.emptyMap(),
            HashedStack.EMPTY));
    }

    @Override
    public void interactEntityAt(Entity entity, InteractionHand hand) {
        if (mc.getConnection() == null) return;

        // Vanilla sends the hit position relative to the entity.
        Vec3 location = entity.getBoundingBox().getCenter().subtract(entity.position());
        mc.getConnection().send(new ServerboundInteractPacket(entity.getId(), hand, location, mc.player.isShiftKeyDown()));
    }

    @Override
    public String getString(CompoundTag tag, String key) {
        return tag.getString(key).orElse("");
    }

    @Override
    public int getInt(CompoundTag tag, String key, int defaultValue) {
        return tag.getInt(key).orElse(defaultValue);
    }

    @Override
    public boolean supportsHudButtons() { return true; }

    @Override
    public void sendCommand(String command) {
        if (mc.player == null || mc.getConnection() == null) return;
        mc.getConnection().sendCommand(command);
    }

    @Override
    public void registerSkinTexture(NativeImage image, String playerName, Identifier id) {
        DynamicTexture texture = new DynamicTexture(() -> playerName, image);
        mc.getTextureManager().register(id, texture);
        texture.upload();
    }

    @Override
    public void renderColorRenderer() {
        Renderer2D.COLOR.render();
    }

    @Override
    public void pushHudScale(GuiGraphicsExtractor context, float scale) {
        Matrix3x2fStack matrices = context.pose();
        matrices.pushMatrix();
        matrices.scale(scale, scale);
    }

    @Override
    public void popHudScale(GuiGraphicsExtractor context) {
        context.pose().popMatrix();
    }
}
