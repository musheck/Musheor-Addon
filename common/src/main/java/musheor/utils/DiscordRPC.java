// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils;

import meteordevelopment.discordipc.DiscordIPC;
import meteordevelopment.discordipc.RichPresence;
import meteordevelopment.meteorclient.events.game.GameJoinedEvent;
import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.orbit.EventHandler;
import musheor.modules.automation.HighwayBuilder;
import musheor.utils.internal.HighwayState;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ServerInfo;

import static musheor.utils.StatsHandler.formatCount;
import static musheor.utils.system.MusheorSystem.Manager;
import static musheor.utils.system.MusheorSystem.debug;

/**
 * Discord activity, driven by the global discord-rpc setting in MusheorSystem. Shows the server we are on;
 * while HighwayBuilder runs, its paver stats take over the activity instead.
 */
public class DiscordRPC {
    private static final long CLIENT_ID = 1346947991059300434L;
    // Discord drops activity updates past 5 per 20 seconds, so we push at most every 5 seconds, and only on change.
    private static final int UPDATE_INTERVAL_TICKS = 100;

    private static final MinecraftClient mc = MinecraftClient.getInstance();
    private static final RichPresence rpc = new RichPresence();

    private static boolean started;
    // One timer for the whole client run, shown everywhere except while the paver is running.
    private static final long INSTANCE_START = System.currentTimeMillis() / 1000L;
    private static final String VERSION = FabricLoader.getInstance().getModContainer("musheor")
        .map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("unknown");
    private static long highwayStart;
    private static boolean wasHighway;
    private static String lastDetails, lastState;
    private static int ticks;

    @EventHandler
    private void onGameJoined(GameJoinedEvent event) {
        push(true);
    }

    @EventHandler
    private void onGameLeft(GameLeftEvent event) {
        wasHighway = false;
        if (!enabled()) return;
        ensureStarted();
        set("Main Menu", versionLine(), INSTANCE_START);
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        // Meteor posts ticks on the title screen too, so the first one starts the activity before any world is joined.
        // Waiting for it rather than starting at init also means the saved discord-rpc setting has been loaded.
        if (!started && enabled()) {
            ticks = 0;
            push(true);
            return;
        }
        if (++ticks < UPDATE_INTERVAL_TICKS) {
            // Switching into or out of the paver shows straight away rather than up to 5 seconds later.
            if (enabled() && highwayActive() != wasHighway) push(true);
            return;
        }
        ticks = 0;
        push(false);
    }

    /** Re-evaluates the activity right away, e.g. when the setting is toggled. */
    public static void refresh() {
        push(true);
    }

    private static void push(boolean force) {
        if (!enabled()) {
            stop();
            return;
        }
        ensureStarted();

        if (mc.player == null || mc.world == null) {
            wasHighway = false;
            set("Main Menu", versionLine(), INSTANCE_START, force);
            return;
        }

        boolean highway = highwayActive();
        if (highway && !wasHighway) highwayStart = now();
        wasHighway = highway;

        if (highway && HighwayState.get().getTickCounter() > 20) {
            set(highwayLine1(), highwayLine2(), highwayStart, force);
        } else {
            set(serverLine(), versionLine(), INSTANCE_START, force);
        }
    }

    private static void set(String details, String state, long start) {
        set(details, state, start, true);
    }

    private static void set(String details, String state, long start, boolean force) {
        if (!force && details.equals(lastDetails) && java.util.Objects.equals(state, lastState)) return;
        lastDetails = details;
        lastState = state;

        rpc.setDetails(details);
        rpc.setState(state);
        rpc.setStart(start);
        DiscordIPC.setActivity(rpc);
        debug("Updated RPC.");
    }

    private static void ensureStarted() {
        if (started) return;
        DiscordIPC.start(CLIENT_ID, null);
        rpc.setLargeImage("musheor_logo", "Musheor");
        started = true;
        lastDetails = lastState = null;
    }

    private static void stop() {
        if (!started) return;
        DiscordIPC.stop();
        started = false;
        lastDetails = lastState = null;
    }

    private static boolean enabled() {
        return Manager != null && Manager.discordRpc.get();
    }

    private static boolean highwayActive() {
        return HighwayBuilder.HWB != null && HighwayBuilder.HWB.isActive();
    }

    private static long now() {
        return System.currentTimeMillis() / 1000L;
    }

    private static String serverLine() {
        if (mc.isInSingleplayer()) return "Playing singleplayer";
        ServerInfo server = mc.getCurrentServerEntry();
        return server != null ? "Playing on " + server.address : "Playing multiplayer";
    }

    private static String versionLine() {
        return "Musheor " + VERSION;
    }

    private static String highwayLine1() {
        return String.format(
            "Obsidian placed | mined: %s | %s",
            formatCount(HighwayState.get().getObsidianPlaced()),
            formatCount(HighwayState.get().getObsidianMined())
        );
    }

    private static String highwayLine2() {
        return String.format(
            "Lifetime: %s placed | %s mined",
            formatCount(HighwayState.get().getLifetimeObsidianPlaced()),
            formatCount(HighwayState.get().getLifetimeObsidianMined())
        );
    }
}
