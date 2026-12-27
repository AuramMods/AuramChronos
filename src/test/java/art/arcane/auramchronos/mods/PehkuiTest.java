package art.arcane.auramchronos.mods;

import org.junit.Test;

import static org.junit.Assert.*;

public class PehkuiTest {
    @Test public void onlyAnExactCachedOneCanSkipTheGetter() {
        assertFalse(Pehkui.normal(null));
        for (float value : new float[]{Float.NaN, Float.NEGATIVE_INFINITY, -1, 0, .5f, Math.nextDown(1f), Math.nextUp(1f), 2, Float.POSITIVE_INFINITY})
            assertFalse(Pehkui.normal(() -> value));
        assertTrue(Pehkui.normal(() -> 1));
    }

    @Test public void readsTheLiveRecordAfterInvalidationAndRefill() {
        float[] values = {1, 1};
        Pehkui.Cached width = () -> values[0], height = () -> values[1];
        assertTrue(Pehkui.normal(width));
        assertTrue(Pehkui.normal(height));
        values[0] = Float.NaN;
        assertFalse(Pehkui.normal(width));
        assertTrue(Pehkui.normal(height));
        values[0] = 2;
        values[1] = .5f;
        assertFalse(Pehkui.normal(width));
        assertFalse(Pehkui.normal(height));
        values[0] = 1;
        assertTrue(Pehkui.normal(width));
    }
}
