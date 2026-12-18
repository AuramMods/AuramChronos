package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.Chronos;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.entity.Hopper;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

@Mixin(HopperBlockEntity.class)
abstract class ChronosHopper {
    @Shadow private int cooldownTime;
    @Shadow private long tickedGameTime;

    @WrapOperation(method = "suckInItems", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/entity/HopperBlockEntity;getItemsAtAndAbove(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/block/entity/Hopper;)Ljava/util/List;"))
    private static List<ItemEntity> auramchronos$pickup(Level world, Hopper source, Operation<List<ItemEntity>> original) {
        var runtime = Chronos.current(world, Chronos.Site.PICKUP);
        if (runtime != null && source instanceof HopperBlockEntity hopper) {
            var items = runtime.reads().pickup(world, hopper);
            if (items != null) return items;
        }
        return original.call(world, source);
    }

    @WrapMethod(method = "pushItemsTick")
    private static void auramchronos$countdown(Level level, BlockPos pos, BlockState state, HopperBlockEntity hopper,
                                        Operation<Void> original) {
        var runtime = Chronos.current(level, Chronos.Site.HOPPER);
        if (runtime == null || hopper.getClass() != HopperBlockEntity.class || !state.is(Blocks.HOPPER)) {
            original.call(level, pos, state, hopper);
            return;
        }
        long start = System.nanoTime();
        var fields = (ChronosHopper) (Object) hopper;
        int before = fields.cooldownTime;
        boolean locked = !state.getValue(HopperBlock.ENABLED);
        boolean advanced = (locked || before > 1) && runtime.countdown(hopper, before, locked, level.getGameTime(), delta -> {
            fields.cooldownTime = delta.remaining();
            fields.tickedGameTime = delta.lastTime();
        });
        if (!advanced) original.call(level, pos, state, hopper);
        runtime.record(level, pos, hopper, Chronos.Site.HOPPER, start, System.nanoTime(), 1,
                runtime.recording() ? Integer.toString(before) : null, runtime.recording() ? Integer.toString(fields.cooldownTime) : null,
                advanced ? locked && before <= 0 ? "sleep" : "eager" : before == 1 ? "wake" : "native");
    }
}
