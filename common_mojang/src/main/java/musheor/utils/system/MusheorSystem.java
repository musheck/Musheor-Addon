// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils.system;

import com.mojang.blaze3d.platform.InputConstants;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.Systems;
import meteordevelopment.meteorclient.systems.System;
import meteordevelopment.meteorclient.utils.misc.Keybind;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import musheor.commands.RestockConfig;
import musheor.compat.VersionHelper;
import musheor.utils.DiscordRPC;
import musheor.utils.hud.CustomHudButton;
import musheor.utils.internal.HighwayState;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

import static meteordevelopment.meteorclient.utils.player.ChatUtils.info;

public class MusheorSystem extends System<MusheorSystem> {
    public final Settings settings = new Settings();
    public static MusheorSystem Manager;
    public boolean update;
    public final List<CustomHudButton> customButtons = new ArrayList<>();

    public MusheorSystem() {
        super("musheor");
        Manager = this;
    }

    public static MusheorSystem get() {
        return Systems.get(MusheorSystem.class);
    }

    public Settings getSettings() {
        return settings;
    }

    @Override
    public CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();

        tag.put("settings", settings.toTag());
        tag.put("restock_containers", RestockConfig.toTag());

        // Serialize custom HUD buttons
        ListTag buttonList = new ListTag();
        for (CustomHudButton btn : customButtons) {
            buttonList.add(btn.toTag());
        }
        tag.put("screen-button-editor", buttonList);

