package art.arcane.auramchronos.smoke;

import art.arcane.auramchronos.MachineEngine;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.sensing.NearestItemSensor;
import net.minecraft.world.entity.ai.sensing.NearestLivingEntitySensor;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.portal.PortalInfo;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.ITeleporter;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

final class EngineEntityReplay {
    private static final BlockPos GROUND = new BlockPos(328, 160, 8);
    private static final BlockPos MARKET = new BlockPos(335, 285, 15);
    private final List<Villager> villagers = new ArrayList<>();
    private final List<ItemEntity> food = new ArrayList<>();
    private final List<String> reference = new ArrayList<>();
    private final FoodSensor items = new FoodSensor();
    private final CrowdSensor living = new CrowdSensor();
    private int cursor;

    private static final class FoodSensor extends NearestItemSensor {
        void sense(ServerLevel world, Villager observer) {
            super.doTick(world, observer);
            // The answer arrives on its own and fills in the memory this look was for.
            Settle.all(world);
        }
    }

    private static final class CrowdSensor extends NearestLivingEntitySensor<Villager> {
        void sense(ServerLevel world, Villager observer) {
            super.doTick(world, observer);
            Settle.all(world);
        }
    }

    private void setup(ServerLevel world) {
        cursor = 0;
        for (var pos : BlockPos.betweenClosed(GROUND.offset(-7, -1, -7), GROUND.offset(23, -1, 23)))
            world.setBlock(pos, Blocks.SMOOTH_STONE.defaultBlockState(), 18);
        for (var pos : BlockPos.betweenClosed(GROUND.offset(3, 15, 3), GROUND.offset(13, 15, 13)))
            world.setBlock(pos, Blocks.SMOOTH_STONE.defaultBlockState(), 18);
        for (int index = 0; index < 13; index++) {
            var pos = index == 0 ? MARKET : MARKET.offset((index - 1) % 4 * 3 - 4, 0, (index - 1) / 4 * 4 - 5);
            var villager = GroundRoutes.probe(world, pos);
            villager.setNoAi(true);
            villager.setNoGravity(true);
            if (!world.addFreshEntity(villager)) throw new AssertionError("missing villager");
            villagers.add(villager);
        }
        for (int index = 0; index < 24; index++) {
            var pos = MARKET.offset(index % 6 * 2 - 5, 0, index / 6 * 2 - 3);
            var item = new ItemEntity(world, pos.getX() + .5, pos.getY(), pos.getZ() + .5,
                    new ItemStack(index % 2 == 0 ? Items.CARROT : Items.BEETROOT, 64), 0, 0, 0);
            item.setNeverPickUp();
            item.setUnlimitedLifetime();
            item.setNoGravity(true);
            if (!world.addFreshEntity(item)) throw new AssertionError("missing food");
            food.add(item);
        }
    }

    private void compare(boolean enabled, String value) {
        if (!enabled) reference.add(value);
        else if (!value.equals(reference.get(cursor++))) throw new AssertionError("entity observation " + cursor
                + ": " + value + " vs " + reference.get(cursor - 1));
    }

    private void routes(ServerLevel world, int turn, boolean enabled) {
        for (int area = 0; area < 4; area++) {
            var center = GROUND.offset(area % 2 * 16, 0, area / 2 * 16);
            if (turn == 13 || turn == 15) world.setBlock(center.below(),
                    (turn == 13 ? Blocks.MAGMA_BLOCK : Blocks.SMOOTH_STONE).defaultBlockState(), 18);
            var mob = GroundRoutes.probe(world, center.west(6));
            var navigation = mob.getNavigation();
            var path = GroundRoutes.known(world, navigation.createPath(Set.of(center.east(6).south(turn % 3)), 0));
            if (path == null || !path.canReach()) throw new AssertionError("missing route " + center);
            var rows = new ArrayList<String>();
            GroundRoutes.record(rows, "route " + turn, mob, path);
            if (!navigation.moveTo(path, 1)) throw new AssertionError("movement");
            navigation.tick();
            mob.getMoveControl().tick();
            mob.move(MoverType.SELF, new Vec3(.35, 0, 0));
            rows.add(mob.position() + ":" + mob.getYRot() + ":" + mob.getSpeed() + ":" + path.getNextNodeIndex());
            rows.forEach(row -> compare(enabled, row));
        }
    }

