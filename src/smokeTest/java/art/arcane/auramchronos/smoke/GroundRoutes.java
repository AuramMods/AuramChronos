package art.arcane.auramchronos.smoke;

import art.arcane.adapt.mod.event.ModEvents;
import art.arcane.adapt.platform.event.entity.EntityPathfindEvent;
import art.arcane.auramchronos.Chronos;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.pathfinder.Path;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

final class GroundRoutes {
    private static final List<String> MODES = List.of("off", "shadow", "lazy", "memo", "workers", "burstshadow", "burst", "burstworkers");
    static final int STEPS = MODES.size() * 2;
    private List<String> reference;

    void tick(ServerLevel world, BlockPos base, int index) throws IOException {
        var server = world.getServer();
        var center = base.above(48);
        var mode = MODES.get(index / 2);
        if (index % 2 == 0) {
            if (index == 0) {
                for (int east = -13; east <= 13; east++) for (int south = -6; south <= 6; south++) {
                    world.setBlock(center.offset(east, -1, south), Blocks.SMOOTH_STONE.defaultBlockState(), 18);
                }
                for (int east = -5; east <= 5; east++) for (int south = -5; south <= 5; south++) {
                    world.setBlock(center.offset(east - 8, 15, south - 8), Blocks.SMOOTH_STONE.defaultBlockState(), 18);
                }
            }
            ChronosLab.commands(server, "off");
            if (!mode.equals("off")) {
                ChronosLab.commands(server, mode.endsWith("shadow") ? "shadow ground" : "apply ground",
                        mode.endsWith("workers") || mode.equals("shadow") ? "workers 4" : "workers 0", "capture 16384");
                if (mode.startsWith("burst")) ChronosLab.commands(server, "ground-burst true");
                if (mode.equals("memo") || mode.equals("workers") || mode.equals("shadow"))
                    ChronosLab.commands(server, "ground-memo true");
            }
            probe(world, center.west(6)).getNavigation().createPath(Set.of(center.east(6)), 0);
            return;
        }
        var rows = exercise(world, center);
        var runtime = Chronos.current(world, Chronos.Site.GROUND);
        if (runtime != null) runtime.export(java.nio.file.Path.of("routes-" + mode + ".json"));
        Files.write(java.nio.file.Path.of("routes-" + mode + ".csv"), rows);
        if (reference == null) reference = rows;
        if (!reference.equals(rows)) throw new AssertionError("Ground route difference: " + mode + " vs off, inspect routes-*.csv");
        ChronosLab.commands(server, "off");
    }

    private static Villager probe(ServerLevel world, BlockPos start) {
        var mob = new Villager(EntityType.VILLAGER, world);
        mob.moveTo(start.getX() + .5, start.getY(), start.getZ() + .5, 0, 0);
        mob.setOnGround(true);
        mob.getRandom().setSeed(104729);
        return mob;
    }

