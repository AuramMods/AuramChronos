package art.arcane.auramchronos.mods;

import art.arcane.auramchronos.Patch;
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

    private static Bearers bearers() { return new Bearers(Patch.named("test-bearers"), living -> true); }

    @Test public void listsOnceATurnWhenEnoughAsk() {
        var bearers = bearers();
        assertEquals("the first few look for themselves", 50 - Bearers.ENOUGH, certain(bearers, 10, 50));
        assertEquals(1, lists);
        assertEquals("after a busy turn the list is worth making at once", 50, certain(bearers, 11, 50));
        assertEquals(2, lists);
        assertEquals(1, certain(bearers, 12, 1));
        assertEquals(3, lists);
        assertEquals(0, certain(bearers, 13, 3));
        assertEquals(3, lists);
    }

    @Test public void aBurstEveryTenthTurnGetsAList() {
        var bearers = bearers();
        for (int burst = 1; burst <= 3; burst++) assertEquals(100 - Bearers.ENOUGH, certain(bearers, burst * 10, 100));
        assertEquals(3, lists);
    }

    @Test public void aFewAskersNeverPayForOne() {
        var bearers = bearers();
        for (int turn = 0; turn < 100; turn++) assertEquals(0, certain(bearers, turn, Bearers.ENOUGH));
        assertEquals(0, lists);
    }
}
