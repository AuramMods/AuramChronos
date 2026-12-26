package art.arcane.auramchronos;

import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Who is in one world right now, by class and by type. The game updates it whenever an entity appears or leaves, so it
 * is never a turn behind. Most searches in a modded world look for something that is not there, and this can say so
 * without visiting a single entity. It never answers for a search that might find someone.
 */
public final class Roster {
    /** With this few candidates in the world it is cheaper to check each one than to walk the sections around the asker. */
    static final int FEW = 24;

    public interface Holder { Roster auramchronos$roster(); }

    /** Everything a world tracks, or null for a world the server does not run. */
    static Roster of(Level level) { return level instanceof ServerLevel world ? ((Holder) world).auramchronos$roster() : null; }

    /**
     * The tags of one entity. Every way to add one ends in this method, also when another mod adds to the set it got
     * from the entity. A tag that is taken away may stay listed for a while, because every search looks at the entity too.
     */
    public static final class Tags extends HashSet<String> {
        private final Entity entity;
        public Tags(Entity entity) { this.entity = entity; }

        @Override public boolean add(String tag) {
            if (!super.add(tag)) return false;
            // The game fills this set while it is still putting the entity together.
            var roster = entity == null || entity.level() == null ? null : of(entity.level());
            if (roster != null && roster.mine() && roster.arrivals.containsKey(entity.getId())) roster.tag(entity, tag);
            return true;
        }

        @Override public boolean remove(Object tag) {
            if (!super.remove(tag)) return false;
            var roster = entity == null || entity.level() == null ? null : of(entity.level());
            if (roster != null && roster.mine()) roster.untag(entity, (String) tag);
            return true;
        }
    }

    private static final class Members {
        final Class<?> type;
        final Int2ObjectLinkedOpenHashMap<EntityAccess> present = new Int2ObjectLinkedOpenHashMap<>();
        Members(Class<?> type) { this.type = type; }
    }

    private final Map<Class<?>, Members> classes = new IdentityHashMap<>();
    private final List<Members> seen = new ArrayList<>();
    private final Map<EntityType<?>, Int2ObjectLinkedOpenHashMap<EntityAccess>> types = new IdentityHashMap<>();
    /** The classes that fit each question asked so far. A class seen for the first time clears it. */
    private final Map<Class<?>, Members[]> fitting = new IdentityHashMap<>();
    private final Map<String, Int2ObjectLinkedOpenHashMap<EntityAccess>> tagged = new HashMap<>();
    private final IntOpenHashSet listed = new IntOpenHashSet();
    /** When each entity came, because a search that wants only one takes whoever has been here longest. */
    private final Int2LongOpenHashMap arrivals = new Int2LongOpenHashMap();
    private long arrived;
    private Thread owner;

    /** Whether this is the thread that keeps the roster. A mod that searches from elsewhere gets the game's own search. */
    boolean mine() { return owner == Thread.currentThread(); }

    public void add(EntityAccess entity) {
        if (owner == null) owner = Thread.currentThread();
        var members = classes.get(entity.getClass());
        if (members == null) {
            classes.put(entity.getClass(), members = new Members(entity.getClass()));
            seen.add(members);
            fitting.clear();
        }
        members.present.put(entity.getId(), entity);
        arrivals.put(entity.getId(), arrived++);
        if (!(entity instanceof Entity typed)) return;
        types.computeIfAbsent(typed.getType(), ignored -> new Int2ObjectLinkedOpenHashMap<>()).put(entity.getId(), entity);
        for (var tag : typed.getTags()) tag(typed, tag);
    }

    void tag(Entity entity, String tag) {
        listed.add(entity.getId());
        tagged.computeIfAbsent(tag, ignored -> new Int2ObjectLinkedOpenHashMap<>()).put(entity.getId(), entity);
    }

    private void untag(Entity entity, String tag) {
        var alike = tagged.get(tag);
        if (alike != null && alike.remove(entity.getId()) != null && alike.isEmpty()) tagged.remove(tag);
    }

    public void remove(EntityAccess entity) {
        var members = classes.get(entity.getClass());
        if (members != null) members.present.remove(entity.getId());
        arrivals.remove(entity.getId());
        if (!(entity instanceof Entity typed)) return;
        var alike = types.get(typed.getType());
        if (alike != null) alike.remove(entity.getId());
        // Its tags may have been replaced since they were listed, so this does not go by the ones it has now.
        if (listed.remove(entity.getId())) tagged.values().removeIf(some -> some.remove(entity.getId()) != null && some.isEmpty());
    }

    /** Everybody who may have this tag, whoever came first in front. Whether they still have it is for the caller to check. */
    List<Entity> tagged(String tag) {
        var alike = tagged.get(tag);
        if (alike == null) return List.of();
        var found = new ArrayList<Entity>(alike.size());
        for (var entity : alike.values()) found.add((Entity) entity);
        return inOrder(found);
    }

    List<Entity> inOrder(List<Entity> some) {
        if (some.size() > 1) some.sort(java.util.Comparator.comparingLong(entity -> arrivals.get(entity.getId())));
        return some;
    }

    int size() { return arrivals.size(); }

    private Members[] fitting(Class<?> base) {
        var known = fitting.get(base);
        if (known == null) fitting.put(base, known = seen.stream().filter(members -> base.isAssignableFrom(members.type)).toArray(Members[]::new));
        return known;
    }

    /** Whether nobody of this kind touches the area. False means somebody might, and the game has to look. */
    public boolean nobody(EntityTypeTest<?, ?> test, AABB area) {
        if (test instanceof EntityType<?> type) {
            var alike = types.get(type);
            return alike == null || alike.size() <= FEW && clear(alike.values(), area);
        }
        int left = FEW;
        var groups = fitting(test.getBaseClass());
        for (var group : groups) if ((left -= group.present.size()) < 0) return false;
        for (var group : groups) if (!group.present.isEmpty() && !clear(group.present.values(), area)) return false;
        return true;
    }

    private static boolean clear(Collection<EntityAccess> entities, AABB area) {
        for (var entity : entities) if (entity.getBoundingBox().intersects(area)) return false;
        return true;
    }

    /**
     * Everybody in the world who can pass this test, in the order the game would visit them. Null when that would mix
     * several classes, because their order is not kept here.
     */
    public Collection<EntityAccess> all(EntityTypeTest<?, ?> test) {
        if (test instanceof EntityType<?> type) {
            var alike = types.get(type);
            return alike == null ? List.of() : alike.values();
        }
        Members only = null;
        for (var group : fitting(test.getBaseClass())) if (!group.present.isEmpty()) {
            if (only != null) return null;
            only = group;
        }
        return only == null ? List.of() : only.present.values();
    }
}
