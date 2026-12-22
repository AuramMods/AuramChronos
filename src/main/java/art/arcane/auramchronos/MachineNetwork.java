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
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import static art.arcane.auramchronos.api.Topology.*;

public final class MachineNetwork {
    private static final AtomicLong sessions = new AtomicLong();
    private static final int LIMIT = 1024;
    private final long session = sessions.incrementAndGet();
    private long planSession = session;
    void handoff() { planSession = sessions.incrementAndGet(); }
    long planSession() { return planSession; }
    private final Topology graph = new Topology();
    private final IdentityHashMap<BlockEntity, Member> live = new IdentityHashMap<>();
    private final Map<Endpoint, Member> members = new HashMap<>();
    private final IdentityHashMap<Object, Service> services = new IdentityHashMap<>();
    private final Map<Endpoint, BlockEntity> owners = new HashMap<>();
    private long aliasWaits, wakes, incomplete;
    private long serial, bridgeChanges, demands, requests;

    private static final class Service {
        final Endpoint hub;
        int seats;
        Service(Endpoint hub) { this.hub = hub; }
    }

    private static final class Member {
        final Endpoint endpoint;
        final Resource resource;
        final Map<Link, Integer> links = new HashMap<>();
        final Map<Interval.Handle, Integer> listeners = new IdentityHashMap<>();
        final Set<Interval.Handle> structural = new LinkedHashSet<>();
        Object controller;
        Link bridge;
        long demandUntil = Long.MIN_VALUE;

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
        owners.put(endpoint, owner);
        return member;
    }

    private void release(BlockEntity owner, Member member) {
        if (member.controller != null || !member.listeners.isEmpty()) {
            publish(member);
            return;
        }
        var previous = graph.node(member.endpoint);
        graph.publish(member.endpoint, null, () -> {});
        if (previous != null) links(member, previous.links(), Set.of());
        live.remove(owner);
        members.remove(member.endpoint);
        owners.remove(member.endpoint);
    }

    private void signal(Member member) {
        var group = graph.resolve(member.endpoint, LIMIT);
        var affected = new LinkedHashSet<>(member.structural);
        if (group.rejection() != null) incomplete++;
        for (var endpoint : group.members()) {
            var peer = members.get(endpoint);
            if (peer != null) affected.addAll(peer.structural);
        }
        wake(affected);
    }

    public void watch(BlockEntity owner, Interval.Handle handle) {
        var member = live.get(owner);
        if (member != null && member.structural.add(handle)) handle.onRelease(() -> member.structural.remove(handle));
    }

    public void demand(BlockEntity owner) {
        var member = live.get(owner);
        if (member == null) return;
        var now = owner.getLevel().getGameTime();
        graph.changed(member.endpoint);
        demands++;
        boolean raised = member.demandUntil < now;
        if (raised) signal(member);
        member.demandUntil = now + 4;
        if (raised) {
            var trace = MachineEngine.trace(owner.getLevel());
            if (trace != null) for (var link : member.links.keySet())
                trace.edge(graph.generation(), member.endpoint, link, "demand", 256);
        }
    }

    public void serviced(BlockEntity owner) {
        var member = live.get(owner);
        if (member == null || member.controller == null) return;
        graph.changed(services.get(member.controller).hub);
        requests++;
    }

    void attach(BlockEntity owner, String provider, Networks.Attachment binding) {
        var previous = live.get(owner);
        if (previous != null && previous.controller != null && previous.controller != binding.controller()) detach(owner);
        var member = join(owner, null);
        if (member.controller == null) {
            var service = services.computeIfAbsent(binding.controller(), ignored -> {
                var hub = new Endpoint(session, "service:" + provider, 0, ++serial);
                graph.publish(hub, new Node(new Resource(provider, Long.toString(session), serial), 0, Set.of()), () -> {});
                return new Service(hub);
            });
            service.seats++;
            member.controller = binding.controller();
            member.links.put(new Link(Relation.SERVICE, service.hub, Direction.BOTH), 1);
            publish(member);
            signal(member);
        }
        var other = live.get(binding.peer());
        var target = other == null || other.controller == null ? null : other.endpoint;
        if (member.bridge != null && !member.bridge.target().equals(target)) disconnect(member);
        if (target != null && other != member && member.bridge == null) {
            if (other.bridge != null) disconnect(other);
            signal(member);
            signal(other);
            connect(member, other);
            connect(other, member);
            bridgeChanges++;
        }
    }

