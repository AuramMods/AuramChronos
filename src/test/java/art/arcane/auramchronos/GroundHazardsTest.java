package art.arcane.auramchronos;

import art.arcane.auramchronos.api.GroundHazards;
import org.junit.Test;

import java.util.Arrays;
import java.util.Random;
import java.util.function.IntUnaryOperator;

import static art.arcane.auramchronos.api.GroundHazards.*;
import static org.junit.Assert.*;

public class GroundHazardsTest {
    private final GroundHazards kernel = new GroundHazards();

    @Test public void exactReadFootprintAndIndependentReuse() {
        int[] live = new int[CELLS];
        Arrays.fill(live, AIR);
        IntUnaryOperator read = index -> live[index];
        var patch = new Patch(read);
        var table = kernel.compute(patch);
        for (int address = 0; address < CELLS; address++) {
            live[address] = MAGMA;
            for (int center = 0; center < 256; center++) {
                if (!interior(center)) {
                    assertEquals(UNKNOWN, table.answer(center));
                    assertFalse(table.current(patch, center, read));
                    continue;
                }
                int east = (address & 15) - (center & 15);
                int south = (address >> 4 & 15) - (center >> 4);
                boolean affected = Math.max(Math.abs(east), Math.abs(south)) == 1;
                assertEquals(!affected, table.current(patch, center, read));
                assertEquals(CLEAR, table.answer(center));
                assertEquals(affected ? address : CLEAR, scan(center, read));
            }
            live[address] = AIR;
        }
        assertTrue(table.current(patch, 17, read));
        assertFalse(table.current(new Patch(read), 17, read));
    }

    @Test public void nativeOrderAndUnknownStop() {
        int[] live = new int[CELLS];
        Arrays.fill(live, STONE);
        live[2] = MAGMA;
        live[512] = MAGMA;
        assertEquals(512, kernel.compute(new Patch(index -> live[index])).answer(17));
        live[0] = 257;
        assertEquals(UNKNOWN, kernel.compute(new Patch(index -> live[index])).answer(17));
        assertEquals(UNKNOWN, scan(-1, index -> { throw new AssertionError(); }));
    }

    @Test public void detachedAndLazyStayEquivalentAcrossRandomEdits() {
        var random = new Random(104729);
        int[] cells = new int[CELLS];
        IntUnaryOperator read = index -> cells[index];
        for (int trial = 0; trial < 500; trial++) {
            for (int index = 0; index < cells.length; index++) cells[index] = random.nextInt(5);
            var patch = new Patch(read);
            var table = kernel.compute(patch);
            for (int center = 0; center < 256; center++) {
                assertEquals(scan(center, read), table.answer(center));
                assertEquals(table.answer(center) != UNKNOWN, table.current(patch, center, read));
            }
            cells[random.nextInt(CELLS)] = 0;
            for (int center = 0; center < 256; center++) {
                if (table.current(patch, center, read)) assertEquals(scan(center, read), table.answer(center));
            }
        }
    }
}
