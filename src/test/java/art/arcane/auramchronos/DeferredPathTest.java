package art.arcane.auramchronos;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

public class DeferredPathTest {
    private static final BlockPos TARGET = new BlockPos(9, 64, 0);

    private int tick;

    private static List<Node> line(int from, int to) {
        var nodes = new ArrayList<Node>();
        for (int x = from; x <= to; x++) nodes.add(new Node(x, 64, 0));
        return nodes;
    }

    @Test public void aMobKeepsWalkingItsOldRouteWhileItWaits() {
        var path = new DeferredPath(line(0, 2), TARGET, null, () -> tick);
        assertTrue(path.pending());
        for (; tick < 10; tick++) {
            path.advance();
            assertFalse(path.isDone());
        }
        assertEquals(new BlockPos(2, 64, 0), path.getNextNodePos());
        assertEquals(TARGET, path.getTarget());
    }

    // Twilight Forest's Naga does this. The answer cannot land before the loop ends.
    @Test(timeout = 5000) public void aMobThatSkipsAheadComesToAnEndAndKeepsWaiting() {
        var path = new DeferredPath(line(0, 2), TARGET, null, () -> tick);
        for (; tick < 3; tick++) {
            assertFalse(path.isDone());
            path.advance();
            while (!path.isDone()) path.advance();
            assertEquals(new BlockPos(2, 64, 0), path.getNextNodePos());
        }
        path.land(new Path(line(0, 9), TARGET, true), new Vec3(2.4, 64, .5));
        assertFalse(path.isDone());
    }

    @Test public void aMobCannotJumpPastWhatIsKnown() {
        var path = new DeferredPath(line(0, 2), TARGET, null, () -> tick);
        path.setNextNodeIndex(7);
        assertFalse(path.isDone());
        assertEquals(new BlockPos(2, 64, 0), path.getNextNodePos());
        path.setNextNodeIndex(1);
        assertEquals(new BlockPos(1, 64, 0), path.getNextNodePos());
    }

    @Test public void everyHolderSeesTheAnswerAndTheMobJoinsWhereItStands() {
        var path = new DeferredPath(line(0, 0), TARGET, null, () -> tick);
        Path held = path;
        path.land(new Path(line(0, 9), TARGET, true), new Vec3(2.4, 64, .5));
        assertFalse(held.isDone());
        assertTrue(held.canReach());
        assertEquals(10, held.getNodeCount());
        assertEquals(2, held.getNextNodeIndex());
        assertEquals(0, held.getDistToTarget(), 0);
        for (int step = 0; step < 8; step++) held.advance();
        assertTrue(held.isDone());
    }

    @Test public void aPartialAnswerIsNotMistakenForAReachableOne() {
        var path = new DeferredPath(line(0, 0), TARGET, null, () -> tick);
        path.land(new Path(line(0, 4), TARGET, false), new Vec3(.5, 64, .5));
        assertFalse(path.canReach());
        assertEquals(5, path.getDistToTarget(), 0);
        assertEquals(new BlockPos(4, 64, 0), path.getEndNode().asBlockPos());
    }

    @Test public void noAnswerEndsThePathInsteadOfHoldingTheMob() {
        var path = new DeferredPath(line(0, 3), TARGET, null, () -> tick);
        path.land(null, new Vec3(.5, 64, .5));
        assertTrue(path.isDone());
        assertFalse(path.canReach());
        assertNull(path.getEndNode());
    }

    @Test public void aWaitingPathIsOnlyTheSameAsItself() {
        var nodes = line(0, 3);
        var path = new DeferredPath(new ArrayList<>(nodes), TARGET, null, () -> tick);
        assertFalse(path.sameAs(new Path(nodes, TARGET, true)));
        assertTrue(path.sameAs(path));
    }
}
