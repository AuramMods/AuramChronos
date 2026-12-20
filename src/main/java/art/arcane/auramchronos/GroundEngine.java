package art.arcane.auramchronos;

import art.arcane.auramchronos.GroundBinding.View;
import art.arcane.auramchronos.GroundProducts.Product;
import art.arcane.auramchronos.GroundProducts.Revision;
import art.arcane.auramchronos.GroundProducts.Tile;
import art.arcane.auramchronos.api.GroundHazards;
import art.arcane.auramchronos.api.Operations;
import art.arcane.auramchronos.api.PredictionLane;
import art.arcane.auramchronos.api.PredictionLane.Area;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.pathfinder.BlockPathTypes;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static art.arcane.auramchronos.api.GroundHazards.*;

final class GroundEngine {
    private final Operations.Bound<View, Patch, Table> operation;
    private final GroundProducts products;
    private final Chronos runtime;
    private final boolean lazy, shadow, burst;
    private boolean staged;
    private Tile lastTile;
    private final int limit;
    private final Map<String, long[]> outcomes = new HashMap<>();
    private final List<Use> uses = new ArrayList<>();
    private long resources, dropped, validations, validationNanos;
    private String mismatch;

    record Search(long request, long subject, String caller, int tick) {}
    private record Use(Search search, int slot, long time, Tile tile, long job, Revision source, String reason, int calls) {}

    GroundEngine(Chronos runtime, Operations.Bound<View, Patch, Table> operation, PredictionLane lane, int limit,
                 boolean lazy, boolean shadow, boolean burst) {
        this.runtime = runtime;
        this.limit = limit;
        this.lazy = lazy;
        this.shadow = shadow;
        this.burst = burst;
        this.operation = operation;
        products = new GroundProducts(lane, operation.family().behavior(), limit);
    }

    void expire(int tick) { products.expire(tick); }
    long consumed() { return products.consumed(); }
    void searched() {
        if (staged) {
            products.dispatch();
            staged = false;
        }
    }
    void edit(Area area, int height, int tick) { products.edit(area, height, tick); }
    void invalidate(Area area, int tick) {
        if (area == null) resources++;
        products.invalidate(area, tick);
    }

    Map<String, Object> snapshot() {
        var data = new HashMap<>(products.snapshot());
        data.put("outcomes", totals());
        data.put("uses", List.copyOf(uses));
        data.put("droppedUses", dropped);
        data.put("validations", validations);
        data.put("validationNanos", validationNanos);
        data.put("lazy", lazy);
        data.put("burst", burst);
        if (mismatch != null) data.put("mismatch", mismatch);
        return Map.copyOf(data);
    }

    private Map<String, Long> totals() {
        var result = new HashMap<String, Long>();
        outcomes.forEach((reason, count) -> result.put(reason, count[0]));
        return Map.copyOf(result);
    }

    String status() { return (lazy ? "lazy " : "table ") + totals() + (mismatch == null ? "" : " " + mismatch); }

    String inspect(String dimension, int chunkX, int chunkZ) {
        for (int index = uses.size() - 1; index >= 0; index--) {
            var use = uses.get(index);
            var area = use.tile.area();
            if (area.chunkX() == chunkX && area.chunkZ() == chunkZ && area.dimension().equals(dimension)) {
                return "terrain y=" + use.tile.height() + " #" + use.job + " request=" + use.search.request
                        + " slot=" + use.slot + " " + use.reason + " x" + use.calls;
            }
        }
        return null;
    }

    private void record(Search search, int slot, Tile tile, Product product, String reason) {
        outcomes.computeIfAbsent(reason, ignored -> new long[1])[0]++;
        if (limit == 0) return;
        if (runtime.trace != null) runtime.trace.result(operation.key(), reason.equals("applied") || reason.equals("lazy") || reason.equals("seam"));
        NavigationCensus.active().decision(reason);
        long job = product == null ? 0 : product.job;
        int index = uses.size() - 1;
        if (index >= 0) {
            var last = uses.get(index);
            if (last.search == search && last.job == job && last.reason.equals(reason) && last.tile.equals(tile)) {
                uses.set(index, new Use(search, last.slot, last.time, tile, job, last.source, reason, last.calls + 1));
                return;
            }
        }
        if (uses.size() >= limit) { dropped++; return; }
        uses.add(new Use(search, slot, System.nanoTime(), tile, job, product == null ? null : product.source, reason, 1));
    }

