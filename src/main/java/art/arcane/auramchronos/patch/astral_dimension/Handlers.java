package art.arcane.auramchronos.patch.astral_dimension;

import art.arcane.auramchronos.mods.AstralDimension;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LevelAccessor;
import net.minecraftforge.eventbus.api.Event;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets = "net.mcreator.astraldimension.procedures.EntityNearFieryCactusProcedure", remap = false)
abstract class Handlers {
    @WrapMethod(method = "execute(Lnet/minecraftforge/eventbus/api/Event;Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;)V", remap = false)
    private static void auramchronos$cactus(Event event, LevelAccessor level, double x, double y, double z, Entity entity, Operation<Void> original) {
        AstralDimension.cactus(level, x, y, z, () -> original.call(event, level, x, y, z, entity));
    }
}

@Pseudo
@Mixin(targets = "net.mcreator.astraldimension.procedures.SupremeLifestealProcedure", remap = false)
abstract class Helmets {
    @WrapMethod(method = "execute(Lnet/minecraftforge/eventbus/api/Event;Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;)V", remap = false)
    private static void auramchronos$helmet(Event event, LevelAccessor level, double x, double y, double z, Entity entity, Operation<Void> original) {
        AstralDimension.helmet(level, x, y, z, () -> original.call(event, level, x, y, z, entity));
    }
}

@Pseudo
@Mixin(targets = "net.mcreator.astraldimension.procedures.GiantRainOfFireProcedure", remap = false)
abstract class Giants {
    @WrapMethod(method = "execute(Lnet/minecraftforge/eventbus/api/Event;Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;)V", remap = false)
    private static void auramchronos$giant(Event event, LevelAccessor level, double x, double y, double z, Entity entity, Operation<Void> original) {
        AstralDimension.giant(level, x, y, z, () -> original.call(event, level, x, y, z, entity));
    }
}

@Pseudo
@Mixin(targets = "net.mcreator.astraldimension.procedures.OogbugEffectProcedure", remap = false)
abstract class Oogbugs {
    @WrapMethod(method = "execute(Lnet/minecraftforge/eventbus/api/Event;Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;)V", remap = false)
    private static void auramchronos$oogbug(Event event, LevelAccessor level, double x, double y, double z, Entity entity, Operation<Void> original) {
        AstralDimension.oogbug(level, x, y, z, () -> original.call(event, level, x, y, z, entity));
    }
}
