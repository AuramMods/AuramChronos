package art.arcane.auramchronos;

import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import org.junit.Test;

import static org.junit.Assert.*;

public class PoiColumnsTest {
    private final PoiColumns.Index index = new PoiColumns.Index();
    private int reads;
    private long unknown = Long.MIN_VALUE + 10;
    private final PoiColumns.Store store = new PoiColumns.Store() {
        public boolean auramchronos$knownEmpty(long section) {
            reads++;
            return section != unknown;
        }

        public boolean auramchronos$bind(ServerLevel world, PoiColumns.Index index) { throw new AssertionError(); }
    };

    private boolean empty(int chunkX, boolean shadow) {
        return index.empty(store, chunkX, -3, -4, 20, shadow);
    }

    @Test public void onlyCompleteResidentColumnsCanHit() {
        unknown = SectionPos.asLong(-1, 19, -3);
        assertFalse(empty(-1, false));
        assertFalse(empty(-1, false));
        assertEquals(48, reads);
        unknown = 0;
        assertFalse(empty(-1, false));
        assertTrue(empty(-1, false));
        assertEquals(72, reads);
        assertFalse(empty(31, false));
        assertFalse(empty(-1, false));
        assertFalse(empty(0, false));
        index.writing(SectionPos.asLong(-1, -4, -3), true);
        assertFalse(empty(-1, false));
        assertTrue(empty(0, false));
        index.writing(SectionPos.asLong(0, 0, -3), false);
        assertFalse(empty(-1, false));
        assertFalse(empty(0, false));
    }

    @Test public void missingInvalidationQuarantinesShadow() {
        assertFalse(empty(-1, true));
        assertTrue(empty(-1, true));
        unknown = SectionPos.asLong(-1, -4, -3);
        assertFalse(empty(-1, true));
        unknown = 0;
        assertFalse(empty(-1, false));
        assertFalse(empty(-1, false));
    }
}