    private Tile tile(Mob mob, BlockPos cursor) {
        int chunkX = cursor.getX() >> 4, chunkZ = cursor.getZ() >> 4;
        var dimension = mob.level().dimension();
        if (lastTile != null && dimension == Level.OVERWORLD
                && lastTile.area().chunkX() == chunkX && lastTile.area().chunkZ() == chunkZ && lastTile.height() == cursor.getY()) {
            return lastTile;
        }
        var tile = new Tile(new Area(dimension.location().toString(), chunkX, chunkZ), cursor.getY());
        if (dimension == Level.OVERWORLD) lastTile = tile;
        return tile;
    }

    BlockPathTypes evaluate(Search search, int slot, Mob mob, PathNavigationRegion region, BlockPos.MutableBlockPos cursor,
                            Operation<BlockPathTypes> original) {
        int center = (cursor.getZ() & 15) * 16 + (cursor.getX() & 15);
        var tile = limit == 0 && (lazy || !interior(center)) ? null : tile(mob, cursor);
        Product product = lazy || !interior(center) ? null : products.get(tile);
        boolean inline = lazy || burst && (!interior(center) || product != null && product.submittedBy == search.request);
        String reason = !burst && !interior(center) ? "border" : !inline && product != null && product.ticket.ready() == null ? "pending" : null;
        if (reason == null && !inline && product == null && products.exhausted(tile, search.tick)) {
            if (burst && !products.attempted(tile, search.tick)) inline = true;
            else reason = "budget";
        }
        if (reason != null) {
            record(search, slot, tile, product, reason);
            return original.call(region, cursor, BlockPathTypes.WALKABLE);
        }
        var view = new View(mob, region, cursor);
        reason = operation.inspect(view);
        Table table = null;
        int decision = UNKNOWN;
        if (reason == null && !inline && product == null) {
            if (!burst || products.hot(tile, search.tick)) {
                var source = view.source();
                var revision = new Revision(source.chunk(), source.lower(), source.upper(), resources);
                product = products.offer(tile, revision, search.tick, search.request, Chronos.distance(mob.level(), cursor),
                        () -> operation.binding().capture(view));
                if (product == null) reason = "budget";
                else if (burst) staged = true;
            }
            inline = burst;
        }
        if (reason == null && inline) {
            decision = GroundHazards.scan(view.center, view);
            if (decision == UNKNOWN) reason = "unsupported";
        } else if (reason == null) {
            var source = view.source();
            var revision = product.source;
            var ticket = product.ticket;
            var answer = ticket.ready();
            if (revision.resources() != resources || revision.chunk() != source.chunk()
                    || revision.lower() != source.lower() || revision.upper() != source.upper()) reason = "lifetime";
            else if (ticket.deadline() < search.tick) reason = "late";
            else if (answer == null) reason = "pending";
            else if (answer.failure() != null) reason = "failed";
            else if (answer.value().answer(view.center) == UNKNOWN) reason = "unsupported";
            else {
                long before = System.nanoTime();
                boolean valid = operation.binding().valid(view, ticket.input(), answer.value());
                long elapsed = System.nanoTime() - before;
                validationNanos += elapsed;
                if (limit != 0) NavigationCensus.active().validated(elapsed);
                validations++;
                if (!valid) reason = "changed";
                else if (!products.use(product, search.request, search.tick)) reason = "retired";
                else {
                    table = answer.value();
                    decision = table.answer(view.center);
                }
            }
            if (reason != null && !reason.equals("pending") && !reason.equals("unsupported")) {
                products.retire(product, search.tick, reason);
            }
        }
        if (reason != null) {
            record(search, slot, tile, product, reason);
            return original.call(region, cursor, BlockPathTypes.WALKABLE);
        }
        if (shadow) {
            var result = original.call(region, cursor, BlockPathTypes.WALKABLE);
            if (!view.matches(decision, result)) {
                mismatch = "request=" + search.request + " slot=" + slot + " at=" + view.east + "," + view.height + "," + view.south
                        + " decision=" + decision + " got=" + result + " cursor=" + cursor;
                record(search, slot, tile, product, "mismatch");
                runtime.disableGround();
            } else record(search, slot, tile, product, "matched");
            return result;
        }
        if (inline) view.move(decision); else operation.binding().apply(view, table);
        record(search, slot, tile, product, !interior(center) ? "seam" : inline ? "lazy" : "applied");
        return view.result(decision);
    }
}
