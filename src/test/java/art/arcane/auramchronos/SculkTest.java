package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Inputs;
import art.arcane.auramchronos.api.Interval;
import net.minecraft.world.level.block.state.properties.SculkSensorPhase;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import static art.arcane.auramchronos.Vibrations.Action.*;
import static org.junit.Assert.*;

public class SculkTest {
    @Test public void currentEventWinsAndSelectionWaitsForTheNextWorldTurn() {
        assertEquals(LISTEN, Vibrations.decide(new Vibrations.State(false, null, 20)));
        assertEquals(WAIT, Vibrations.decide(new Vibrations.State(false, 20L, 20)));
        assertEquals(WAIT, Vibrations.decide(new Vibrations.State(false, 20L, 19)));
        assertEquals(SELECT, Vibrations.decide(new Vibrations.State(false, 20L, 21)));
        assertEquals(ADVANCE, Vibrations.decide(new Vibrations.State(true, 20L, 21)));
    }

    @Test public void scheduledEdgesDoNotRestartQuietPhases() {
        assertEquals(SculkPulses.Action.DEACTIVATE, SculkPulses.decide(new SculkPulses.State(SculkSensorPhase.ACTIVE, false, false)));
        assertEquals(SculkPulses.Action.REARM, SculkPulses.decide(new SculkPulses.State(SculkSensorPhase.COOLDOWN, false, false)));
        assertEquals(SculkPulses.Action.NONE, SculkPulses.decide(new SculkPulses.State(SculkSensorPhase.INACTIVE, false, false)));
    }

    @Test public void collisionLimitAndVisualTierIncludeAllCharge() {
        assertEquals(Catalysts.Action.DORMANT, Catalysts.decide(0));
        assertEquals(Catalysts.Action.SINGLE, Catalysts.decide(1));
        assertEquals(Catalysts.Action.GROUP, Catalysts.decide(32));
        assertTrue(Catalysts.merges(350, 650));
        assertFalse(Catalysts.merges(350, 651));
        assertEquals(64, Catalysts.intensity(8));
        assertEquals(128, Catalysts.intensity(9));
        assertEquals(256, Catalysts.intensity(1000));
    }

    @Test public void onlyTheWatchedChunkWakesAndReleasesTheEntireFootprint() {
        var readiness = new ChunkReadiness();
        var handle = new Handle();
        readiness.watch(1, handle);
        readiness.watch(2, handle);
        readiness.changed(3);
        assertTrue(handle.pending());
        readiness.changed(2);
        assertFalse(handle.pending());
        var counts = new HashMap<String, Long>();
        readiness.counts(counts);
        assertEquals(0L, counts.get("readiness.live").longValue());
        assertEquals(1L, counts.get("readiness.wakes").longValue());
    }

    @Test public void cachedCursorListPublishesBeforeMutation() {
        var changes = new Inputs.Changes();
        var list = new Inputs.ObservedList<>(new ArrayList<>(List.of(1, 2)), changes);
        var view = list.subList(1, 2);
        var handle = new Handle();
        changes.watch(handle);
        handle.onRelease(() -> assertEquals(List.of(1, 2), list));
        view.clear();
        assertEquals(List.of(1), list);
        assertEquals(0, changes.size());
    }

    private static final class Handle implements Interval.Handle {
        final List<Runnable> cleanup = new ArrayList<>();
        boolean pending = true;
        public void observe() {}
        public void invalidate() { pending = false; cleanup.forEach(Runnable::run); }
        public boolean pending() { return pending; }
        public void onRelease(Runnable action) { cleanup.add(action); }
        public void eachTurn(Runnable action) { fail(); }
    }
}
