package art.arcane.auramchronos;

import com.google.gson.Gson;
import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class NavigationBurstsTest {
    private static NavigationBursts.Call call(long duration, long parent) {
        return new NavigationBursts.Call(1, parent, 2, "overworld", 0, 1, "goal", "partial", 0, duration,
                -1, -1, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, Map.of());
    }

    @Test public void keepLateOutlierWithoutCountingNestedTimeTwice() {
        var history = new NavigationBursts();
        for (int tick = 1; tick < 90; tick++) history.add(tick, call(tick, 0));
        for (int index = 0; index < 130; index++) history.add(90, call(1, 0));
        history.add(90, call(800, 1));
        history.add(90, call(900, 0));
        var before = history.snapshot();
        history.add(90, call(1000, 0));
        var worst = new Gson().toJsonTree(before).getAsJsonObject().getAsJsonArray("worst");
        assertEquals(16, worst.size());
        var first = worst.get(0).getAsJsonObject();
        assertEquals(1030, first.get("elapsed").getAsLong());
        assertEquals(4, first.get("omitted").getAsInt());
        assertEquals(128, first.getAsJsonArray("calls").size());
        assertTrue(first.toString().contains("\"elapsed\":900"));
        assertEquals(89, worst.get(1).getAsJsonObject().get("tick").getAsInt());
    }
}
