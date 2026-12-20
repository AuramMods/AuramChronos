package art.arcane.auramchronos;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

public class LidPathTest {
    @Test public void everyReversalPreservesFloatSamplesAndFirstBoundary() {
        for (boolean opening : new boolean[]{true, false}) {
            float start = opening ? 0 : 1;
            var path = LidPath.from(start, opening);
            assertSame(path, LidPath.from(start, opening));
            assertEquals(10, path.end());
            for (int index = 0; index <= path.end(); index++) {
                float value = path.at(index);
                var reverse = LidPath.from(value, !opening);
                int steps = 0;
                do {
                    value = Math.min(1, Math.max(0, value + (opening ? -0.1F : 0.1F)));
                    assertEquals(value, reverse.at(++steps), 0);
                } while (opening ? value > 0 : value < 1);
                assertEquals(steps, reverse.end());
            }
        }
    }
}
