package art.arcane.auramchronos;

import org.junit.Test;

import static org.junit.Assert.*;

public class BeaconsTest {
    @Test public void pulseUsesWorldClockWhileScanningTenCellsPerEligibleTurn() {
        assertEquals(new Beacons.Scan(true, 100, 109, 123, false, 80), Beacons.scan(new Beacons.State(79, 100, -65, 123)));
        assertEquals(new Beacons.Scan(false, 110, 119, 123, true, 160), Beacons.scan(new Beacons.State(80, 100, 109, 123)));
        assertEquals(new Beacons.Scan(false, 120, 123, 123, false, 160), Beacons.scan(new Beacons.State(82, 100, 119, 123)));
        var lowered = Beacons.scan(new Beacons.State(-2, 100, 119, 101));
        assertTrue(lowered.through() < lowered.from());
        assertEquals(0, lowered.alarm());
    }

    @Test public void transparentAndEqualColorExtendWithoutMutatingSuppliedChannels() {
        var red = new float[]{1, 0, 0};
        assertNull(Beacons.mix(red, null));
        assertNull(Beacons.mix(red, red.clone()));
        assertArrayEquals(new float[]{.5F, 0, .5F}, Beacons.mix(red, new float[]{0, 0, 1}), 0);
        assertArrayEquals(new float[]{1, 0, 0}, red, 0);
    }
}
