package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Machines;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SculkCatalystBlock;
import net.minecraft.world.level.block.SculkSensorBlock;
import net.minecraft.world.level.block.SculkShriekerBlock;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SculkSensorPhase;

import java.util.List;
import java.util.Set;

import static art.arcane.auramchronos.api.Operations.*;

public final class SculkPulses implements Machines.Event<SculkPulses.Pulse, SculkPulses.State, SculkPulses.Action> {
    public record Pulse(ServerLevel world, BlockPos pos, BlockState state) {}
    record State(SculkSensorPhase phase, boolean bloom, boolean shrieking) {}
    enum Action { NONE, DEACTIVATE, REARM, FADE, RESPOND }

    private static final Traits TRAITS = new Traits(Clock.GAME_TIME_AT_CALL,
            Set.of(new Port("power", Direction.WRITE, Scope.NEIGHBOR)), Set.of("neighbors", "sound", "response"),
            Set.of(Effect.SIGNAL, Effect.EVENT, Effect.RNG), Set.of(Wake.DEADLINE), Set.of(Stop.CALLBACK));

    public static Key key(Block block) { return new Key(Kind.BLOCK, BuiltInRegistries.BLOCK.getKey(block).toString(), "sculk-pulse"); }
    static void register(Machines machines) {
        machines.variants(SCHEMA, List.of(key(Blocks.SCULK_SENSOR), key(Blocks.CALIBRATED_SCULK_SENSOR),
                key(Blocks.SCULK_SHRIEKER), key(Blocks.SCULK_CATALYST)), Machines.Source.ADAPTED,
                new Family<>("sculk-pulse", State.class, Action.class, TRAITS, SculkPulses::decide), new SculkPulses());
    }

    public Class<Pulse> type() { return Pulse.class; }
    public Traits hooks() { return TRAITS; }
    public String reject(Pulse event) {
        var block = event.state.getBlock();
        return block == Blocks.SCULK_SENSOR || block == Blocks.CALIBRATED_SCULK_SENSOR || block == Blocks.SCULK_CATALYST
                || block == Blocks.SCULK_SHRIEKER ? null : "foreign-sculk";
    }
    public State read(Pulse event) {
        var state = event.state;
        return new State(state.getOptionalValue(SculkSensorBlock.PHASE).orElse(SculkSensorPhase.INACTIVE),
                state.getOptionalValue(SculkCatalystBlock.PULSE).orElse(false), state.getOptionalValue(SculkShriekerBlock.SHRIEKING).orElse(false));
    }
    static Action decide(State state) {
        if (state.bloom) return Action.FADE;
        if (state.shrieking) return Action.RESPOND;
        return switch (state.phase) {
            case ACTIVE -> Action.DEACTIVATE;
            case COOLDOWN -> Action.REARM;
            case INACTIVE -> Action.NONE;
        };
    }
    public void apply(Pulse event, Action action) {
        var world = event.world;
        var state = event.state;
        var pos = event.pos;
        switch (action) {
            case DEACTIVATE -> SculkSensorBlock.deactivate(world, pos, state);
            case REARM -> {
                world.setBlock(pos, state.setValue(SculkSensorBlock.PHASE, SculkSensorPhase.INACTIVE), 3);
                if (!state.getValue(SculkSensorBlock.WATERLOGGED)) world.playSound(null, pos, SoundEvents.SCULK_CLICKING_STOP,
                        SoundSource.BLOCKS, 1, world.getRandom().nextFloat() * .2F + .8F);
            }
            case FADE -> world.setBlock(pos, state.setValue(SculkCatalystBlock.PULSE, false), 3);
            case RESPOND -> {
                world.setBlock(pos, state.setValue(SculkShriekerBlock.SHRIEKING, false), 3);
                world.getBlockEntity(pos, BlockEntityType.SCULK_SHRIEKER).ifPresent(live -> live.tryRespond(world));
            }
            case NONE -> { }
        }
    }
}
