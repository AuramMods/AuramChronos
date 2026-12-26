package art.arcane.auramchronos;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.Scoreboard;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Selectors in commands and datapacks. One that asks for a tag or a score goes through every entity of every world, and
 * datapacks run dozens of them each turn. Few entities have any tag or score, so this looks only at those. Every
 * candidate still has to pass the selector's whole test.
 */
public final class Selectors {
    static final String FAMILY = "selectors";
    private static final Patch PATCH = Patch.named(FAMILY);
    private static final Pattern SCORE = Pattern.compile("([^\\s{},=]+)\\s*=");

    /** What an entity must have before the rest of a selector matters. */
    public record Needs(List<String> tags, List<String> scores) {
        public static final Needs NOTHING = new Needs(List.of(), List.of());

        /** Adds one option as it was written, for example tag and gun_bullet. */
        public Needs with(String option, String written) {
            var value = written.strip();
            if (option.equals("tag") && !value.isEmpty() && !value.startsWith("!")) {
                var all = new ArrayList<>(tags);
                all.add(value);
                return new Needs(List.copyOf(all), scores);
            }
            if (option.equals("scores")) return new Needs(tags, SCORE.matcher(value).results().map(result -> result.group(1)).toList());
            return this;
        }
    }

    public interface Choosy {
        Needs auramchronos$needs();
        void auramchronos$needs(Needs needs);
    }

    /** Everyone with a score, by objective. */
    public static final class Holders {
        // Entities go by their id. A name that is no id is a player, or made up by a datapack.
        private final Map<Objective, Map<String, UUID>> names = new WeakHashMap<>();

        public synchronized void add(Objective objective, String name) {
            UUID id = null;
            if (name.length() == 36) try { id = UUID.fromString(name); } catch (IllegalArgumentException ignored) {}
            names.computeIfAbsent(objective, unused -> new HashMap<>()).put(name, id);
        }

        /** One objective, or every one of them when it is null, as the game's own reset does. */
        public synchronized void remove(@Nullable Objective objective, String name) {
            if (objective == null) {
                names.values().forEach(all -> all.remove(name));
                return;
            }
            var all = names.get(objective);
            if (all != null) all.remove(name);
        }

        synchronized List<Entity> in(ServerLevel world, Scoreboard scores, Objective objective) {
            var all = names.get(objective);
            if (all == null) return List.of();
            var found = new ArrayList<Entity>();
            for (var every = all.entrySet().iterator(); every.hasNext(); ) {
                var holder = every.next();
                if (!scores.hasPlayerScore(holder.getKey(), objective)) every.remove();
                else if (holder.getValue() != null) {
                    var entity = world.getEntity(holder.getValue());
                    if (entity != null) found.add(entity);
                }
            }
            // A player goes by name. A datapack may also have used their id.
            for (var player : world.players()) if (all.containsKey(player.getScoreboardName()) && !found.contains(player)) found.add(player);
            return found;
        }

        synchronized int size(Objective objective) {
            var all = names.get(objective);
            return all == null ? 0 : all.size();
        }
    }

    public interface Board { Holders auramchronos$holders(); }

    private Selectors() {}

    /** Everybody in the world who may pass, whoever came first in front, or null when this selector asks for neither. */
    private static List<Entity> candidates(ServerLevel world, Roster roster, Needs needs) {
        List<Entity> best = null;
        for (var tag : needs.tags) {
            var some = roster.tagged(tag);
            if (some.isEmpty()) return some;
            if (best == null || some.size() < best.size()) best = some;
        }
        if (best != null || needs.scores.isEmpty()) return best;
        var board = world.getServer().getScoreboard();
        var holders = ((Board) board).auramchronos$holders();
        Objective rarest = null;
        for (var name : needs.scores) {
            var objective = board.getObjective(name);
            if (objective == null) return List.of();
            if (rarest == null || holders.size(objective) < holders.size(rarest)) rarest = objective;
        }
        return roster.inOrder(holders.in(world, board, rarest));
    }

    /** A search through a whole world. */
    public static void everywhere(ServerLevel world, Needs needs, EntityTypeTest<Entity, ?> type, Predicate<Entity> test, List<Entity> found, int limit, Runnable original) {
        var roster = PATCH.on() && needs != null ? Roster.of(world) : null;
        boolean checking = roster != null && PATCH.checking();
        long start = checking ? System.nanoTime() : 0;
        var candidates = roster == null ? null : candidates(world, roster, needs);
        if (candidates == null) {
            original.run();
            return;
        }
        var into = checking ? new ArrayList<>(found) : found;
        for (var entity : candidates) if (type.tryCast(entity) != null && test.test(entity)) {
            into.add(entity);
            if (into.size() >= limit) break;
        }
        if (!checking) return;
        long middle = System.nanoTime();
        original.run();
        PATCH.compare(middle - start, System.nanoTime() - middle);
        if (!into.equals(found)) PATCH.wrong(() -> needs + " in " + world.dimension().location() + " gives " + into + " and not " + found);
    }

    /** A search within an area. Certain only when nobody who may pass is near it. */
    public static void near(ServerLevel world, Needs needs, AABB area, List<Entity> found, Runnable original) {
        var roster = PATCH.on() && needs != null ? Roster.of(world) : null;
        boolean checking = roster != null && PATCH.checking();
        long start = checking ? System.nanoTime() : 0;
        var candidates = roster == null ? null : candidates(world, roster, needs);
        // The game also looks at the parts of large monsters here, and a part is not on any list.
        boolean nobody = candidates != null && candidates.stream().noneMatch(entity -> entity.getBoundingBox().intersects(area))
                && world.getPartEntities().stream().noneMatch(part -> part.getBoundingBox().intersects(area));
        if (nobody && !checking) return;
        long middle = checking ? System.nanoTime() : 0;
        int before = found.size();
        original.run();
        if (!checking || candidates == null) return;
        PATCH.compare(middle - start, nobody ? System.nanoTime() - middle : 0);
        if (nobody && found.size() != before) PATCH.wrong(() -> needs + " near " + area + " finds " + found);
    }
}
