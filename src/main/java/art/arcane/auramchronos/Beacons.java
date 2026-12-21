package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Inputs;
import art.arcane.auramchronos.api.Interval;
import art.arcane.auramchronos.api.Machines;
import art.arcane.auramchronos.mixin.compat.QuarkBeamAccess;
import net.minecraft.advancements.CriteriaTriggers;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StainedGlassBlock;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import net.minecraft.world.level.block.entity.BeaconBlockEntity.BeaconBeamSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.fml.ModList;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static art.arcane.auramchronos.api.Operations.*;

public final class Beacons implements Machines.Fields<BeaconBlockEntity, Beacons.State, Beacons.Scan> {
    record State(long time, int bottom, int cursor, int surface) {}
    record Scan(boolean begin, int from, int through, int surface, boolean pulse, long alarm) {}
    public interface Beam {
        int auramchronos$cursor();
        List<BeaconBeamSection> auramchronos$begin(boolean reset);
        void auramchronos$cursor(int height);
        int auramchronos$levels();
        void auramchronos$power();
        void auramchronos$publish();
    }
    public interface Segment { void auramchronos$extend(); }

    private static final Traits TRAITS = new Traits(Clock.GAME_TIME_AT_CALL,
            Set.of(new Port("column", Direction.READ, Scope.NEIGHBOR), new Port("pyramid", Direction.READ, Scope.NEIGHBOR)),
            Set.of("beam", "menu", "power"), Set.of(Effect.EVENT, Effect.WRITE_COUNTER),
            Set.of(Wake.INPUT, Wake.DEADLINE, Wake.RELOAD, Wake.REMOVE), Set.of(Stop.CALLBACK));
    private final boolean quark = ModList.get().isLoaded("quark");

    static void register(Machines machines) {
        machines.register(SCHEMA, Machines.block("minecraft:beacon"), Machines.Source.ADAPTED,
                new Family<>("beacon", State.class, Scan.class, TRAITS, Beacons::scan), new Beacons());
    }

    static Scan scan(State state) {
        boolean begin = state.cursor < state.bottom;
        int from = begin ? state.bottom : state.cursor + 1;
        return new Scan(begin, from, Math.min(state.surface, from + 9), state.surface,
                state.time % 80 == 0, state.time + 80 - Math.floorMod(state.time, 80));
    }

    public Class<BeaconBlockEntity> type() { return BeaconBlockEntity.class; }
    public Traits hooks() { return TRAITS; }
    public State read(BeaconBlockEntity live) {
        var world = live.getLevel();
        var pos = live.getBlockPos();
        return new State(world.getGameTime(), pos.getY(), ((Beam) live).auramchronos$cursor(),
                world.getHeight(Heightmap.Types.WORLD_SURFACE, pos.getX(), pos.getZ()));
    }

    public Interval commit(BeaconBlockEntity live, Scan scan) {
        var beam = (Beam) live;
        var sections = beam.auramchronos$begin(scan.begin);
        boolean redirected = quark && QuarkBeamAccess.auramchronos$redirect(live, 0) != 0;
        if (!redirected) trace(live, beam, sections, scan);
        int previous = beam.auramchronos$levels();
        if (scan.pulse) beam.auramchronos$power();
        if (beam.auramchronos$cursor() < scan.surface) return Interval.Rest.NEXT_TURN;
        beam.auramchronos$publish();
        int current = beam.auramchronos$levels();
        if ((previous > 0) != (current > 0)) announce(live, current);
        if (!scan.begin || scan.through != scan.surface || !stable(live, scan)) return Interval.Rest.NEXT_TURN;
        return new Interval.AtTime(scan.alarm);
    }

    private static boolean stable(BeaconBlockEntity live, Scan scan) {
        var pos = live.getBlockPos();
        for (int height = pos.getY() + 1; height < scan.surface; height++) {
            var block = live.getLevel().getBlockState(pos.atY(height)).getBlock();
            if (block != Blocks.AIR && block != Blocks.GLASS && block != Blocks.IRON_BLOCK && block != Blocks.STONE
                    && block.getClass() != StainedGlassBlock.class) return false;
        }
        return true;
    }

    private static void trace(BeaconBlockEntity live, Beam beam, List<BeaconBeamSection> sections, Scan scan) {
        var origin = live.getBlockPos();
        var world = live.getLevel();
        for (int height = scan.from; height <= scan.through; height++) {
            var pos = origin.atY(height);
            var state = world.getBlockState(pos);
            var dye = state.getBeaconColorMultiplier(world, pos, origin);
            if (dye == null && (sections.isEmpty() || !state.is(Blocks.BEDROCK) && state.getLightBlock(world, pos) >= 15)) {
                sections.clear();
                beam.auramchronos$cursor(scan.surface);
                return;
            }
            append(sections, dye);
            beam.auramchronos$cursor(height);
        }
    }

    static float[] mix(float[] previous, float[] dye) {
        if (dye == null || Arrays.equals(previous, dye)) return null;
        var blended = new float[3];
        for (int index = 0; index < blended.length; index++) blended[index] = (previous[index] + dye[index]) * .5F;
        return blended;
    }

    private static void append(List<BeaconBeamSection> sections, float[] dye) {
        if (dye != null && sections.size() < 2) {
            sections.add(new BeaconBeamSection(dye));
            return;
        }
        var previous = sections.get(sections.size() - 1);
        var blended = mix(previous.getColor(), dye);
        if (blended == null) ((Segment) previous).auramchronos$extend();
        else sections.add(new BeaconBeamSection(blended));
    }

    private static void announce(BeaconBlockEntity live, int levels) {
        var world = live.getLevel();
        var pos = live.getBlockPos();
        BeaconBlockEntity.playSound(world, pos, levels > 0 ? SoundEvents.BEACON_ACTIVATE : SoundEvents.BEACON_DEACTIVATE);
        if (levels > 0) {
            var bounds = new AABB(pos.getX(), pos.getY() - 4, pos.getZ(), pos.getX(), pos.getY(), pos.getZ()).inflate(10, 5, 10);
            for (var player : world.getEntitiesOfClass(ServerPlayer.class, bounds)) CriteriaTriggers.CONSTRUCT_BEACON.trigger(player, levels);
        }
    }

    public void subscribe(BeaconBlockEntity live, Interval.Handle handle) {
        Inputs.watchColumn(live.getLevel(), live.getBlockPos(), handle);
    }
}
