package art.arcane.auramchronos.smoke;

import art.arcane.auramchronos.api.GroundHazards;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.pathfinder.BlockPathTypes;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;

import java.util.Random;

import static art.arcane.auramchronos.api.GroundHazards.*;

final class GroundReplay {
    static void run(ServerLevel world, BlockPos base) {
        var random = new Random(104729);
        var kernel = new GroundHazards();
        for (var block : java.util.List.of(Blocks.AIR, Blocks.STONE, Blocks.SMOOTH_STONE, Blocks.MAGMA_BLOCK)) {
            System.out.println("Chronos dispatch " + block + " " + block.getClass().getName() + " " + block.defaultBlockState().getFluidState());
        }
        int checked = 0, fire = 0;
        for (int trial = 0; trial < 16; trial++) {
            var origin = new BlockPos(base.getX() & ~15, trial < 8 ? 159 : world.getMaxBuildHeight() - 3, base.getZ() & ~15);
            var region = new PathNavigationRegion(world, origin, origin.offset(15, 2, 15));
            int[] cells = new int[CELLS];
            for (int address = 0; address < CELLS; address++) {
                int code = random.nextInt(100) < trial * 2 ? MAGMA : random.nextBoolean() ? AIR : SMOOTH_STONE;
                cells[address] = code;
                var state = (code == MAGMA ? Blocks.MAGMA_BLOCK : code == AIR ? Blocks.AIR : Blocks.SMOOTH_STONE).defaultBlockState();
                world.setBlock(at(origin, address), state, 2);
            }
            var patch = new Patch(address -> cells[address]);
            var table = kernel.compute(patch);
            for (int center = 0; center < 256; center++) {
                if (!interior(center)) continue;
                int answer = table.answer(center);
                var cursor = at(origin, center + 256).mutable();
                var actual = WalkNodeEvaluator.checkNeighbourBlocks(region, cursor, BlockPathTypes.WALKABLE);
                var expected = answer == CLEAR ? BlockPathTypes.WALKABLE : BlockPathTypes.DANGER_FIRE;
                var last = at(origin, answer == CLEAR ? center + 529 : answer);
                if (actual != expected || !cursor.equals(last) || answer != scan(center, address -> cells[address])) {
                    throw new AssertionError("Ground replay " + trial + ":" + center + " got " + actual + " at " + cursor
                            + " expected " + expected + " at " + last);
                }
                if (answer != CLEAR) fire++;
                checked++;
            }
            for (int address = 0; address < CELLS; address++) world.setBlock(at(origin, address), Blocks.AIR.defaultBlockState(), 2);
        }
        System.out.println("Chronos native hazard replay matched " + checked + " decisions including " + fire + " fire");
    }

    private static BlockPos at(BlockPos origin, int address) {
        return origin.offset(address & 15, address >> 8, address >> 4 & 15);
    }
}
