package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Interval;
import art.arcane.auramchronos.api.Evolution;
import art.arcane.auramchronos.api.Machines;
import art.arcane.auramchronos.api.Quiet;
import net.minecraft.world.level.block.entity.BlastFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.block.entity.SmokerBlockEntity;

import java.util.Set;

import static art.arcane.auramchronos.api.Machines.Source.ADAPTED;
import static art.arcane.auramchronos.api.Machines.block;
import static art.arcane.auramchronos.api.Operations.*;

public final class Cooking {
    public enum Phase { IDLE, HEATING, BLOCKED, COOLING, CALLBACK }
    public record Run(Phase phase, int deadline) {}
    public record Oven(int burn, int progress, int duration, boolean supplied, boolean canCook, boolean stable) {}
    public record Flame(int burn, int progress, Phase phase) {
        private Flame advance(int from, int through) {
            return switch (phase) {
                case HEATING -> new Flame(burn - through, progress + through, phase);
                case BLOCKED -> new Flame(burn - through, 0, phase);
                case COOLING -> new Flame(burn, Math.max(0, progress - through * 2), phase);
                default -> throw new IllegalArgumentException("No continuous phase: " + phase);
            };
        }

        public Interval until(int deadline, java.util.function.Consumer<Flame> commit) {
            return new Evolution<>(this, Flame::advance, Flame.class, 128, commit).until(deadline);
        }
    }
    public record Hearth(boolean lit, int occupied, int[] progress, int[] duration) {
        public Hearth {
            progress = progress.clone();
            duration = duration.clone();
        }

        private int[] advance(int from, int through) {
            var result = progress.clone();
            for (int slot = 0; slot < result.length; slot++) {
                if (lit) {
                    if ((occupied & 1 << slot) != 0) result[slot] += through;
                } else if (result[slot] > 0) {
                    result[slot] = Math.min(duration[slot], Math.max(0, result[slot] - 2 * through));
                }
            }
            return result;
        }

        public Interval until(int deadline, int[] destination) {
            return new Evolution<>(this, Hearth::advance, int[].class, 160 + progress.length * 12,
                    result -> System.arraycopy(result, 0, destination, 0, result.length)).until(deadline);
        }
    }

    public static Run oven(Oven state) {
        if (state.burn == 1 || state.burn == 0 && state.supplied || state.burn < 0 || state.progress < 0)
            return new Run(Phase.CALLBACK, 1);
        if (state.burn == 0) {
            if (state.progress == 0) return new Run(Phase.IDLE, 0);
            return new Run(Phase.COOLING, Math.max(1, state.progress / 2 + state.progress % 2 - 1));
        }
        if (!state.canCook) return new Run(Phase.BLOCKED, state.stable ? state.burn - 1 : 1);
        if (state.duration - state.progress <= 1) return new Run(Phase.CALLBACK, 1);
        return new Run(Phase.HEATING, state.stable ? Math.min(state.burn, state.duration - state.progress) - 1 : 1);
    }

    public static Run hearth(Hearth state) {
        int next = Integer.MAX_VALUE;
        for (int slot = 0; slot < state.progress.length; slot++) {
            int progress = state.progress[slot];
            if (state.lit) {
                if ((state.occupied & 1 << slot) == 0) continue;
                if (state.duration[slot] - progress <= 1) return new Run(Phase.CALLBACK, 1);
                next = Math.min(next, state.duration[slot] - progress - 1);
            } else if (progress > 0) {
                next = Math.min(next, Math.max(1, progress / 2 + progress % 2 - 1));
            }
        }
        if (next == Integer.MAX_VALUE) return new Run(Phase.IDLE, 0);
        return new Run(state.lit ? Phase.HEATING : Phase.COOLING, next);
    }

    public interface Heat<State> {
        State auramchronos$heat();
        Interval auramchronos$cook(Run action);
        void auramchronos$listen(Interval.Handle handle);
    }

    record Cooker<Live, State>(Class<Live> type, Traits hooks) implements Machines.Fields<Live, State, Run> {
        @SuppressWarnings("unchecked")
        private Heat<State> binding(Live live) { return (Heat<State>) live; }
        public State read(Live live) { return binding(live).auramchronos$heat(); }
        public Interval commit(Live live, Run action) { return binding(live).auramchronos$cook(action); }
        public void subscribe(Live live, Interval.Handle handle) { binding(live).auramchronos$listen(handle); }
    }

    static final Traits COOK = new Traits(Clock.ELIGIBLE_CALL,
            Set.of(new Port("recipes", Direction.BOTH, Scope.GLOBAL), new Port("slots", Direction.BOTH, Scope.LOCAL)),
            Set.of("automation", "save", "comparator"), Set.of(Effect.INVENTORY, Effect.EVENT, Effect.SIGNAL, Effect.RNG),
            Set.of(Wake.INPUT, Wake.OUTPUT, Wake.DEADLINE, Wake.RELOAD, Wake.REMOVE), Set.of(Stop.CALLBACK, Stop.COMPLETION));
    private static final Traits FUEL = COOK.plus(Quiet.COOKING.minimum());
    private static final Family<Oven, Run> OVENS = new Family<>("smelting", Oven.class, Run.class, FUEL, Cooking::oven);
    private static final Family<Hearth, Run> FIRES = new Family<>("campfire", Hearth.class, Run.class, COOK, Cooking::hearth);

    static void register(Machines machines) {
        var furnace = block("minecraft:furnace");
        machines.register(SCHEMA, furnace, ADAPTED, OVENS, new Cooker<>(FurnaceBlockEntity.class, FUEL));
        machines.variant(SCHEMA, block("minecraft:blast_furnace"), furnace, ADAPTED, OVENS, FUEL,
                new Cooker<>(BlastFurnaceBlockEntity.class, FUEL));
        machines.variant(SCHEMA, block("minecraft:smoker"), furnace, ADAPTED, OVENS, FUEL,
                new Cooker<>(SmokerBlockEntity.class, FUEL));
        var campfire = block("minecraft:campfire");
        var fields = new Cooker<CampfireBlockEntity, Hearth>(CampfireBlockEntity.class, COOK);
        machines.register(SCHEMA, campfire, ADAPTED, FIRES, fields);
        machines.variant(SCHEMA, block("minecraft:soul_campfire"), campfire, ADAPTED, FIRES, COOK, fields);
    }
}
