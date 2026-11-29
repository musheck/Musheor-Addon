// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils.system;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Fetches per-server highway configurations from the remote API
 * (highways.musheck.dev) so distances can be updated — or new servers
 * added — without recompiling the addon.
 *
 * JSON format:
 * {
 *   "2b2t": {
 *     "ring_distances":    [500, 1000, ...],
 *     "diamond_distances": [2500, 5000, ...]
 *   },
 *   "constantiam": {
 *     "ring_distances":    [...],
 *     "diamond_distances": [...]
 *   }
 * }
 *
 * Usage — distance arrays:
 *   HighwayNetworkManager.getInstance().getRingDistances("2b2t");
 *   HighwayNetworkManager.getInstance().getDiamondDistances("2b2t");
 *
 * Usage — dynamic server list (for StringSetting supplier):
 *   .supplier(HighwayNetworkManager.getInstance()::getServerNames)
 */
public class HighwayNetworkManager {

    // ── Remote config ────────────────────────────────────────────────
    private static final String HIGHWAY_URL = "https://highways.musheck.dev";

    // ── Per-server config record ──────────────────────────────────────
    public record HighwayServerConfig(double[] ringDistances, double[] diamondDistances) {
        public static final HighwayServerConfig EMPTY =
            new HighwayServerConfig(new double[0], new double[0]);
    }

    // ── Fallback for 2b2t (used until remote fetch completes / if it fails) ──
    private static final HighwayServerConfig FALLBACK_2B2T = new HighwayServerConfig(
        new double[]{
            500, 1000, 1500, 2000, 2500, 7500,
            55000, 62500, 100000, 125000, 250000, 500000,
            750000, 1000000, 1250000, 1875000, 2500000, 3750000
        },
        new double[]{
            2500, 5000, 25000, 50000, 125000, 250000, 500000, 3750000
        }
    );

    private static final Map<String, HighwayServerConfig> FALLBACK_CONFIGS;
    static {
        Map<String, HighwayServerConfig> m = new LinkedHashMap<>();
        m.put("2b2t", FALLBACK_2B2T);
        FALLBACK_CONFIGS = Collections.unmodifiableMap(m);
    }

    // INSTANCE must be declared after FALLBACK_CONFIGS so the AtomicReference
    // is initialized with the fallback map, not null.
    public static final HighwayNetworkManager INSTANCE = new HighwayNetworkManager();

    // ── Live config map (swapped in atomically once fetch completes) ──
    private final AtomicReference<Map<String, HighwayServerConfig>> configs =
        new AtomicReference<>(FALLBACK_CONFIGS);

    // ── Callbacks — fired once after a successful remote fetch ────────
    // CopyOnWriteArrayList so modules can register from any thread safely.
    private final CopyOnWriteArrayList<Runnable> onLoadedCallbacks = new CopyOnWriteArrayList<>();

    private volatile boolean loaded = false;

    private HighwayNetworkManager() {
        fetchRemoteHighways();
    }

    // ── Remote fetch ─────────────────────────────────────────────────

    public void fetchRemoteHighways() {
        CompletableFuture.runAsync(() -> {
            try {
                HttpURLConnection conn = (HttpURLConnection) URI.create(HIGHWAY_URL)
                    .toURL()
                    .openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(5_000);
                conn.setReadTimeout(5_000);
                conn.setRequestProperty("User-Agent", "MusheorAddon");

                if (conn.getResponseCode() != 200) {
                    System.err.println("[HighwayNetworkManager] HTTP " + conn.getResponseCode()
                        + " — keeping fallback configs.");
                    return;
                }

                InputStreamReader reader = new InputStreamReader(
                    conn.getInputStream(), StandardCharsets.UTF_8
                );

                JsonObject root = new Gson().fromJson(reader, JsonObject.class);
                reader.close();

                Map<String, HighwayServerConfig> parsed = new LinkedHashMap<>();

                for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
                    String     serverKey  = entry.getKey();
                    JsonObject serverData = entry.getValue().getAsJsonObject();

                    double[] ring    = parseDoubleArray(serverData, "ring_distances");
                    double[] diamond = parseDoubleArray(serverData, "diamond_distances");

                    // Fall back to existing values for this server if a key is missing
                    HighwayServerConfig existing = configs.get().getOrDefault(
                        serverKey, HighwayServerConfig.EMPTY
                    );
                    if (ring    == null || ring.length    == 0) ring    = existing.ringDistances();
                    if (diamond == null || diamond.length == 0) diamond = existing.diamondDistances();

                    parsed.put(serverKey, new HighwayServerConfig(ring, diamond));
                }

                // Merge: keep any fallback servers not present in the remote response
                Map<String, HighwayServerConfig> merged = new LinkedHashMap<>(configs.get());
                merged.putAll(parsed);
                configs.set(Collections.unmodifiableMap(merged));

                loaded = true;
                System.out.println("[HighwayNetworkManager] Loaded configs for servers: "
                    + configs.get().keySet());

                // Notify any registered callbacks (e.g. to refresh setting suppliers)
                for (Runnable cb : onLoadedCallbacks) {
                    try { cb.run(); } catch (Exception e) {
                        System.err.println("[HighwayNetworkManager] Callback error: " + e.getMessage());
                    }
                }

            } catch (Exception e) {
                System.err.println("[HighwayNetworkManager] Error fetching remote data, using fallback.");
                e.printStackTrace();
            }
        });
    }

    private double[] parseDoubleArray(JsonObject root, String key) {
        if (!root.has(key)) return null;

        JsonArray array  = root.getAsJsonArray(key);
        double[]  result = new double[array.size()];

        for (int i = 0; i < array.size(); i++) {
            JsonElement el = array.get(i);
            try {
                result[i] = el.getAsDouble();
            } catch (NumberFormatException e) {
                System.err.println("[HighwayNetworkManager] Skipping invalid number in '"
                    + key + "': " + el);
            }
        }
        return result;
    }

    // ── Public API ───────────────────────────────────────────────────

    public static HighwayNetworkManager getInstance() { return INSTANCE; }

    public boolean isLoaded() { return loaded; }

    /**
     * Returns the highway config for the given server key (e.g. "2b2t").
     * Falls back to {@link HighwayServerConfig#EMPTY} if the server is unknown.
     */
    public HighwayServerConfig getConfig(String serverKey) {
        var map = configs.get();
        if (map == null) return HighwayServerConfig.EMPTY;
        return map.getOrDefault(serverKey, HighwayServerConfig.EMPTY);
    }

    /**
     * Returns the live list of known server names, sorted alphabetically.
     * This is what you pass to a StringSetting supplier — it's called lazily
     * each time the dropdown opens, so newly loaded servers appear automatically.
     */
    public List<String> getServerNames() {
        List<String> names = new ArrayList<>(configs.get().keySet());
        Collections.sort(names);
        if (names.isEmpty()) return Collections.emptyList();
        return names;
    }

    /**
     * Register a callback to be fired once after a successful remote fetch.
     * Use this to trigger any post-load logic in your module (e.g. rebuilding
     * the highway graph with the freshly loaded server list).
     *
     * If the manager has already loaded by the time you register, the callback
     * is fired immediately on the calling thread.
     */
    public void onLoaded(Runnable callback) {
        if (loaded) {
            callback.run();
        } else {
            onLoadedCallbacks.add(callback);
        }
    }

    public double[] getRingDistances(String serverKey) {
        return getConfig(serverKey).ringDistances();
    }

    public double[] getDiamondDistances(String serverKey) {
        return getConfig(serverKey).diamondDistances();
    }
}
