package at.esoren.vystormboards;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Per player and click area cooldowns ({@code cooldown} in a click area), so reward buttons cannot be spammed. */
final class ClickCooldowns {
    private final Map<UUID, Map<String, Long>> until = new HashMap<>();
    private long nextPrune;
    private boolean dirty;
    synchronized boolean dirty() { return dirty; }
    synchronized void saved() { dirty = false; }

    synchronized void load(org.bukkit.configuration.file.YamlConfiguration yaml, long now) {
        until.clear();
        for (String id : yaml.getKeys(false)) {
            var areas = yaml.getConfigurationSection(id);
            if (areas == null) continue;
            UUID player;
            try { player = UUID.fromString(id); } catch (IllegalArgumentException invalid) { continue; }
            for (String key : areas.getKeys(false)) {
                long expiry = areas.getLong(key);
                if (expiry > now) until.computeIfAbsent(player, ignored -> new HashMap<>()).put(key, expiry);
            }
        }
        dirty = false;
    }

    synchronized org.bukkit.configuration.file.YamlConfiguration save(long now) {
        var yaml = new org.bukkit.configuration.file.YamlConfiguration();
        until.forEach((player, areas) -> areas.forEach((key, expiry) -> {
            if (expiry > now) yaml.set(player + "." + key, expiry);
        }));
        return yaml;
    }

    /** Seconds left (rounded up) before {@code player} may use {@code area} again, 0 when it is free. */
    synchronized long remaining(UUID player, String area, long nowMillis) {
        Long end = until.getOrDefault(player, Map.of()).get(area);
        return end == null || end <= nowMillis ? 0 : (end - nowMillis + 999) / 1000;
    }

    synchronized void start(UUID player, String area, long nowMillis, int seconds) {
        if (nowMillis >= nextPrune) {
            until.values().forEach(areas -> areas.values().removeIf(end -> end <= nowMillis));
            until.values().removeIf(Map::isEmpty);
            nextPrune = nowMillis + 60_000;
        }
        if (seconds > 0) dirty = true;
        if (seconds > 0) until.computeIfAbsent(player, id -> new HashMap<>()).put(area, nowMillis + seconds * 1000L);
    }

    /** Drops the player's finished cooldowns (on quit); running ones stay, so relogging does not reset them. */
    synchronized void prune(UUID player, long nowMillis) {
        Map<String, Long> areas = until.get(player);
        if (areas == null) return;
        areas.values().removeIf(end -> end <= nowMillis);
        if (areas.isEmpty()) until.remove(player);
    }

    synchronized boolean tracks(UUID player) { return until.containsKey(player); }
}
