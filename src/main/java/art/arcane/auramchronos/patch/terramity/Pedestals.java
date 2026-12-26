package art.arcane.auramchronos.patch.terramity;

import art.arcane.auramchronos.mods.Terramity;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

import java.util.List;
import java.util.function.Predicate;

/** The first 63 is how far the search goes sideways, the second how far up and down. */
@Pseudo
@Mixin(targets = {"net.mcreator.terramity.procedures.EnchanterMerlinOnEntityTickUpdateProcedure", "net.mcreator.terramity.procedures.SorceressCirceOnEntityTickUpdateProcedure"}, remap = false)
abstract class Pedestals {
    @ModifyConstant(method = "execute", remap = false, constant = @Constant(intValue = 63, ordinal = 0))
    private static int auramchronos$sideways(int full, @Local(argsOnly = true) LevelAccessor level, @Local(argsOnly = true, ordinal = 0) double x,
                                             @Local(argsOnly = true, ordinal = 1) double y, @Local(argsOnly = true, ordinal = 2) double z) {
        return Terramity.reach(level, x, y, z, full, false);
    }

    @ModifyConstant(method = "execute", remap = false, constant = @Constant(intValue = 63, ordinal = 1))
    private static int auramchronos$upward(int full, @Local(argsOnly = true) LevelAccessor level, @Local(argsOnly = true, ordinal = 0) double x,
                                           @Local(argsOnly = true, ordinal = 1) double y, @Local(argsOnly = true, ordinal = 2) double z) {
        return Terramity.reach(level, x, y, z, full, true);
    }
}

@Pseudo
@Mixin(targets = {"net.mcreator.terramity.procedures.BlueFairyJarOnTickUpdateProcedure", "net.mcreator.terramity.procedures.GreenFairyJarOnTickUpdateProcedure",
        "net.mcreator.terramity.procedures.PinkFairyJarOnTickUpdateProcedure"}, remap = false)
abstract class FairyJars {
    @WrapOperation(method = "execute", remap = false, at = @At(value = "INVOKE", remap = true,
            target = "Lnet/minecraft/world/level/LevelAccessor;getEntitiesOfClass(Ljava/lang/Class;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;"))
    private static List<Entity> auramchronos$players(LevelAccessor level, Class<Entity> type, AABB area, Predicate<Entity> filter, Operation<List<Entity>> original) {
        return Terramity.players(level, area, () -> original.call(level, type, area, filter));
    }
}

@Pseudo
@Mixin(targets = {"net.mcreator.terramity.procedures.MalwareWhileBaubleIsEquippedTickProcedure", "net.mcreator.terramity.procedures.PhantomAmuletEquippedTickProcedure"}, remap = false)
abstract class Trinkets {
    @WrapOperation(method = "execute", remap = false, at = @At(value = "INVOKE", remap = true,
            target = "Lnet/minecraft/world/level/LevelAccessor;getEntitiesOfClass(Ljava/lang/Class;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;"))
    private static List<Entity> auramchronos$living(LevelAccessor level, Class<Entity> type, AABB area, Predicate<Entity> filter, Operation<List<Entity>> original) {
        return Terramity.living(level, area, () -> original.call(level, type, area, filter));
    }
}