    private void migrate(ServerLevel world, Villager observer, boolean enabled) {
        var target = world.getServer().getLevel(Level.NETHER);
        var destination = Vec3.atBottomCenterOf(GROUND);
        target.getChunkAt(GROUND);
        var moved = observer.changeDimension(target, new ITeleporter() {
            @Override public PortalInfo getPortalInfo(Entity entity, ServerLevel level, Function<ServerLevel, PortalInfo> fallback) {
                return new PortalInfo(destination, Vec3.ZERO, 0, 0);
            }
        });
        if (!(moved instanceof Villager visitor) || visitor == observer || !observer.isRemoved() || visitor.level() != target)
            throw new AssertionError("dimension handoff " + moved);
        items.sense(target, visitor);
        living.sense(target, visitor);
        compare(enabled, visitor.position() + ":" + visitor.getBrain().hasMemoryValue(MemoryModuleType.NEAREST_VISIBLE_WANTED_ITEM));
        visitor.discard();
    }

    void before(ServerLevel world, int turn, boolean enabled) {
        if (turn == 1) setup(world);
        if (turn >= 10 && turn <= 16) routes(world, turn, enabled);
        if (turn == 17) GroundRoutes.exercise(world, GROUND.offset(16, 0, 16)).forEach(row -> compare(enabled, row));
        if (turn > 171) return;
        var observer = villagers.get(0);
        if (turn % 20 == 8) observer.setPos(MARKET.getX() + .5 + (turn / 20 % 2), MARKET.getY(), MARKET.getZ() + .5);
        if (turn == 70) {
            food.get(0).discard();
            villagers.get(1).discard();
            food.get(1).setPos(observer.getX() + .25, observer.getY(), observer.getZ());
        }
        if (turn == 90) food.get(1).setItem(new ItemStack(Items.STONE, 64));
        if (turn == 110) {
            var victim = villagers.get(2);
            var hit = victim.hurt(world.damageSources().mobAttack(observer), 2);
            if (!hit) throw new AssertionError("combat callback");
            compare(enabled, victim.getHealth() + ":" + (victim.getLastHurtByMob() == observer));
            victim.setDeltaMovement(Vec3.ZERO);
        }
        if (turn == 170) migrate(world, observer, enabled);
        else if (turn % 20 == 10) {
            items.sense(world, observer);
            living.sense(world, observer);
            var brain = observer.getBrain();
            int target = brain.getMemory(MemoryModuleType.NEAREST_VISIBLE_WANTED_ITEM).map(food::indexOf).orElseThrow();
            var crowd = brain.getMemory(MemoryModuleType.NEAREST_LIVING_ENTITIES).orElseThrow().stream().map(villagers::indexOf).toList();
            if (crowd.size() != (turn < 70 ? 12 : 11) || turn == 70 && target != 1 || turn == 90 && target == 1)
                throw new AssertionError("market " + turn + " target " + target + " crowd " + crowd);
            compare(enabled, turn + ":" + observer.chunkPosition() + ":" + target + ":" + crowd);
        }
        if (turn == 171) {
            villagers.forEach(Entity::discard);
            food.forEach(Entity::discard);
            villagers.clear();
            food.clear();
            if (enabled && cursor != reference.size()) throw new AssertionError("missing entity observations");
            if (enabled && !EngineReplay.EXACT) {
                var counts = MachineEngine.status(world);
                for (String name : List.of("sight-far", "route-far")) if (counts.getOrDefault("late." + name + ".landed", 0L) == 0)
                    throw new AssertionError("no worker " + name + " consumption: " + counts);
            }
        }
    }
}
