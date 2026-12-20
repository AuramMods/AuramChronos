package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Inputs;
import art.arcane.auramchronos.api.Interval;
import art.arcane.auramchronos.api.Machines;
import net.minecraft.world.item.RecordItem;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;

import java.util.Set;

import static art.arcane.auramchronos.api.Operations.*;

public final class Playback implements Machines.Fields<JukeboxBlockEntity, Playback.State, Playback.Action> {
    public record State(long tick, long end, int sincePulse, boolean playing) {}
    public enum EffectDue { NONE, PULSE, STOP }
    public record Action(EffectDue effect, int next) {}
    public interface Deck {
        State auramchronos$playback();
        void auramchronos$advanceMusic(long turns);
        void auramchronos$musicEvent(EffectDue effect);
    }

    private static final Traits TRAITS = new Traits(Clock.ELIGIBLE_CALL,
            Set.of(new Port("disc", Direction.READ, Scope.LOCAL)), Set.of("save", "redstone", "listener"),
            Set.of(Effect.WRITE_COUNTER, Effect.EVENT, Effect.SIGNAL, Effect.RNG),
            Set.of(Wake.INPUT, Wake.DEADLINE, Wake.REMOVE), Set.of(Stop.COMPLETION, Stop.CALLBACK, Stop.RNG));

    static Action step(State state) {
        if (!state.playing) return new Action(EffectDue.NONE, 0);
        if (state.tick >= state.end) return new Action(EffectDue.STOP, 1);
        int age = state.sincePulse + 1;
        if (age >= 20) return new Action(EffectDue.PULSE, 1);
        long remaining = state.end - state.tick;
        long pulse = Math.min(Integer.MAX_VALUE, 20L - age);
        return new Action(EffectDue.NONE, (int) (remaining > 0 ? Math.min(remaining, pulse) : pulse));
    }

    static void register(Machines machines) {
        machines.register(SCHEMA, Machines.block("minecraft:jukebox"), Machines.Source.ADAPTED,
                new Family<>("playback", State.class, Action.class, TRAITS, Playback::step), new Playback());
    }

    public Class<JukeboxBlockEntity> type() { return JukeboxBlockEntity.class; }
    public Traits hooks() { return TRAITS; }
    public String reject(JukeboxBlockEntity live) {
        return live.isRecordPlaying() && live.getFirstItem().getItem().getClass() != RecordItem.class ? "custom-disc" : null;
    }
    public State read(JukeboxBlockEntity live) { return ((Deck) live).auramchronos$playback(); }
    public Interval commit(JukeboxBlockEntity live, Action action) {
        var deck = (Deck) live;
        if (action.effect != EffectDue.NONE) {
            deck.auramchronos$musicEvent(action.effect);
            return Interval.Rest.NEXT_TURN;
        }
        deck.auramchronos$advanceMusic(1);
        return action.next == 0 ? Interval.untilChange(deck::auramchronos$advanceMusic)
                : Interval.after(action.next, deck::auramchronos$advanceMusic);
    }
    public void subscribe(JukeboxBlockEntity live, Interval.Handle handle) { Inputs.watch(live.getFirstItem(), handle); }
}
