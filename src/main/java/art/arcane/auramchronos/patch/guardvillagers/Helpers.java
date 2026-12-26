package art.arcane.auramchronos.patch.guardvillagers;

import art.arcane.auramchronos.mods.GuardVillagers;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

@Pseudo
@Mixin(targets = "tallestegg.guardvillagers.entities.ai.tasks.VillagerHelp", remap = false)
abstract class Helpers implements GuardVillagers.Helper {
    @Shadow(remap = false) @Final protected List<? extends String> allowedProfessions;
    @Shadow(remap = false) protected abstract boolean checkIfDayHavePassedFromLastActivity(LivingEntity villager);

    @Override public boolean auramchronos$mayHelp(Villager villager) {
        return allowedProfessions.contains(villager.getVillagerData().getProfession().name()) && !villager.isSleeping()
                && checkIfDayHavePassedFromLastActivity(villager);
    }
}

@Pseudo
@Mixin(targets = {"tallestegg.guardvillagers.entities.ai.tasks.RepairGolem", "tallestegg.guardvillagers.entities.ai.tasks.HealGuardAndHero",
        "tallestegg.guardvillagers.entities.ai.tasks.RepairGuardEquipment"}, remap = false)
abstract class Help {
    @WrapMethod(method = "checkExtraStartConditions(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/npc/Villager;)Z", remap = false)
    private boolean auramchronos$start(ServerLevel world, Villager villager, Operation<Boolean> original) {
        return GuardVillagers.starts((GuardVillagers.Helper) this, villager, () -> original.call(world, villager));
    }
}

@Pseudo
@Mixin(targets = "tallestegg.guardvillagers.HandlerEvents", remap = false)
abstract class Defenders {
    @WrapOperation(method = {"onEntityTarget", "onEntityHurt"}, remap = false, at = @At(value = "INVOKE", remap = true,
            target = "Lnet/minecraft/world/level/Level;getEntitiesOfClass(Ljava/lang/Class;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"))
    private static List<Mob> auramchronos$defenders(Level level, Class<Mob> type, AABB area, Operation<List<Mob>> original) {
        return GuardVillagers.defenders(level, area, () -> original.call(level, type, area));
    }
}
