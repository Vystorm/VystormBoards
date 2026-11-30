package at.esoren.vystormboards;

import Vystorm.vystorm_core.API;
import Vystorm.vystorm_core.lang.Lang;
import Vystorm.vystorm_core.region.AreaFlag;
import java.util.EnumMap;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

interface BoardFlags {
    enum Key {
        CLICK("click-boards"), FRAME("board-frame-protection"), CREATE("create-boards");

        final String id;
        Key(String id) { this.id = id; }
    }

    BoardFlags NONE = (key, player, at, tell) -> true;

    boolean allowed(Key key, Player player, Location at, boolean tell);

    static BoardFlags load(boolean supported, API core, Plugin plugin, Lang lang) {
        return supported ? new Registered(core, plugin, lang) : NONE;
    }

    final class Registered implements BoardFlags {
        private final EnumMap<Key, AreaFlag> flags = new EnumMap<>(Key.class);

        Registered(API core, Plugin plugin, Lang lang) {
            var registry = core.area().flags();
            for (Key key : Key.values()) {
                String label = "area-flag." + key.id;
                flags.put(key, registry.register(plugin, key.id, AreaFlag.Kind.PLAYER, lang.ref(label), lang.ref(label + "-desc")));
            }
        }

        public boolean allowed(Key key, Player player, Location at, boolean tell) {
            AreaFlag flag = flags.get(key);
            return tell && player != null ? flag.allowedOrTell(player, at) : flag.allowed(player, at);
        }
    }
}
