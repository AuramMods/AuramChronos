package art.arcane.auramchronos;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class PistonsTest {
    @Test public void sweepDistanceIsNotClampedBeforeCollision() {
        assertEquals(new Pistons.Stroke(0.5F, 2), Pistons.plan(0));
        assertEquals(new Pistons.Stroke(1, 1), Pistons.plan(0.5F));
        assertEquals(new Pistons.Stroke(1.25F, 1), Pistons.plan(0.75F));
        assertEquals(new Pistons.Stroke(1, 0), Pistons.plan(1));
    }
}
