package art.arcane.auramchronos.api;

import net.minecraft.core.GlobalPos;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.Set;
import java.util.function.Function;

import static art.arcane.auramchronos.api.Operations.*;

public final class Networks {
    private Networks() {}
    private static final Traits PROXY = new Traits(Clock.ELIGIBLE_CALL,
            Set.of(new Port("remote", Direction.BOTH, Scope.NETWORK)), Set.of("capability", "alias"), Set.of(),
            Set.of(Wake.RELINK, Wake.REMOVE, Wake.INPUT), Set.of(Stop.UNKNOWN, Stop.CONFLICT));
    private static final Family<Target, Target> ALIAS = new Family<>("alias", Target.class, Target.class, PROXY, target -> target);
    public record Target(GlobalPos location) {}

    public static Key aliasKey(String block) { return new Key(Kind.BLOCK, block, "alias"); }

    public static <Live extends BlockEntity> void alias(Machines machines, int schema, String id, Class<Live> type,
                                                       Function<Live, GlobalPos> address) {
        machines.register(schema, aliasKey(id), Machines.Source.TOPOLOGY, ALIAS, new Alias<>(type, address));
    }

    public record Alias<Live extends BlockEntity>(Class<Live> type, Function<Live, GlobalPos> address)
            implements Machines.Fields<Live, Target, Target> {
        public Traits hooks() { return PROXY; }
        public Target read(Live live) { return new Target(address.apply(live)); }
        public GlobalPos resolve(BlockEntity owner) { return read(type.cast(owner)).location(); }
        public Interval commit(Live live, Target action) { throw new UnsupportedOperationException("An alias has no clock"); }
    }
}
