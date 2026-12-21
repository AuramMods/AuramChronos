package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Inputs;
import art.arcane.auramchronos.api.Interval;
import art.arcane.auramchronos.api.Machines;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.MultifaceBlock;
import net.minecraft.world.level.block.SculkSpreader.ChargeCursor;
import net.minecraft.world.level.block.entity.SculkCatalystBlockEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static art.arcane.auramchronos.api.Operations.*;

public final class Catalysts implements Machines.Fields<SculkCatalystBlockEntity, Integer, Catalysts.Action> {
    public interface Population extends MachineEngine.Input {
        List<ChargeCursor> auramchronos$cursors();
        void auramchronos$replace(List<ChargeCursor> survivors);
    }
    public interface Merge { void auramchronos$merge(ChargeCursor other); }
    enum Action { DORMANT, SINGLE, GROUP }
    private static final Traits TRAITS = new Traits(Clock.ELIGIBLE_CALL,
            Set.of(new Port("charge", Direction.BOTH, Scope.NEIGHBOR)), Set.of("spread", "bloom", "particles"),
            Set.of(Effect.MOVE_CURSOR, Effect.RNG, Effect.EVENT), Set.of(Wake.INPUT, Wake.RELOAD, Wake.REMOVE),
            Set.of(Stop.RNG, Stop.CALLBACK));

    static void register(Machines machines) {
        machines.register(SCHEMA, Machines.block("minecraft:sculk_catalyst"), Machines.Source.ADAPTED,
                new Family<>("catalyst", Integer.class, Action.class, TRAITS, Catalysts::decide), new Catalysts());
    }

    static Action decide(int size) { return size == 0 ? Action.DORMANT : size == 1 ? Action.SINGLE : Action.GROUP; }
    static boolean merges(int retained, int arriving) { return retained + arriving <= 1000; }
    static int intensity(int total) { return ((int) (Math.log1p(total) / 2.3F) + 1) << 6; }

    public Traits hooks() { return TRAITS; }
    public Class<SculkCatalystBlockEntity> type() { return SculkCatalystBlockEntity.class; }
    public Integer read(SculkCatalystBlockEntity live) {
        return ((Population) live.getListener().getSculkSpreader()).auramchronos$cursors().size();
    }
    public void subscribe(SculkCatalystBlockEntity live, Interval.Handle handle) {
        ((Population) live.getListener().getSculkSpreader()).auramchronos$watch(handle);
    }

    public Interval commit(SculkCatalystBlockEntity live, Action action) {
        if (action == Action.DORMANT) return Interval.Rest.UNTIL_INPUT;
        var world = live.getLevel();
        var spreader = live.getListener().getSculkSpreader();
        var population = (Population) spreader;
        var cursors = population.auramchronos$cursors();
        var survivors = new ArrayList<ChargeCursor>(cursors.size());
        var groups = action == Action.GROUP ? new Object2ObjectOpenHashMap<BlockPos, Group>() : null;
        for (var cursor : cursors) {
            cursor.update(world, live.getBlockPos(), world.getRandom(), spreader, true);
            if (cursor.getCharge() <= 0) world.levelEvent(3006, cursor.getPos(), 0);
            else if (groups == null) {
                survivors.add(cursor);
                display(world, cursor, cursor.getCharge());
            } else {
                var group = groups.computeIfAbsent(cursor.getPos(), ignored -> new Group());
                if (group.retain(cursor)) survivors.add(cursor);
            }
        }
        if (groups != null) for (var group : groups.values()) display(world, group.leader, group.total);
        population.auramchronos$replace(survivors);
        return survivors.isEmpty() ? Interval.Rest.UNTIL_INPUT : Interval.Rest.NEXT_TURN;
    }

    private static final class Group {
        ChargeCursor leader;
        int total;

        boolean retain(ChargeCursor cursor) {
            total += cursor.getCharge();
            if (leader != null && merges(leader.getCharge(), cursor.getCharge())) {
                ((Merge) leader).auramchronos$merge(cursor);
                return false;
            }
            if (leader == null || cursor.getCharge() < leader.getCharge()) leader = cursor;
            return true;
        }
    }

    private static void display(Level world, ChargeCursor cursor, int total) {
        var faces = cursor.getFacingData();
        if (faces != null) world.levelEvent(3006, cursor.getPos(), intensity(total) + MultifaceBlock.pack(faces));
    }
}
