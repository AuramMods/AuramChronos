package art.arcane.auramchronos.smoke;

import art.arcane.auramchronos.api.Inputs;
import art.arcane.auramchronos.api.Interval;
import art.arcane.auramchronos.api.Machines;
import art.arcane.auramchronos.api.RegisterMachines;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.DecoratedPotBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Set;

import static art.arcane.auramchronos.api.Operations.*;

@Mod.EventBusSubscriber(modid = "auramchronos_smoke")
public final class NoTicker implements Machines.Fields<NoTicker.Fixture, Integer, Integer> {
    static final class Fixture extends DecoratedPotBlockEntity {
        Fixture(BlockPos pos, BlockState state) { super(pos, state); }
    }
    private static final BlockPos ADDRESS = new BlockPos(330, 225, 9);
    private static final Traits TRAITS = new Traits(Clock.ELIGIBLE_CALL, Set.of(), Set.of("observer"),
            Set.of(Effect.WRITE_COUNTER), Set.of(Wake.INPUT, Wake.DEADLINE), Set.of(Stop.COMPLETION));
    private static Fixture subject;
    private static int remaining, calls;

    @SubscribeEvent public static void register(RegisterMachines event) {
        if (!Boolean.getBoolean("lab.engine") && System.getProperty("lab.verifyEngine") == null) return;
        event.machines().register(SCHEMA, Machines.block("minecraft:decorated_pot"), Machines.Source.AUTHORED,
                new Family<>("fixture", Integer.class, Integer.class, TRAITS, value -> Math.max(0, value - 1)), new NoTicker());
    }

    public Class<Fixture> type() { return Fixture.class; }
    public Traits hooks() { return TRAITS; }
    public Integer read(Fixture live) { return live == subject ? remaining : 0; }
    public Interval commit(Fixture live, Integer action) {
        if (live != subject) return Interval.Rest.UNTIL_INPUT;
        calls++;
        remaining = action;
        return action == 0 ? Interval.Rest.UNTIL_INPUT : Interval.after(action, steps -> remaining -= steps);
    }

    static void verifyInline() {
        if (calls != 1 || remaining != 99) throw new AssertionError("Authored inline restart: " + calls + "/" + remaining);
    }

    static void before(ServerLevel world, int turn, boolean enabled) {
        if (turn == 1) {
            world.setBlockAndUpdate(ADDRESS, Blocks.AIR.defaultBlockState());
            world.setBlockAndUpdate(ADDRESS, Blocks.DECORATED_POT.defaultBlockState());
            subject = new Fixture(ADDRESS, world.getBlockState(ADDRESS));
            world.setBlockEntity(subject);
            remaining = 100;
            calls = 0;
        }
        if (turn == 40) {
            Inputs.observe(subject);
            if (remaining != 61 || calls != (enabled ? 1 : 39)) throw new AssertionError("authored progress: " + remaining + "/" + calls);
        }
        if (turn == 130) {
            if (remaining != 0 || calls != (enabled ? 2 : 129)) throw new AssertionError("authored completion");
            long revision = Inputs.revision(subject);
            Inputs.change(subject);
            remaining = 5;
            Inputs.change(subject);
            if (Inputs.revision(subject) != revision + 2) throw new AssertionError("collapsed two writes");
        }
        if (turn == 200 && (remaining != 0 || calls != (enabled ? 4 : 199))) throw new AssertionError("authored wake");
    }
}
