package at.esoren.vystormboards;

import Vystorm.vystorm_core.CoreApi;
import org.bukkit.plugin.java.JavaPlugin;

/** The plugin.yml main class: checks the Vystorm Core version, then starts {@link BoardsPlugin}. */
public final class BoardsBootstrap extends JavaPlugin {
    static final String MIN_CORE = "0.65.0";
    private Object delegate;
    private Runnable shutdown;

    /** Returns the running implementation for optional integrations, or null before start and after shutdown. */
    public Object fullPlugin() {
        return delegate;
    }

    @Override public void onEnable() {
        if (!CoreApi.atLeast(MIN_CORE)) {
            getLogger().severe("Vystorm Core " + MIN_CORE + " or newer is required; please update Core first.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        BoardsPlugin full = new BoardsPlugin(this);
        delegate = full;
        shutdown = full::onDisable;
        full.onEnable();
    }

    @Override public void onDisable() {
        delegate = null;
        if (shutdown != null) shutdown.run();
        shutdown = null;
    }
}
