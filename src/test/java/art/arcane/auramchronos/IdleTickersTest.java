package art.arcane.auramchronos;

import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity.AnimationStatus;
import org.junit.Test;

import java.util.Set;

import static art.arcane.auramchronos.IdleTickers.State.*;
import static org.junit.Assert.*;

public class IdleTickersTest {
    @Test public void onlySettledEndpointsCanSleep() {
        for (AnimationStatus status : AnimationStatus.values()) {
            float[] values = {-0.0F, 0, .1F, .9F, 1, Float.NaN};
            for (float previous : values) for (float current : values) {
                boolean opened = status == AnimationStatus.OPENED && previous == 1 && current == 1;
                boolean closed = status == AnimationStatus.CLOSED && Float.compare(previous, 0) == 0 && Float.compare(current, 0) == 0;
                assertEquals(opened || closed, IdleTickers.lid(status, previous, current) == QUIET);
            }
        }
    }

    @Test public void coolingNeverSleepsWithOutstandingProgress() {
        assertEquals(UNSUPPORTED, IdleTickers.cooling(new int[3]));
        assertEquals(UNSUPPORTED, IdleTickers.cooling(new int[5]));
        int[] progress = new int[4];
        for (int slot = 0; slot < progress.length; slot++) {
            for (int value : new int[] {-1, 1, 2, 40, Integer.MAX_VALUE}) {
                progress[slot] = value;
                assertEquals(COOLING, IdleTickers.cooling(progress));
            }
            progress[slot] = 0;
            assertEquals(QUIET, IdleTickers.cooling(progress));
        }
    }

    @Test public void activeStandKeepsHooksBeforeBottleReads() {
        MachineReads.Bottles unreadable = () -> { throw new AssertionError("Early read"); };
        for (int remaining : new int[] {-1, 1, 400})
            assertEquals(BREWING, IdleTickers.brewing(remaining, 20, true, unreadable));
        for (int fuel : new int[] {-1, 0, 1, 19, 21})
            assertEquals(FUEL, IdleTickers.brewing(0, fuel, true, unreadable));
        assertEquals(INPUT, IdleTickers.brewing(0, 20, false, unreadable));
    }

    @Test public void everyStandCallUsesLiveFlags() {
        for (int before = -1; before < 8; before++) {
            for (int after = 0; after < 8; after++) {
                var flags = new MachineReads.Flags(after, before);
                assertEquals(before == after ? QUIET : BOTTLES, IdleTickers.brewing(0, 20, true, () -> flags));
            }
        }
    }

    @Test public void globalApplyDoesNotEnableTheGuards() {
        assertTrue(Chronos.Site.CAMPFIRE.explicit());
        assertTrue(Chronos.Site.STANDBY.explicit());
        assertTrue(Chronos.Site.SHULKER.explicit());
        assertTrue(Chronos.Site.DISPATCH.explicit());
        assertTrue(Chronos.Site.SLEEP.explicit());
    }

    @Test public void selectingSleepFamiliesDoesNotMutateThePreviousSession() {
        var all = Chronos.selectSleep(Set.of(), null, Chronos.Mode.APPLY);
        var events = Chronos.selectSleep(all, Chronos.Site.DETECTOR, Chronos.Mode.OFF);
        var fire = Chronos.selectSleep(events, Chronos.Site.SHULKER, Chronos.Mode.OFF);
        assertEquals(Set.of(Chronos.Site.CAMPFIRE), fire);
        assertEquals(Set.of(Chronos.Site.CAMPFIRE, Chronos.Site.SHULKER), events);
        assertEquals(Chronos.SLEEPERS, all);
        assertEquals(events, Chronos.selectSleep(fire, Chronos.Site.SHULKER, Chronos.Mode.APPLY));
        assertEquals(fire, Chronos.selectSleep(fire, Chronos.Site.CAMPFIRE, Chronos.Mode.APPLY));
        assertTrue(Chronos.selectSleep(fire, Chronos.Site.CAMPFIRE, Chronos.Mode.OFF).isEmpty());
        assertTrue(Chronos.selectSleep(all, null, Chronos.Mode.OFF).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> Chronos.selectSleep(all, Chronos.Site.HOPPER, Chronos.Mode.APPLY));
    }
}
