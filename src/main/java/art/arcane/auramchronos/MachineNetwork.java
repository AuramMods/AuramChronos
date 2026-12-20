package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Inputs;
import art.arcane.auramchronos.api.Interval;
import art.arcane.auramchronos.api.Machines;
import art.arcane.auramchronos.api.Networks;
import art.arcane.auramchronos.api.Operations.Direction;
import art.arcane.auramchronos.api.Topology;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static art.arcane.auramchronos.api.Topology.*;

public final class MachineNetwork {
    private static final AtomicLong sessions = new AtomicLong();
    private static final int LIMIT = 1024;
    private final long session = sessions.incrementAndGet();
    private final Topology graph = new Topology();
    private final IdentityHashMap<BlockEntity, Member> live = new IdentityHashMap<>();
    private final Map<Endpoint, Member> members = new HashMap<>();
    private long aliasWaits, wakes, incomplete;

    private static final class Member {
        final Endpoint endpoint;
        final Resource resource;
        final Map<Link, Integer> links = new HashMap<>();
        final Map<Interval.Handle, Integer> listeners = new IdentityHashMap<>();

        Member(Endpoint endpoint, Resource resource) {
            this.endpoint = endpoint;
            this.resource = resource;
        }
    }

    public record Route(List<BlockEntity> path, String rejection) {
        public Route { path = List.copyOf(path); }
        public BlockEntity provider() { return rejection == null ? path.get(path.size() - 1) : null; }
    }

    private Route missing(String reason) {
        incomplete++;
        return new Route(List.of(), reason);
    }

    Route route(Machines.Catalog catalog, BlockEntity face) {
        var path = new ArrayList<BlockEntity>();
        var current = face;
        while (current != null && !current.isRemoved() && current.getLevel() instanceof ServerLevel world) {
            if (path.contains(current)) return missing("alias-cycle");
            if (path.size() >= 10) return missing("alias-depth");
            path.add(current);
            var block = BuiltInRegistries.BLOCK.getKey(current.getBlockState().getBlock());
            var key = Networks.aliasKey(block.toString());
            var declaration = catalog.ports().get(key);
            if (declaration == null) return catalog.rejected().containsKey(key) ? missing("alias-conflict") : new Route(path, null);
            if (declaration.source() != Machines.Source.TOPOLOGY || !(declaration.fields() instanceof Networks.Alias<?> alias)
                    || declaration.reject(current) != null) return missing("alias-contract");
            var location = alias.resolve(current);
            if (location == null) return missing("unbound");
            var remote = world.getServer().getLevel(location.dimension());
            if (remote == null) return missing("missing-level");
            var pos = location.pos();
            var chunk = remote.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            if (chunk == null) return missing("unloaded");
            current = chunk.getBlockEntities().get(pos);
        }
        return missing("missing-endpoint");
    }

    private Member join(BlockEntity owner, Resource alias) {
        var existing = live.get(owner);
        if (existing != null) return existing;
        long lifetime = ((MachineEngine.Access) owner).auramchronos$lifetime();
        var endpoint = new Endpoint(session, owner.getLevel().dimension().location().toString(), owner.getBlockPos().asLong(), lifetime);
        var member = new Member(endpoint, alias == null ? new Resource("block", Long.toString(session), lifetime) : alias);
        live.put(owner, member);
        members.put(endpoint, member);
        return member;
    }

    private void publish(Member member) {
        var node = new Node(member.resource, 0, member.links.keySet());
        if (!node.equals(graph.node(member.endpoint))) graph.publish(member.endpoint, node, () -> {});
    }

    private static <Key> void drop(Map<Key, Integer> counts, Key key) {
        counts.computeIfPresent(key, (ignored, count) -> count == 1 ? null : count - 1);
    }

    private record Watch(MachineNetwork network, BlockEntity source, Interval.Handle target) implements Interval.Handle {
        public void observe() { target.observe(); }
        public void invalidate() {
            if (pending()) network.changed(source);
            target.invalidate();
        }
        public boolean pending() { return target.pending(); }
        public void onRelease(Runnable cleanup) { target.onRelease(cleanup); }
        public void eachTurn(Runnable effect) { target.eachTurn(effect); }
    }

    boolean waitFor(BlockEntity consumer, Route route, Direction direction, Interval.Handle handle,
                    List<net.minecraft.world.item.ItemStack> slots) {
        if (route.provider() == null || !handle.pending() || route.path().contains(consumer)) return false;
        var path = new ArrayList<BlockEntity>();
        path.add(consumer);
        path.addAll(route.path());
        var resource = join(route.provider(), null).resource;
        for (int index = path.size() - 1; index >= 0; index--) {
            var owner = path.get(index);
            var member = join(owner, index == 0 ? null : resource);
            if (index > 0 && !member.resource.equals(resource)) {
                changed(owner);
                handle.invalidate();
                return false;
            }
            var edge = index + 1 == path.size() ? null : new Link(index == 0 ? Relation.LOCAL : Relation.ALIAS,
                    live.get(path.get(index + 1)).endpoint, index == 0 ? direction : Direction.BOTH);
            member.listeners.merge(handle, 1, Integer::sum);
            if (edge != null) member.links.merge(edge, 1, Integer::sum);
            publish(member);
            handle.onRelease(() -> {
                drop(member.listeners, handle);
                if (edge != null) drop(member.links, edge);
                if (member.listeners.isEmpty()) {
                    live.remove(owner);
                    members.remove(member.endpoint);
                    graph.publish(member.endpoint, null, () -> {});
                } else publish(member);
            });
            if (index > 0) {
                var watch = new Watch(this, owner, handle);
                Inputs.watch(owner.getLevel(), owner.getBlockPos(), watch);
                if (owner == route.provider()) slots.forEach(stack -> Inputs.watch(stack, watch));
            }
        }
        var from = live.get(consumer).endpoint;
        var to = live.get(route.path().get(0)).endpoint;
        if (!graph.permits(from, to, direction) || graph.resolve(from, LIMIT).rejection() != null) {
            incomplete++;
            handle.invalidate();
            return false;
        }
        if (route.path().size() > 1) aliasWaits++;
        return true;
    }

    void changed(BlockEntity owner) {
        var member = live.get(owner);
        if (member == null) return;
        graph.changed(member.endpoint);
        var group = graph.resolve(member.endpoint, LIMIT);
        var affected = new LinkedHashSet<>(member.listeners.keySet());
        for (var endpoint : group.members()) affected.addAll(members.get(endpoint).listeners.keySet());
        wakes += affected.size();
        affected.forEach(Interval.Handle::observe);
        affected.forEach(Interval.Handle::invalidate);
    }

    public Group group(BlockEntity owner) {
        var member = live.get(owner);
        return member == null ? null : graph.resolve(member.endpoint, LIMIT);
    }

    public boolean current(Group group) { return graph.current(group); }

    void counts(Map<String, Long> counts) {
        counts.put("links.members", (long) members.size());
        counts.put("links.generation", graph.generation());
        counts.put("links.aliasWaits", aliasWaits);
        counts.put("links.wakes", wakes);
        counts.put("links.incomplete", incomplete);
    }
}
