package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Machines;
import art.arcane.auramchronos.api.Networks;
import art.arcane.auramchronos.api.Operations;
import com.supermartijn642.entangled.EntangledBlockEntity;
import net.minecraft.core.GlobalPos;

final class Entangled {
    private Entangled() {}
    static void register(Machines machines) {
        Networks.alias(machines, Operations.SCHEMA, "entangled:block", EntangledBlockEntity.class,
                link -> link.isBoundAndValid() ? GlobalPos.of(link.getBoundDimensionIdentifier(), link.getBoundBlockPos()) : null);
    }
}
