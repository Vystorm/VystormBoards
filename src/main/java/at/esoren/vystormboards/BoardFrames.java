package at.esoren.vystormboards;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Entity;
import org.bukkit.entity.GlowItemFrame;
import org.bukkit.entity.ItemFrame;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.MapMeta;
import org.bukkit.map.MapView;
import org.bukkit.persistence.PersistentDataType;

final class BoardFrames {
    /** Spots of the board's frames in loaded chunks: the frames found there (tile index → frames). */
    static Map<Integer, List<ItemFrame>> frames(Board board, org.bukkit.Chunk only, NamespacedKey boardKey) {
        Map<Integer, List<ItemFrame>> found = new HashMap<>();
        World world = Bukkit.getWorld(board.world);
        if (world == null) return found;
        for (int i = 0; i < board.width * board.height; i++) {
            int[] at = Geometry.tile(board.x, board.y, board.z, board.facingX, board.facingZ, i % board.width, i / board.width);
            if (only != null && (only.getX() != at[0] >> 4 || only.getZ() != at[2] >> 4)) continue;
            if (!world.isChunkLoaded(at[0] >> 4, at[2] >> 4) || !world.getChunkAt(at[0] >> 4, at[2] >> 4).isEntitiesLoaded()) continue;
            List<ItemFrame> here = new ArrayList<>();
            // frames holding maps have a full-block box that reaches into the neighbours: match the frame's own block
            for (Entity entity : world.getNearbyEntities(org.bukkit.util.BoundingBox.of(world.getBlockAt(at[0], at[1], at[2])).expand(0.05), e -> e instanceof ItemFrame)) {
                var spot = entity.getLocation();
                if (entity.isValid() && spot.getBlockX() == at[0] && spot.getBlockY() == at[1] && spot.getBlockZ() == at[2]
                        && board.name.equalsIgnoreCase(entity.getPersistentDataContainer().get(boardKey, PersistentDataType.STRING))) here.add((ItemFrame) entity);
            }
            found.put(i, here);
        }
        return found;
    }

    /** Entity mode: hangs missing item frames again (boards that ran as packets before), in loaded chunks or {@code only}. */
    static void restore(Board board, org.bukkit.Chunk only, NamespacedKey boardKey, java.util.logging.Logger logger, boolean protect) {
        if (board.maps.size() != board.width * board.height) return;
        World world = Bukkit.getWorld(board.world);
        if (world == null) return;
        BlockFace face = BlockFace.valueOf(Board.facingName(board.facingX, board.facingZ));
        int restored = 0;
        for (var entry : frames(board, only, boardKey).entrySet()) {
            int i = entry.getKey();
            int[] at = Geometry.tile(board.x, board.y, board.z, board.facingX, board.facingZ, i % board.width, i / board.width);
            MapView view = Bukkit.getMap(board.maps.get(i));
            if (view == null) continue;
            boolean present = false;
            for (ItemFrame frame : entry.getValue()) {
                if (present || frame.getFacing() != face || (frame instanceof GlowItemFrame) != board.glow) {
                    frame.remove();
                    continue;
                }
                present = true;
                frame.setFixed(protect);
                frame.setInvulnerable(protect);
                if (!(frame.getItem().getItemMeta() instanceof MapMeta meta) || !meta.hasMapView()
                        || !view.equals(meta.getMapView())) frame.setItem(mapItem(view), false);
            }
            if (present) continue;
            hang(world, at, face, view, board.glow, board.name, boardKey, protect);
            restored++;
        }
        if (restored > 0) logger.info("Board '" + board.name + "': hung " + restored + " item frames again (render mode: entities).");
    }

    private static ItemStack mapItem(MapView view) {
        ItemStack map = new ItemStack(Material.FILLED_MAP);
        MapMeta meta = (MapMeta) map.getItemMeta();
        meta.setMapView(view);
        map.setItemMeta(meta);
        return map;
    }

    private static void hang(World world, int[] at, BlockFace face, MapView view, boolean glow, String name, NamespacedKey boardKey, boolean protect) {
        ItemStack map = mapItem(view);
        Class<? extends ItemFrame> type = glow ? GlowItemFrame.class : ItemFrame.class;
        world.spawn(new org.bukkit.Location(world, at[0], at[1], at[2]), type, frame -> {
            frame.setFacingDirection(face, true);
            frame.setItem(map, false);
            frame.setFixed(protect);
            frame.setVisible(false);
            frame.setInvulnerable(protect);
            frame.setSilent(true);
            frame.getPersistentDataContainer().set(boardKey, PersistentDataType.STRING, name);
        });
    }

}
