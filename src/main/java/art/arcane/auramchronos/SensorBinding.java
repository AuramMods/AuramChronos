package art.arcane.auramchronos;

import art.arcane.auramchronos.api.DistanceOrder;
import art.arcane.auramchronos.api.Operations;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

import static art.arcane.auramchronos.api.DistanceOrder.*;
import static art.arcane.auramchronos.api.Operations.*;

final class SensorBinding implements Binding<SensorBinding.View, Input, Order> {
    record View(Villager observer, List<Entity> candidates, Comparator<Entity> comparator) {}
    private static final Traits REQUIRED = new Traits(Clock.ELIGIBLE_CALL,
            Set.of(new Port("ordered positions and lifetimes", Direction.READ, Scope.NEIGHBOR),
                    new Port("query order", Direction.WRITE, Scope.LOCAL)), Set.of("brain"),
            Set.of(Effect.ORDER_LIST), Set.of(Wake.MOVE, Wake.REMOVE, Wake.DEADLINE), Set.of(Stop.CALLBACK, Stop.UNKNOWN));
    private static final Family<Input, Order> ORDER = new Family<>("stable-distance", Input.class, Order.class, REQUIRED, new DistanceOrder());
    private final boolean items;

    private SensorBinding(boolean items) { this.items = items; }

    static Bound<View, Input, Order> register(Operations catalog, boolean items) {
        var extra = new Traits(Clock.ELIGIBLE_CALL, Set.of(), Set.of(items ? "pickup" : "visibility"),
                Set.of(), Set.of(Wake.INPUT), Set.of());
        return catalog.register(1, new Key(Kind.ENTITY, "minecraft:villager", items ? "items" : "living"),
                ORDER, extra, new SensorBinding(items), traits -> traits.effects().equals(Set.of(Effect.ORDER_LIST)));
    }

    static long id(Entity entity) { return ((Lifetime) entity).auramchronos$chronosLifetime(); }
    static Point point(Entity entity) {
        return new Point(id(entity), entity.getX(), entity.getY(), entity.getZ());
    }
    private static boolean matches(Entity entity, Point point) {
        return id(entity) == point.lifetime() && entity.getX() == point.x() && entity.getY() == point.y() && entity.getZ() == point.z();
    }
    @Override public Class<View> type() { return View.class; }
    @Override public String reject(View view) {
        if (view.candidates.getClass() != ArrayList.class) return "list-type";
        if (view.observer.isRemoved() || view.observer.getClass() != Villager.class) return "observer";
        for (Entity candidate : view.candidates) {
            if (candidate.isRemoved() || candidate.level() != view.observer.level()) return "lifetime";
            if (items) {
                if (candidate.getClass() != ItemEntity.class) return "item-type";
                var stack = ((ItemEntity) candidate).getItem();
                if (!stack.is(Items.CARROT) || stack.hasTag()) return "stack";
            } else if (candidate.getClass() != Villager.class) return "living-type";
        }
        return null;
    }
    @Override public Input capture(View view) {
        var points = new ArrayList<Point>(view.candidates.size());
        for (var candidate : view.candidates) points.add(point(candidate));
        return new Input(point(view.observer), points);
    }
    @Override public boolean valid(View view, Input input, Order order) {
        return matches(view.observer, input.observer()) && sameCandidates(view, input) && ordered(view, order);
    }
    static boolean sameCandidates(View view, Input input) {
        int size = view.candidates.size();
        if (size != input.candidates().size()) return false;
        for (int index = 0; index < size; index++) {
            if (!matches(view.candidates.get(index), input.candidates().get(index))) return false;
        }
        return true;
    }
    static boolean ordered(View view, Order order) {
        int size = view.candidates.size();
        if (size != order.size()) return false;
        for (int rank = 1; rank < size; rank++) {
            int left = order.index(rank - 1), right = order.index(rank);
            int compared = view.comparator.compare(view.candidates.get(left), view.candidates.get(right));
            if (compared > 0 || compared == 0 && left > right) return false;
        }
        return true;
    }
    @Override public void apply(View view, Order order) {
        Entity[] copy = view.candidates.toArray(Entity[]::new);
        for (int rank = 0; rank < copy.length; rank++) view.candidates.set(rank, copy[order.index(rank)]);
    }
}
