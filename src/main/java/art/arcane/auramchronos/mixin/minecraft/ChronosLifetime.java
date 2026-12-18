package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.Lifetime;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

@Mixin({Entity.class, BlockEntity.class, LevelChunk.class, LevelChunkSection.class})
abstract class ChronosLifetime implements Lifetime {
    @Unique private long auramchronos$birth;

    @Override public long auramchronos$chronosLifetime() {
        if (auramchronos$birth == 0) auramchronos$birth = BIRTHS.incrementAndGet();
        return auramchronos$birth;
    }
}
