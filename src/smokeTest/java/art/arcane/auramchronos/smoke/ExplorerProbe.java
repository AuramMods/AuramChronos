package art.arcane.auramchronos.smoke;

import art.arcane.auramchronos.mixin.minecraft.BiomeManagerAccess;
import com.sun.management.ThreadMXBean;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;

import java.util.Base64;

record ExplorerProbe(int step, int centerX, int centerZ, String manager, long nanos, long ownerCpu,
                     long ownerBytes, String pixels, long sampleCpu, int calls, long digest) {
    static ExplorerProbe render(ServerLevel world, ThreadMXBean threads, int step, int index) {
        int targetX = 512 * (index % 2 == 0 ? index + 1 : -index);
        int targetZ = 512 * (index % 5 - 2);
        boolean replay = step >= 0 && Boolean.getBoolean("lab.mapReplay");
        if (replay && index < 2) {
            targetX = 328;
            targetZ = 8;
            var server = world.getServer();
            String biome = index == 0 ? "minecraft:ocean" : "minecraft:plains";
            if (server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),
                    "fillbiome 320 -4 0 335 3 15 " + biome) <= 0) throw new AssertionError("No coastline edit: " + biome);
        }
        byte scale = (byte) (replay && index == 2 ? 1 : 2);
        var stack = MapItem.create(world, targetX, targetZ, scale, true, true);
        var data = MapItem.getSavedData(stack, world);
        if (data == null || data.scale != scale || data.dimension != world.dimension()) throw new AssertionError("Missing explorer map");
        long bytes = threads.getCurrentThreadAllocatedBytes();
        long cpu = threads.getCurrentThreadCpuTime();
        long start = System.nanoTime();
        MapItem.renderBiomePreviewMap(world, stack);
        long elapsed = System.nanoTime() - start;
        long used = threads.getCurrentThreadCpuTime() - cpu;
        long allocated = threads.getCurrentThreadAllocatedBytes() - bytes;
        var manager = world.getBiomeManager();
        var sample = new Sample();
        long sampleCpu = 0;
        if (scale == 2 && Boolean.getBoolean("lab.mapCensus") && manager.getClass() == BiomeManager.class) {
            var reference = new BiomeManager(sample, ((BiomeManagerAccess) manager).auramchronos$biomeZoomSeed());
            var pos = new BlockPos.MutableBlockPos();
            long before = threads.getCurrentThreadCpuTime();
            for (int row = 0; row < 128; row++) {
                for (int column = 0; column < 128; column++) {
                    reference.getBiome(pos.set((data.centerX / 4 + column - 64) * 4, 0, (data.centerZ / 4 + row - 64) * 4));
                }
            }
            sampleCpu = threads.getCurrentThreadCpuTime() - before;
            if (sample.calls != 16384) throw new AssertionError("Unexpected biome sample count " + sample.calls);
        }
        return new ExplorerProbe(step, data.centerX, data.centerZ, manager.getClass().getName(), elapsed, used,
                allocated, Base64.getEncoder().encodeToString(data.colors), sampleCpu, sample.calls, sample.digest);
    }

    private static final class Sample implements BiomeManager.NoiseBiomeSource {
        private int calls;
        private long digest;

        @Override public Holder<Biome> getNoiseBiome(int quartX, int quartY, int quartZ) {
            calls++;
            digest = 31 * (31 * (31 * digest + quartX) + quartY) + quartZ;
            return null;
        }
    }
}
