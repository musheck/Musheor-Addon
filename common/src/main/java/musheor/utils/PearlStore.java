// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils;

import com.google.gson.*;
import net.minecraft.util.math.BlockPos;

import java.io.*;
import java.nio.file.*;
import java.util.*;

public class PearlStore {

    public static class PearlRecord {
        public String ownerName;
        public BlockPos trapdoorPos;
        public int entityId; // ephemeral, updated at runtime; -1 if unknown

        public PearlRecord(String ownerName, BlockPos trapdoorPos, int entityId) {
            this.ownerName = ownerName;
            this.trapdoorPos = trapdoorPos;
            this.entityId = entityId;
        }
    }

    private static final Path SAVE_PATH = Path.of("meteor-client/pearls.json");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    // In-memory list; source of truth
    private static final List<PearlRecord> records = new ArrayList<>();

    public static List<PearlRecord> getRecords() {
        return records;
    }

    // Upsert: if a record with the same trapdoorPos exists, update it; otherwise add
    public static void upsert(String ownerName, BlockPos trapdoorPos, int entityId) {
        for (PearlRecord r : records) {
            if (r.trapdoorPos.equals(trapdoorPos)) {
                r.ownerName = ownerName;
                r.entityId = entityId;
                save();
                return;
            }
        }
        records.add(new PearlRecord(ownerName, trapdoorPos, entityId));
        save();
    }

    // Update only the entity ID for an existing record (e.g. on reconnect)
    public static void updateEntityId(BlockPos trapdoorPos, int entityId) {
        for (PearlRecord r : records) {
            if (r.trapdoorPos.equals(trapdoorPos)) {
                r.entityId = entityId;
                // No save needed; entity ID is ephemeral
                return;
            }
        }
    }

    // Look up a record by trapdoor position (used when pearl.getOwner() returns null)
    public static PearlRecord getByTrapdoor(BlockPos trapdoorPos) {
        for (PearlRecord r : records) {
            if (r.trapdoorPos.equals(trapdoorPos)) return r;
        }
        return null;
    }

    public static void removeByEntityId(int entityId) {
        records.removeIf(r -> r.entityId == entityId);
        // Don't save on removal — we only save intentional clears elsewhere
        save();
    }

    public static void removeByOwner(String playerName) {
        records.removeIf(r -> r.ownerName.equalsIgnoreCase(playerName));
        save();
    }

    public static void clearRecord() {
        records.clear();
        save();
    }

    public static List<PearlRecord> getByOwner(String ownerName) {
        List<PearlRecord> result = new ArrayList<>();
        for (PearlRecord r : records) {
            if (r.ownerName.equalsIgnoreCase(ownerName)) result.add(r);
        }
        return result;
    }

    public static void save() {
        try {
            Files.createDirectories(SAVE_PATH.getParent());
            JsonArray arr = new JsonArray();
            for (PearlRecord r : records) {
                JsonObject obj = new JsonObject();
                obj.addProperty("owner", r.ownerName);
                obj.addProperty("entityId", r.entityId);
                obj.addProperty("x", r.trapdoorPos.getX());
                obj.addProperty("y", r.trapdoorPos.getY());
                obj.addProperty("z", r.trapdoorPos.getZ());
                arr.add(obj);
            }
            Files.writeString(SAVE_PATH, GSON.toJson(arr));
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    public static void load() {
        records.clear();
        if (!Files.exists(SAVE_PATH)) return;
        try {
            String json = Files.readString(SAVE_PATH);
            JsonArray arr = JsonParser.parseString(json).getAsJsonArray();
            for (JsonElement el : arr) {
                JsonObject obj = el.getAsJsonObject();
                String owner = obj.get("owner").getAsString();
                int entityId = obj.get("entityId").getAsInt();
                int x = obj.get("x").getAsInt();
                int y = obj.get("y").getAsInt();
                int z = obj.get("z").getAsInt();
                records.add(new PearlRecord(owner, new BlockPos(x, y, z), entityId));
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}
