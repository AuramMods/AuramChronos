package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.ChronosSaves;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(ChunkSerializer.class)
abstract class ChronosSaveProbe {
    @WrapMethod(method = "write")
    private static CompoundTag chronosSmoke$write(ServerLevel level, ChunkAccess chunk, Operation<CompoundTag> original) {
        return ChronosSaves.ENABLED ? ChronosSaves.write(level, chunk, original) : original.call(level, chunk);
    }
}
