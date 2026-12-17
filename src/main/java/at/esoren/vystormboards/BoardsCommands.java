package at.esoren.vystormboards;

import Vystorm.vystorm_core.API;
import Vystorm.vystorm_core.compat.dialog.*;
import Vystorm.vystorm_core.CoreApi;
import Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage;
import Vystorm.vystorm_core._coreMethods.eventRegulator.EventStages;
import Vystorm.vystorm_core.commands.Arg;
import Vystorm.vystorm_core.commands.CommandContext;
import Vystorm.vystorm_core.commands.CommandSpec;
import Vystorm.vystorm_core.lang.Lang;
import Vystorm.vystorm_core.schedule.TaskGroup;
import Vystorm.vystorm_core.schedule.TaskGroupInterface;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.Statistic;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.hanging.HangingBreakEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerAnimationType;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.server.MapInitializeEvent;
import org.bukkit.map.MapView;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Score;
import org.bukkit.util.Vector;

/** The {@code /boards} command tree for Vystorm Core and its helpers. Built on the server thread; handlers run where Core calls them. */
final class BoardsCommands {
    private BoardsCommands() {}

    /**
     * {@code /boards} as a Vystorm Core command tree: names, aliases, usage and help come from {@code commands.boards.*}
     * in the language files (e.g. {@code /anschlagtafeln liste}, {@code /公告板 列表}); English always works.
     * {@code p} may be {@code null} in tests that only inspect names and help.
     */
    static CommandSpec commandSpec(BoardsPlugin p) {
        return CommandSpec.command("boards").aliases("vboards")
                .permission("vystormboards.admin")
                .executes(ctx -> { if (ctx.sender() instanceof Player player) {
                    if ("vboards".equalsIgnoreCase(ctx.label())) p.picker(player, "", 0);
                    else p.menu(player);
                } else p.list(ctx.sender()); })
                .sub("confirm", s -> s.visibleWhen(sender -> !(sender instanceof Player) && (p == null || BoardsPlugin.on(p, Feature.BOARDS)))
                        .executes(ctx -> p.confirmPending(ctx.sender())))
                .sub("edit", s -> gate(s, p, Feature.BOARDS, Feature.EDITOR).playerOnly().arg(Arg.word("name").optional().suggests((ctx, prefix) -> p.savedNames()))
                        .arg(Arg.word("page").optional()).arg(Arg.word("tile").optional())
                        .executes(ctx -> {
                            if (ctx.get("tile") == null) p.edit(ctx.player(), ctx.get("name"));
                            else try { p.editor.inspect(ctx.player(), ctx.get("name"), Integer.parseInt(ctx.get("page")) - 1, Integer.parseInt(ctx.get("tile")) - 1); }
                            catch (NumberFormatException invalid) { p.lang().send(ctx.player(), "editor.invalid"); }
                        }))
                .sub("create", s -> gate(s, p, Feature.BOARDS)
                        .arg(Arg.word("name").suggests(List.of("board")))
                        .arg(Arg.word("width").suggests(List.of("1", "2", "3", "4")))
                        .arg(Arg.word("height").suggests(List.of("1", "2", "3")))
                        .arg(Arg.word("world").optional().suggests((ctx, prefix) -> Bukkit.getWorlds().stream().map(World::getName).toList()))
                        .arg(Arg.word("x").optional().suggests((ctx, prefix) -> List.of(ctx.sender() instanceof Player who ? Integer.toString(who.getLocation().getBlockX()) : "0")))
                        .arg(Arg.word("y").optional().suggests((ctx, prefix) -> List.of(ctx.sender() instanceof Player who ? Integer.toString(who.getLocation().getBlockY()) : "0")))
                        .arg(Arg.word("z").optional().suggests((ctx, prefix) -> List.of(ctx.sender() instanceof Player who ? Integer.toString(who.getLocation().getBlockZ()) : "0")))
                        .arg(Arg.word("facing").optional().suggests(List.of("north", "east", "south", "west")))
                        .executes(ctx -> p.create(ctx.sender(), legacy(ctx, "create"))))
                .sub("info", s -> gate(s, p, Feature.BOARDS).arg(Arg.word("name").suggests((ctx, prefix) -> new ArrayList<>(p.boards.keySet())))
                        .arg(Arg.choice("detail", "maps").optional())
                        .executes(ctx -> p.info(ctx.sender(), legacy(ctx, "info"))))
                .sub("list", s -> gate(s, p, Feature.BOARDS).executes(ctx -> p.list(ctx.sender())))
                .sub("deadline", s -> gate(s, p, Feature.BOARDS, Feature.POLLS, Feature.POLL_DEADLINES).arg(Arg.word("id").suggests((ctx, prefix) -> new ArrayList<>(p.pollIds())))
                        .arg(Arg.word("time").optional().suggests((ctx, prefix) -> ctx.sender() instanceof Player ? List.of(BoardFormats.deadlineExample(), "set", "clear") : List.of(BoardFormats.deadlineExample(), "clear")))
                        .executes(ctx -> p.deadline(ctx.sender(), legacy(ctx, "deadline"))))
                .sub("poll", s -> gate(s, p, Feature.BOARDS, Feature.POLLS).arg(Arg.word("id").optional().suggests((ctx, prefix) -> new ArrayList<>(p.pollIds())))
                        .arg(Arg.choice("action", "close", "open", "reset").optional())
                        .arg(Arg.choice("confirm", "confirm").optional())
                        .executes(ctx -> p.poll(ctx.sender(), legacy(ctx, "poll"))))
                .sub("guestbook", s -> gate(s, p, Feature.BOARDS, Feature.GUESTBOOKS).arg(Arg.word("id").optional().suggests((ctx, prefix) -> new ArrayList<>(p.guestbooks.ids())))
                        .arg(Arg.choice("action", "remove", "clear", "page").optional())
                        .arg(Arg.word("number").optional().suggests((ctx, prefix) ->
                                p.guestbooks.entries(java.util.Objects.toString(ctx.get("id"), "").toLowerCase(Locale.ROOT)).stream()
                                        .map(entry -> entry.id().toString()).toList()))
                        .executes(ctx -> p.guestbook(ctx.sender(), ctx.get("id"), ctx.get("action"), ctx.get("number"))))
                .sub("photos", s -> gate(s, p, Feature.BOARDS, Feature.PHOTOS).arg(Arg.word("name").suggests((ctx, prefix) -> new ArrayList<>(p.boards.keySet())))
                        .arg(Arg.word("source").optional().suggests((ctx, prefix) -> {
                            var sources = new ArrayList<>(List.of("gallery", "newest", "player:", "all:newest", "all:player:"));
                            Bukkit.getOnlinePlayers().forEach(who -> sources.add("player:" + who.getName()));
                            return sources;
                        }))
                        .executes(ctx -> p.photos(ctx.sender(), ctx.get("name"), ctx.get("source"))))
                .sub("import", s -> gate(s, p, Feature.BOARDS).arg(Arg.word("name").suggests((ctx, prefix) -> new ArrayList<>(p.boards.keySet())))
                        .arg(Arg.word("source").suggests((ctx, prefix) -> List.of("decentholograms", "fancyholograms")))
                        .arg(Arg.word("hologram"))
                        .executes(ctx -> p.importHologram(ctx.sender(), ctx.get("name"), ctx.get("source"), ctx.get("hologram"))))
                .sub("ranking", s -> gate(s, p, Feature.BOARDS, Feature.RANKINGS).arg(Arg.word("name").suggests((ctx, prefix) -> new ArrayList<>(p.boards.keySet())))
                        .arg(Arg.word("source").optional().suggests((ctx, prefix) -> p.topSuggestions()))
                        .executes(ctx -> p.showRanking(ctx.sender(), ctx.get("name"), ctx.get("source"))))
                .sub("reload", s -> s.executes(ctx -> p.reload(ctx.sender())))
                .sub("remove", s -> gate(s, p, Feature.BOARDS).arg(Arg.word("name").suggests((ctx, prefix) -> new ArrayList<>(p.boards.keySet())))
                        .executes(ctx -> p.remove(ctx.sender(), legacy(ctx, "remove"))))
                .sub("render", s -> gate(s, p, Feature.BOARDS, Feature.RENDER_INFO).executes(ctx -> p.render(ctx.sender())))
                .sub("top", s -> gate(s, p, Feature.BOARDS, Feature.RANKINGS).arg(Arg.word("source").optional().suggests((ctx, prefix) -> p.topSuggestions()))
                        .arg(Arg.choice("action", "reset").optional())
                        .arg(Arg.choice("confirm", "confirm").optional())
                        .executes(ctx -> p.top(ctx.sender(), legacy(ctx, "top"))))
                .build();
    }

    /**
     * Keeps a subcommand out of help and tab completion while one of its switches is off (asked at every completion,
     * so a switch applies at once; the command still answers the off message).
     */
    static CommandSpec.Builder gate(CommandSpec.Builder sub, BoardsPlugin p, Feature... features) {
        if (p == null) return sub;
        Feature[] needed = features.clone();
        return sub.visibleWhen(() -> {
            for (Feature feature : needed) if (!BoardsPlugin.on(p, feature)) return false;
            return true;
        });
    }

    /** The old argument array ({@code sub} first, then the typed arguments; keywords as their English keys). */
    static String[] legacy(CommandContext ctx, String sub) {
        List<String> out = new ArrayList<>();
        out.add(sub);
        for (Arg<?> arg : ctx.node().args()) {
            Object value = ctx.get(arg.id());
            if (value == null) break;
            out.add(value.toString());
        }
        return out.toArray(String[]::new);
    }
}
