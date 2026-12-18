package art.arcane.auramchronos;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.*;

public class MachineReadsTest {
    private static boolean[] slots(int mask) {
        return new boolean[] {(mask & 1) != 0, (mask & 2) != 0, (mask & 4) != 0};
    }

    @Test public void everyBottleTransitionUsesCurrentSlots() {
        for (int before = 0; before < 8; before++) {
            var last = slots(before);
            for (int after = 0; after < 8; after++) {
                var next = slots(after);
                var flags = MachineReads.Flags.read(next[0], next[1], next[2], last);
                assertEquals(Arrays.equals(last, next), flags.same());
                assertArrayEquals(slots(before), last);
            }
        }
        assertFalse(MachineReads.Flags.read(false, false, false, null).same());
        assertFalse(MachineReads.Flags.read(true, true, true, new boolean[2]).same());
        assertFalse(MachineReads.Flags.read(false, false, false, new boolean[4]).same());
    }
}
