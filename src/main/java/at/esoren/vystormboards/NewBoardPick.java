package at.esoren.vystormboards;

import Vystorm.vystorm_core.API;
import Vystorm.vystorm_core.panel.FallbackContext;
import Vystorm.vystorm_core.panel.PanelAction;
import Vystorm.vystorm_core.panel.PanelSession;
import Vystorm.vystorm_core.panel.PanelSpec;
import Vystorm.vystorm_core.panel.Result;
import Vystorm.vystorm_core.picker.PickCandidate;
import Vystorm.vystorm_core.picker.PickFaces;
import Vystorm.vystorm_core.picker.PickKind;
import Vystorm.vystorm_core.picker.PickReturn;
import Vystorm.vystorm_core.picker.PickVerdict;
import Vystorm.vystorm_core.picker.Picked;
import Vystorm.vystorm_core.picker.WorldPick;
import Vystorm.vystorm_core.visual.Point3;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

/**
 * The parts of "New board" that name Vystorm Core 0.71.0 types (world pick, pick return, chest fallback context). Only
 * reached after {@code CoreApi.has("world-pick")} or {@code CoreApi.has("panel-fallback-context")}, so the plugin still
 * loads on Core 0.65.0.
 */
final class NewBoardPick {
    /** As far as {@code /boards create} looks for the wall. */
    static final int REACH = 10;

    private NewBoardPick() {}

    /** The chest fallback with the panel's session and a returning pick's result. */
    static void contextFallback(PanelSpec.Builder spec, NewBoardPanel panel) {
        spec.contextFallback((player, ctx) -> {
            Result status = ctx.result().orElse(null);
            // the status slot shows the result: no extra chat line, but only once the chest is really open
            if (panel.openChest(player, ctx.session(), ctx, status) && status != null && !status.message().isEmpty()) ctx.resultShown();
        });
    }

    /** From the screen: back to the form with its session when the board was made or the pick was cancelled. */
    static Result fromPanel(BoardsPlugin plugin, API core, PanelAction action, NewBoardPanel.Form form) {
        return core.gui().pickers().world(action, pick(plugin, action.player(), form));
    }

    /** From the chest: back to the same panel with the chest's session where Core gave a context, else to this chest. */
    static void fromChest(BoardsPlugin plugin, API core, Player player, NewBoardPanel.Form form, PanelSession session,
                          Object context, NewBoardPanel panel) {
        PickReturn back = context instanceof FallbackContext ctx ? PickReturn.panel(ctx)
                : PickReturn.to(next -> panel.openChest(next, session, null, null));
        core.gui().pickers().world(plugin.owner(), player, pick(plugin, player, form), back);
    }

    static WorldPick pick(BoardsPlugin plugin, Player viewer, NewBoardPanel.Form form) {
        String size = form.width() + "x" + form.height();
        return WorldPick.builder(plugin.lang().plain(viewer, "new-board.pick-title", "name", form.id(), "size", size))
                .subtitle(plugin.lang().plain(viewer, "new-board.pick-subtitle"))
                .target(PickKind.FACE)
                .faces(PickFaces.SIDES)
                .reach(REACH)
                .check((player, c) -> {
                    BoardsPlugin.Outcome problem = room(plugin, c, form);
                    return problem == null ? PickVerdict.ok() : PickVerdict.deny(plugin.lang().plain(player, problem.key(), problem.values()));
                })
                .outline((player, c) -> c.target() instanceof Picked.Face face ? List.of(outline(face, form.width(), form.height())) : List.of())
                .onPick((player, c) -> {
                    if (!player.hasPermission(NewBoardPanel.PERMISSION)) return Result.error(plugin.lang().plain(player, "new-board.denied"));
                    Picked.Face face = (Picked.Face) c.target();
                    World world = Bukkit.getWorld(face.world());
                    if (world == null) return Result.error(plugin.lang().plain(player, "look-at-wall"));
                    Block wall = world.getBlockAt(face.block().x(), face.block().y(), face.block().z());
                    BoardsPlugin.Outcome outcome = plugin.createBoard(player, form.id(), form.width(), form.height(), wall, face.face());
                    if (outcome == null) return Result.error("");
                    String text = plugin.lang().plain(player, outcome.key(), outcome.values());
                    if (!outcome.created()) return Result.error(text);
                    // the form starts empty again; the size stays for the next board
                    if (c.session() != null) c.session().put(NewBoardPanel.KEY_NAME, "");
                    return Result.ok(text);
                })
                .build();
    }

    private static BoardsPlugin.Outcome room(BoardsPlugin plugin, PickCandidate c, NewBoardPanel.Form form) {
        if (!(c.target() instanceof Picked.Face face)) return new BoardsPlugin.Outcome("look-at-wall");
        World world = Bukkit.getWorld(face.world());
        if (world == null) return new BoardsPlugin.Outcome("look-at-wall");
        return plugin.room(world.getBlockAt(face.block().x(), face.block().y(), face.block().z()), face.face(), form.width(), form.height());
    }

    /** The frame cells of a board on {@code face}: from the cell in front of the face (top-left) to the bottom-right tile. */
    static WorldPick.Box outline(Picked.Face face, int width, int height) {
        int fx = face.face().getModX(), fz = face.face().getModZ();
        var front = face.front();
        int[] last = Geometry.tile(front.x(), front.y(), front.z(), fx, fz, width - 1, height - 1);
        double minX = Math.min(front.x(), last[0]), minY = Math.min(front.y(), last[1]), minZ = Math.min(front.z(), last[2]);
        double maxX = Math.max(front.x(), last[0]) + 1, maxY = Math.max(front.y(), last[1]) + 1, maxZ = Math.max(front.z(), last[2]) + 1;
        return new WorldPick.Box(new Point3(minX, minY, minZ), new Point3(maxX, maxY, maxZ));
    }
}
