package art.arcane.auramchronos;

import org.junit.Test;

import static org.junit.Assert.*;

public class PatchTest {
    @Test public void aWrongAnswerIsReportedByNameAndAPauseDoesNotCount() {
        var patch = Patch.named("test-patch");
        assertSame(patch, Patch.named("test-patch"));
        assertFalse("nothing is patched before a world turns Chronos on", patch.on());
        for (int call = 0; call < 990; call++) patch.compare(1_000, 10_000);
        // Another program took the core ten times.
        for (int call = 0; call < 10; call++) patch.compare(80_000_000, 80_000_000);
        patch.wrong(() -> "made up");
        @SuppressWarnings("unchecked") var row = (java.util.Map<String, Object>) Patch.report().get("test-patch");
        assertEquals(1_000, (double) row.get("patchedNanos"), 130);
        assertEquals(10_000, (double) row.get("originalNanos"), 1_300);
        assertEquals(1L, row.get("differences"));
        assertEquals(1000L, row.get("checked"));
        assertEquals(false, row.get("on"));
    }
}
