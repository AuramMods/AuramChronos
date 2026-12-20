package art.arcane.auramchronos.smoke;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.MovingPistonBlock;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;

import java.util.ArrayList;
import java.util.List;

final class EnginePistonReplay {
    private static final BlockPos EDGE = new BlockPos(336, 280, 5);
    private final List<String> reference = new ArrayList<>();
    private PistonMovingBlockEntity live;
    private EngineWitness.Counts counts;
    private ArmorStand stand;

    void before(ServerLevel world, int turn, EngineWitness witness) {
        if (turn == 3 || turn == 8 || turn == 13 || turn == 18) {
            var state = Blocks.MOVING_PISTON.defaultBlockState().setValue(MovingPistonBlock.FACING, Direction.EAST);
            world.setBlockAndUpdate(EDGE, state);
            var block = turn == 8 ? Blocks.HONEY_BLOCK : Blocks.STONE;
            live = (PistonMovingBlockEntity) MovingPistonBlock.newMovingBlockEntity(EDGE, state,
                    block.defaultBlockState(), Direction.EAST, turn != 8, false);
            world.setBlockEntity(live);
            counts = witness.boundary(live, this, "placement", "extension", "collision", "retraction", "short-pulse", "replacement");
            if (turn == 3) {
                stand = new ArmorStand(world, EDGE.getX() + 0.35, EDGE.getY(), EDGE.getZ() + 0.5);
                stand.setNoGravity(true);
                if (!world.addFreshEntity(stand)) throw new AssertionError("Missing piston contact");
            }
        }
        if (turn == 6) stand.discard();
        if (turn == 14) live.finalTick();
        if (turn == 19) world.setBlockAndUpdate(EDGE, Blocks.GOLD_BLOCK.defaultBlockState());
    }

    void after(ServerLevel world, int turn, boolean enabled) {
        if (turn < 3 || turn > 22) return;
        var state = world.getBlockState(EDGE);
        var row = state + ":" + live.isRemoved() + ":" + live.getProgress(0) + ":" + live.getProgress(1)
                + ":" + (live.getLastTicked() == world.getGameTime()) + ":" + stand.getX() + ":" + live.saveWithoutMetadata();
        if (!enabled) reference.add(row);
        else if (!reference.get(turn - 3).equals(row))
            throw new AssertionError("Piston " + turn + ": " + reference.get(turn - 3) + " vs " + row);
        if (turn == 5 && (!state.is(Blocks.STONE) || stand.getX() <= EDGE.getX() + 1)
                || turn == 10 && !state.is(Blocks.HONEY_BLOCK) || turn == 14 && !state.is(Blocks.STONE)
                || turn == 22 && !state.is(Blocks.GOLD_BLOCK)) throw new AssertionError("Piston " + turn + ": " + row);
        if (turn == 22 && (counts.bound != (enabled ? 6 : 8) || counts.bodies != (enabled ? 2 : 8)
                || counts.count("collision") != 6 || counts.count("placement") != 2 || counts.count("sticky") != (enabled ? 2 : 6)))
            throw new AssertionError("Piston visits " + counts.bound + ", bodies " + counts.bodies + ", effects " + counts.effects);
    }
}
