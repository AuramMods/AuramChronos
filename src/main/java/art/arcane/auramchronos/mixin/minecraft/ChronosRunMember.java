package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.TickOrder;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin({AbstractFurnaceBlockEntity.class, HopperBlockEntity.class})
abstract class ChronosRunMember implements TickOrder.Member {
    @Unique private TickOrder.Run auramchronos$membership;

    @Override public TickOrder.Run auramchronos$run() { return auramchronos$membership; }

    @Override public void auramchronos$join(TickOrder.Run run) {
        if (auramchronos$membership != null) auramchronos$membership.invalidate();
        auramchronos$membership = run;
    }
}
