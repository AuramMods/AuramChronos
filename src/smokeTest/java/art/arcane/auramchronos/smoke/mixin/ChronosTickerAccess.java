package art.arcane.auramchronos.smoke.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;

@Mixin(LevelChunk.class)
public interface ChronosTickerAccess {
    @Accessor("tickersInLevel") Map<BlockPos, TickingBlockEntity> chronosSmoke$tickers();
}
