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
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.ClientStatusC2SPacket;
import net.minecraft.stat.StatHandler;
import net.minecraft.stat.Stats;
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
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.player.networkHandler == null) return;
        mc.player.networkHandler.sendPacket(new ClientStatusC2SPacket(ClientStatusC2SPacket.Mode.REQUEST_STATS));
    }

    // Reads the current cached server stats into HighwayState's lifetime fields.
    // Safe to call at any time; reflects whatever the server last sent us.
    public static void syncToState() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null) return;

        StatHandler stats = mc.player.getStatHandler();
        HighwayState state = HighwayState.get();

        int mined    = stats.getStat(Stats.MINED, Blocks.OBSIDIAN);
        int placed   = stats.getStat(Stats.USED,  Items.OBSIDIAN);
        int echests  = stats.getStat(Stats.MINED, Blocks.ENDER_CHEST);
        int nrack    = stats.getStat(Stats.MINED, Blocks.NETHERRACK);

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

        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.getSession() == null) return;

        ServerInfo server = mc.getCurrentServerEntry();
        if (server == null) return; // singleplayer / no active server -> nothing to post

        HighwayState state = HighwayState.get();

        JsonObject p = new JsonObject();
        p.addProperty("uuid",            mc.player.getUuidAsString());
        p.addProperty("username",        mc.getSession().getUsername());
        p.addProperty("server",          server.address);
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
        if (mc.player == null || mc.world == null) return;
        if (!Modules.get().get(HighwayBuilder.class).isActive()) return;

        if (++tick % (Manager.postIntervalSeconds.get() * 20) == 0) {
            ServerStatsTracker.syncToState();       // read what arrived since last request
            upload(Manager.apiKey.get());           // post current numbers, off-thread
            ServerStatsTracker.requestUpdate();     // ask for fresh numbers for next cycle
            tick = 0;
        }
    }
}
