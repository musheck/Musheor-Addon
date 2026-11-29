// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.compat;

import com.mojang.brigadier.context.CommandContext;
import meteordevelopment.meteorclient.mixin.ContainerComponentAccessor;
import net.minecraft.block.Block;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.entity.Entity;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.network.packet.s2c.play.EntityVelocityUpdateS2CPacket;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.collection.DefaultedList;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.lang.reflect.Method;
import java.util.Set;
import java.util.UUID;

/**
 * Interface for version-specific implementations.
 * Each Minecraft version module provides its own implementation.
 */
public interface VersionHelper {

    com.google.gson.Gson getGson();

    static VersionHelper get() {
        return VersionHelperHolder.INSTANCE;
    }

    Vec3d getPlayerPos();

    /** Velocity carried by the packet — split X/Y/Z getters before 1.21.9, a single Vec3d after. */
    Vec3d getVelocity(EntityVelocityUpdateS2CPacket packet);

    static void setInstance(VersionHelper instance) {
        VersionHelperHolder.INSTANCE = instance;
    }

    NbtCompound getCompound(NbtCompound tag, String string);

    NbtList getList(NbtCompound tag, String key, int type);

    /** Returns the string value for the key, unwrapping Optional where needed. */
    String getString(NbtCompound tag, String key);

    /** Returns the int value for the key, returning defaultValue if absent. */
    int getInt(NbtCompound tag, String key, int defaultValue);

    /** Returns true when the CTRL key is held (replaces Screen.hasControlDown()). */
    boolean hasControlDown();

    /** Returns false on versions where custom HUD buttons are not supported. */
    default boolean supportsHudButtons() { return true; }

    /** Sends a bare command string (no leading slash) to the server. */
    void sendCommand(String command);

    boolean isPickaxe(ItemStack stack);

    boolean isTool(ItemStack stack);

    void playSoundPlayer(SoundEvent sound);

    void playSoundAtBlockCenter(BlockPos pos, SoundEvent sound, SoundCategory category, float volume, float pitch);

    DefaultedList<ItemStack> getStacks(ContainerComponentAccessor container);

    String getName(CommandContext<?> context);

    UUID getUUID(PlayerListEntry entry);

    boolean onSameServer(String ign);

    void syncInventory();

    void interactEntityAt(Entity entity, Hand hand);

    /** Creates and registers a skin NativeImage as a texture. Must be called on the render thread. */
    void registerSkinTexture(NativeImage image, String playerName, Identifier id);

    /** Draws the skin texture at (x, y) with size (w, h) within a NametagUtils.begin/end context. */
    void drawSkinTexture(Identifier textureId, float x, float y, float w, float h);

    /** Calls Renderer2D.COLOR.render() using the correct API for this version. */
    void renderColorRenderer();

    /**
     * Pushes a uniform scale onto the HUD matrix stack. Paired with {@link #popHudScale(DrawContext)}.
     *
     * Needs a per-version implementation because {@code DrawContext.getMatrices()} returns a
     * {@code MatrixStack} on 1.21.4/1.21.5 and a JOML {@code Matrix3x2fStack} on 1.21.8+, which have
     * neither a common supertype nor matching method names (push/pop vs pushMatrix/popMatrix).
     */
    void pushHudScale(DrawContext context, float scale);

    /** Pops the transform pushed by {@link #pushHudScale(DrawContext, float)}. */
    void popHudScale(DrawContext context);

    /** Returns the camera position in world space. Uses reflection for cross-version compat. */
    default Vec3d getCameraPos() {
        try {
            Object cam = MinecraftClient.getInstance().getEntityRenderDispatcher().camera;
            if (cam == null) return Vec3d.ZERO;
            for (String name : new String[]{"getPos", "getPosition"}) {
                try {
                    Method m = cam.getClass().getMethod(name);
                    Object r = m.invoke(cam);
                    if (r instanceof Vec3d v) return v;
                } catch (NoSuchMethodException ignored) {}
            }
        } catch (Exception ignored) {}
        MinecraftClient mc = MinecraftClient.getInstance();
        return mc.player != null ? new Vec3d(mc.player.getX(), mc.player.getY(), mc.player.getZ()) : Vec3d.ZERO;
    }

    class VersionHelperHolder {
        static VersionHelper INSTANCE;
    }
}