        return tag;
    }

    @Override
    public MusheorSystem fromTag(CompoundTag tag) {
        if (tag.contains("settings")) {
            settings.fromTag(VersionHelper.get().getCompound(tag, "settings"));
        }
        if (tag.contains("restock_containers")) {
            RestockConfig.fromTag(VersionHelper.get().getCompound(tag, "restock_containers"));
        }

        // Deserialize custom HUD buttons
        customButtons.clear();
        if (tag.contains("screen-button-editor")) {
            ListTag buttonList = VersionHelper.get().getList(tag, "screen-button-editor", Tag.TAG_COMPOUND);
            for (Tag el : buttonList) {
                CustomHudButton btn = CustomHudButton.fromTag((CompoundTag) el);
                customButtons.add(btn);
            }
        }

        return this;
    }

    public static void debug(String format, Object... args) {
        if (format == null || args == null) return;
        for (Object arg : args) {
            if (arg == null) return;
        }

        String formattedMessage = String.format(format, args);

        LocalTime now = LocalTime.now();
        String timestamp = now.format(DateTimeFormatter.ofPattern("HH:mm:ss"));

        String messageWithTimestamp = String.format("[%s] %s", timestamp, formattedMessage);

        final boolean enableChatDebugging = Manager.enableChatDebugging.get();
        if (enableChatDebugging && messageWithTimestamp.length() < 256)
            info(messageWithTimestamp);
    }

    SettingGroup placementManagerSettings = settings.createGroup("Placement-Manager");
    SettingGroup packetManagerSettings    = settings.createGroup("Packet-Manager");
    SettingGroup renderManagerSettings    = settings.createGroup("Render-Manager");

    public final Setting<Boolean> enableChatDebugging = settings.getDefaultGroup().add(new BoolSetting.Builder()
        .name("debug-mode")
        .description("Enable debug messages in chat.")
        .defaultValue(false)
        .build());

    public final Setting<Boolean> discordRpc = settings.getDefaultGroup().add(new BoolSetting.Builder()
        .name("discord-rpc")
        .description("Shows the server you are playing on as your Discord activity, or your paver stats while HighwayBuilder runs.")
        .defaultValue(true)
        .onChanged(v -> DiscordRPC.refresh())
        .build());

    public final Setting<RenderMutuals> renderMutuals = settings.getDefaultGroup().add(new EnumSetting.Builder<RenderMutuals>()
        .name("render-mutuals")
        .description("Renders musheor mutuals users with a glowing effect, optional to disable self or all")
        .defaultValue(RenderMutuals.ShowAll)
        .build()
    );

    public final Setting<Boolean> renderCapes = settings.getDefaultGroup().add(new BoolSetting.Builder()
        .name("render-capes")
        .description("Renders the musheor cape on mutuals users")
        .defaultValue(true)
        .build()
    );

    public final Setting<Keybind> openEditor = settings.getDefaultGroup().add(new KeybindSetting.Builder()
        .name("open-button-editor-bind")
        .description("Open the hud-button editor.")
        .defaultValue(Keybind.fromKey(InputConstants.KEY_RCONTROL))
        .build()
    );

    public final Setting<PlacementType> placementType = placementManagerSettings.add(
        new EnumSetting.Builder<PlacementType>()
            .name("placement-type")
            .description("What type of placement to use, airplace or rotations")
            .defaultValue(PlacementType.Airplace)
            .onChanged(val -> {
                HighwayState.get().setRequireSwap(val == PlacementType.AirPlaceSwap);
                HighwayState.get().setPlacementType(val);
            })
            .build()
    );

    public final Setting<Boolean> silentPlace = placementManagerSettings.add(
        new BoolSetting.Builder()
            .name("silent-place")
            .description("Allows the player to place blocks without holding / selecting them (block is still required in the hotbar!)")
            .defaultValue(true)
            .build()
    );

    public final Setting<Double> placementRange = placementManagerSettings.add(
        new DoubleSetting.Builder()
            .name("place-range")
            .description("In what range the player can / should place blocks")
            .defaultValue(4.5)
            .min(1)
            .max(8)
            .decimalPlaces(1)
            .build()
    );

    public final Setting<Integer> placementTimeout = placementManagerSettings.add(
        new IntSetting.Builder()
            .name("placement-timeout")
            .description("Ticks to wait before retrying a failed placement (higher = safer for high ping)")
            .defaultValue(5)
            .min(1)
            .max(20)
            .build()
    );

    public final Setting<Integer> swapDelay = placementManagerSettings.add(
        new IntSetting.Builder()
            .name("swap-delay")
            .description("Ticks to wait after swapping to an item (higher = safer for high ping)")
            .defaultValue(3)
            .min(1)
            .max(10)
            .build()
    );

    public final Setting<Integer> globalPacketLimit = packetManagerSettings.add(
        new IntSetting.Builder()
            .name("global-packet-limit")
            .description("Packet limit before the server kicks you")
            .defaultValue(1249)
            .sliderMax(1500)
            .build()
    );

    public final Setting<Integer> invPacketLimit = packetManagerSettings.add(
        new IntSetting.Builder()
            .name("inventory-packet-limit")
            .description("Inventory action limiter before the server kicks you")
            .defaultValue(79)
            .sliderMax(150)
            .build()
    );

    public final Setting<Boolean> noPacketKick = packetManagerSettings.add(
        new BoolSetting.Builder()
            .name("anti-packet-kicks")
            .description("Prevent inventory slot actions from getting you packet kicked")
            .defaultValue(true)
            .build());

    public final Setting<Boolean> placeRender = renderManagerSettings.add(
        new BoolSetting.Builder()
            .name("enable-placement-rendering")
            .description("Renders the positions of blocks in relation to placing")
            .defaultValue(true)
            .onChanged(i -> update = true)
            .build()
    );

    public final Setting<Boolean> breakRender = renderManagerSettings.add(
        new BoolSetting.Builder()
            .name("enable-break-rendering")
            .description("Renders the positions of blocks in relation to breaking")
            .defaultValue(true)
            .onChanged(i -> update = true)
            .build()
    );

    public final Setting<RenderType> renderType = renderManagerSettings.add(
        new EnumSetting.Builder<RenderType>()
            .name("render-type")
            .description("Choose what type of rendering applies, either single-color or automatic color mapping")
            .defaultValue(RenderType.Static)
            .visible(() -> placeRender.get() || breakRender.get())
            .onChanged(i -> update = true)
            .build()
    );

    public final Setting<ShapeMode> renderShape = renderManagerSettings.add(
        new EnumSetting.Builder<ShapeMode>()
            .name("render-shape")
            .description("What kind of shape (lines, sides or both) block positions get rendered as")
            .defaultValue(ShapeMode.Lines)
            .visible(() -> placeRender.get() || breakRender.get())
            .onChanged(i -> update = true)
            .build()
    );

    public final Setting<Boolean> renderLines = renderManagerSettings.add(
        new BoolSetting.Builder()
            .name("render-lines")
            .description("Renders the outline of blocks / positions")
            .defaultValue(true)
            .visible(() -> renderShape.get() == ShapeMode.Lines || renderShape.get() == ShapeMode.Both
                && (placeRender.get() || breakRender.get()))
            .onChanged(i -> update = true)
            .build()
    );

    public final Setting<SettingColor> renderLineColor = renderManagerSettings.add(
        new ColorSetting.Builder()
            .name("render-line-color")
            .description("Line color of rendered blocks")
            .defaultValue(new SettingColor(0, 225, 255, 200))
            .visible(() -> (renderShape.get() == ShapeMode.Lines || renderShape.get() == ShapeMode.Both) && renderLines.get() && renderType.get() == RenderType.Static
                && (placeRender.get() || breakRender.get()))
            .build()
    );

    public final Setting<Integer> renderLineAlpha = renderManagerSettings.add(
        new IntSetting.Builder()
            .name("render-line-alpha")
            .description("Line color intensity of rendered blocks")
            .defaultValue(200)
            .min(0)
            .max(255)
            .sliderMin(0)
            .sliderMax(255)
            .visible(() -> (renderShape.get() == ShapeMode.Lines || renderShape.get() == ShapeMode.Both) && renderLines.get() && renderType.get() == RenderType.Mapped
                && (placeRender.get() || breakRender.get()))
            .build()
    );

    public final Setting<Boolean> renderSides = renderManagerSettings.add(
        new BoolSetting.Builder()
            .name("render-sides")
            .description("Renders the sides of blocks / positions")
            .defaultValue(false)
            .visible(() -> renderShape.get() == ShapeMode.Sides || renderShape.get() == ShapeMode.Both
                && (placeRender.get() || breakRender.get()))
            .onChanged(i -> update = true)
            .build()
    );

    public final Setting<SettingColor> renderSideColor = renderManagerSettings.add(
        new ColorSetting.Builder()
            .name("render-side-color")
            .description("Side color of rendered blocks")
            .defaultValue(new SettingColor(0, 200, 255, 100))
            .visible(() -> (renderShape.get() == ShapeMode.Sides || renderShape.get() == ShapeMode.Both) && renderSides.get() && renderType.get() == RenderType.Static
                && (placeRender.get() || breakRender.get()))
            .build()
    );

    public final Setting<Integer> renderSideAlpha = renderManagerSettings.add(
        new IntSetting.Builder()
            .name("render-side-alpha")
            .description("Side color intensity of rendered blocks")
            .defaultValue(100)
            .min(0)
            .max(255)
            .sliderMin(0)
            .sliderMax(255)
            .visible(() -> (renderShape.get() == ShapeMode.Sides || renderShape.get() == ShapeMode.Both) && renderSides.get() && renderType.get() == RenderType.Mapped
                && (placeRender.get() || breakRender.get()))
            .build()
    );

    SettingGroup flightManagerSettings = settings.createGroup("Flight-Manager");

    public final Setting<RocketMode> rocketMode = flightManagerSettings.add(new EnumSetting.Builder<RocketMode>()
        .name("rocket-mode")
        .description("Persistent: fires the next rocket just before the current one can expire, so one is always boosting (scaled by ping and server TPS). Auto: fires when the previous one despawns. Custom: fires on a fixed delay.")
        .defaultValue(RocketMode.Persistent)
        .onChanged(i -> update = true)
        .build()
    );

    public final Setting<Double> rocketDelay = flightManagerSettings.add(new DoubleSetting.Builder()
        .name("rocket-delay")
        .description("Seconds between rockets in Custom mode.")
        .defaultValue(3.5)
        .sliderRange(0.5, 15)
        .decimalPlaces(1)
        .visible(() -> rocketMode.get() == RocketMode.Custom)
        .build()
    );

    public final Setting<Integer> launchDelay = flightManagerSettings.add(new IntSetting.Builder()
        .name("launch-delay")
        .description("Delay in ticks before launching the player from the ground")
        .defaultValue(0)
        .sliderRange(0, 5)
        .build()
    );

    public final Setting<Integer> rocketTimeout = flightManagerSettings.add(new IntSetting.Builder()
        .name("rocket-timeout")
        .description("Timeout in ticks before assuming a rocket has been fired, increase this if you are on higher ping")
        .defaultValue(3)
        .sliderRange(0, 10)
        .build()
    );

    SettingGroup highwaySettings = settings.createGroup("Highways");

    public final Setting<Integer> cardinalHighwayWidth = highwaySettings.add(new IntSetting.Builder()
        .name("cardinal-width")
        .description("Pavement width for cardinal and ring road highways.")
        .defaultValue(4)
        .min(1)
        .sliderMax(16)
        .build()
    );

    public final Setting<Integer> diagonalHighwayWidth = highwaySettings.add(new IntSetting.Builder()
        .name("diagonal-width")
        .description("Pavement width for diagonal and diamond highways.")
        .defaultValue(9)
        .min(1)
        .sliderMax(16)
        .build()
    );

    public final Setting<Integer> gridHighwayWidth = highwaySettings.add(new IntSetting.Builder()
        .name("grid-width")
        .description("Pavement width for grid highways.")
        .defaultValue(3)
        .min(1)
        .sliderMax(16)
        .build()
    );

    public final Setting<Integer> highwayForwardRange = highwaySettings.add(new IntSetting.Builder()
        .name("forward-range-highway")
        .description("How many blocks ahead of the player need to be checked or used for breaking and placing blocks")
        .defaultValue(2)
        .sliderRange(1, 5)
        .build()
    );

    public final Setting<Boolean> postStats = highwaySettings.add(new BoolSetting.Builder()
        .name("post-stats")
        .description("Allow stats to be posted to musheck's server and tracked on a leaderboard (ONLY HIGHWAY PLACEMENT / BREAK STATS, COORDINATES OR LOCATION IS NEVER SENT!")
        .defaultValue(false)
        .onChanged(i -> update = true)
        .build());

    public final Setting<String> apiKey = highwaySettings.add(new StringSetting.Builder()
        .name("post-api-key")
        .description("Your personal key for stats-tracking. Join discord.gg/crankers to request or create your own API key.")
        .defaultValue("")
        .visible(postStats::get)
        .build());

    public final Setting<Integer> postIntervalSeconds = highwaySettings.add(new IntSetting.Builder()
        .name("post-interval")
        .description("How often posting is sent back to the API, in seconds. Lower value = more accurate")
        .defaultValue(10)
        .min(5)
        .sliderRange(5, 60)
        .visible(postStats::get)
        .build());

    public enum RenderType {
        Static,
        Mapped
    }

    public enum TabListMode {
        All,
        Friends,
    }

    public enum PlacementType {
        Airplace,
        AirPlaceSwap,
        Rotate
    }

    public enum RocketMode {
        Persistent,
        Auto,
        Custom
    }

    public enum RenderMutuals {
        ShowAll,
        DisableSelf,
        Disabled
    }
}
