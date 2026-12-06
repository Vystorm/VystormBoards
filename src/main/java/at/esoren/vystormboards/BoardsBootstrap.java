package at.esoren.vystormboards;

import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

public final class BoardsBootstrap extends JavaPlugin {
    static final String MIN_CORE = "0.65.0";
    private Object delegate;
    private Runnable shutdown;

    /** Returns the Core-backed implementation, or null in Lite mode or after shutdown. */
    public Object fullPlugin() {
        return delegate;
    }

    @Override public void onEnable() {
        Plugin core = getServer().getPluginManager().getPlugin("vystorm_core");
        if (supported(core)) {
            BoardsPlugin full = new BoardsPlugin(this);
            delegate = full;
            shutdown = full::onDisable;
            full.onEnable();
        } else {
            LiteMode lite = new LiteMode(this);
            shutdown = lite::disable;
            lite.enable();
        }
    }

    static boolean supported(Plugin core) {
        return core != null && core.isEnabled() && supportedVersion(core.getDescription().getVersion());
    }

    static boolean supportedVersion(String version) {
        try {
            String[] parts = version.split("[-+]", 2)[0].split("\\.", -1);
            String[] minimum = MIN_CORE.split("\\.");
            int comparison = 0;
            for (int i = 0; i < Math.max(parts.length, minimum.length); i++) {
                int value = i < parts.length ? Integer.parseUnsignedInt(parts[i]) : 0;
                int required = i < minimum.length ? Integer.parseInt(minimum[i]) : 0;
                if (comparison == 0) comparison = Integer.compareUnsigned(value, required);
            }
            return comparison >= 0;
        } catch (NumberFormatException invalid) {
            return false;
        }
    }

    @Override public void onDisable() {
        delegate = null;
        if (shutdown != null) shutdown.run();
        shutdown = null;
    }
}
