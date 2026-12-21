package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Inputs;
import art.arcane.auramchronos.api.Interval;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;

import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class PlayerInputs {
    private record Departure(Inputs.PlayerRange range, Interval.Handle handle) {}
    private final AreaInputs arrivals = new AreaInputs();
    private final Inputs.Changes wide = new Inputs.Changes();
    private final Map<ServerPlayer, Set<Departure>> departures = new IdentityHashMap<>();
    private long watched, tests, exits;

    void watch(ServerLevel world, Inputs.PlayerRange range, Interval.Handle handle) {
        var player = range.first(world);
        if (player == null) {
            if (range.radius() < 0 || range.radius() > 96) wide.watch(handle);
            else if (range.radius() > 0) arrivals.watch(new AABB(range.center()).inflate(range.radius()),
                    entity -> range.contains((ServerPlayer) entity), handle);
            return;
        }
        var entry = new Departure(range, handle);
        var listeners = departures.computeIfAbsent(player, ignored -> new LinkedHashSet<>());
        watched++;
        listeners.add(entry);
        handle.onRelease(() -> {
            listeners.remove(entry);
            if (listeners.isEmpty()) departures.remove(player);
        });
    }

    void changed(ServerPlayer player, boolean leaving) {
        var listeners = departures.get(player);
        if (listeners != null) {
            for (var entry : List.copyOf(listeners)) {
                tests++;
                if (leaving || !entry.range.contains(player)) {
                    exits++;
                    entry.handle.invalidate();
                }
            }
        }
        if (!leaving && player.isAlive() && !player.isSpectator()) {
            wide.publish();
            arrivals.entered(player, new AABB(player.position(), player.position()).inflate(.001));
        }
    }

    void counts(Map<String, Long> counts) {
        arrivals.counts(counts, "players.");
        counts.put("players.wide", (long) wide.size());
        counts.put("players.departures", watched);
        counts.put("players.exitTests", tests);
        counts.put("players.exits", exits);
    }
}
