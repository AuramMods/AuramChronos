package art.arcane.auramchronos.smoke;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.animal.Bee;
import net.minecraft.world.level.block.BeehiveBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BeehiveBlockEntity;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.List;

final class EngineHiveReplay {
    private record Colony(BeehiveBlockEntity live, BlockPos exit, EngineWitness.Counts visits) {}
    private final List<String> reference = new ArrayList<>();
    private final List<Colony> colonies = new ArrayList<>();

    void before(ServerLevel world, int turn, EngineWitness witness) {
        if (turn == 1) {
            colonies.clear();
            for (var block : List.of(Blocks.BEEHIVE, Blocks.BEE_NEST)) {
                var pos = new BlockPos(325 + colonies.size() * 17, 163, 9);
                world.setBlock(pos, Blocks.AIR.defaultBlockState(), 18);
                world.setBlock(pos, block.defaultBlockState(), 18);
                var live = (BeehiveBlockEntity) world.getBlockEntity(pos);
                var exit = pos.relative(live.getBlockState().getValue(BeehiveBlock.FACING));
                world.setBlock(exit, Blocks.AIR.defaultBlockState(), 18);
                colonies.add(new Colony(live, exit, witness.watch(live, this, "empty", "overlap", "blocked", "rain", "night", "emergency", "save")));
            }
        }
        if (turn == 120) world.setRainLevel(.8F);
        if (turn == 146) world.setRainLevel(0);
        for (var colony : colonies) {
            var live = colony.live;
            if (turn == 15 || turn == 46 || turn == 121 || turn == 213) {
                var data = new CompoundTag();
                data.putString("id", "minecraft:bee");
                data.putBoolean("NoAI", true);
                live.storeBee(data, turn == 15 ? 545 : 594, false);
            }
            if (turn == 48) world.setBlockAndUpdate(colony.exit, Blocks.STONE.defaultBlockState());
            if (turn == 66) world.setBlockAndUpdate(colony.exit, Blocks.AIR.defaultBlockState());
            if (turn == 102) live.load(live.saveWithoutMetadata());
            if (turn == 291) live.emptyAllLivingFromHive(null, live.getBlockState(), BeehiveBlockEntity.BeeReleaseStatus.EMERGENCY);
        }
    }

    void after(ServerLevel world, int turn, boolean enabled) {
        for (var colony : colonies) {
            var live = colony.live;
            var bees = world.getEntitiesOfClass(Bee.class, new AABB(colony.exit).inflate(2));
            int expected = turn == 66 || turn == 71 || turn == 146 || turn == 291 ? 1 : 0;
            if (bees.size() != expected) throw new AssertionError("bee release at " + turn + ": " + bees.size() + " " + live.writeBees());
            for (var bee : bees) {
                EngineReplay.effect(live, "released");
                bee.discard();
            }
            if (turn == 31 || turn == 55 || turn == 65 || turn == 66 || turn == 70 || turn == 133 || turn == 289 || turn == 404) {
                String row = turn + ":" + live.getBlockState() + ":" + live.writeBees();
                if (!enabled) reference.add(row);
                else if (!row.equals(reference.remove(0))) throw new AssertionError("bee clocks " + row);
            }
            if (turn == 404 && (!live.isEmpty() || colony.visits.count("released") != 4
                    || (enabled ? colony.visits.bound > 16 || colony.visits.count("scan") != 3 : colony.visits.count("scan") != 404)))
                throw new AssertionError(counts() + colony.visits.effects);
        }
    }

    String counts() {
        return " hives=" + colonies.stream().mapToInt(colony -> colony.visits.bound).sum()
                + " beeScans=" + colonies.stream().mapToInt(colony -> colony.visits.count("scan")).sum();
    }
}
