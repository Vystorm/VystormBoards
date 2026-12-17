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

/** Where Boards work runs: the player's, the place's or the global thread (Folia), else right here. Any thread. */
final class BoardThreads {
    private BoardThreads() {}

    /** Work about a player or entity on its thread: inline when already there (always on Paper), without tasks (tests) also inline. */
    static boolean onThread(BoardsPlugin plugin, Entity entity, Runnable work) {
        TaskGroup group = plugin == null ? null : plugin.tasks;
        if (group == null) { work.run(); return true; }
        return group.runFor(entity, work);
    }

    /** Work for a player one tick later on his thread (menus open after the click event); inline without tasks (tests). */
    static void nextTick(BoardsPlugin plugin, Player player, Runnable work) {
        TaskGroup group = plugin == null ? null : plugin.tasks;
        if (group == null) { work.run(); return; }
        group.entity(player, work);
    }

    /** Core's task part from the plugin's hub; the delegating default without a plugin or before Core is bound (tests). */
    static TaskGroupInterface taskParts(BoardsPlugin plugin) {
        API bound = plugin == null ? null : plugin.core;
        return bound == null ? TaskGroupInterface.DEFAULT : bound.tasks();
    }

    /** Whether this thread may touch the entity: always on Paper, on Folia only the thread of its region. */
    static boolean owns(BoardsPlugin plugin, Entity entity) {
        TaskGroupInterface parts = taskParts(plugin);
        return !parts.regionThreaded() || parts.owns(entity);
    }

    /** Work for a player after {@code delay} ticks on his thread; when he has left by then, the same work without him. */
    static void laterFor(BoardsPlugin plugin, Player player, long delay, Runnable work) {
        TaskGroup group = plugin == null ? null : plugin.tasks;
        if (group != null) group.entityLater(player, delay, work, work);
    }

    /** Work about a place on the thread that owns it (Folia), else right here. */
    static void atPlace(BoardsPlugin plugin, Location at, Runnable work) {
        TaskGroup group = plugin == null ? null : plugin.tasks;
        TaskGroupInterface parts = taskParts(plugin);
        if (group == null || at == null || !parts.regionThreaded() || parts.owns(at)) work.run();
        else group.region(at, work);
    }

    /** Every online player, on Folia each on his own thread; while disabling on Folia nobody (players cannot be touched then). */
    static void eachPlayer(BoardsPlugin plugin, java.util.function.Consumer<Player> work) {
        TaskGroup group = plugin == null ? null : plugin.tasks;
        if (group != null && taskParts(plugin).regionThreaded()) {
            if (plugin.owner.isEnabled()) group.eachPlayer(work);
            return;
        }
        for (Player player : List.copyOf(Bukkit.getOnlinePlayers())) work.accept(player);
    }

    /** A board click command through Core: the console on the global thread, a player's on his own (Folia). */
    static java.util.concurrent.CompletableFuture<Boolean> runCommand(BoardsPlugin plugin, Player player, String command, boolean console) {
        TaskGroup group = plugin == null ? null : plugin.tasks;
        if (group == null) return java.util.concurrent.CompletableFuture.completedFuture(
                console ? Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command) : player.performCommand(command));
        return console ? group.console(command) : group.command(player, command);
    }
}
