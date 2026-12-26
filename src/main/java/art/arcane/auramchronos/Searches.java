package art.arcane.auramchronos;

import net.minecraft.util.AbortableIterationConsumer;
import net.minecraft.util.AbortableIterationConsumer.Continuation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.function.Consumer;

/** Entity searches from anywhere in the game or any mod, answered from the {@link Roster} where that is certain. */
public final class Searches {
    static final String NEAR = "nobody-near", EVERYWHERE = "by-type";
    private static final Patch NOBODY = Patch.named(NEAR), BY_TYPE = Patch.named(EVERYWHERE);

    private Searches() {}

    /** For patches that know which kinds a search is really after. False when somebody might be there. */
    public static boolean nobody(Level level, EntityTypeTest<?, ?> test, AABB area) {
        var roster = Roster.of(level);
        return roster != null && roster.mine() && roster.nobody(test, area);
    }

    /** Skips the walk around the asker when nobody of that kind is there. Anything else is the game's own search. */
    @SuppressWarnings("unchecked")
    public static <Found extends EntityAccess> void near(Roster roster, EntityTypeTest<?, ?> test, AABB area, AbortableIterationConsumer<Found> visitor,
                                                         Consumer<AbortableIterationConsumer<Found>> original) {
        if (!NOBODY.on() || !roster.mine()) {
            original.accept(visitor);
            return;
        }
        if (NOBODY.checking()) {
            long start = System.nanoTime();
            boolean nobody = roster.nobody(test, area);
            long middle = System.nanoTime();
            var found = new Object[1];
            // Only whether anyone comes up. The caller's own test must not run twice.
            original.accept(someone -> { found[0] = someone; return Continuation.ABORT; });
            // When somebody might be there the search runs either way, and the patch only adds its own time.
            NOBODY.compare(middle - start, nobody ? System.nanoTime() - middle : 0);
            if (nobody && found[0] != null) NOBODY.wrong(() -> test + " in " + area + " finds " + found[0]);
        } else if (roster.nobody(test, area)) return;
        original.accept(visitor);
    }

    /** Visits only entities of the right type when a search covers the whole world, as selectors in datapacks do. */
    @SuppressWarnings("unchecked")
    public static <Found extends EntityAccess> void everywhere(Roster roster, EntityTypeTest<?, ?> test, AbortableIterationConsumer<Found> visitor,
                                                               Consumer<AbortableIterationConsumer<Found>> original) {
        var some = BY_TYPE.on() && roster.mine() ? roster.all(test) : null;
        if (some == null) {
            original.accept(visitor);
            return;
        }
        if (BY_TYPE.checking()) {
            long start = System.nanoTime();
            var quick = new ArrayList<Object>();
            visit(some, test, someone -> { quick.add(someone); return Continuation.CONTINUE; });
            long middle = System.nanoTime();
            var slow = new ArrayList<Object>();
            original.accept(someone -> { slow.add(someone); return Continuation.CONTINUE; });
            BY_TYPE.compare(middle - start, System.nanoTime() - middle);
            if (!quick.equals(slow)) {
                BY_TYPE.wrong(() -> test + " gives " + quick.size() + " and not " + slow.size());
                original.accept(visitor);
                return;
            }
        }
        visit(some, test, visitor);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static <Found extends EntityAccess> void visit(Iterable<EntityAccess> some, EntityTypeTest test, AbortableIterationConsumer<Found> visitor) {
        for (var entity : some) {
            var fits = test.tryCast(entity);
            if (fits != null && visitor.accept((Found) fits).shouldAbort()) return;
        }
    }
}
