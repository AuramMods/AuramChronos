package art.arcane.auramchronos;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RosterTest {
    private static class Boss {}
    private static final class Variant extends Boss {}

    @Test public void classGateIncludesSubclassesAndLeavesOtherEntitiesAlone() {
        assertTrue(Roster.nobody(List.of("ordinary"), Boss.class));
        assertFalse(Roster.nobody(List.of(new Variant()), Boss.class));
        assertTrue(Roster.nobody(List.of(new Object()), Boss.class));
    }
}
