package dev.hoeland;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.block.Block;

/** Finds a safe standing point inside a claim without modifying blocks. */
final class Landing {
    private static final int MAX_CHECKS = 512;
    private static final int MAX_LOADS = 6;
    private static final int RADIUS = 10;

    private Landing() {}

    static Location find(World world, Claims.Claim claim) {
        if (world == null || claim == null) return null;
        int[] loads = {0};
        if (claim.hasHome()) {
            Location saved = stand(world, claim, claim.homeX, claim.homeY, claim.homeZ, loads);
            if (saved != null) return saved;
        }
        Box box = claim.box;
        int cx = (box.x0 + box.x1) / 2;
        int cz = (box.z0 + box.z1) / 2;
        int top = Math.min(box.y1 - 1, maxHeight(world) - 2);
        int bottom = Math.max(box.y0, minHeight(world) + 1);
        int checks = 0;
        for (int r = 0; r <= RADIUS && checks < MAX_CHECKS; r++) {
            for (int dx = -r; dx <= r && checks < MAX_CHECKS; dx++) {
                for (int dz = -r; dz <= r && checks < MAX_CHECKS; dz++) {
                    if (r > 0 && Math.abs(dx) != r && Math.abs(dz) != r) continue;
                    int x = cx + dx, z = cz + dz;
                    if (x < box.x0 || x > box.x1 || z < box.z0 || z > box.z1) continue;
                    for (int y = top; y >= bottom && checks < MAX_CHECKS; y--) {
                        checks++;
                        Location found = stand(world, claim, x, y, z, loads);
                        if (found != null) return found;
                    }
                }
            }
        }
        return null;
    }

    static boolean safe(World world, Claims.Claim claim, int x, int y, int z) {
        return stand(world, claim, x, y, z, new int[]{0}) != null;
    }

    private static Location stand(World world, Claims.Claim claim, int x, int y, int z, int[] loads) {
        Box box = claim.box;
        if (!box.contains(x, y, z) || !box.contains(x, y + 1, z)) return null;
        int min = minHeight(world), max = maxHeight(world);
        if (y - 1 < min || y + 1 >= max) return null;
        Location dest = new Location(world, x + 0.5, y, z + 0.5);
        WorldBorder border = world.getWorldBorder();
        if (border != null && !border.isInside(dest)) return null;
        if (!ready(world, x, z, loads)) return null;
        Block floor = world.getBlockAt(x, y - 1, z);
        Block feet = world.getBlockAt(x, y, z);
        Block head = world.getBlockAt(x, y + 1, z);
        if (!solid(floor) || !clear(feet) || !clear(head)) return null;
        return dest;
    }

    private static boolean ready(World world, int x, int z, int[] loads) {
        int cx = x >> 4, cz = z >> 4;
        if (world.isChunkLoaded(cx, cz)) return true;
        if (loads[0] >= MAX_LOADS) return false;
        world.getChunkAt(cx, cz);
        loads[0]++;
        return world.isChunkLoaded(cx, cz);
    }

    private static boolean solid(Block block) {
        Material type = block.getType();
        if (hazard(type) || block.isPassable()) return false;
        org.bukkit.util.BoundingBox bounds = block.getBoundingBox();
        return bounds.getMaxY() == block.getY()+1 && bounds.getWidthX() >= 1 && bounds.getWidthZ() >= 1
                && !type.name().endsWith("_STAIRS") && !type.name().endsWith("_TRAPDOOR")
                && !type.name().contains("CAULDRON") && !type.name().endsWith("HOPPER");
    }

    private static boolean clear(Block block) {
        Material type = block.getType();
        return type == Material.AIR || type == Material.CAVE_AIR || type == Material.VOID_AIR;
    }

    static boolean hazard(Material type) {
        if (type == null) return true;
        String n = type.name();
        return n.equals("WATER") || n.equals("LAVA_CAULDRON") || n.equals("POINTED_DRIPSTONE") || n.equals("LAVA") || n.equals("FIRE") || n.equals("SOUL_FIRE") || n.equals("CACTUS")
                || n.equals("MAGMA_BLOCK") || n.equals("CAMPFIRE") || n.equals("SOUL_CAMPFIRE")
                || n.equals("SWEET_BERRY_BUSH") || n.equals("POWDER_SNOW") || n.equals("WITHER_ROSE")
                || n.equals("END_PORTAL") || n.equals("NETHER_PORTAL") || n.equals("END_GATEWAY");
    }

    static int minHeight(World world) {
        try {
            return ((Number) World.class.getMethod("getMinHeight").invoke(world)).intValue();
        } catch (ReflectiveOperationException missing) {
            return 0;
        }
    }

    static int maxHeight(World world) {
        return world.getMaxHeight();
    }
}
