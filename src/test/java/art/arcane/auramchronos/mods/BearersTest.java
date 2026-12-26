package art.arcane.auramchronos.mods;

import net.minecraft.world.entity.Entity;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

public class BearersTest {
    private int lists;
    private final Iterable<Entity> everybody = () -> {
        lists++;
        return List.<Entity>of().iterator();
    };

    private int certain(Bearers bearers, int turn, int askers) {
        int certain = 0;
        for (int asker = 0; asker < askers; asker++) if (bearers.nobody(turn, everybody, null, 16)) certain++;
        return certain;
    }

    @Test public void listsOnceATurnAndOnlyAfterABusyOne() {
        var bearers = new Bearers(living -> true);
        assertEquals("nobody knows yet whether a list is worth it", 0, certain(bearers, 10, 50));
        assertEquals(0, lists);
        assertEquals(50, certain(bearers, 11, 50));
        assertEquals(1, lists);
        assertEquals(1, certain(bearers, 12, 1));
        assertEquals(2, lists);
        assertEquals("one asker last turn does not pay for a list", 0, certain(bearers, 13, 50));
        assertEquals(2, lists);
    }

    @Test public void aBusyTurnLongAgoDoesNotCount() {
        var bearers = new Bearers(living -> true);
        certain(bearers, 10, 50);
        assertEquals(0, certain(bearers, 12, 50));
        assertEquals(0, lists);
    }
}
