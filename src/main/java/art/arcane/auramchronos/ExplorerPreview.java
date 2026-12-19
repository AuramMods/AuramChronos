package art.arcane.auramchronos;

import art.arcane.auramchronos.mixin.minecraft.BiomeManagerAccess;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;

import static art.arcane.auramchronos.Chronos.Mode;
import static art.arcane.auramchronos.Chronos.Site.EXPLORER;
import static art.arcane.auramchronos.ExplorerCorners.*;
import static art.arcane.auramchronos.api.PredictionLane.*;

public final class ExplorerPreview implements Lifetime {
    private static final ExplorerCorners KERNEL = new ExplorerCorners();
    private static final Source LIVE = new Source("EXPLORER", Purpose.LIVE);
    private static final Source SHADOW = new Source("EXPLORER", Purpose.SHADOW);

    private final long lifetime = BIRTHS.incrementAndGet();
    private final Chronos runtime;
    private final ExplorerBands plan;
    private Corners current;
    private final BiomeManager manager;
    private final Band origin;
    private final int tick;
    private final BlockPos.MutableBlockPos expected = new BlockPos.MutableBlockPos();
    private final BiomeManager reference;
    private int next;

    @Override public long auramchronos$chronosLifetime() { return lifetime; }

    public static ExplorerPreview open(ServerLevel world, ItemStack stack, MapItemSavedData data) {
        var runtime = Chronos.current(world, EXPLORER);
        if (runtime == null || runtime.mode(EXPLORER) == Mode.OBSERVE || data == null || data.scale != 2
                || data.getClass() != MapItemSavedData.class || world.dimension() != data.dimension
                || world.getClass() != ServerLevel.class || stack.getItem() != Items.FILLED_MAP) return null;
        var manager = world.getBiomeManager();
        if (manager.getClass() != BiomeManager.class) return null;
        return new ExplorerPreview(runtime, world, data, manager);
    }

    private ExplorerPreview(Chronos runtime, ServerLevel world, MapItemSavedData data, BiomeManager manager) {
        this.runtime = runtime;
        this.manager = manager;
        tick = world.getServer().getTickCount();
        long seed = ((BiomeManagerAccess) manager).auramchronos$biomeZoomSeed();
        origin = new Band(seed, data.centerX / 4 - 65, data.centerZ / 4 - 65);
        reference = runtime.mode(EXPLORER) == Mode.SHADOW ? new BiomeManager((quartX, quartY, quartZ) -> {
            expected.set(quartX, quartY, quartZ);
            return null;
        }, seed) : null;
        var area = new Area(world.dimension().location().toString(), data.centerX >> 4, data.centerZ >> 4);
        var priority = new Priority(area, tick, 0, 0, reference == null ? LIVE : SHADOW);
        plan = new ExplorerBands(runtime.maps(), origin, priority, KERNEL);
    }

    private void select(ServerLevel world, BlockPos pos) {
        long start = System.nanoTime();
        var selected = plan.select();
        current = selected.corners();
        String reason = reference != null && selected.timing() != null ? "shadow-worker" : selected.reason();
        runtime.record(world, pos, this, EXPLORER, start, System.nanoTime(), PIXELS, "quart-band", null, reason, selected.timing());
    }

    public Holder<Biome> sample(ServerLevel world, BlockPos pos, Operation<Holder<Biome>> original) {
        int pixel = next++;
        int quartX = origin.quartX() + pixel % WIDTH;
        int quartZ = origin.quartZ() + pixel / WIDTH;
        if (pixel >= WIDTH * WIDTH) return original.call(world, pos);
        if (pos.getX() != (quartX + 1) * 4 || pos.getY() != 0 || pos.getZ() != (quartZ + 1) * 4
                || world.getBiomeManager() != manager || Chronos.current(world, EXPLORER) != runtime || world.getServer().getTickCount() != tick) {
            plan.abandon();
            next = WIDTH * WIDTH;
            return original.call(world, pos);
        }
        if (pixel % PIXELS == 0) select(world, pos);
        int corner = current.at(pixel % PIXELS);
        int sampleX = quartX + (corner >> 2);
        int sampleY = ((corner >> 1) & 1) - 1;
        int sampleZ = quartZ + (corner & 1);
        if (reference != null) {
            reference.getBiome(pos);
            if (expected.getX() != sampleX || expected.getY() != sampleY || expected.getZ() != sampleZ) {
                runtime.record(world, pos, this, EXPLORER, 0, 0, 1, "quart", null, "mismatch");
                runtime.disable(EXPLORER);
            }
            return original.call(world, pos);
        }
        return ((BiomeManagerAccess) manager).auramchronos$noiseBiomeSource().getNoiseBiome(sampleX, sampleY, sampleZ);
    }
}
