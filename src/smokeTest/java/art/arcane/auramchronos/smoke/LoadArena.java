package art.arcane.auramchronos.smoke;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Rough ground and the crowd that has to find its way across it. */
final class LoadArena {
    static final int RADIUS = 40, FLOOR = 9;
    private static final List<EntityType<? extends Mob>> CROWD = List.of(EntityType.HUSK, EntityType.HUSK, EntityType.HUSK, EntityType.VILLAGER,
            EntityType.HUSK, EntityType.SPIDER, EntityType.VILLAGER, EntityType.HUSK, EntityType.COW, EntityType.PIGLIN_BRUTE,
            EntityType.HUSK, EntityType.GOAT, EntityType.PARROT, EntityType.VILLAGER, EntityType.HUSK, EntityType.FROG);
    final List<Mob> mobs = new ArrayList<>();
    private final BlockPos center;

    LoadArena(BlockPos center) { this.center = center; }

    void build(ServerLevel world) {
        var random = new Random(104729);
        for (int x = -RADIUS; x <= RADIUS; x++) for (int z = -RADIUS; z <= RADIUS; z++) {
            if (Math.abs(x) < 8 && Math.abs(z) < 8) continue;
            var pos = center.offset(x, 0, z);
            boolean wall = x % 16 == 0 || z % 16 == 0;
            int roll = random.nextInt(100);
            // Nobody leaves. A crowd that wanders off would turn into distant work.
            if (Math.abs(x) == RADIUS || Math.abs(z) == RADIUS) {
                for (int up = 0; up < 5; up++) world.setBlock(pos.above(up), Blocks.GLASS.defaultBlockState(), 2);
                continue;
            }
            if (wall && roll < 82) {
                for (int up = 0; up < 3; up++) world.setBlock(pos.above(up), Blocks.STONE_BRICKS.defaultBlockState(), 2);
            } else if (wall && roll < 90) {
                var door = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, x % 16 == 0 ? Direction.EAST : Direction.SOUTH);
                world.setBlock(pos, door, 2);
                world.setBlock(pos.above(), door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), 2);
            } else if (roll < 6) world.setBlock(pos, Blocks.STONE.defaultBlockState(), 2);
            else if (roll < 9) {
                world.setBlock(pos, Blocks.STONE.defaultBlockState(), 2);
                world.setBlock(pos.above(), Blocks.STONE.defaultBlockState(), 2);
            } else if (roll < 12) world.setBlock(pos, Blocks.OAK_SLAB.defaultBlockState(), 2);
            else if (roll < 14) world.setBlock(pos, Blocks.OAK_FENCE.defaultBlockState(), 2);
            else if (roll < 17) world.setBlock(pos.below(), Blocks.WATER.defaultBlockState(), 2);
            else if (roll < 18) world.setBlock(pos.below(), Blocks.MAGMA_BLOCK.defaultBlockState(), 2);
            else if (roll < 20) {
                world.setBlock(pos.below(), Blocks.AIR.defaultBlockState(), 2);
                world.setBlock(pos.below(2), Blocks.AIR.defaultBlockState(), 2);
            }
        }
    }

    void populate(ServerLevel world, int count) {
        var random = new Random(7919);
        while (mobs.size() < count) {
            int x = random.nextInt(RADIUS * 2 - 3) - RADIUS + 2, z = random.nextInt(RADIUS * 2 - 3) - RADIUS + 2;
            if (Math.abs(x) < 9 && Math.abs(z) < 9) continue;
            var pos = center.offset(x, 0, z);
            while (!world.getBlockState(pos).isAir()) pos = pos.above();
            var type = CROWD.get(mobs.size() % CROWD.size());
            var mob = type.create(world);
            mob.moveTo(pos.getX() + .5, pos.getY(), pos.getZ() + .5, random.nextFloat() * 360, 0);
            mob.finalizeSpawn(world, world.getCurrentDifficultyAt(pos), MobSpawnType.COMMAND, null, null);
            mob.setPersistenceRequired();
            mob.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, MobEffectInstance.INFINITE_DURATION, 4, false, false));
            mob.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, MobEffectInstance.INFINITE_DURATION, 0, false, false));
            if (!world.addFreshEntity(mob)) throw new AssertionError("Cannot spawn " + type);
            mobs.add(mob);
        }
    }

    private record Detour(Mob mob, net.minecraft.world.level.pathfinder.Path blocked, List<BlockPos> wall, BlockPos from) {}
    private final List<Detour> detours = new ArrayList<>();

    /** Drops a wall across the way of mobs that are walking a route a worker made. */
    int obstruct(ServerLevel world, int count) {
        for (var mob : mobs) {
            if (detours.size() == count) break;
            if (!mob.isAlive() || !(mob.getNavigation().getPath() instanceof art.arcane.auramchronos.DeferredPath route) || route.pending()) continue;
            net.minecraft.world.level.pathfinder.Path path = route;
            if (path.isDone()) continue;
            int ahead = path.getNextNodeIndex() + 2;
            if (ahead + 2 >= path.getNodeCount()) continue;
            var pos = path.getNodePos(ahead);
            var wall = new ArrayList<BlockPos>();
            for (var cell : new BlockPos[]{pos, pos.above()}) if (world.getBlockState(cell).isAir()) wall.add(cell);
            if (wall.size() < 2 || !world.getEntities(null, new net.minecraft.world.phys.AABB(pos).expandTowards(0, 1, 0)).isEmpty()) continue;
            for (var cell : wall) world.setBlock(cell, Blocks.OBSIDIAN.defaultBlockState(), 3);
            detours.add(new Detour(mob, path, wall, mob.blockPosition()));
        }
        return detours.size();
    }

    /** How many of them moved on without the wall's route, and what the rest were doing. Clears the walls. */
    int rerouted(ServerLevel world, java.util.Map<String, Integer> others) {
        int found = 0;
        for (var detour : detours) {
            var mob = detour.mob;
            var outcome = !mob.isAlive() ? "died" : detour.wall.stream().anyMatch(mob.blockPosition()::equals) ? "in the wall"
                    : mob.getNavigation().getPath() == detour.blocked ? detour.blocked.isDone() ? "arrived" : "same route"
                    : mob.blockPosition().equals(detour.from) ? "standing" : "moved on";
            if (outcome.equals("moved on")) found++;
            else others.merge(outcome, 1, Integer::sum);
            for (var cell : detour.wall) world.setBlock(cell, Blocks.AIR.defaultBlockState(), 3);
        }
        detours.clear();
        return found;
    }

    double travelled(java.util.Map<Mob, net.minecraft.world.phys.Vec3> before) {
        double total = 0;
        for (var mob : mobs) {
            var past = before.put(mob, mob.position());
            if (past != null) total += past.distanceTo(mob.position());
        }
        return total;
    }

    int alive() { return (int) mobs.stream().filter(mob -> mob.isAlive() && !mob.isRemoved()).count(); }
}
