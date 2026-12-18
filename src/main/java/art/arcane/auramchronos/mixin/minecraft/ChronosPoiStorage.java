package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.PoiColumns;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.storage.SectionStorage;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import java.util.Optional;

@Mixin(SectionStorage.class)
abstract class ChronosPoiStorage implements PoiColumns.Store {
    @Shadow @Final protected LevelHeightAccessor levelHeightAccessor;
    @Shadow protected abstract Optional<?> get(long section);
    @Unique private volatile PoiColumns.Index auramchronos$empty;

    @Override public boolean auramchronos$knownEmpty(long section) {
        Optional<?> value = get(section);
        return value != null && value.isEmpty();
    }

    @Override public boolean auramchronos$bind(ServerLevel world, PoiColumns.Index index) {
        if (world != levelHeightAccessor) return false;
        auramchronos$empty = index;
        return true;
    }

    @ModifyArg(method = {"getOrCreate", "readColumn(Lnet/minecraft/world/level/ChunkPos;Lcom/mojang/serialization/DynamicOps;Ljava/lang/Object;)V"},
            at = @At(value = "INVOKE", target = "Lit/unimi/dsi/fastutil/longs/Long2ObjectMap;put(JLjava/lang/Object;)Ljava/lang/Object;", remap = false),
            index = 0, require = 3, allow = 3)
    private long auramchronos$beforeWrite(long section) {
        var index = auramchronos$empty;
        if (index != null) index.writing(section, ((ServerLevel) levelHeightAccessor).getServer().isSameThread());
        return section;
    }
}
