package art.arcane.auramchronos.smoke;

import art.arcane.auramchronos.smoke.mixin.ChronosTypeAccess;
import com.google.gson.Gson;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;

final class EngineInventory {
    private record Entry(String target, String type, String block, String base, String ticker) {}

    static void capture(ServerLevel world) throws IOException {
        var entries = new ArrayList<Entry>();
        for (var type : BuiltInRegistries.BLOCK_ENTITY_TYPE) {
            var id = BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(type).toString();
            for (var block : ((ChronosTypeAccess) type).chronosSmoke$blocks()) {
                if (block == null) continue;
                var state = block.defaultBlockState();
                String ticker;
                try {
                    ticker = state.getTicker(world, type) == null ? "none on default state" : "server ticker";
                } catch (RuntimeException | LinkageError failure) {
                    ticker = "unresolved: " + failure.getClass().getSimpleName();
                }
                entries.add(new Entry(BuiltInRegistries.BLOCK.getKey(block).toString(), id,
                        block.getClass().getName(), block.getClass().getSuperclass().getName(), ticker));
            }
        }
        entries.sort(Comparator.comparing(Entry::type).thenComparing(Entry::target));
        try (var writer = Files.newBufferedWriter(Path.of("engine-inventory.json"))) {
            new Gson().toJson(entries, writer);
        }
    }
}
