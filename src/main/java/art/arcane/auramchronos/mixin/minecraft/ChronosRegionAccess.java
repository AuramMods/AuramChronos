package art.arcane.auramchronos.mixin.minecraft;

import net.minecraft.world.level.Level;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(PathNavigationRegion.class)
public interface ChronosRegionAccess {
    @Accessor("level") Level auramchronos$world();
    @Accessor("chunks") ChunkAccess[][] auramchronos$chunks();
    @Accessor("centerX") int auramchronos$centerX();
    @Accessor("centerZ") int auramchronos$centerZ();
}
