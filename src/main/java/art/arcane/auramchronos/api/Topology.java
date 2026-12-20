package art.arcane.auramchronos.api;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static art.arcane.auramchronos.api.Operations.Direction;

public final class Topology {
    public record Endpoint(long session, String dimension, long address, long lifetime) {}
    public record Resource(String provider, String identity, long generation) {}
    public enum Relation { LOCAL, ALIAS, SERVICE, BRIDGE }
    public record Link(Relation relation, Endpoint target, Direction access) {}
    public record Node(Resource resource, int priority, Set<Link> links) {
        public Node { links = Set.copyOf(links); }
        private Set<Endpoint> targets() {
            var targets = new HashSet<Endpoint>();
            for (Link link : links) targets.add(link.target);
            return targets;
        }
    }
    public record Group(long generation, Set<Endpoint> members, Set<Resource> resources,
                        int priority, String rejection) {}
    private final Map<Endpoint, Node> nodes = new HashMap<>();
    private final Map<Resource, Set<Endpoint>> aliases = new HashMap<>();
    private final Map<Endpoint, Set<Endpoint>> incoming = new HashMap<>();
    private final Map<Resource, Long> revisions = new HashMap<>();
    private final Map<Resource, Long> touched = new HashMap<>();
    private long generation;

    public long generation() { return generation; }
    public Node node(Endpoint endpoint) { return nodes.get(endpoint); }

    public void publish(Endpoint endpoint, Node replacement, Runnable settleOldInputs) {
        settleOldInputs.run();
        generation++;
        Node previous = nodes.remove(endpoint);
        if (previous != null) {
            touched.put(previous.resource, generation);
            if (unlink(aliases, previous.resource, endpoint)
                    && (replacement == null || !previous.resource.equals(replacement.resource))) {
                revisions.remove(previous.resource);
                touched.remove(previous.resource);
            }
            for (Endpoint target : previous.targets()) {
                unlink(incoming, target, endpoint);
                touch(target);
            }
        }
        if (replacement != null) {
            nodes.put(endpoint, replacement);
            touch(endpoint);
            aliases.computeIfAbsent(replacement.resource, ignored -> new HashSet<>()).add(endpoint);
            for (Endpoint target : replacement.targets()) {
                incoming.computeIfAbsent(target, ignored -> new HashSet<>()).add(endpoint);
                touch(target);
            }
        }
    }

    private void touch(Endpoint endpoint) {
        var node = nodes.get(endpoint);
        if (node != null) touched.put(node.resource, generation);
    }

    private static <Key> boolean unlink(Map<Key, Set<Endpoint>> index, Key key, Endpoint endpoint) {
        Set<Endpoint> bucket = index.get(key);
        bucket.remove(endpoint);
        if (!bucket.isEmpty()) return false;
        index.remove(key);
        return true;
    }

    public boolean permits(Endpoint from, Endpoint to, Direction requested) {
        return from.session == to.session && nodes.containsKey(from) && nodes.containsKey(to)
                && nodes.get(from).links.stream().anyMatch(link -> link.target.equals(to)
                && (link.access == requested || link.access == Direction.BOTH));
    }

    public long revision(Endpoint endpoint) { return revisions.getOrDefault(nodes.get(endpoint).resource, 0L); }
    public void changed(Endpoint endpoint) {
        revisions.merge(nodes.get(endpoint).resource, 1L, Long::sum);
        generation++;
        touch(endpoint);
    }

    public boolean current(Group group) {
        if (group.rejection != null) return false;
        for (var resource : group.resources) {
            var latest = touched.get(resource);
            if (latest == null || latest > group.generation) return false;
        }
        return true;
    }

    public Group resolve(Endpoint origin, int budget) {
        var pending = new ArrayDeque<Endpoint>();
        var seen = new HashSet<Endpoint>();
        var resources = new HashSet<Resource>();
        pending.add(origin);
        int priority = 0;
        while (!pending.isEmpty()) {
            Endpoint next = pending.removeFirst();
            if (!seen.add(next)) continue;
            Node node = nodes.get(next);
            if (node == null || origin.session != next.session) return reject("missing-endpoint");
            var reverse = incoming.getOrDefault(next, Set.of());
            var peers = resources.add(node.resource) ? aliases.get(node.resource) : Set.<Endpoint>of();
            budget -= 1 + reverse.size() + peers.size() + node.links.size();
            if (budget < 0) return reject("traversal-limit");
            priority = Math.max(priority, node.priority);
            pending.addAll(peers);
            pending.addAll(reverse);
            for (Link link : node.links) pending.add(link.target);
        }
        return new Group(generation, Set.copyOf(seen), Set.copyOf(resources), priority, null);
    }

    private Group reject(String reason) { return new Group(generation, Set.of(), Set.of(), 0, reason); }
}
