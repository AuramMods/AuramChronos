package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.MachineEngine;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(targets = "net.minecraft.world.level.chunk.LevelChunk$BoundTickingBlockEntity")
abstract class ChronosBoundTicker implements MachineEngine.Binding {
    @Shadow @Final private BlockEntity blockEntity;

    @Override public BlockEntity auramchronos$subject() { return blockEntity; }
}
