package art.arcane.auramchronos.patch.block_factorys_bosses;

import art.arcane.auramchronos.mods.BossesRise;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;
import java.util.function.Predicate;

@Pseudo
@Mixin(targets = "net.unusual.blockfactorysbosses.procedures.CinematicInvulnerabilityProcedure", remap = false)
abstract class Cinematic {
    @WrapOperation(method = "execute(Lnet/minecraftforge/eventbus/api/Event;Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;)V",
            remap = false, at = @At(value = "INVOKE", remap = true,
            target = "Lnet/minecraft/world/level/LevelAccessor;getEntitiesOfClass(Ljava/lang/Class;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;"))
    private static List<Entity> auramchronos$bosses(LevelAccessor level, Class<Entity> type, AABB area, Predicate<Entity> filter,
                                                    Operation<List<Entity>> original) {
        return BossesRise.entities(level, type, area, filter, () -> original.call(level, type, area, filter));
    }
}
