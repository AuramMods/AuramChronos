package art.arcane.auramchronos.smoke;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.pathfinder.PathFinder;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;

import java.lang.management.ThreadMXBean;
import java.util.Arrays;
import java.util.Set;

final class ChronosNavigation {
    record Sample(long searchCpu, long copyCpu, int cells, int terrainHash, int nodes, int routeHash) {}

    private final PathFinder finder = new PathFinder(new WalkNodeEvaluator(), 256);

    void setup(ServerLevel world, BlockPos start) {
        for (var floor : BlockPos.betweenClosed(start.offset(-8, -1, -8), start.offset(8, -1, 8))) {
            world.setBlock(floor, Blocks.STONE.defaultBlockState(), 2);
        }
        for (var wall : BlockPos.betweenClosed(start.offset(3, 0, -4), start.offset(3, 2, 4))) {
            world.setBlock(wall, Blocks.STONE.defaultBlockState(), 2);
        }
    }

    Sample measure(ThreadMXBean meter, ServerLevel world, Villager villager, boolean copyFirst) {
        var start = villager.blockPosition();
        var low = start.offset(-8, -2, -8);
        var high = start.offset(8, 2, 8);
        var region = new PathNavigationRegion(world, low, high);
        var goals = Set.of(start.east(6));
        long before = meter.getCurrentThreadCpuTime();
        int[] states = copyFirst ? copy(region, low, high) : null;
        long searchStart = meter.getCurrentThreadCpuTime();
        var path = finder.findPath(region, villager, goals, 24, 0, 1);
        long searchEnd = meter.getCurrentThreadCpuTime();
        if (!copyFirst) states = copy(region, low, high);
        long after = meter.getCurrentThreadCpuTime();
        if (path == null || !path.canReach()) throw new AssertionError("Navigation control failed at " + start);
        int hash = 1;
        for (int index = 0; index < path.getNodeCount(); index++) {
            hash = 31 * hash + path.getNodePos(index).subtract(start).hashCode();
        }
        return new Sample(searchEnd - searchStart, copyFirst ? searchStart - before : after - searchEnd,
                states.length, Arrays.hashCode(states), path.getNodeCount(), hash);
    }

    private static int[] copy(PathNavigationRegion region, BlockPos low, BlockPos high) {
        int[] states = new int[17 * 17 * 5];
        int index = 0;
        for (var cell : BlockPos.betweenClosed(low, high)) states[index++] = Block.getId(region.getBlockState(cell));
        return states;
    }
}
