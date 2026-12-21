package art.arcane.auramchronos.smoke;

import art.arcane.auramchronos.smoke.mixin.ChronosTypeAccess;
import com.google.gson.Gson;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

final class EngineInventory {
    private record Entry(String target, String type, String block, String base, String ticker,
                         Integer states, Integer tickingStates, String tickingExample, Map<String, Integer> factories) {}

    private static Map<String, Integer> factories(Block block) {
        var counts = new TreeMap<String, Integer>();
        for (var state : block.getStateDefinition().getPossibleStates()) {
            try {
                var live = block instanceof EntityBlock factory ? factory.newBlockEntity(BlockPos.ZERO, state) : null;
                counts.merge(live == null ? "none" : BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(live.getType()).toString(), 1, Integer::sum);
            } catch (RuntimeException | LinkageError failure) {
                counts.merge("unresolved: " + failure.getClass().getSimpleName(), 1, Integer::sum);
            }
        }
        return counts;
    }

    static void capture(ServerLevel world) throws IOException {
        var entries = new ArrayList<Entry>();
        var registrations = new HashMap<Block, Integer>();
        for (var type : BuiltInRegistries.BLOCK_ENTITY_TYPE)
            for (var block : ((ChronosTypeAccess) type).chronosSmoke$blocks()) registrations.merge(block, 1, Integer::sum);
        var shared = new HashMap<Block, Map<String, Integer>>();
        for (var type : BuiltInRegistries.BLOCK_ENTITY_TYPE) {
            var id = BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(type).toString();
            for (var block : ((ChronosTypeAccess) type).chronosSmoke$blocks()) {
                if (block == null) continue;
                var state = block.defaultBlockState();
                String target = BuiltInRegistries.BLOCK.getKey(block).toString();
                String ticker;
                Integer states = null, ticking = null;
                String example = null;
                try {
                    ticker = state.getTicker(world, type) == null ? "none on default state" : "server ticker";
                    if (target.startsWith("minecraft:") || id.startsWith("minecraft:")) {
                        var variants = block.getStateDefinition().getPossibleStates();
                        states = variants.size();
                        int count = 0;
                        for (var variant : variants) {
                            if (variant.getTicker(world, type) == null) continue;
                            count++;
                            if (example == null) example = variant.toString();
                        }
                        ticking = count;
                    }
                } catch (RuntimeException | LinkageError failure) {
                    ticker = "unresolved: " + failure.getClass().getSimpleName();
                }
                entries.add(new Entry(target, id, block.getClass().getName(), block.getClass().getSuperclass().getName(),
                        ticker, states, ticking, example, target.startsWith("minecraft:") && registrations.get(block) > 1
                        ? shared.computeIfAbsent(block, EngineInventory::factories) : null));
            }
        }
        entries.sort(Comparator.comparing(Entry::type).thenComparing(Entry::target));
        try (var writer = Files.newBufferedWriter(Path.of("engine-inventory.json"))) {
            new Gson().toJson(entries, writer);
        }
    }
}
