package at.esoren.vystormboards;

import Vystorm.vystorm_core.playermenu.PlayerMenu;
import Vystorm.vystorm_core.playermenu.PlayerMenuEntry;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

/**
 * Entry in Core's player menu (sneak + right-click a player): the target's places in every board ranking,
 * listed in the icon and opened in a paged dialog on click.
 */
final class BoardsMenuEntries {
    static final String PERMISSION = "vystormboards.rankings";

    private BoardsMenuEntries() {}

    static void register(BoardsPlugin plugin, Vystorm.vystorm_core.API core) {
        core.gui().registerMenu(plugin.owner(), "my-rankings", plugin.lang().ref("qol.my-rankings"), Material.GOLD_INGOT,
                who -> plugin.playerMenuOn() && who.hasPermission(PERMISSION),
                who -> plugin.rankingMenu(who, who.getName(), 0, () -> BoardsPlugin.runCommand(plugin, who, "vmenu", false)));
        core.admin().register(plugin.owner(), new Vystorm.vystorm_core._uiMethods.admin.AdminModule(
                "boards", "Boards", plugin.owner().getName(), "vboards", NewBoardPanel.PERMISSION, "",
                List.of(new Vystorm.vystorm_core._uiMethods.admin.AdminAction("boards", plugin.lang().ref("qol.boards"),
                        NewBoardPanel.PERMISSION, "", "", "", false))));
        var platform = core.compat().platform();
        core.gui().playerMenu().register(plugin.owner(), PlayerMenuEntry.builder("rankings")
                .priority(230)
                .visibleWhen((viewer, target) -> plugin.playerMenuOn() && viewer.hasPermission(PERMISSION) && !plugin.places(target.getName()).isEmpty())
                .icon((viewer, target) -> {
                    ItemStack item = plugin.lang().name(new ItemStack(Material.GOLD_INGOT), viewer, "menu-rankings", "player", target.getName());
                    List<Component> lore = new ArrayList<>();
                    for (var place : plugin.places(target.getName()).entrySet()) {
                        if (lore.size() >= 10) break;
                        lore.add(plugin.lang().component(viewer, "menu-rankings-line", "name", plugin.label(place.getKey()), "rank", place.getValue().rank(),
                                "value", plugin.format(place.getKey(), place.getValue().value())).decoration(TextDecoration.ITALIC, false));
                    }
                    lore.add(plugin.lang().component(viewer, "qol.open-rankings").decoration(TextDecoration.ITALIC, false));
                    var meta = item.getItemMeta();
                    platform.lore(meta, lore);
                    item.setItemMeta(meta);
                    return item;
                })
                .onClick((viewer, target, click) -> {
                    BoardsPlugin.nextTick(plugin, viewer, () -> plugin.rankingMenu(viewer, target.getName(), 0,
                            () -> { if (target.isOnline()) core.gui().playerMenu().open(viewer, target); }));

                    return PlayerMenu.Result.CLOSE;
                })
                .build());
    }
}
