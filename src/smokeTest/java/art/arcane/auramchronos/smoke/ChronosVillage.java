package art.arcane.auramchronos.smoke;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class ChronosVillage {
    private final List<Walker> walkers = new ArrayList<>();
    private final BlockPos center;
    private final int population = Integer.getInteger("lab.walkers", 0);
    private final int change = Integer.getInteger("lab.change", 100);
    private final int edits = Integer.getInteger("lab.edits", 0);
    private final boolean shuttle = Boolean.getBoolean("lab.shuttle");
    private final List<Goal> goals = new ArrayList<>();
    private int arrivals, assigned, removed, changes, moving, ticks;
    record Goal(int walker, int assigned, int ended, String result) {}

    private static final class Walker {
        final Villager mob;
        BlockPos target;
        int lastTick, assignedAt;
        Walker(Villager mob) { this.mob = mob; }
    }

    ChronosVillage(ServerLevel world, BlockPos base) {
        center = base.above(16);
        for (int east = -15; east <= 15; east++) for (int south = -11; south <= 11; south++) {
            for (int height = -1; height <= 3; height++) {
                boolean wall = (Math.abs(east) == 15 || Math.abs(south) == 11 || east == 0 && Math.abs(south) <= 4) && height < 2;
                world.setBlock(center.offset(east, height, south), (height < 0 || wall ? Blocks.SMOOTH_STONE : Blocks.AIR).defaultBlockState(), 2);
            }
        }
    }

    void reset(ServerLevel world, java.util.Set<Villager> observed) {
        for (Walker walker : walkers) walker.mob.discard();
        walkers.clear();
        goals.clear();
        arrivals = assigned = removed = changes = moving = ticks = 0;
        gate(world, false);
        if (Boolean.getBoolean("lab.workstations")) {
            for (int side : new int[]{-1, 1}) {
                for (int south : new int[]{-7, 0, 7}) {
                    var position = center.offset(side * 13, 0, south);
                    world.setBlockAndUpdate(position, Blocks.AIR.defaultBlockState());
                    world.setBlockAndUpdate(position, Blocks.COMPOSTER.defaultBlockState());
                }
            }
        }
        for (int index = 0; index < population; index++) {
            Villager mob = new Villager(EntityType.VILLAGER, world);
            mob.setPersistenceRequired();
            mob.getRandom().setSeed(104729L + index);
            BlockPos spawn = shuttle ? center.offset(-6 - index / 20 * 2, 0, index % 20 - 10)
                    : center.offset((index % 2 == 0 ? -1 : 1) * (10 + index / 16 % 4), 0, index / 2 % 8 * 2 - 7);
            mob.moveTo(spawn.getX() + .5, spawn.getY(), spawn.getZ() + .5, 0, 0);
            if (!world.addFreshEntity(mob)) throw new AssertionError("Failed to spawn walker");
            walkers.add(new Walker(mob));
            observed.add(mob);
        }
    }

    private void gate(ServerLevel world, boolean closed) {
        for (int south = -10; south <= 10; south++) if (Math.abs(south) > 4) {
            for (int height = 0; height < 2; height++) {
                world.setBlockAndUpdate(center.offset(0, height, south), (closed ? Blocks.SMOOTH_STONE : Blocks.AIR).defaultBlockState());
            }
        }
    }

    void tick(ServerLevel world, int step) {
        if (edits > 0 && step > 0 && step % edits == 0) {
            ChronosLab.gateEdit();
            gate(world, ++changes % 2 == 1);
        }
        for (int index = 0; index < walkers.size(); index++) {
            Walker walker = walkers.get(index);
            Villager mob = walker.mob;
            if (!mob.isAlive() || mob.isNoAi() || mob.getY() < center.getY() - 2 || !Boolean.getBoolean("lab.interact") && step - mob.tickCount > 8)
                throw new AssertionError("Inactive walker at " + mob.position() + " ticks=" + mob.tickCount + "/" + step);
            ticks += mob.tickCount - walker.lastTick;
            walker.lastTick = mob.tickCount;
            if (!mob.getNavigation().isDone()) moving++;
            if (walker.target != null && mob.blockPosition().distManhattan(walker.target) <= 1) {
                arrivals++;
                goals.add(new Goal(index, walker.assignedAt, step, "arrived"));
                walker.target = null;
            }
            if (change == 0) continue;
            if (!shuttle && step > 0 && step % (change * 4) == change * 4 - 6) {
                mob.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
                removed++;
            } else if (step % change == 0) {
                int side = mob.getX() < center.getX() ? 1 : -1;
                if (walker.target != null) goals.add(new Goal(index, walker.assignedAt, step, "timeout"));
                walker.assignedAt = step;
                walker.target = shuttle ? center.offset(side * (6 + index / 20 * 2), 0, index % 20 - 10)
                        : center.offset(side * (9 + index / 16 % 4), 0, (index / 2 + step / change * 3) % 8 * 2 - 7);
                mob.getBrain().setMemory(MemoryModuleType.WALK_TARGET, new WalkTarget(walker.target, 1.0F, 1));
                assigned++;
            }
        }
    }

    boolean closing(int step) { return edits > 0 && step > 0 && step % edits == 0 && changes % 2 == 1; }

    List<Goal> goals(int end) {
        var result = new ArrayList<>(goals);
        for (int index = 0; index < walkers.size(); index++) {
            var walker = walkers.get(index);
            if (walker.target != null) result.add(new Goal(index, walker.assignedAt, end, "unfinished"));
        }
        return result;
    }

    Map<String, Integer> result() {
        return Map.of("walkers", walkers.size(), "ticks", ticks, "navigating", moving, "assigned", assigned,
                "removed", removed, "arrivals", arrivals, "edits", changes);
    }
}
