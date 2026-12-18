package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.MachineDispatch;
import art.arcane.auramchronos.TickOrder;
import net.minecraft.world.level.block.entity.DaylightDetectorBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(DaylightDetectorBlockEntity.class)
abstract class ChronosDetectorWake implements MachineDispatch.Sleeper {
    @Unique private final TickOrder.Wake auramchronos$clock = MachineDispatch.SLEEP ? TickOrder.Wake.onClock() : null;

    @Override public TickOrder.Wake auramchronos$ticket() { return auramchronos$clock; }
}
