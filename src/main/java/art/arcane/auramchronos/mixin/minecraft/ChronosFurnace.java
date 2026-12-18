package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.Chronos;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.item.crafting.Recipe;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.injection.At;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.block.entity.SmokerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(AbstractFurnaceBlockEntity.class)
abstract class ChronosFurnace {
    @Shadow int litTime;
    @Shadow int cookingProgress;
    @Shadow int cookingTotalTime;

    @Unique private String auramchronos$state(AbstractFurnaceBlockEntity furnace) {
        return litTime + ":" + cookingProgress + ":" + cookingTotalTime + ":" + furnace.getItem(0).getCount()
                + ":" + furnace.getItem(1).getCount() + ":" + furnace.getItem(2).getCount();
    }

    @WrapMethod(method = "serverTick")
    private static void auramchronos$trace(Level world, BlockPos pos, BlockState state, AbstractFurnaceBlockEntity furnace,
                                    Operation<Void> original) {
        Chronos.Site site = furnace.getClass() == SmokerBlockEntity.class ? Chronos.Site.SMOKER : Chronos.Site.FURNACE;
        var runtime = Chronos.current(world, site);
        if (runtime == null || site == Chronos.Site.FURNACE && furnace.getClass() != FurnaceBlockEntity.class) {
            original.call(world, pos, state, furnace);
            return;
        }
        var fields = (ChronosFurnace) (Object) furnace;
        String before = runtime.recording() ? fields.auramchronos$state(furnace) : null;
        var frame = runtime.enter(furnace, fields.litTime, fields.cookingProgress, site);
        long start = System.nanoTime();
        try { original.call(world, pos, state, furnace); }
        finally { runtime.leave(frame); }
        long end = System.nanoTime();
        runtime.record(world, pos, furnace, site, start, end, 1, before,
                runtime.recording() ? fields.auramchronos$state(furnace) : null, frame.reason());
    }

    @WrapOperation(method = "serverTick", at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD, ordinal = 0,
            target = "Lnet/minecraft/world/level/block/entity/AbstractFurnaceBlockEntity;cookingProgress:I"))
    private static void auramchronos$increment(AbstractFurnaceBlockEntity furnace, int value, Operation<Void> original,
                                        @Local Recipe<?> recipe) {
        var runtime = Chronos.current(furnace.getLevel(), furnace.getClass() == SmokerBlockEntity.class
                ? Chronos.Site.SMOKER : Chronos.Site.FURNACE);
        var fields = (ChronosFurnace) (Object) furnace;
        if (runtime == null || !runtime.advance(furnace, recipe, fields.litTime, fields.cookingProgress,
                fields.cookingTotalTime, value, result -> original.call(furnace, result))) original.call(furnace, value);
    }
}
