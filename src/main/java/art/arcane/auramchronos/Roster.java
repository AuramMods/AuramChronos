package art.arcane.auramchronos;

import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Who is in one world right now, by type and by tag. The game updates it whenever an entity appears or leaves, so it is
 * never a turn behind.
 *
 * <p>It does not stand in front of searches within an area. Walking the sections around somebody takes the game about a
 * microsecond, and asking here first took longer. What a mod then does with everyone it finds is what costs.
 */
public final class Roster {
    /** With more than this many of one kind in the world the game's own search is the better way to find the near ones. */
    static final int FEW = 24;

    public interface Holder { Roster auramchronos$roster(); }

    /** Everything a world tracks, or null for a world this server does not run or a thread it is not kept on. */
    static Roster of(Level level) {
        if (!(level instanceof ServerLevel world)) return null;
        var roster = ((Holder) world).auramchronos$roster();
        if (roster.owner == null && world.getServer().isSameThread()) roster.owner = Thread.currentThread();
        return roster.owner == Thread.currentThread() ? roster : null;
    }

    /**
     * The tags of one entity. Every way to add one ends in this method, also when another mod adds to the set it got
     * from the entity. A tag that is taken away may stay listed for a while, because every search looks at the entity too.
     */
    public static final class Tags extends HashSet<String> {
        private final Entity entity;
        public Tags(Entity entity) { this.entity = entity; }

        // The game fills this set while it is still putting the entity together, before there is a world to tell.
        private Roster roster() { return entity == null || entity.level() == null ? null : of(entity.level()); }

        @Override public boolean add(String tag) {
            if (!super.add(tag)) return false;
            var roster = roster();
            if (roster != null && roster.arrivals.containsKey(entity.getId())) roster.tag(entity, tag);
            return true;
        }

        @Override public boolean remove(Object tag) {
            if (!super.remove(tag)) return false;
            var roster = roster();
            if (roster != null) roster.untag(entity, (String) tag);
            return true;
        }
    }

    private final Map<EntityType<?>, Int2ObjectLinkedOpenHashMap<Entity>> types = new IdentityHashMap<>();
    private final Map<String, Int2ObjectLinkedOpenHashMap<Entity>> tagged = new HashMap<>();
    private final IntOpenHashSet listed = new IntOpenHashSet();
    /** When each entity came, because a search that wants only one takes whoever has been here longest. */
    private final Int2LongOpenHashMap arrivals = new Int2LongOpenHashMap();
    private long arrived;
    private Thread owner;

    public void add(EntityAccess access) {
        if (owner == null) owner = Thread.currentThread();
        if (!(access instanceof Entity entity)) return;
        arrivals.put(entity.getId(), arrived++);
        types.computeIfAbsent(entity.getType(), ignored -> new Int2ObjectLinkedOpenHashMap<>()).put(entity.getId(), entity);
        for (var tag : entity.getTags()) tag(entity, tag);
    }

    public void remove(EntityAccess access) {
        if (!(access instanceof Entity entity)) return;
        arrivals.remove(entity.getId());
        var alike = types.get(entity.getType());
        if (alike != null) alike.remove(entity.getId());
        // Its tags may have been replaced since they were listed, so this does not go by the ones it has now.
        if (listed.remove(entity.getId())) tagged.values().removeIf(some -> some.remove(entity.getId()) != null && some.isEmpty());
    }

    private void tag(Entity entity, String tag) {
        listed.add(entity.getId());
        tagged.computeIfAbsent(tag, ignored -> new Int2ObjectLinkedOpenHashMap<>()).put(entity.getId(), entity);
    }

    private void untag(Entity entity, String tag) {
        var alike = tagged.get(tag);
        if (alike != null && alike.remove(entity.getId()) != null && alike.isEmpty()) tagged.remove(tag);
    }

    /** Everybody who may have this tag, whoever came first in front. Whether they still have it is for the caller to check. */
    List<Entity> tagged(String tag) {
        var alike = tagged.get(tag);
        return alike == null ? List.of() : inOrder(new ArrayList<>(alike.values()));
    }

    List<Entity> inOrder(List<Entity> some) {
        if (some.size() > 1) some.sort(Comparator.comparingLong(entity -> arrivals.get(entity.getId())));
        return some;
    }

    /** Whether nobody of these types touches the area. False means somebody might, and the caller has to look. */
    public static boolean nobody(Level level, AABB area, EntityType<?>... kinds) {
        var roster = of(level);
        if (roster == null) return false;
        for (var kind : kinds) {
            var alike = roster.types.get(kind);
            if (alike == null) continue;
            if (alike.size() > FEW) return false;
            for (var entity : alike.values()) if (entity.getBoundingBox().intersects(area)) return false;
        }
        return true;
    }

    /** Whether no loaded entity is an instance of any of these classes, including a subclass. */
    public static boolean nobody(Level level, Class<?>... kinds) {
        var roster = of(level);
        if (roster == null) return false;
        for (var alike : roster.types.values()) if (!nobody(alike.values(), kinds)) return false;
        return true;
    }

    /** Class matching shared by the live roster and tests that do not need game registries. */
    public static boolean nobody(Iterable<?> entities, Class<?>... kinds) {
        for (var entity : entities) for (var kind : kinds) if (kind.isInstance(entity)) return false;
        return true;
    }
}
