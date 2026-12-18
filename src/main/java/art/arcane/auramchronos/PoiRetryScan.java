package art.arcane.auramchronos;

import art.arcane.auramchronos.mixin.minecraft.ChronosRetryAccess;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.BooleanSupplier;

public final class PoiRetryScan {
    private static final int MAX_CANDIDATES = 512;
    private static final ThreadLocal<PoiRetryScan> ACTIVE = new ThreadLocal<>();
    private final Long2ObjectMap<?> retries;
    private final List<BlockPos> positions = new ArrayList<>();

    private PoiRetryScan(Long2ObjectMap<?> retries) { this.retries = retries; }

    public static PoiRetryScan observe(Long2ObjectMap<?> retries) {
        var active = ACTIVE.get();
        return active == null ? new PoiRetryScan(retries) : active.retries == retries ? active : null;
    }

    public static void visit(Long2ObjectMap<?> retries, BlockPos position) {
        var scan = ACTIVE.get();
        if (scan != null && scan.retries == retries && !scan.overflow()) scan.positions.add(position.immutable());
    }

    public boolean run(BooleanSupplier original) {
        if (ACTIVE.get() == this) return original.getAsBoolean();
        ACTIVE.set(this);
        try { return original.getAsBoolean(); }
        finally { ACTIVE.remove(); }
    }

    public boolean overflow() { return positions.size() > MAX_CANDIDATES; }

    public List<BlockPos> forecast(BlockPos origin, long due) {
        if (overflow()) return List.of();
        return positions.stream().filter(position -> {
            var retry = (ChronosRetryAccess) retries.get(position.asLong());
            return retry == null || !retry.auramchronos$valid(due) || retry.auramchronos$due(due);
        }).sorted(Comparator.comparingDouble(origin::distSqr)).limit(5).toList();
    }
}
