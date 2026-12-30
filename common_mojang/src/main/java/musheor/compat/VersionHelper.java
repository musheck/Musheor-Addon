// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.compat;

import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundOpenSignEditorPacket;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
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

    Vec3 getPlayerPos();

    /** Velocity carried by the packet — split X/Y/Z getters before 1.21.9, a single Vec3d after. */
    Vec3 getVelocity(ClientboundSetEntityMotionPacket packet);

    static void setInstance(VersionHelper instance) {
        VersionHelperHolder.INSTANCE = instance;
    }

    CompoundTag getCompound(CompoundTag tag, String string);

    ListTag getList(CompoundTag tag, String key, int type);

    /** Returns the string value for the key, unwrapping Optional where needed. */
    String getString(CompoundTag tag, String key);

    /** Returns the int value for the key, returning defaultValue if absent. */
    int getInt(CompoundTag tag, String key, int defaultValue);

    /** Returns true when the CTRL key is held (replaces Screen.hasControlDown()). */
    boolean hasControlDown();

    /** Writes the four lines of a sign without opening the editor. */
    void sendSignUpdate(BlockPos pos, boolean front, String[] lines);

    BlockPos signPos(ClientboundOpenSignEditorPacket packet);

    boolean signIsFront(ClientboundOpenSignEditorPacket packet);

    /** The prediction sequence number of an outgoing packet, or 0 for packets that carry none. */
    int sequenceOf(Packet<?> packet);

    void sendTeleportConfirm(int id);

    /** The four lines on the front of a sign. */
    String[] frontSignLines(SignBlockEntity sign);

    /** Returns false on versions where custom HUD buttons are not supported. */
    default boolean supportsHudButtons() { return true; }

    /** Sends a bare command string (no leading slash) to the server. */
    void sendCommand(String command);

    boolean isPickaxe(ItemStack stack);

    boolean isTool(ItemStack stack);

    void playSoundPlayer(SoundEvent sound);

    void playSoundAtBlockCenter(BlockPos pos, SoundEvent sound, SoundSource category, float volume, float pitch);

    String getName(CommandContext<?> context);

    UUID getUUID(PlayerInfo entry);

    boolean onSameServer(String ign);

    void syncInventory();

    void interactEntityAt(Entity entity, InteractionHand hand);

    /** Creates and registers a skin NativeImage as a texture. Must be called on the render thread. */
    void registerSkinTexture(NativeImage image, String playerName, Identifier id);

    /** Draws the skin texture at (x, y) with size (w, h) within a NametagUtils.begin/end context. */
    void drawSkinTexture(Identifier textureId, float x, float y, float w, float h);

    /** Calls Renderer2D.COLOR.render() using the correct API for this version. */
    void renderColorRenderer();

    /**
     * Pushes a uniform scale onto the HUD matrix stack. Paired with {@link #popHudScale(GuiGraphicsExtractor)}.
     *
     * Needs a per-version implementation because {@code DrawContext.getMatrices()} returns a
     * {@code MatrixStack} on 1.21.4/1.21.5 and a JOML {@code Matrix3x2fStack} on 1.21.8+, which have
     * neither a common supertype nor matching method names (push/pop vs pushMatrix/popMatrix).
     */
    void pushHudScale(GuiGraphicsExtractor context, float scale);

    /** Pops the transform pushed by {@link #pushHudScale(GuiGraphicsExtractor, float)}. */
    void popHudScale(GuiGraphicsExtractor context);

    class VersionHelperHolder {
        static VersionHelper INSTANCE;
    }
}
