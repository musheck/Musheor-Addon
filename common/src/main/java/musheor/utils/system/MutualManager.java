// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils.system;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.orbit.EventHandler;
import musheor.compat.VersionHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.Identifier;

import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public class MutualManager {
    public static final MutualManager mutualManager = new MutualManager();
    public static final Identifier PLUS_CAPE = Identifier.of("template", "musheorpluscape.png");

    // ── Remote config ───────────────────────────────────────────────
    // Your Cloudflare Worker URL — no secrets needed on the client side.
    // The worker handles GitHub auth server-side.
    private static final String UUID_LIST_URL = "https://mutuals.musheck.dev";

    // ── UUID sets (populated at startup from remote) ─────────────────
    private static final Set<UUID> POST = Collections.synchronizedSet(new HashSet<>());
    private static final Set<UUID> KEK  = Collections.synchronizedSet(new HashSet<>());
    private static final Set<UUID> DEVS  = Collections.synchronizedSet(new HashSet<>());

    private final Set<UUID> mutual = Collections.synchronizedSet(new HashSet<>());
    private final MinecraftClient mc = MinecraftClient.getInstance();

    private volatile boolean loaded = false;

    private MutualManager() {
        MeteorClient.EVENT_BUS.subscribe(this);
        fetchRemoteUUIDs(); // kick off async fetch on construction
    }

    // ── Remote fetch (async — won't block game startup) ──────────────

    /**
     * Fetches the UUID lists from the remote JSON endpoint on a background thread.
     * Expected JSON format:
     * {
     *   "kek":  ["uuid-1", "uuid-2", ...],
     *   "post": ["uuid-3", "uuid-4", ...],
     *   "evil": ["uuid-5", ...]
     * }
     */
    public void fetchRemoteUUIDs() {
        CompletableFuture.runAsync(() -> {
            try {
                HttpURLConnection conn = (HttpURLConnection) URI.create(UUID_LIST_URL)
                    .toURL()
                    .openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(5000);
                conn.setRequestProperty("User-Agent", "MusheorAddon");

                if (conn.getResponseCode() != 200) {
                    System.err.println("[MutualManager] Failed to fetch UUID list: HTTP " + conn.getResponseCode());
                    return;
                }

                InputStreamReader reader = new InputStreamReader(
                    conn.getInputStream(), StandardCharsets.UTF_8
                );

                JsonObject json = new Gson().fromJson(reader, JsonObject.class);
                reader.close();
                parseAndFill(json, "kek", KEK);
                parseAndFill(json, "post", POST);
                parseAndFill(json, "devs", DEVS);

                loaded = true;
                System.out.println("[MutualManager] Loaded "
                    + KEK.size() + " KEK, "
                    + POST.size() + " POST, "
                    + DEVS.size() + " DEVS from remote.");

            } catch (Exception e) {
                System.err.println("[MutualManager] Error fetching remote UUID list, using fallback.");
                e.printStackTrace();
            }
        });
    }

    /**
     * Parse a JSON array of UUID strings into the target set.
     * Clears the set first so remote data fully replaces any fallback.
     */
    private void parseAndFill(JsonObject root, String key, Set<UUID> target) {
        if (!root.has(key)) return;

        target.clear();
        JsonArray array = root.getAsJsonArray(key);
        for (JsonElement element : array) {
            try {
                target.add(UUID.fromString(element.getAsString()));
            } catch (IllegalArgumentException e) {
                System.err.println("[MutualManager] Skipping invalid UUID: " + element.getAsString());
            }
        }
    }

    @EventHandler
    public void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.getNetworkHandler() == null) return;
        mutual.clear();
        for (PlayerListEntry entry : mc.getNetworkHandler().getPlayerList()) {
            if (entry.getProfile() != null) {
                UUID uuid = VersionHelper.get().getUUID(entry);
                if (POST.contains(uuid) || KEK.contains(uuid) || DEVS.contains(uuid)) {
                    mutual.add(uuid);
                }
            }
        }
    }

    public static MutualManager getInstance() { return mutualManager; }

    public boolean isLoaded()                     { return loaded; }

    public boolean hasCape(UUID uuid)             { return mutual.contains(uuid); }
    public boolean hasCape(PlayerEntity player)   { return player != null && hasCape(player.getUuid()); }

    public boolean isPost(PlayerEntity player)    { return POST.contains(player.getUuid()); }
    public boolean isKek(PlayerEntity player)     { return KEK.contains(player.getUuid()); }
    public boolean isDevs(PlayerEntity player)     { return DEVS.contains(player.getUuid()); }

    /**
     * Whether the render-mutuals setting lets us draw mutual effects (glow, team color, cape) on this player:
     * everyone with ShowAll, everyone but ourselves with DisableSelf, nobody with Disabled.
     */
    public boolean shouldRender(PlayerEntity player) {
        if (player == null || MusheorSystem.Manager == null) return false;
        return switch (MusheorSystem.Manager.renderMutuals.get()) {
            case ShowAll -> true;
            case DisableSelf -> mc.player == null || !player.getUuid().equals(mc.player.getUuid());
            case Disabled -> false;
        };
    }

    public boolean shouldGlow(UUID uuid)          { return mutual.contains(uuid); }
    public boolean shouldGlow(PlayerEntity player) { return player != null && shouldGlow(player.getUuid()); }
}
