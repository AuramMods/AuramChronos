package art.arcane.auramchronos.mixin.minecraft;

import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(LevelChunk.class)
public interface ChronosChunkAccess {
    @Accessor("loaded") boolean auramchronos$loaded();
}
