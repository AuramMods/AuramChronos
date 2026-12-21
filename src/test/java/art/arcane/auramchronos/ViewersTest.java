package art.arcane.auramchronos;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class ViewersTest {
    @Test public void onlyCrossingZeroEmitsAnEvent() {
        assertEquals(Viewers.Edge.STABLE, Viewers.reconcile(new Viewers.Counts(0, 0)));
        assertEquals(Viewers.Edge.STABLE, Viewers.reconcile(new Viewers.Counts(2, 2)));
        assertEquals(Viewers.Edge.UPDATE, Viewers.reconcile(new Viewers.Counts(1, 2)));
        assertEquals(Viewers.Edge.OPEN, Viewers.reconcile(new Viewers.Counts(0, 2)));
        assertEquals(Viewers.Edge.CLOSE, Viewers.reconcile(new Viewers.Counts(2, 0)));
    }
}
