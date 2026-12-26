package art.arcane.auramchronos;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntityInLevelCallback;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import org.junit.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.Assert.*;

public class RosterTest {
    private static class Thing implements EntityAccess {
        final int id;
        double x;
        Thing(int id, double x) { this.id = id; this.x = x; }
        @Override public int getId() { return id; }
        @Override public UUID getUUID() { return new UUID(0, id); }
        @Override public BlockPos blockPosition() { return BlockPos.containing(x, 0, 0); }
        @Override public AABB getBoundingBox() { return new AABB(x - .5, 0, -.5, x + .5, 1, .5); }
        @Override public void setLevelCallback(EntityInLevelCallback callback) {}
        @Override public Stream<? extends EntityAccess> getSelfAndPassengers() { return Stream.of(this); }
        @Override public Stream<? extends EntityAccess> getPassengersAndSelf() { return Stream.of(this); }
        @Override public void setRemoved(Entity.RemovalReason reason) {}
        @Override public boolean shouldBeSaved() { return false; }
        @Override public boolean isAlwaysTicking() { return false; }
    }
    private static class Beast extends Thing { Beast(int id, double x) { super(id, x); } }
    private static final class Wolf extends Beast { Wolf(int id, double x) { super(id, x); } }
    private static final class Rock extends Thing { Rock(int id, double x) { super(id, x); } }

    private static AABB around(double x, double reach) { return new AABB(x - reach, 0, -1, x + reach, 1, 1); }
    private static <Kind extends EntityAccess> EntityTypeTest<EntityAccess, Kind> kind(Class<Kind> type) { return EntityTypeTest.forClass(type); }

    @Test public void seesWhereSomeoneIsNowAndNotWhereTheyWere() {
        var roster = new Roster();
        assertTrue(roster.nobody(kind(Wolf.class), around(0, 5)));
        var wolf = new Wolf(1, 100);
        roster.add(wolf);
        assertTrue(roster.nobody(kind(Wolf.class), around(0, 5)));
        wolf.x = 3;
        assertFalse(roster.nobody(kind(Wolf.class), around(0, 5)));
        assertFalse(roster.nobody(kind(Beast.class), around(0, 5)));
        assertTrue(roster.nobody(kind(Rock.class), around(0, 5)));
        roster.remove(wolf);
        assertTrue(roster.nobody(kind(Beast.class), around(0, 5)));
    }

    @Test public void aKindSeenForTheFirstTimeCountsForQuestionsAlreadyAsked() {
        var roster = new Roster();
        roster.add(new Beast(1, 500));
        assertTrue(roster.nobody(kind(Beast.class), around(0, 5)));
        roster.add(new Wolf(2, 0));
        assertFalse(roster.nobody(kind(Beast.class), around(0, 5)));
    }

    @Test public void aCrowdIsLeftToTheGame() {
        var roster = new Roster();
        for (int id = 0; id <= Roster.FEW; id++) roster.add(new Rock(id, 1000));
        assertFalse(roster.nobody(kind(Rock.class), around(0, 5)));
        roster.remove(new Rock(0, 1000));
        assertTrue(roster.nobody(kind(Rock.class), around(0, 5)));
    }

    @Test public void listsOneKindInTheOrderTheGameKeeps() {
        var random = new Random(7);
        var roster = new Roster();
        var game = new LinkedHashMap<Integer, Thing>();
        for (int turn = 0; turn < 20_000; turn++) {
            int id = random.nextInt(60);
            var known = game.remove(id);
            if (known != null) roster.remove(known);
            else {
                double x = random.nextInt(200) - 100;
                Thing thing = switch (random.nextInt(3)) { case 0 -> new Wolf(id, x); case 1 -> new Beast(id, x); default -> new Rock(id, x); };
                game.put(id, thing);
                roster.add(thing);
            }
            for (var type : List.of(Wolf.class, Beast.class, Rock.class, Thing.class)) {
                var expected = game.values().stream().filter(type::isInstance).toList();
                var listed = roster.all(kind(type));
                if (listed == null) assertTrue(expected.stream().map(Object::getClass).distinct().count() > 1);
                else assertEquals(expected, new ArrayList<>(listed));
                var area = around(random.nextInt(200) - 100, random.nextInt(20));
                if (roster.nobody(kind(type), area)) assertTrue(expected.stream().noneMatch(thing -> thing.getBoundingBox().intersects(area)));
                else assertTrue(expected.size() > Roster.FEW || expected.stream().anyMatch(thing -> thing.getBoundingBox().intersects(area)));
            }
        }
    }
}