    private void connect(Member from, Member to) {
        from.bridge = new Link(Relation.BRIDGE, to.endpoint, Direction.BOTH);
        from.links.put(from.bridge, 1);
        publish(from);
    }

    private void disconnect(Member member) {
        signal(member);
        var peer = members.get(member.bridge.target());
        member.links.remove(member.bridge);
        member.bridge = null;
        publish(member);
        if (peer != null) {
            peer.links.remove(peer.bridge);
            peer.bridge = null;
            publish(peer);
        }
        bridgeChanges++;
    }

    public void detach(BlockEntity owner) {
        var member = live.get(owner);
        if (member == null || member.controller == null) return;
        if (member.bridge != null) disconnect(member);
        else signal(member);
        changed(owner);
        var service = services.get(member.controller);
        member.links.remove(new Link(Relation.SERVICE, service.hub, Direction.BOTH));
        if (--service.seats == 0) {
            services.remove(member.controller);
            graph.publish(service.hub, null, () -> {});
        }
        member.controller = null;
        release(owner, member);
    }

    public boolean bridged(BlockEntity owner) {
        var member = live.get(owner);
        return member != null && member.bridge != null;
    }

    private void publish(Member member) {
        var node = new Node(member.resource, 0, member.links.keySet());
        var previous = graph.node(member.endpoint);
        if (node.equals(previous)) return;
        graph.publish(member.endpoint, node, () -> {});
        links(member, previous == null ? Set.of() : previous.links(), node.links());
    }

    private void links(Member member, Set<Link> oldLinks, Set<Link> newLinks) {
        var owner = owners.get(member.endpoint);
        var trace = MachineEngine.trace(owner.getLevel());
        if (trace == null) return;
        for (var link : oldLinks) if (!newLinks.contains(link))
            trace.edge(graph.generation(), member.endpoint, link, "disconnect", 0);
        for (var link : newLinks) if (!oldLinks.contains(link))
            trace.edge(graph.generation(), member.endpoint, link, "connect", group(owner).priority());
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
                release(owner, member);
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
        if (member.listeners.isEmpty()) return;
        var group = graph.resolve(member.endpoint, LIMIT);
        var affected = new LinkedHashSet<>(member.listeners.keySet());
        for (var endpoint : group.members()) {
            var peer = members.get(endpoint);
            if (peer != null) affected.addAll(peer.listeners.keySet());
        }
        wake(affected);
    }

    private void wake(Set<Interval.Handle> affected) {
        wakes += affected.size();
        affected.forEach(Interval.Handle::observe);
        affected.forEach(Interval.Handle::invalidate);
    }

    public Group group(BlockEntity owner) {
        var member = live.get(owner);
        if (member == null) return null;
        var group = graph.resolve(member.endpoint, LIMIT);
        int priority = 0;
        for (var endpoint : group.members()) {
            var actor = owners.get(endpoint);
            if (actor == null) continue;
            if (members.get(endpoint).demandUntil >= actor.getLevel().getGameTime()) priority = 256;
            for (var player : actor.getLevel().players()) {
                int distance = player.chunkPosition().getChessboardDistance(new net.minecraft.world.level.ChunkPos(actor.getBlockPos()));
                priority = Math.max(priority, 128 - distance);
            }
        }
        return new Group(group.generation(), group.members(), group.resources(), priority, group.rejection());
    }

    public boolean current(Group group) { return graph.current(group); }

    boolean current(BlockEntity owner, Group group) {
        var member = live.get(owner);
        if (group == null) return member == null;
        return member != null && group.members().contains(member.endpoint) && current(group);
    }

    void counts(Map<String, Long> counts) {
        counts.put("links.members", (long) members.size());
        counts.put("links.generation", graph.generation());
        counts.put("links.aliasWaits", aliasWaits);
        counts.put("links.wakes", wakes);
        counts.put("links.incomplete", incomplete);
        counts.put("links.services", (long) services.size());
        counts.put("links.bridgeChanges", bridgeChanges);
        counts.put("links.demands", demands);
        counts.put("links.requests", requests);
    }
}
