package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Inputs;
import art.arcane.auramchronos.api.Interval;
import art.arcane.auramchronos.api.Machines;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.items.ItemStackHandler;
import vectorwing.farmersdelight.common.block.entity.CookingPotBlockEntity;
import vectorwing.farmersdelight.common.block.entity.SkilletBlockEntity;
import vectorwing.farmersdelight.common.block.entity.StoveBlockEntity;
import vectorwing.farmersdelight.common.utility.ItemUtils;

import java.util.Set;

import static art.arcane.auramchronos.api.Machines.Source.ADAPTED;
import static art.arcane.auramchronos.api.Machines.block;
import static art.arcane.auramchronos.api.Operations.*;

public final class Kitchen {
    private Kitchen() {}

    public interface Updates { void auramchronos$send(); }
    public record Plate(boolean obstructed, Cooking.Hearth food) {
        public Plate(boolean obstructed, boolean heating, int occupied, int[] elapsed, int[] limits) {
            this(obstructed, new Cooking.Hearth(heating, occupied, elapsed, limits));
        }

        public Plate(boolean heating, int elapsed, int limit) {
            this(false, heating, heating ? 1 : 0, new int[] {elapsed}, new int[] {limit});
        }
    }

    static Cooking.Run action(Plate plate) {
        return plate.obstructed ? new Cooking.Run(Cooking.Phase.BLOCKED, 0) : Cooking.hearth(plate.food);
    }

    public static int cool(int elapsed, int limit, int turns) {
        return elapsed <= 0 ? elapsed : Math.min(limit, Math.max(0, elapsed - turns * 2));
    }

    public static Interval spill(BlockEntity owner, ItemStackHandler items) {
        if (ItemUtils.isInventoryEmpty(items)) return Interval.Rest.UNTIL_INPUT;
        ItemUtils.dropItems(owner.getLevel(), owner.getBlockPos(), items);
        ((Updates) owner).auramchronos$send();
        return Interval.Rest.NEXT_TURN;
    }

    public static void listen(BlockEntity owner, ItemStackHandler items, Interval.Handle handle, boolean above) {
        for (int slot = 0; slot < items.getSlots(); slot++) Inputs.watch(items.getStackInSlot(slot), handle);
        var pos = owner.getBlockPos();
        if (above) Inputs.watch(owner.getLevel(), pos.above(), handle);
        else {
            Inputs.watch(owner.getLevel(), pos.below(), handle);
            Inputs.watch(owner.getLevel(), pos.below(2), handle);
        }
    }

    static void register(Machines machines) {
        var traits = Cooking.COOK.plus(new Traits(Clock.ELIGIBLE_CALL,
                Set.of(new Port("surface", Direction.READ, Scope.NEIGHBOR)), Set.of("menu", "container"),
                Set.of(Effect.WRITE_COUNTER), Set.of(Wake.INPUT), Set.of(Stop.RNG)));
        var family = new Family<>("kitchen", Plate.class, Cooking.Run.class, traits, Kitchen::action);
        var stove = block("farmersdelight:stove");
        machines.register(SCHEMA, stove, ADAPTED, family, new Cooking.Cooker<>(StoveBlockEntity.class, traits));
        machines.variant(SCHEMA, block("farmersdelight:skillet"), stove, ADAPTED, family, traits,
                new Cooking.Cooker<>(SkilletBlockEntity.class, traits));
        machines.variant(SCHEMA, block("farmersdelight:cooking_pot"), stove, ADAPTED, family, traits,
                new Cooking.Cooker<>(CookingPotBlockEntity.class, traits));
    }
}
