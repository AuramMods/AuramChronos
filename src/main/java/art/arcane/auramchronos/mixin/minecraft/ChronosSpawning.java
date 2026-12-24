package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.Spawning;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.util.random.WeightedRandomList;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Slice;

@Mixin(NaturalSpawner.class)
abstract class ChronosSpawning {
    @WrapMethod(method = "spawnForChunk")
    private static void auramchronos$choose(ServerLevel world, LevelChunk chunk, NaturalSpawner.SpawnState census, boolean friendly, boolean hostile,
                                            boolean lasting, Operation<Void> original) {
        if (!Spawning.visit(world, chunk, census, friendly, hostile, lasting)) original.call(world, chunk, census, friendly, hostile, lasting);
    }

    @WrapOperation(method = "spawnCategoryForPosition(Lnet/minecraft/world/entity/MobCategory;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/chunk/ChunkAccess;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/NaturalSpawner$SpawnPredicate;Lnet/minecraft/world/level/NaturalSpawner$AfterSpawnCallback;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/util/RandomSource;nextFloat()F", ordinal = 0))
    private static float auramchronos$group(RandomSource random, Operation<Float> original, @Local(argsOnly = true) ServerLevel world) {
        return Spawning.group(world, () -> original.call(random));
    }

    @WrapOperation(method = "spawnCategoryForPosition(Lnet/minecraft/world/entity/MobCategory;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/chunk/ChunkAccess;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/NaturalSpawner$SpawnPredicate;Lnet/minecraft/world/level/NaturalSpawner$AfterSpawnCallback;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/util/RandomSource;nextInt(I)I"),
            slice = @Slice(to = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;getNearestPlayer(DDDDZ)Lnet/minecraft/world/entity/player/Player;")))
    private static int auramchronos$wander(RandomSource random, int bound, Operation<Integer> original, @Local(argsOnly = true) ServerLevel world) {
        return Spawning.wander(world, bound, () -> original.call(random, bound));
    }

    @ModifyReturnValue(method = "mobsAt", at = @At("RETURN"))
    private static WeightedRandomList<MobSpawnSettings.SpawnerData> auramchronos$offered(WeightedRandomList<MobSpawnSettings.SpawnerData> mobs, ServerLevel world,
            StructureManager structures, ChunkGenerator generator, MobCategory category, BlockPos pos, Holder<Biome> biome) {
        Spawning.offered(world, category, mobs.unwrap());
        return mobs;
    }
}

@Mixin(NaturalSpawner.SpawnState.class)
abstract class ChronosCensus implements Spawning.Census {
    @Shadow abstract boolean canSpawnForCategory(MobCategory category, ChunkPos chunk);
    @Shadow private boolean canSpawn(EntityType<?> type, BlockPos pos, ChunkAccess chunk) { throw new AssertionError(); }
    @Shadow private void afterSpawn(Mob mob, ChunkAccess chunk) { throw new AssertionError(); }

    @Override public boolean auramchronos$room(MobCategory category, LevelChunk chunk) { return canSpawnForCategory(category, chunk.getPos()); }
    @Override public void auramchronos$spawn(MobCategory category, ServerLevel world, LevelChunk chunk, BlockPos pos) {
        NaturalSpawner.spawnCategoryForPosition(category, world, chunk, pos, this::canSpawn, this::afterSpawn);
    }
}
