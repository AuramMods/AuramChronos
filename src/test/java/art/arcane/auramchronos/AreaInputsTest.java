package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Interval;
import net.minecraft.world.phys.AABB;
import org.junit.Test;

import java.util.HashMap;
import java.util.List;

import static org.junit.Assert.*;

public class AreaInputsTest {
    @Test public void overlapsWakeOnceAcrossSectionsAndClearEveryIndex() {
        var areas = new AreaInputs();
        var order = new EventOrder<String>();
        order.addAll(List.of("first", "second", "other"));
        var cursor = order.dispatch(chunk -> true, 1);
        var bounds = new AABB(-1, 15, 31, 1, 17, 33);
        while (cursor.hasNext()) {
            var target = cursor.next();
            areas.watch(bounds, target.equals("other") ? Number.class : CharSequence.class,
                    order.schedule(1, Interval.Rest.UNTIL_INPUT));
        }
        areas.entered("touch", bounds.move(2, 0, 0));
        areas.entered(true, bounds);
        areas.entered("cross", bounds);
        var ready = new java.util.ArrayList<String>();
        order.dispatch(chunk -> true, 2).forEachRemaining(ready::add);
        assertEquals(List.of("first", "second"), ready);
        var stats = new HashMap<String, Long>();
        areas.counts(stats);
        assertEquals(8L, stats.get("area.sections").longValue());
        assertEquals(2L, stats.get("area.wakes").longValue());
        areas.entered(42, bounds.inflate(500));
        areas.counts(stats);
        assertEquals(0L, stats.get("area.sections").longValue());
        assertEquals(3L, stats.get("area.wakes").longValue());
        assertEquals(24L, stats.get("area.indexed").longValue());
    }
}
