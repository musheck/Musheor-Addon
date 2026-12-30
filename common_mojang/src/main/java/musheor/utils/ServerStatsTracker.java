// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils;

import com.google.gson.JsonObject;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.network.Http;
import meteordevelopment.meteorclient.utils.network.MeteorExecutor;
import meteordevelopment.orbit.EventHandler;
import musheor.compat.VersionHelper;
import musheor.modules.automation.HighwayBuilder;
import musheor.utils.system.MusheorSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.stats.Stats;
import net.minecraft.stats.StatsCounter;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import musheor.utils.internal.HighwayState;

import java.net.http.HttpResponse;
import java.util.concurrent.RejectedExecutionException;

import static musheor.utils.Handlers.mc;
import static musheor.utils.system.MusheorSystem.Manager;

public class ServerStatsTracker {

    int tick = 0;
    // Sends a fresh stats request to the server. The response arrives asynchronously
    // and updates mc.player.getStatHandler() via StatisticsS2CPacket.
    public static void requestUpdate() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.connection == null) return;
        mc.player.connection.send(new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.REQUEST_STATS));
    }

    // Reads the current cached server stats into HighwayState's lifetime fields.
    // Safe to call at any time; reflects whatever the server last sent us.
    public static void syncToState() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;

        StatsCounter stats = mc.player.getStats();
        HighwayState state = HighwayState.get();

        int mined    = stats.getValue(Stats.BLOCK_MINED, Blocks.OBSIDIAN);
        int placed   = stats.getValue(Stats.ITEM_USED,  Items.OBSIDIAN);
        int echests  = stats.getValue(Stats.BLOCK_MINED, Blocks.ENDER_CHEST);
        int nrack    = stats.getValue(Stats.BLOCK_MINED, Blocks.NETHERRACK);

        state.setLifetimeObsidianMined(mined);
        state.setLifetimeObsidianPlaced(placed);
        state.setLifetimeEchestsMined(echests);
        state.setLifetimeNetherrackMined(nrack);
        state.setLifetimeBlocksMined(mined + echests + nrack);
    }

    // Convenience: request a server refresh and immediately read whatever is cached.
    // The "fresh" values will arrive at the next syncToState() call after the server responds.
    public static void refresh() {
        requestUpdate();
        syncToState();
        MusheorSystem.debug("Stats requested, updating...");
    }

    private static volatile String lastStamp = null;

    /** Call from the game thread. Returns instantly; the POST runs off-thread. */
    public static void upload(String apiKey) {
        if (apiKey == null || apiKey.isEmpty()) return; // user hasn't linked in Discord yet

        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getUser() == null) return;

        ServerData server = mc.getCurrentServer();
        if (server == null) return; // singleplayer / no active server -> nothing to post

        HighwayState state = HighwayState.get();

        JsonObject p = new JsonObject();
        p.addProperty("uuid",            mc.player.getStringUUID());
        p.addProperty("username",        mc.getUser().getName());
        p.addProperty("server",          server.ip);
        p.addProperty("obsidianMined",   state.getLifetimeObsidianMined());
        p.addProperty("obsidianPlaced",  state.getLifetimeObsidianPlaced());
        p.addProperty("echestsMined",    state.getLifetimeEchestsMined());
        p.addProperty("netherrackMined", state.getLifetimeNetherrackMined());
        p.addProperty("blocksMined",     state.getLifetimeBlocksMined());
        p.addProperty("timestamp",       System.currentTimeMillis()); // signed -> server rejects stale/replayed

        String body = VersionHelper.get().getGson().toJson(p);

        // Skip identical posts. Key in the stamp so switching keys always re-sends.
        String stamp = apiKey.hashCode() + ":" + body;
        if (stamp.equals(lastStamp)) return;
        lastStamp = stamp;

        try {
            MeteorExecutor.execute(() -> send(body, apiKey));
        } catch (RejectedExecutionException ignored) {
            // queue full -> skip this round rather than block the game
        }
    }

    private static void send(String body, String apiKey) {
        HttpResponse<String> res = Http.post("https://api.musheck.dev/stats")
            .bearer(apiKey)                          // -> Authorization: Bearer <key>
            .bodyJson(body)                          // sends the string verbatim, Content-Type application/json
            .exceptionHandler(e -> MusheorSystem.debug("Stats upload failed: " + e.getMessage()))
            .sendStringResponse();

        int code = res.statusCode();
        if (code / 100 != 2) {
            lastStamp = null; // allow retry next cycle
            if (code == 401 || code == 403)
                MusheorSystem.debug("Stats rejected: key invalid, blacklisted, or UUID not yours.");
            else
                MusheorSystem.debug("Stats upload rejected: HTTP " + code);
        }
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.level == null) return;
        if (!Modules.get().get(HighwayBuilder.class).isActive()) return;

        if (++tick % (Manager.postIntervalSeconds.get() * 20) == 0) {
            ServerStatsTracker.syncToState();       // read what arrived since last request
            upload(Manager.apiKey.get());           // post current numbers, off-thread
            ServerStatsTracker.requestUpdate();     // ask for fresh numbers for next cycle
            tick = 0;
        }
    }
}
