package art.arcane.auramchronos.smoke;

import art.arcane.auramchronos.Chronos;
import art.arcane.auramchronos.PoiColumns;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Collectors;

final class PoiReplay {
    static void run(ServerLevel world, BlockPos base) throws IOException {
        var manager = world.getPoiManager();
        var villager = new Villager(EntityType.VILLAGER, world);
        var farmer = PoiTypes.forState(Blocks.COMPOSTER.defaultBlockState()).orElseThrow();
        var bell = PoiTypes.forState(Blocks.BELL.defaultBlockState()).orElseThrow();
        var origin = new BlockPos(base.getX(), world.getMaxBuildHeight() - 6, base.getZ());
        villager.setPos(origin.getCenter());
        for (String mode : List.of("shadow", "apply")) {
            ChronosLab.commands(world.getServer(), mode + " poi", "capture 128");
            var runtime = Chronos.current(world, Chronos.Site.POI);
            var failure = new IllegalArgumentException("interrupted POI query");
            try {
                PoiColumns.collect(world, villager, type -> true, () -> { throw failure; });
                throw new AssertionError("Missing POI exception");
            } catch (IllegalArgumentException expected) {
                if (expected != failure) throw expected;
            }
            compare(world, villager, runtime, origin);
            compare(world, villager, runtime, origin);
            var empty = ChunkPos.rangeClosed(new ChunkPos(origin), 2).filter(chunk -> {
                for (int section = world.getMinSection(); section < world.getMaxSection(); section++) {
                    if (!((PoiColumns.Store) manager).auramchronos$knownEmpty(SectionPos.asLong(chunk.x, section, chunk.z))) return false;
                }
                return true;
            }).findFirst().orElseThrow();
            var changed = empty.getBlockAt(8, origin.getY(), 8);
            manager.add(changed, farmer);
            if (!compare(world, villager, runtime, origin).contains(changed)) throw new AssertionError("Stale empty column");
            manager.take(type -> type.is(PoiTypes.FARMER), (type, pos) -> pos.equals(changed), changed, 1).orElseThrow();
            if (compare(world, villager, runtime, origin).contains(changed)) throw new AssertionError("Missed ticket");
            manager.release(changed);
            compare(world, villager, runtime, origin);
            manager.remove(changed);
            manager.add(changed, bell);
            for (var offset : List.of(origin.east(), origin.west(), origin.north(), origin.south(), origin.above(), origin.below()))
                manager.add(offset, farmer);
            compare(world, villager, runtime, origin);
            for (var offset : List.of(origin.east(), origin.west(), origin.north(), origin.south(), origin.above(), origin.below(), changed))
                manager.remove(offset);
            compare(world, villager, runtime, origin);
            runtime.export(Path.of("poi-" + mode + ".json"));
            ChronosLab.commands(world.getServer(), "off");
            if (Chronos.current(world, Chronos.Site.POI) != null) throw new AssertionError("POI still enabled");
        }
        System.out.println("Chronos POI replay matched ordered callbacks, tickets, ties and replacement");
    }

    private static List<BlockPos> compare(ServerLevel world, Villager villager, Chronos runtime, BlockPos origin) {
        var expected = new ArrayList<Object>();
        var actual = new ArrayList<Object>();
        var nativeResult = query(world, villager, null, origin, expected);
        var indexed = query(world, villager, runtime, origin, actual);
        if (!expected.equals(actual) || !nativeResult.equals(indexed)) throw new AssertionError("POI divergence " + expected + " vs " + actual);
        return indexed;
    }

    private static List<BlockPos> query(ServerLevel world, Villager villager, Chronos runtime, BlockPos origin, List<Object> events) {
        var manager = world.getPoiManager();
        Predicate<Holder<PoiType>> types = type -> {
            events.add(type);
            events.add(manager.getType(origin.east()));
            return true;
        };
        var stream = manager.findAllClosestFirstWithType(types, pos -> {
            events.add(pos);
            return true;
        }, origin, 48, PoiManager.Occupancy.HAS_SPACE).limit(5);
        var positions = new ArrayList<BlockPos>();
        java.util.function.Supplier<Object> collect = () -> stream.peek(pair -> {
            events.add(pair);
            positions.add(pair.getSecond());
        }).collect(Collectors.toCollection(LinkedHashSet::new));
        if (runtime == null) collect.get();
        else PoiColumns.collect(world, villager, types, collect);
        return positions;
    }
}
