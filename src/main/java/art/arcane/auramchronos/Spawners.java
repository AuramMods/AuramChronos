package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Inputs;
import art.arcane.auramchronos.api.Interval;
import art.arcane.auramchronos.api.Machines;
import art.arcane.auramchronos.mixin.compat.AgitatorAccess;
import art.arcane.auramchronos.mixin.compat.QuarkSpawnerAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SpawnerBlock;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraftforge.fml.ModList;

import java.util.Set;

import static art.arcane.auramchronos.api.Operations.*;

public record Spawners<Live extends SpawnerBlockEntity>(Class<Live> type)
        implements Machines.Fields<Live, Spawners.State, Spawners.Action> {
    public interface Controls {
        boolean auramchronos$ignoresPlayers();
        boolean auramchronos$needsPower();
    }
    public interface Clockwork {
        int auramchronos$range();
        int auramchronos$delay();
        void auramchronos$count();
        boolean auramchronos$activate(Level world, BlockPos pos);
    }
    public interface Imbuer { boolean auramchronos$funded(); }
    record State(int delay, boolean demand, boolean powered, boolean imbue) {}
    enum Action { SLEEP, COUNT, IMBUE, ATTEMPT }

    private static final Traits TRAITS = new Traits(Clock.ELIGIBLE_CALL,
            Set.of(new Port("players", Direction.READ, Scope.GLOBAL), new Port("activation", Direction.BOTH, Scope.NEIGHBOR)),
            Set.of("spin", "delay", "entities"), Set.of(Effect.WRITE_COUNTER, Effect.RNG, Effect.EVENT),
            Set.of(Wake.INPUT, Wake.MOVE, Wake.DEADLINE, Wake.RELOAD, Wake.REMOVE), Set.of(Stop.RNG, Stop.CALLBACK));
    private static final class Extensions {
        static final boolean QUARK = ModList.get().isLoaded("quark");
        static final boolean PNEUMATIC = ModList.get().isLoaded("pneumaticcraft");
        static final boolean BOTANIA = ModList.get().isLoaded("botania");
    }

    static void register(Machines machines) {
        var block = BuiltInRegistries.BLOCK.get(new ResourceLocation("minecraft:spawner"));
        Class<? extends SpawnerBlockEntity> implementation = SpawnerBlockEntity.class;
        if (block instanceof SpawnerBlock spawner && block.getClass().getName().equals(
                "dev.shadowsoffire.apotheosis.spawn.spawner.ApothSpawnerBlock")) {
            var tile = spawner.newBlockEntity(BlockPos.ZERO, block.defaultBlockState());
            if (tile instanceof Controls) implementation = tile.getClass().asSubclass(SpawnerBlockEntity.class);
        }
        machines.register(SCHEMA, Machines.block("minecraft:spawner"), Machines.Source.ADAPTED,
                new Family<>("spawner", State.class, Action.class, TRAITS, Spawners::decide), new Spawners<>(implementation));
    }

    static Action decide(State state) {
        if (!state.imbue && !(state.demand && state.powered)) return Action.SLEEP;
        if (state.delay <= 0) return Action.ATTEMPT;
        return state.imbue ? Action.IMBUE : Action.COUNT;
    }

    public Traits hooks() { return TRAITS; }
    public String reject(Live live) {
        if (Extensions.QUARK && QuarkSpawnerAccess.auramchronos$replacing()) return "quark-spawner-replacement";
        String logic = live.getSpawner().getClass().getName();
        return logic.equals(SpawnerBlockEntity.class.getName() + "$1")
                || logic.equals("dev.shadowsoffire.apotheosis.spawn.spawner.ApothSpawnerTile$SpawnerLogicExt")
                ? null : "foreign-spawner-logic";
    }

    private static Inputs.PlayerRange range(SpawnerBlockEntity live) {
        return new Inputs.PlayerRange(live.getBlockPos(), ((Clockwork) live.getSpawner()).auramchronos$range());
    }

    public State read(Live live) {
        var world = (ServerLevel) live.getLevel();
        var pos = live.getBlockPos();
        boolean nearby = live instanceof Controls controls && controls.auramchronos$ignoresPlayers() || range(live).first(world) != null;
        boolean imbue = !nearby && Extensions.BOTANIA && world.getBlockEntity(pos.above()) instanceof Imbuer claw && claw.auramchronos$funded();
        boolean demand = nearby || Extensions.PNEUMATIC && AgitatorAccess.auramchronos$agitated(live.getSpawner());
        boolean powered = !(live instanceof Controls controls && controls.auramchronos$needsPower())
                || !imbue && demand && world.hasNeighborSignal(pos);
        return new State(((Clockwork) live.getSpawner()).auramchronos$delay(), demand, powered, imbue);
    }

    public Interval commit(Live live, Action action) {
        if (action == Action.SLEEP) return Interval.Rest.UNTIL_INPUT;
        var world = (ServerLevel) live.getLevel();
        var pos = live.getBlockPos();
        var clock = (Clockwork) live.getSpawner();
        if (action == Action.ATTEMPT) {
            live.getSpawner().serverTick(world, pos);
            return Interval.Rest.NEXT_TURN;
        }
        if (action == Action.IMBUE) {
            if (clock.auramchronos$activate(world, pos) && (!(live instanceof Controls controls)
                    || !controls.auramchronos$needsPower() || world.hasNeighborSignal(pos))) clock.auramchronos$count();
            return Interval.Rest.NEXT_TURN;
        }
        int deadline = clock.auramchronos$delay();
        clock.auramchronos$count();
        return deadline == 1 ? Interval.Rest.NEXT_TURN : new Interval.Ordered(deadline, clock::auramchronos$count);
    }

    public void subscribe(Live live, Interval.Handle handle) {
        var world = (ServerLevel) live.getLevel();
        var pos = live.getBlockPos();
        if (!(live instanceof Controls controls && controls.auramchronos$ignoresPlayers())) {
            range(live).watch(world, handle);
            if (Extensions.BOTANIA) {
                Inputs.watch(world, pos.above(), handle);
                var above = world.getBlockEntity(pos.above());
                if (above instanceof Imbuer) Inputs.watch(above, handle);
            }
            if (Extensions.PNEUMATIC) Inputs.watch(world, pos, handle);
        }
        if (live instanceof Controls controls && controls.auramchronos$needsPower()) {
            for (var neighbor : BlockPos.withinManhattan(pos, 2, 2, 2)) {
                if (neighbor.distManhattan(pos) <= 2) Inputs.watch(world, neighbor, handle);
            }
        }
    }
}
