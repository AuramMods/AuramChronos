package art.arcane.auramchronos.mixin.compat;

import art.arcane.auramchronos.MachineEngine;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "org.violetmoon.quark.content.mobs.entity.Foxhound", remap = false)
abstract class ChronosFoxhound {
    @WrapOperation(method = "m_8119_", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
            target = "Lnet/minecraft/world/level/block/entity/AbstractFurnaceBlockEntity;f_58318_:I"))
    private int auramchronos$read(AbstractFurnaceBlockEntity machine, Operation<Integer> original) {
        MachineEngine.observe(machine);
        return original.call(machine);
    }

    @WrapOperation(method = "m_8119_", at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD,
            target = "Lnet/minecraft/world/level/block/entity/AbstractFurnaceBlockEntity;f_58318_:I"))
    private void auramchronos$write(AbstractFurnaceBlockEntity machine, int progress, Operation<Void> original) {
        MachineEngine.change(machine);
        original.call(machine, progress);
    }
}

@Pseudo
@Mixin(targets = "com.sammy.malum.common.spiritrite.eldritch.EldritchInfernalRiteType$2", remap = false)
abstract class ChronosInfernalRite {
    @Inject(method = "lambda$doRiteEffect$2", at = @At("HEAD"))
    private static void auramchronos$heat(AbstractFurnaceBlockEntity machine, CallbackInfo info) {
        MachineEngine.change(machine);
    }
}

@Pseudo
@Mixin(targets = "org.cyclops.commoncapabilities.modcompat.vanilla.capability.temperature.VanillaAbstractFurnaceTemperature", remap = false)
abstract class ChronosTemperature {
    @WrapOperation(method = "getTemperature", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
            target = "Lnet/minecraft/world/level/block/entity/AbstractFurnaceBlockEntity;f_58316_:I"))
    private int auramchronos$temperature(AbstractFurnaceBlockEntity machine, Operation<Integer> original) {
        MachineEngine.observe(machine);
        return original.call(machine);
    }
}

@Pseudo
@Mixin(targets = "vazkii.botania.common.block.block_entity.mana.BellowsBlockEntity", remap = false)
abstract class ChronosBellows {
    @ModifyExpressionValue(method = "commonTick", at = @At(value = "INVOKE",
            target = "Lvazkii/botania/common/block/block_entity/mana/BellowsBlockEntity;getLinkedTile()Lnet/minecraft/world/level/block/entity/BlockEntity;"))
    private static BlockEntity auramchronos$heat(BlockEntity linked) {
        if (linked instanceof AbstractFurnaceBlockEntity) MachineEngine.change(linked);
        return linked;
    }
}

@Pseudo
@Mixin(targets = "vazkii.botania.common.handler.ExoflameFurnaceHandler$FurnaceExoflameHeatable", remap = false)
abstract class ChronosExoflame {
    @Shadow @Final private AbstractFurnaceBlockEntity furnace;

    @Inject(method = "getBurnTime", at = @At("HEAD"))
    private void auramchronos$read(CallbackInfoReturnable<Integer> info) { MachineEngine.observe(furnace); }

    @Inject(method = {"boostBurnTime", "boostCookTime"}, at = @At("HEAD"))
    private void auramchronos$heat(CallbackInfo info) { MachineEngine.change(furnace); }
}

@Pseudo
@Mixin(targets = "me.desht.pneumaticcraft.common.heat.behaviour.HeatBehaviourFurnace", remap = false)
abstract class ChronosPneumaticHeat {
    @ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE",
            target = "Lme/desht/pneumaticcraft/common/heat/behaviour/HeatBehaviourFurnace;getCachedTileEntity()Lnet/minecraft/world/level/block/entity/BlockEntity;"))
    private BlockEntity auramchronos$heat(BlockEntity linked) {
        if (linked instanceof AbstractFurnaceBlockEntity) MachineEngine.change(linked);
        return linked;
    }
}
