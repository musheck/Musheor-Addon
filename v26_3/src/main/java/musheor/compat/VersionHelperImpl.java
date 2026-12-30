// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.compat;

import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.Packet;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import meteordevelopment.meteorclient.renderer.Renderer2D;
import meteordevelopment.meteorclient.utils.render.color.Color;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundOpenSignEditorPacket;
import net.minecraft.network.protocol.game.ServerboundSignUpdatePacket;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.entity.SignTextSlot;

import java.util.List;

/** Minecraft 26.3. */
public class VersionHelperImpl extends BaseVersionHelper {

    public static void init() {
        VersionHelper.setInstance(new VersionHelperImpl());
    }

    @Override
    public boolean hasControlDown() {
        return InputConstants.isKeyDown(InputConstants.KEY_LCONTROL)
            || InputConstants.isKeyDown(InputConstants.KEY_RCONTROL);
    }

    @Override
    public void drawSkinTexture(Identifier textureId, float x, float y, float w, float h) {
        AbstractTexture tex = mc.getTextureManager().getTexture(textureId);
        if (tex == null) return;
        GpuTextureView gpuTextureView = tex.getTextureView();
        if (gpuTextureView == null) return;
        GpuSampler sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        Renderer2D.TEXTURE.begin();
        Renderer2D.TEXTURE.texQuad(x, y, w, h, Color.WHITE);
        Renderer2D.TEXTURE.render(gpuTextureView, sampler);
    }

    @Override
    public void sendSignUpdate(BlockPos pos, boolean front, String[] lines) {
        if (mc.getConnection() == null) return;
        mc.getConnection().send(new ServerboundSignUpdatePacket(pos, List.of(lines), front ? SignTextSlot.FRONT : SignTextSlot.BACK));
    }

    @Override
    public BlockPos signPos(ClientboundOpenSignEditorPacket packet) {
        return packet.pos();
    }

    @Override
    public boolean signIsFront(ClientboundOpenSignEditorPacket packet) {
        return packet.slot() == SignTextSlot.FRONT;
    }

    @Override
    public int sequenceOf(Packet<?> packet) {
        if (packet instanceof ServerboundUseItemOnPacket p) return p.sequence();
        if (packet instanceof ServerboundPlayerActionPacket p) return p.getSequence();
        if (packet instanceof ServerboundUseItemPacket p) return p.sequence();
        return 0;
    }

    @Override
    public void sendTeleportConfirm(int id) {
        if (mc.getConnection() == null || mc.player == null) return;
        mc.getConnection().send(new ServerboundAcceptTeleportationPacket(id, mc.player.getX(), mc.player.getY(), mc.player.getZ(),
            mc.player.getYRot(), mc.player.getXRot()));
    }

    @Override
    public String[] frontSignLines(SignBlockEntity sign) {
        List<Component> messages = sign.getText(SignTextSlot.FRONT).getMessages(false);
        String[] lines = new String[4];
        for (int i = 0; i < 4; i++) lines[i] = messages.get(i).getString();
        return lines;
    }
}
