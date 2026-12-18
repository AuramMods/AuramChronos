package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Operations;
import art.arcane.auramchronos.api.Quiet;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.item.crafting.SmokingRecipe;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.DaylightDetectorBlockEntity;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.entity.SmokerBlockEntity;

import java.util.function.IntConsumer;

import static art.arcane.auramchronos.api.Operations.*;

final class BlockBindings {
    record Detector(DaylightDetectorBlockEntity block, long time) {}
    record Hopper(HopperBlockEntity block, Quiet.Cooldown state, java.util.function.Consumer<Quiet.Countdown> store) {}
    final Bound<Hopper, Quiet.Cooldown, Quiet.Countdown> hopper;
    record Cook(AbstractFurnaceBlockEntity machine, Recipe<?> recipe, Quiet.Recipe counters,
                int nativeValue, IntConsumer store) {}
    final Bound<Detector, Long, Boolean> detector;
    final Bound<Cook, Quiet.Recipe, Quiet.Delta> furnace, smoker;

    BlockBindings(Operations catalog) {
        hopper = catalog.register(1, new Key(Kind.MACHINE, "minecraft:hopper", "cooldown"),
                Quiet.COOLDOWN, Quiet.COOLDOWN.minimum(), new Countdown(), traits -> traits.effects().equals(java.util.Set.of(Effect.WRITE_COUNTER)));
        detector = catalog.register(1, new Key(Kind.BLOCK, "minecraft:daylight_detector", "cadence"),
                Quiet.DAYLIGHT, Quiet.DAYLIGHT.minimum(), new Cadence(), traits -> traits.effects().isEmpty());
        furnace = cooking(catalog, false);
        smoker = cooking(catalog, true);
    }

    private static final class Countdown implements Binding<Hopper, Quiet.Cooldown, Quiet.Countdown> {
        public Class<Hopper> type() { return Hopper.class; }
        public String reject(Hopper live) {
            return live.block.getClass() != HopperBlockEntity.class || live.block.isRemoved() ? "hopper-type" : null;
        }
        public Quiet.Cooldown capture(Hopper live) { return live.state; }
        public boolean valid(Hopper live, Quiet.Cooldown input, Quiet.Countdown result) {
            return result.steps() == 1 && input.equals(live.state) && (input.locked() || result.remaining() > 0);
        }
        public void apply(Hopper live, Quiet.Countdown result) { live.store.accept(result); }
    }

    private static Bound<Cook, Quiet.Recipe, Quiet.Delta> cooking(Operations catalog, boolean smoker) {
        return catalog.register(1, new Key(Kind.MACHINE, smoker ? "minecraft:smoker" : "minecraft:furnace", "progress"),
                Quiet.COOKING, Quiet.COOKING.minimum(), new Cooking(smoker), traits -> traits.effects().size() == 1
                        && traits.effects().contains(Effect.WRITE_COUNTER));
    }

    private static final class Cadence implements Binding<Detector, Long, Boolean> {
        public Class<Detector> type() { return Detector.class; }
        public String reject(Detector live) {
            return live.block.getClass() != DaylightDetectorBlockEntity.class || live.block.isRemoved() ? "detector-type" : null;
        }
        public Long capture(Detector live) { return live.time; }
        public boolean valid(Detector live, Long time, Boolean sleep) { return sleep && live.time == time; }
        public void apply(Detector live, Boolean sleep) {}
    }

    private record Cooking(boolean smoker) implements Binding<Cook, Quiet.Recipe, Quiet.Delta> {
        public Class<Cook> type() { return Cook.class; }
        public String reject(Cook live) {
            var machine = live.machine;
            if (machine.isRemoved() || machine.getClass() != (smoker ? SmokerBlockEntity.class : FurnaceBlockEntity.class)) return "machine";
            if (live.recipe == null || live.recipe.getClass() != (smoker ? SmokingRecipe.class : SmeltingRecipe.class)
                    || !live.recipe.getId().getNamespace().equals("minecraft")) return "recipe";
            var input = machine.getItem(0);
            var fuel = machine.getItem(1);
            var output = machine.getItem(2);
            if (!input.is(smoker ? Items.BEEF : Items.IRON_ORE) || input.hasTag()
                    || !fuel.isEmpty() && (!fuel.is(Items.COAL) || fuel.hasTag())
                    || !output.isEmpty() && (!output.is(smoker ? Items.COOKED_BEEF : Items.IRON_INGOT) || output.hasTag())) return "stack";
            return null;
        }
        public Quiet.Recipe capture(Cook live) { return live.counters; }
        public boolean valid(Cook live, Quiet.Recipe input, Quiet.Delta result) {
            return result.steps() == 1 && result.progress() == live.nativeValue && input.equals(live.counters);
        }
        public void apply(Cook live, Quiet.Delta result) { live.store.accept(result.progress()); }
    }
}
