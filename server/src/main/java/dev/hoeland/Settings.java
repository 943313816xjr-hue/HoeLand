package dev.hoeland;

import java.util.*;
import org.bukkit.configuration.ConfigurationSection;

final class Settings {
    final Set<String> worlds;
    final int maxClaims, maxSide, maxVolume, budget, interval;
    final long selectMs, displayMs;
    final boolean particles, protection;

    Settings(ConfigurationSection c) {
        worlds = new HashSet<>(c.getStringList("allowed-worlds"));
        maxClaims = Math.max(1, c.getInt("max-claims", 5));
        maxSide = clamp(c.getInt("max-side", 128), 1, 512);
        maxVolume = Math.max(1, c.getInt("max-volume", 262144));
        selectMs = 1000L * Math.max(1, c.getInt("selection-seconds", 120));
        displayMs = 1000L * Math.max(1, c.getInt("particles.duration-seconds", 12));
        budget = clamp(c.getInt("particles.budget", 160), 32, 512);
        interval = clamp(c.getInt("particles.interval-ticks", 8), 2, 40);
        particles = c.getBoolean("particles.enabled", true);
        protection = c.getBoolean("protection", true);
    }
    private static int clamp(int v, int min, int max) { return Math.min(max, Math.max(min, v)); }
}
