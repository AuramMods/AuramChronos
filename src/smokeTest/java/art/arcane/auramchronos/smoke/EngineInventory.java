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
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

final class EngineInventory {
    private record Entry(String target, String type, String block, String base, String ticker,
                         Integer states, Integer tickingStates, String tickingExample, Map<String, Integer> factories) {}
    private record Registry(List<String> types, Map<String, Map<String, Integer>> blocks) {}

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
        var types = BuiltInRegistries.BLOCK_ENTITY_TYPE.keySet().stream().map(Object::toString)
                .filter(name -> name.startsWith("minecraft:")).sorted().toList();
        var blocks = new TreeMap<String, Map<String, Integer>>();
        for (var block : BuiltInRegistries.BLOCK) {
            if (!(block instanceof EntityBlock)) continue;
            String name = BuiltInRegistries.BLOCK.getKey(block).toString();
            if (name.startsWith("minecraft:")) blocks.put(name, factories(block));
        }
        Files.writeString(Path.of("engine-factories.json"), new Gson().toJson(new Registry(types, blocks)));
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
                        ticker, states, ticking, example, blocks.get(target)));
            }
        }
        entries.sort(Comparator.comparing(Entry::type).thenComparing(Entry::target));
        try (var writer = Files.newBufferedWriter(Path.of("engine-inventory.json"))) {
            new Gson().toJson(entries, writer);
        }
    }
}
