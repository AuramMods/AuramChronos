package art.arcane.auramchronos;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.function.IntSupplier;

/**
 * A path a worker is still searching for. Until the answer lands it continues the mob's current route, or holds it
 * where it stands. The answer then fills this same object, so everything already holding the path follows it.
 */
public final class DeferredPath extends Path {
    interface Placement { Vec3 place(Path path, Entity entity, int node); }

    private final List<Node> nodes;
    private final Placement placement;
    /** Counts the mob's ticks. */
    private final IntSupplier clock;
    private BlockPos target;
    private boolean pending = true, reached;
    private float distance;
    private int tick, refused;

    DeferredPath(List<Node> nodes, BlockPos target, Placement placement, IntSupplier clock) {
        super(nodes, target, false);
        this.nodes = nodes;
        this.target = target;
        this.placement = placement;
        this.clock = clock;
    }

    public boolean pending() { return pending; }

    void land(Path answer, Vec3 position) {
        pending = false;
        nodes.clear();
        setNextNodeIndex(0);
        if (answer == null) return;
        for (int index = 0; index < answer.getNodeCount(); index++) nodes.add(answer.getNode(index));
        target = answer.getTarget();
        reached = answer.canReach();
        distance = answer.getDistToTarget();
        setNextNodeIndex(nearest(nodes, position));
    }

    // The mob may have moved a step or two while the worker searched. It joins the route where it is now.
    static int nearest(List<Node> nodes, Vec3 position) {
        int best = 0;
        double shortest = Double.POSITIVE_INFINITY;
        for (int index = 0; index < Math.min(8, nodes.size()); index++) {
            var node = nodes.get(index);
            double away = position.distanceToSqr(node.x + .5, node.y, node.z + .5);
            if (away < shortest) {
                shortest = away;
                best = index;
            }
        }
        return best;
    }

    // The last placeholder is somewhere the mob can stand, so it waits there. The answer only lands between ticks, though.
    // A Naga skips every step near it in a loop, and would wait forever. Asked twice in a tick, the path is done until the next.
    private boolean holds(int next) {
        if (!pending || next < getNodeCount()) return false;
        int now = clock.getAsInt();
        refused = tick == now ? refused + 1 : 1;
        tick = now;
        return true;
    }

    @Override public boolean isDone() { return pending ? refused > 1 && tick == clock.getAsInt() : super.isDone(); }
    @Override public void advance() { if (!holds(getNextNodeIndex() + 1)) super.advance(); }
    @Override public void setNextNodeIndex(int next) { super.setNextNodeIndex(holds(next) ? getNodeCount() - 1 : next); }
    // Nothing is known against the target yet. A caller that needs certainty asks pending() first.
    @Override public boolean canReach() { return pending || reached; }
    @Override public BlockPos getTarget() { return target; }
    @Override public float getDistToTarget() { return pending ? 0 : nodes.isEmpty() ? Float.MAX_VALUE : distance; }
    @Override public boolean sameAs(Path other) { return pending ? other == this : super.sameAs(other); }
    @Override public Vec3 getEntityPosAtNode(Entity entity, int node) {
        return placement == null ? super.getEntityPosAtNode(entity, node) : placement.place(this, entity, node);
    }
}
