package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.Places;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.storage.SectionStorage;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Supplier;

@Mixin(SectionStorage.class)
abstract class ChronosPoiStorage implements Places.Store {
    @Shadow @Final protected LevelHeightAccessor levelHeightAccessor;
    @Unique private final Long2ObjectOpenHashMap<Places.Column> auramchronos$columns = new Long2ObjectOpenHashMap<>();
    @Unique private volatile int auramchronos$edits;
    @Unique private int auramchronos$seen;

    @Override public Places.Column auramchronos$column(int chunkX, int chunkZ, Supplier<Places.Column> make) {
        // Another thread changed something since. Everything is read again.
        if (auramchronos$seen != auramchronos$edits) {
            auramchronos$columns.clear();
            auramchronos$seen = auramchronos$edits;
        }
        long key = ChunkPos.asLong(chunkX, chunkZ);
        var known = auramchronos$columns.get(key);
        if (known != null) return known;
        // Reading a column may load it, which counts as a change of its own.
        var made = make.get();
        if (auramchronos$columns.size() > 16384) auramchronos$columns.clear();
        auramchronos$columns.put(key, made);
        return made;
    }

    @Unique private void auramchronos$changed(long section) {
        if (levelHeightAccessor instanceof ServerLevel world && world.getServer().isSameThread()) auramchronos$columns.remove(Places.column(section));
        else auramchronos$edits++;
    }

    @ModifyArg(method = {"getOrCreate", "readColumn(Lnet/minecraft/world/level/ChunkPos;Lcom/mojang/serialization/DynamicOps;Ljava/lang/Object;)V"},
            at = @At(value = "INVOKE", target = "Lit/unimi/dsi/fastutil/longs/Long2ObjectMap;put(JLjava/lang/Object;)Ljava/lang/Object;", remap = false),
            index = 0, require = 3, allow = 3)
    private long auramchronos$beforeWrite(long section) {
        auramchronos$changed(section);
        return section;
    }

    @Inject(method = "setDirty", at = @At("HEAD"))
    private void auramchronos$edit(long section, CallbackInfo callback) { auramchronos$changed(section); }
}
