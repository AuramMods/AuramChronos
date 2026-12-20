package art.arcane.auramchronos;

import art.arcane.auramchronos.api.DistanceOrder;
import art.arcane.auramchronos.api.GroundHazards;
import art.arcane.auramchronos.api.Machines;
import art.arcane.auramchronos.api.Operations;

final class EntityModels {
    final Operations.Bound<SensorBinding.View, DistanceOrder.Input, DistanceOrder.Order> items, living;
    final Operations.Bound<GroundBinding.View, GroundHazards.Patch, GroundHazards.Table> ground;

    EntityModels(Machines definitions) {
        var operations = new Operations();
        items = SensorBinding.register(operations, true);
        living = SensorBinding.register(operations, false);
        ground = GroundBinding.register(operations);
        definitions.product(Operations.SCHEMA, items);
        definitions.product(Operations.SCHEMA, living);
        definitions.product(Operations.SCHEMA, ground);
    }

    Operations.Bound<?, ?, ?> operation(Chronos.Site site) {
        return switch (site) {
            case GROUND -> ground;
            case LIVING -> living;
            case ITEMS, FORAGE -> items;
            default -> null;
        };
    }
}
