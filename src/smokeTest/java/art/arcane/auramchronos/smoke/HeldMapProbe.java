package art.arcane.auramchronos.smoke;

import com.google.gson.Gson;
import com.sun.management.ThreadMXBean;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class HeldMapProbe {
    private record Sample(int elapsed, int updates, int previews, long nanos, long ownerCpu, long ownerBytes,
                          int colorsHash, MapGeometry.Counts geometry) {}
    private record Result(String scale, int painted, List<Sample> samples) {}

    private final String[] scales;
    private final List<Sample> samples = new ArrayList<>();
    private MapItemSavedData data;
    private MapGeometry geometry;
    private ServerPlayer holder;
    private ThreadMXBean threads;
    private String scale;
    private int updates, previews;
    private long nanos, cpu, bytes;

    private HeldMapProbe(String[] scales) { this.scales = scales; }

    static HeldMapProbe create(int phases, int mapInterval) {
        String sequence = System.getProperty("lab.heldMap");
        if (sequence == null) return null;
        String[] scales = sequence.split(",", -1);
        if (scales.length != phases || Arrays.stream(scales).anyMatch(value -> !value.matches("none|[0-4]")))
            throw new IllegalArgumentException("lab.heldMap requires one scale (0..4) or none per phase");
        if (!Boolean.getBoolean("lab.interact") || mapInterval > 0)
            throw new IllegalArgumentException("Use held maps with integrated visits and no synthetic map interval");
        if (MapGeometry.ENABLED && (System.getProperty("lab.mapGeometry").split(",", -1).length != phases
                || Arrays.asList(scales).contains("none")))
            throw new IllegalArgumentException("Use one geometry mode and a held map in each phase");
        return new HeldMapProbe(scales);
    }

    void equip(int phase, ServerPlayer player, ThreadMXBean clock) {
        scale = scales[phase];
        holder = player;
        threads = clock;
        if (!player.getOffhandItem().isEmpty()) throw new AssertionError("Expected an empty disposable offhand");
        if (scale.equals("none")) return;
        var stack = MapItem.create(player.level(), player.getBlockX(), player.getBlockZ(), Byte.parseByte(scale), true, false);
        data = MapItem.getSavedData(stack, player.level());
        if (data == null || data.scale != Byte.parseByte(scale)) throw new AssertionError("Missing held map");
        if (MapGeometry.ENABLED) geometry = new MapGeometry(player.level().getBiomeManager(), data.scale,
                MapGeometry.Mode.valueOf(System.getProperty("lab.mapGeometry").split(",")[phase]));
        player.setItemInHand(InteractionHand.OFF_HAND, stack);
    }

    public void preview() {
        if (holder != null) previews++;
    }

    public void update(ServerPlayer player, MapItemSavedData map, Runnable original) {
        if (holder != player || data != map) {
            original.run();
            return;
        }
        long allocated = threads.getCurrentThreadAllocatedBytes();
        long owner = threads.getCurrentThreadCpuTime();
        long start = System.nanoTime();
        if (geometry == null) original.run();
        else geometry.run(original);
        nanos += System.nanoTime() - start;
        cpu += threads.getCurrentThreadCpuTime() - owner;
        bytes += threads.getCurrentThreadAllocatedBytes() - allocated;
        updates++;
    }

    void observe(int elapsed) {
        samples.add(new Sample(elapsed, updates, previews, nanos, cpu, bytes, data == null ? 0 : Arrays.hashCode(data.colors),
                geometry == null ? null : geometry.observe(data.colors)));
        updates = previews = 0;
        nanos = cpu = bytes = 0;
    }

    void finish(String prefix) throws IOException {
        int painted = 0;
        if (data != null) {
            for (byte color : data.colors) if (color != 0) painted++;
            if (MapItem.getSavedData(holder.getOffhandItem(), holder.level()) != data || painted == 0)
                throw new AssertionError("Held map was replaced or never painted");
            holder.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
        }
        holder = null;
        data = null;
        if (geometry != null) geometry.finish(prefix);
        geometry = null;
        Files.writeString(Path.of(prefix + "-held.json"), new Gson().toJson(new Result(scale, painted, samples)));
        samples.clear();
    }
}
