package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.ChronosWorkshop;
import art.arcane.auramchronos.smoke.ChronosLab;
import art.arcane.auramchronos.smoke.RangeReplay;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Iterator;

@Mixin(Level.class)
abstract class ChronosOrderProbe {
    @Unique private static final boolean chronosSmoke$replay = Boolean.getBoolean("lab.orderReplay");

    @ModifyExpressionValue(method = "tickBlockEntities", at = @At(value = "INVOKE", remap = false,
            target = "Ljava/util/Iterator;next()Ljava/lang/Object;"))
    private Object chronosSmoke$next(Object entry, @Local Iterator<?> iterator) {
        if (RangeReplay.PROBE && ChronosLab.range() != null) ChronosLab.range().visit(entry, iterator);
        if (chronosSmoke$replay && entry instanceof ChronosWorkshop.WrapperProbe probe) probe.chronosSmoke$outerVisit();
        return entry;
    }
}
