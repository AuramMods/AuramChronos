package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Interval;
import art.arcane.auramchronos.api.Machines;
import art.arcane.auramchronos.api.Operations;
import art.arcane.auramchronos.api.PredictionLane;
import art.arcane.auramchronos.api.Topology;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class EngineTrace {
    record Location(String dimension, int chunkX, int chunkZ, int x, int y, int z, long lifetime) {
        static Location at(String dimension, BlockPos pos, long lifetime) {
            return new Location(dimension, pos.getX() >> 4, pos.getZ() >> 4, pos.getX(), pos.getY(), pos.getZ(), lifetime);
        }

        static Location at(Topology.Endpoint endpoint) {
            return at(endpoint.dimension(), BlockPos.of(endpoint.address()), endpoint.lifetime());
        }
    }

    record Change(int tick, long start, long end, Location location, String target, String family,
                  long revision, String state, String cause, Long next, int elapsed, int services,
                  Double distance, int inherited) {}
    record Edge(int tick, long generation, Location from, Location to, String relation, String direction,
                String action, int priority) {}
    record Binding(String target, String type, String implementation, String base, String registration) {}
    record Arrival(PredictionLane.Area area, PredictionLane.Timing timing, int bounds) {}
    record Coverage(Operations.Key key, String family, String source, long applied, long fallback, String reason,
                    String implementation, String clock, Map<String, Long> reasons) {}

    private final MinecraftServer server;
    private final int limit;
    private final List<Change> changes = new ArrayList<>();
    private final List<Edge> edges = new ArrayList<>();
    private final List<Arrival> arrivals = new ArrayList<>();
    private final Map<String, Binding> bindings = new HashMap<>();
    private final Map<Operations.Key, long[]> activity = new HashMap<>();
    private final Map<Operations.Key, Map<String, Long>> refusals = new HashMap<>();
    private int reasonCount;
    private long dropped;

    EngineTrace(MinecraftServer server, int limit) {
        this.server = server;
        this.limit = limit;
    }

    String status() { return " transitions/projections/wakes=" + changes.size() + " edges=" + edges.size() + " omitted=" + dropped; }

    void arrival(PredictionLane.Area area, PredictionLane.Timing timing, int bounds) {
        if (arrivals.size() >= limit) dropped++;
        else arrivals.add(new Arrival(area, timing, bounds));
    }

    void bound(BlockEntity owner, String target, String registration) {
        if (bindings.size() >= limit && !bindings.containsKey(target)) { dropped++; return; }
        var type = owner.getClass();
        bindings.put(target, new Binding(target, String.valueOf(BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(owner.getType())),
                type.getName(), type.getSuperclass().getName(), registration));
    }

    void result(Operations.Key key, boolean applied) {
        if (activity.size() >= limit && !activity.containsKey(key)) { dropped++; return; }
        activity.computeIfAbsent(key, ignored -> new long[2])[applied ? 0 : 1]++;
    }

    void refused(Operations.Key key, String reason) {
        var reasons = refusals.get(key);
        if (reasonCount >= limit && (reasons == null || !reasons.containsKey(reason))) { dropped++; return; }
        if (reasons == null) {
            reasons = new HashMap<>();
            refusals.put(key, reasons);
        }
        if (reasons.merge(reason, 1L, Long::sum) == 1) reasonCount++;
    }

    EventOrder.Listener transition(BlockEntity owner, Machines.Port<?, ?, ?> port, Interval interval,
                                   MachineNetwork network, long start) {
        result(port.key(), interval != null);
        if (changes.size() >= limit) { dropped++; return null; }
        var pos = owner.getBlockPos();
        var level = owner.getLevel();
        var access = (MachineEngine.Access) owner;
        var location = Location.at(level.dimension().location().toString(), pos, access.auramchronos$lifetime());
        var group = network.group(owner);
        double range = Chronos.distance(level, pos);
        var state = interval instanceof Interval.Ordered ? "ordered" : interval instanceof Interval.Running ? "running" : interval instanceof Interval.Waiting ? "waiting"
                : interval instanceof Interval.Earlier ? "dual-clock" : interval instanceof Interval.AtTime ? "calendar" : interval == Interval.Rest.UNTIL_INPUT ? "idle"
                : interval == null ? "host" : "next-turn";
        Long next = null;
        if (interval instanceof Interval.Running running) next = (long) running.deadline();
        if (interval instanceof Interval.Ordered ordered) next = (long) ordered.deadline();
        if (interval instanceof Interval.AtTime at) next = at.gameTime();
        if (interval instanceof Interval.Earlier earlier) next = earlier.gameTime();
        var change = new Change(server.getTickCount(), start, System.nanoTime(), location, port.key().target(),
                port.family().name(), access.auramchronos$revision(), state, "transition", next, 0, 0,
                Double.isFinite(range) ? range : null, group == null ? 0 : group.priority());
        changes.add(change);
        if (interval == null || interval == Interval.Rest.NEXT_TURN) return null;
        return new EventOrder.Listener() {
            public void projected(int elapsed, boolean worker) { log(worker ? "worker" : "inline", elapsed, 0); }
            public void released(String cause, int services) { log(cause, 0, services); }
            private void log(String cause, int elapsed, int services) {
                if (changes.size() >= limit) { dropped++; return; }
                long instant = System.nanoTime();
                changes.add(new Change(server.getTickCount(), instant, instant, location, change.target, change.family,
                        change.revision, change.state, cause, change.next, elapsed, services, change.distance, change.inherited));
            }
        };
    }

    void edge(long generation, Topology.Endpoint from, Topology.Link link, String action, int priority) {
        if (edges.size() >= limit) { dropped++; return; }
        edges.add(new Edge(server.getTickCount(), generation, Location.at(from), Location.at(link.target()),
                link.relation().name(), link.access().name(), action, priority));
    }

    Map<String, Object> snapshot(Machines.Catalog catalog) {
        var coverage = new ArrayList<Coverage>();
        for (var port : catalog.ports().values()) {
            if (coverage.size() >= limit) break;
            long[] counts = activity.get(port.key());
            coverage.add(new Coverage(port.key(), port.family().name(), port.source().name(),
                    counts == null ? 0 : counts[0], counts == null ? 0 : counts[1], null,
                    port.fields().type().getName(), port.traits().clock().name(),
                    Map.copyOf(refusals.getOrDefault(port.key(), Map.of()))));
        }
        catalog.rejected().forEach((key, reason) -> {
            if (coverage.size() < limit) coverage.add(new Coverage(key, null, "REJECTED", 0, 0, reason, null, null, Map.of()));
        });
        return Map.of("schema", 1, "generation", catalog.generation(), "changes", List.copyOf(changes),
                "arrivals", List.copyOf(arrivals),
                "edges", List.copyOf(edges), "bindings", List.copyOf(bindings.values()), "coverage", List.copyOf(coverage),
                "dropped", dropped + catalog.ports().size() + catalog.rejected().size() - coverage.size());
    }

    void inspect(String dimension, int chunkX, int chunkZ, List<String> found) {
        for (int index = changes.size() - 1; index >= 0 && found.size() < 4; index--) {
            var row = changes.get(index);
            var here = row.location;
            if (here.chunkX == chunkX && here.chunkZ == chunkZ && here.dimension.equals(dimension))
                found.add(row.tick + " " + row.target + " @ " + here.x + "," + here.y + "," + here.z + " " + row.state
                        + " " + row.cause + (row.next == null ? "" : " next=" + row.next) + " elapsed=" + row.elapsed);
        }
    }
}