    private static List<String> exercise(ServerLevel world, BlockPos center) {
        var rows = new ArrayList<String>();
        var mob = probe(world, center.west(6));
        var navigation = mob.getNavigation();
        var target = center.east(6);
        var single = Set.of(target);
        mob.getBrain().setMemory(MemoryModuleType.WALK_TARGET, new WalkTarget(target, 1, 0));
        if (Boolean.getBoolean("lab.callbacks")) Cancellation.exercise(rows, mob, probe(world, center.west(5)), single);
        Path first = navigation.createPath(single, 0);
        if (first == null || !first.canReach()) throw new AssertionError("Open route missing");
        record(rows, "open", mob, first);
        navigation.moveTo(first, 1);
        Path again = navigation.createPath(single, 0);
        record(rows, "same-" + (again == first), mob, again);
        navigation.stop();
        var floor = center.below();
        var chunk = world.getChunkAt(floor);
        var section = chunk.getSection(chunk.getSectionIndex(floor.getY()));
        var original = section.setBlockState(floor.getX() & 15, floor.getY() & 15, floor.getZ() & 15, Blocks.MAGMA_BLOCK.defaultBlockState());
        try {
            record(rows, "direct", mob, navigation.createPath(single, 0));
        } finally {
            section.setBlockState(floor.getX() & 15, floor.getY() & 15, floor.getZ() & 15, original);
        }
        record(rows, "restored", mob, navigation.createPath(single, 0));
        var runtime = Chronos.current(world, Chronos.Site.GROUND);
        try (var outer = runtime == null ? null : runtime.navigation().enter(mob, navigation)) {
            record(rows, "nested", mob, navigation.createPath(single, 0));
        }
        for (var block : List.of(Blocks.WATER, Blocks.OAK_FENCE, Blocks.OAK_DOOR, Blocks.SWEET_BERRY_BUSH,
                Blocks.WITHER_ROSE, Blocks.CACTUS, Blocks.MAGMA_BLOCK, Blocks.STONE)) {
            world.setBlock(center, block.defaultBlockState(), 18);
            if (block == Blocks.OAK_DOOR) world.setBlock(center.above(), block.defaultBlockState()
                    .setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), 18);
            record(rows, block.toString(), mob, navigation.createPath(single, 0));
            world.setBlock(center.above(), Blocks.AIR.defaultBlockState(), 18);
            world.setBlock(center, Blocks.AIR.defaultBlockState(), 18);
        }
        world.setBlock(center.north(4), Blocks.CAMPFIRE.defaultBlockState(), 18);
        record(rows, "off-route", mob, navigation.createPath(single, 0));
        world.setBlock(center.north(4), Blocks.AIR.defaultBlockState(), 18);
        record(rows, "tie", mob, navigation.createPath(new LinkedHashSet<>(List.of(target.north(3), target.south(3))), 0));
        record(rows, "empty", mob, navigation.createPath(Set.of(), 0));
        record(rows, "partial", mob, navigation.createPath(Set.of(target.east(40)), 0));
        mob.setOnGround(false);
        record(rows, "withheld", mob, navigation.createPath(single, 0));
        mob.setOnGround(true);
        mob.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        mob.setPos(target.getX() + .5, target.getY(), target.getZ() + .5);
        record(rows, "border", mob, navigation.createPath(Set.of(target.east(5)), 0));
        var replacement = probe(world, center.east(4));
        replacement.setBaby(true);
        record(rows, "baby", replacement, replacement.getNavigation().createPath(Set.of(center.west(4)), 0));
        var high = probe(world, new BlockPos(center.getX(), world.getMaxBuildHeight() - 1, center.getZ()));
        record(rows, "height", high, high.getNavigation().createPath(Set.of(high.blockPosition().east(2)), 0));
        var corner = center.offset(-8, 16, -8);
        for (int side : List.of(-1, 1)) {
            var diagonal = probe(world, corner.offset(-3, 0, side * 3));
            var across = Set.of(corner.offset(3, 0, -side * 3));
            for (var block : List.of(Blocks.SMOOTH_STONE, Blocks.MAGMA_BLOCK, Blocks.WATER)) {
                world.setBlock(corner.below(), block.defaultBlockState(), 18);
                record(rows, "corner-" + side + "-" + block, diagonal, diagonal.getNavigation().createPath(across, 0));
            }
            world.setBlock(corner.below(), Blocks.SMOOTH_STONE.defaultBlockState(), 18);
        }
        return rows;
    }

    private static final class Cancellation {
        static void exercise(List<String> rows, Villager outer, Villager inner, Set<BlockPos> targets) {
            var events = new ArrayList<String>();
            var subscription = ModEvents.bus().register(events, EntityPathfindEvent.class, event -> {
                if (event.entity().uuid().equals(inner.getUUID())) events.add("inner");
                if (!event.entity().uuid().equals(outer.getUUID())) return;
                events.add("outer");
                event.setCancelled(true);
                Path nested = inner.getNavigation().createPath(targets, 0);
                if (nested != null && nested.canReach()) {
                    record(rows, "callback", inner, nested);
                    events.add("returned");
                }
            });
            try {
                Path result = outer.getNavigation().createPath(targets, 0);
                if (result != null || !events.equals(List.of("outer", "inner", "returned"))) {
                    throw new AssertionError("Expected one nested request and cancelled outer path: " + events + " " + result);
                }
                record(rows, "cancelled", outer, result);
            } finally {
                subscription.unregister();
            }
        }
    }

    private static void record(List<String> rows, String label, Villager mob, Path path) {
        var brain = mob.getBrain();
        rows.add(label + "," + mob.getNavigation().getTargetPos() + "," + brain.getMemory(MemoryModuleType.WALK_TARGET)
                .map(walk -> walk.getTarget().currentBlockPosition()) + "," + brain.hasMemoryValue(MemoryModuleType.PATH)
                + "," + brain.getMemory(MemoryModuleType.CANT_REACH_WALK_TARGET_SINCE) + "," + mob.getRandom().nextLong());
        if (path == null) {
            rows.add("missing");
            return;
        }
        rows.add(path.getTarget() + "," + path.canReach() + "," + path.getDistToTarget() + "," + path.getNextNodeIndex() + "," + path.getNodeCount());
        for (int index = 0; index < path.getNodeCount(); index++) {
            var node = path.getNode(index);
            rows.add(node.asBlockPos() + "," + node.type + "," + node.heapIdx + "," + node.closed + "," + node.g + "," + node.h
                    + "," + node.f + "," + node.walkedDistance + "," + node.costMalus + "," + (node.cameFrom == null ? null : node.cameFrom.asBlockPos()));
        }
    }
}
