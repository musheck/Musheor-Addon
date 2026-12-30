// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.mixin.meteor;

import meteordevelopment.meteorclient.systems.friends.Friends;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.render.BetterTab;
import musheor.accessor.BetterTabAccessor;
import musheor.compat.VersionHelper;
import musheor.utils.system.MusheorSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.Scoreboard;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@Mixin(PlayerTabOverlay.class)
public abstract class PlayerListHudMixin implements BetterTabAccessor {
    @Shadow @Final private Minecraft minecraft;

    @Unique private boolean musheor$scaled;

    @Inject(
        method = "getPlayerInfos",
        at = @At("RETURN"),
        cancellable = true
    )
    private void meteor$filterTabList(CallbackInfoReturnable<List<PlayerInfo>> cir) {
        BetterTab betterTab = Modules.get().get(BetterTab.class);
        if (!betterTab.isActive()) return;

        MusheorSystem.TabListMode mode =
            ((BetterTabAccessor) betterTab).musheor$getDisplayMode().get();

        if (mode == MusheorSystem.TabListMode.All) return;

        List<PlayerInfo> full = new ArrayList<>(Objects.requireNonNull(minecraft.getConnection()).getOnlinePlayers());
        List<PlayerInfo> filtered = new ArrayList<>();

        for (PlayerInfo entry : full) {
            if (mode == MusheorSystem.TabListMode.Friends && Friends.get().isFriend(entry)) {
                filtered.add(entry);
            }
        }

        filtered.sort(PlayerTabOverlay.PLAYER_COMPARATOR);

        int limit = betterTab.tabSize.get();
        if (filtered.size() > limit) {
            filtered = filtered.subList(0, limit);
        }

        cir.setReturnValue(filtered);
    }

    /**
     * Returns the configured tab-list scale, or 1 when it should not apply (module off, or a scale of
     * exactly 1 — in which case we skip pushing a no-op transform entirely).
     */
    @Unique
    private static float musheor$scale() {
        BetterTab betterTab = Modules.get().get(BetterTab.class);
        if (betterTab == null || !betterTab.isActive()) return 1f;

        return ((BetterTabAccessor) betterTab).musheor$getScale().get().floatValue();
    }

    @Inject(method = "extractRenderState", at = @At("HEAD"))
    private void musheor$scaleTabList(GuiGraphicsExtractor context, int scaledWindowWidth, Scoreboard scoreboard, Objective objective, CallbackInfo ci) {
        float scale = musheor$scale();
        musheor$scaled = scale != 1f;
        if (musheor$scaled) VersionHelper.get().pushHudScale(context, scale);
    }

    /**
     * Tell the vanilla layout code it has a screen {@code width / scale} wide.
     *
     * PlayerListHud centres itself with {@code scaledWindowWidth / 2 - listWidth / 2}. Under a scale of
     * s that centre lands at {@code s * width / 2} on the real screen, i.e. off to the left when
     * shrinking. Dividing the width it is handed by s cancels exactly, so the list stays centred at any
     * scale without touching the layout maths itself.
     */
    @ModifyVariable(method = "extractRenderState", at = @At("HEAD"), ordinal = 0, argsOnly = true)
    private int musheor$scaleWidth(int scaledWindowWidth) {
        float scale = musheor$scale();
        return scale == 1f ? scaledWindowWidth : Math.round(scaledWindowWidth / scale);
    }

    @Inject(method = "extractRenderState", at = @At("RETURN"))
    private void musheor$unscaleTabList(GuiGraphicsExtractor context, int scaledWindowWidth, Scoreboard scoreboard, Objective objective, CallbackInfo ci) {
        // Popped off the flag we set at HEAD rather than re-reading the setting: the value can change
        // mid-frame from the GUI, and an unbalanced push would corrupt every HUD element drawn after us.
        if (musheor$scaled) {
            VersionHelper.get().popHudScale(context);
            musheor$scaled = false;
        }
    }
}
