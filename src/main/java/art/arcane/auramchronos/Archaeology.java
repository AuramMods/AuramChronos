package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Inputs;
import art.arcane.auramchronos.api.Machines;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BrushableBlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.List;
import java.util.Set;

import static art.arcane.auramchronos.api.Operations.*;

public final class Archaeology {
    private static final Traits TRAITS = new Traits(Clock.GAME_TIME_AT_CALL, Set.of(new Port("loot", Direction.READ, Scope.LOCAL)),
            Set.of("brush", "dust", "fall"), Set.of(Effect.EVENT, Effect.WRITE_COUNTER, Effect.INVENTORY, Effect.RNG),
            Set.of(Wake.INPUT, Wake.DEADLINE), Set.of(Stop.CALLBACK, Stop.COMPLETION));

    private static Key key(Block block) {
        return new Key(Kind.BLOCK, BuiltInRegistries.BLOCK.getKey(block).toString(), "brush");
    }
    static void register(Machines machines) {
        machines.variants(SCHEMA, List.of(key(Blocks.SUSPICIOUS_SAND), key(Blocks.SUSPICIOUS_GRAVEL)), Machines.Source.ADAPTED,
                new Family<>("brush", State.class, Action.class, TRAITS, Archaeology::decide),
                Machines.Event.of(Contact.class, TRAITS, Contact::read, Contact::apply));
    }

    public interface Surface {
        int auramchronos$count();
        long auramchronos$cooldown();
        long auramchronos$deadline();
        void auramchronos$touch(net.minecraft.core.Direction face, long expires);
        void auramchronos$cooldown(long until);
        void auramchronos$count(int value);
        void auramchronos$decay(long expires);
        void auramchronos$finish(Player player);
    }
    record State(boolean stroke, int count, long now, long cooldown, long deadline) {}
    enum Action { TOUCH, BRUSH, DECAY, WAIT, CLEAR }
    static Action decide(State state) {
        if (state.stroke) return state.now < state.cooldown ? Action.TOUCH : Action.BRUSH;
        if (state.count == 0) return Action.CLEAR;
        return state.now < state.deadline ? Action.WAIT : Action.DECAY;
    }
    static int dust(int count) { return count == 0 ? 0 : count < 3 ? 1 : count < 6 ? 2 : 3; }

    private record Contact(BrushableBlockEntity live, Surface surface, long now, Player player, net.minecraft.core.Direction face) {
        State read() {
            return new State(face != null, surface.auramchronos$count(), now, surface.auramchronos$cooldown(), surface.auramchronos$deadline());
        }
        void apply(Action action) {
            var world = live.getLevel();
            var pos = live.getBlockPos();
            if (action == Action.TOUCH || action == Action.BRUSH) {
                surface.auramchronos$touch(face, now + 40);
                if (action == Action.TOUCH) return;
                surface.auramchronos$cooldown(now + 10);
                live.unpackLootTable(player);
                int count = surface.auramchronos$count() + 1;
                surface.auramchronos$count(count);
                if (count >= 10) surface.auramchronos$finish(player);
                else {
                    world.scheduleTick(pos, live.getBlockState().getBlock(), 40);
                    publish(count - 1, count);
                }
                return;
            }
            if (action == Action.DECAY) {
                int before = surface.auramchronos$count();
                int remaining = Math.max(0, before - 2);
                surface.auramchronos$count(remaining);
                publish(before, remaining);
                surface.auramchronos$decay(world.getGameTime() + 4);
            }
            if (surface.auramchronos$count() == 0) surface.auramchronos$decay(0);
            else world.scheduleTick(pos, live.getBlockState().getBlock(), (int) (surface.auramchronos$deadline() - world.getGameTime()));
        }
        void publish(int before, int after) {
            if (dust(before) != dust(after)) live.getLevel().setBlock(live.getBlockPos(),
                    live.getBlockState().setValue(BlockStateProperties.DUSTED, dust(after)), 3);
        }
    }

    public static boolean handle(BrushableBlockEntity live, long now, Player player, net.minecraft.core.Direction face) {
        if (live.getClass() != BrushableBlockEntity.class || !(live.getLevel() instanceof ServerLevel world)) return false;
        var block = live.getBlockState().getBlock();
        return (block == Blocks.SUSPICIOUS_SAND || block == Blocks.SUSPICIOUS_GRAVEL)
                && Inputs.dispatch(world, key(block), new Contact(live, (Surface) live, now, player, face));
    }
}
