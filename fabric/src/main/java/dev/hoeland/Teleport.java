package dev.hoeland;

import dev.hoeland.Claims.Claim;
import java.util.Set;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.fluid.FluidState;
import net.minecraft.network.packet.s2c.play.PositionFlag;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;

/** Finds a safe standing spot inside a claim without changing any blocks. */
final class Teleport {
    static final class Spot {
        final ServerWorld world;
        final int x, y, z;
        Spot(ServerWorld world, int x, int y, int z) {
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }

    private static final int MAX_CHECKS = 512;
    private static final int MAX_CHUNK_LOADS = 6;
    private static final int SEARCH_RADIUS = 10;

    private Teleport() {}

    static ServerWorld worldOf(MinecraftServer server, Claim claim) {
        for (ServerWorld world : server.getWorlds()) {
            if (HoeLand.dimension(world).equals(claim.box.world)) return world;
        }
        return null;
    }

    static Spot find(MinecraftServer server, Claim claim) {
        ServerWorld world = worldOf(server, claim);
        if (world == null) return null;
        int[] loads = {0};
        int[] checks = {0};
        if (claim.hasHome()) {
            Spot saved = standAt(world, claim, claim.homeX(), claim.homeY(), claim.homeZ(), loads, checks);
            if (saved != null) return saved;
        }
        Box b = claim.box;
        int cx = (b.x0 + b.x1) / 2;
        int cz = (b.z0 + b.z1) / 2;
        int minX = Math.max(b.x0, cx - SEARCH_RADIUS);
        int maxX = Math.min(b.x1, cx + SEARCH_RADIUS);
        int minZ = Math.max(b.z0, cz - SEARCH_RADIUS);
        int maxZ = Math.min(b.z1, cz + SEARCH_RADIUS);
        for (int radius = 0; radius <= SEARCH_RADIUS; radius++) {
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    if (Math.max(Math.abs(x - cx), Math.abs(z - cz)) != radius) continue;
                    Spot found = scanColumn(world, claim, x, z, loads, checks);
                    if (found != null) return found;
                    if (checks[0] >= MAX_CHECKS) return null;
                }
            }
        }
        return null;
    }

    static boolean go(ServerPlayerEntity player, Spot spot) {
        double x = spot.x + 0.5;
        double y = spot.y;
        double z = spot.z + 0.5;
        boolean moved = player.teleport(spot.world, x, y, z, Set.<PositionFlag>of(), player.getYaw(), player.getPitch(), false);
        if (moved) {
            player.fallDistance = 0;
            player.setVelocity(net.minecraft.util.math.Vec3d.ZERO);
        }
        return moved;
    }

    private static Spot scanColumn(ServerWorld world, Claim claim, int x, int z, int[] loads, int[] checks) {
        Box b = claim.box;
        int top = Math.min(b.y1 - 1, world.getTopYInclusive() - 1);
        int bottom = Math.max(b.y0, world.getBottomY() + 1);
        for (int y = top; y >= bottom; y--) {
            if (checks[0] >= MAX_CHECKS) return null;
            Spot found = standAt(world, claim, x, y, z, loads, checks);
            if (found != null) return found;
        }
        return null;
    }

    /** Treat the stored point as the feet block. Floor is the block below. */
    static boolean canStand(ServerWorld w, Claim c, int x, int y, int z) {
        return standAt(w,c,x,y,z,new int[1],new int[1]) != null;
    }

    private static Spot standAt(ServerWorld world, Claim claim, int x, int y, int z, int[] loads, int[] checks) {
        checks[0]++;
        if (!claim.box.contains(x, y, z) || !claim.box.contains(x, y + 1, z)) return null;
        if (!world.isInHeightLimit(y - 1) || !world.isInHeightLimit(y + 1)) return null;
        if (y < world.getBottomY() || y + 1 > world.getTopYInclusive()) return null;
        BlockPos feet = new BlockPos(x, y, z);
        if (!world.getWorldBorder().contains(feet) || !world.getWorldBorder().contains(feet.up())) return null;
        if (!ensureChunk(world, x, z, loads)) return null;
        if (!safe(world, x, y, z)) return null;
        return new Spot(world, x, y, z);
    }

    private static boolean ensureChunk(ServerWorld world, int x, int z, int[] loads) {
        int cx = x >> 4, cz = z >> 4;
        if (world.isChunkLoaded(ChunkPos.toLong(cx, cz))) return true;
        if (loads[0] >= MAX_CHUNK_LOADS) return false;
        world.getChunk(cx, cz);
        loads[0]++;
        return world.isChunkLoaded(ChunkPos.toLong(cx, cz));
    }

    private static boolean safe(ServerWorld world, int x, int y, int z) {
        BlockPos floorPos = new BlockPos(x, y - 1, z);
        BlockPos feetPos = new BlockPos(x, y, z);
        BlockPos headPos = feetPos.up();
        BlockState floor = world.getBlockState(floorPos);
        BlockState feet = world.getBlockState(feetPos);
        BlockState head = world.getBlockState(headPos);
        if (!solidFloor(world, floorPos, floor)) return false;
        if (!passable(world, feetPos, feet) || !passable(world, headPos, head)) return false;
        for (Direction dir : Direction.Type.HORIZONTAL) {
            BlockPos side = feetPos.offset(dir);
            if (!world.isChunkLoaded(ChunkPos.toLong(side.getX() >> 4, side.getZ() >> 4))) continue;
            if (hazard(world.getBlockState(side)) || hazard(world.getBlockState(side.up()))) return false;
        }
        return true;
    }

    private static boolean solidFloor(ServerWorld world, BlockPos pos, BlockState state) {
        if (hazard(state) || fluidHazard(state.getFluidState()) || fluidHazard(world.getFluidState(pos))) return false;
        return state.isSideSolidFullSquare(world, pos, Direction.UP) && state.getCollisionShape(world,pos).getMax(Direction.Axis.Y) <= 1.0;
    }

    private static boolean passable(ServerWorld world, BlockPos pos, BlockState state) {
        if (hazard(state) || fluidHazard(state.getFluidState()) || fluidHazard(world.getFluidState(pos))) return false;
        return state.getCollisionShape(world, pos).isEmpty();
    }

    private static boolean fluidHazard(FluidState fluid) {
        return !fluid.isEmpty();
    }

    private static boolean hazard(BlockState state) {
        Block block = state.getBlock();
        return block == Blocks.LAVA || block == Blocks.FIRE || block == Blocks.SOUL_FIRE
                || block == Blocks.CACTUS || block == Blocks.MAGMA_BLOCK
                || block == Blocks.CAMPFIRE || block == Blocks.SOUL_CAMPFIRE
                || block == Blocks.SWEET_BERRY_BUSH || block == Blocks.WITHER_ROSE
                || block == Blocks.POWDER_SNOW || block == Blocks.POINTED_DRIPSTONE
                || block == Blocks.LAVA_CAULDRON || block == Blocks.END_GATEWAY
                || block == Blocks.END_PORTAL || block == Blocks.NETHER_PORTAL
                || state.getFluidState().isIn(FluidTags.LAVA);
    }
}
