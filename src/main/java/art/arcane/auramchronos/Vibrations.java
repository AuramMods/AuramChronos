package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Inputs;
import art.arcane.auramchronos.api.Interval;
import art.arcane.auramchronos.api.Machines;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.CalibratedSculkSensorBlockEntity;
import net.minecraft.world.level.block.entity.SculkSensorBlockEntity;
import net.minecraft.world.level.block.entity.SculkShriekerBlockEntity;
import net.minecraft.world.level.gameevent.vibrations.VibrationSystem;

import java.util.Set;

import static art.arcane.auramchronos.api.Operations.*;

public record Vibrations<Live extends BlockEntity & VibrationSystem>(Class<Live> type)
        implements Machines.Fields<Live, Vibrations.State, Vibrations.Action> {
    public interface Selector extends Inputs.Publisher { Long auramchronos$candidateTime(); }
    public interface Flight extends Inputs.Publisher { void auramchronos$advance(); }
    record State(boolean traveling, Long candidate, long now) {}
    enum Action { LISTEN, WAIT, SELECT, ADVANCE }

    private static final Traits TRAITS = new Traits(Clock.ELIGIBLE_CALL,
            Set.of(new Port("listener", Direction.BOTH, Scope.LOCAL), new Port("chunks", Direction.READ, Scope.NEIGHBOR)),
            Set.of("particles", "frequency", "neighbors"), Set.of(Effect.WRITE_COUNTER, Effect.EVENT, Effect.SIGNAL),
            Set.of(Wake.INPUT, Wake.DEADLINE, Wake.RELOAD, Wake.REMOVE), Set.of(Stop.CALLBACK, Stop.COMPLETION));
    private static final Family<State, Action> FAMILY = new Family<>("vibration", State.class, Action.class, TRAITS, Vibrations::decide);

    static void register(Machines machines) {
        machines.register(SCHEMA, Machines.block("minecraft:sculk_sensor"), Machines.Source.ADAPTED, FAMILY,
                new Vibrations<>(SculkSensorBlockEntity.class));
        machines.register(SCHEMA, Machines.block("minecraft:calibrated_sculk_sensor"), Machines.Source.ADAPTED, FAMILY,
                new Vibrations<>(CalibratedSculkSensorBlockEntity.class));
        machines.register(SCHEMA, Machines.block("minecraft:sculk_shrieker"), Machines.Source.ADAPTED, FAMILY,
                new Vibrations<>(SculkShriekerBlockEntity.class));
    }

    static Action decide(State state) {
        if (state.traveling) return Action.ADVANCE;
        if (state.candidate == null) return Action.LISTEN;
        return state.candidate < state.now ? Action.SELECT : Action.WAIT;
    }

    public Traits hooks() { return TRAITS; }
    public State read(Live live) {
        var data = live.getVibrationData();
        return new State(data.getCurrentVibration() != null, candidate(data), live.getLevel().getGameTime());
    }

    private static Long candidate(VibrationSystem.Data data) {
        return ((Selector) data.getSelectionStrategy()).auramchronos$candidateTime();
    }

    public Interval commit(Live live, Action action) {
        var data = live.getVibrationData();
        if (action == Action.LISTEN) return Interval.Rest.UNTIL_INPUT;
        if (action == Action.WAIT) {
            long time = candidate(data);
            return time == Long.MAX_VALUE ? Interval.Rest.UNTIL_INPUT : new Interval.AtTime(time + 1);
        }
        var world = (ServerLevel) live.getLevel();
        var user = live.getVibrationUser();
        if (action == Action.SELECT) VibrationSystem.Ticker.trySelectAndScheduleVibration(world, data, user);
        if (data.getCurrentVibration() == null) return Interval.Rest.NEXT_TURN;
        if (data.shouldReloadVibrationParticle()) VibrationSystem.Ticker.tryReloadVibrationParticle(world, data, user);
        data.decrementTravelTime();
        if (data.getTravelTimeInTicks() == 0) {
            if (!VibrationSystem.Ticker.receiveVibration(world, data, user, data.getCurrentVibration())) {
                return data.shouldReloadVibrationParticle() ? Interval.untilChange(ignored -> {}) : Interval.Rest.UNTIL_INPUT;
            }
            user.onDataChanged();
            return live.getVibrationData() == data && candidate(data) == null && data.getCurrentVibration() == null
                    ? Interval.Rest.UNTIL_INPUT : Interval.Rest.NEXT_TURN;
        }
        user.onDataChanged();
        int remaining = data.getTravelTimeInTicks();
        if (remaining < 2 || live.getVibrationData() != data || data.getCurrentVibration() == null) return Interval.Rest.NEXT_TURN;
        var flight = (Flight) (Object) data;
        return new Interval.Ordered(remaining, () -> {
            if (data.shouldReloadVibrationParticle()) VibrationSystem.Ticker.tryReloadVibrationParticle(world, data, user);
            flight.auramchronos$advance();
            user.onDataChanged();
        });
    }

    public void subscribe(Live live, Interval.Handle handle) {
        var data = live.getVibrationData();
        ((Flight) (Object) data).auramchronos$changes().watch(handle);
        ((Selector) data.getSelectionStrategy()).auramchronos$changes().watch(handle);
        if (data.getCurrentVibration() == null || data.getTravelTimeInTicks() > 0) return;
        var world = (ServerLevel) live.getLevel();
        var center = new ChunkPos(live.getBlockPos());
        for (int chunkX = center.x - 1; chunkX <= center.x; chunkX++) {
            for (int chunkZ = center.z - 1; chunkZ <= center.z; chunkZ++) {
                Inputs.watchChunk(world, ChunkPos.asLong(chunkX, chunkZ), handle);
            }
        }
        if (data.shouldReloadVibrationParticle())
            handle.eachTurn(() -> VibrationSystem.Ticker.tryReloadVibrationParticle(world, data, live.getVibrationUser()));
    }
}
