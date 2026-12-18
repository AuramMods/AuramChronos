package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.ChronosSaves;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.IdMap;
import net.minecraft.util.SimpleBitStorage;
import net.minecraft.world.level.chunk.HashMapPalette;
import net.minecraft.world.level.chunk.LinearPalette;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerRO;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(PalettedContainer.class)
abstract class ChronosPackProbe<T> {
    @Shadow private volatile PalettedContainer.Data<T> data;

    @WrapMethod(method = "pack")
    private PalettedContainerRO.PackedData<T> chronosSmoke$pack(IdMap<T> registry, PalettedContainer.Strategy strategy,
            Operation<PalettedContainerRO.PackedData<T>> original) {
        var scope = ChronosSaves.ENABLED && strategy == PalettedContainer.Strategy.SECTION_STATES
                ? ChronosSaves.blockSection() : null;
        if (scope == null) return original.call(registry, strategy);
        var snapshot = data;
        var storage = snapshot.storage();
        var type = snapshot.palette().getClass();
        if (storage.getClass() != SimpleBitStorage.class || storage.getSize() != 4096
                || (type != LinearPalette.class && type != HashMapPalette.class)) return original.call(registry, strategy);
        long lead = System.nanoTime();
        long start = scope.clock();
        var result = original.call(registry, strategy);
        long cpu = scope.clock() - start;
        scope.section(storage.getBits(), storage.getRaw().length * Long.BYTES, lead, cpu);
        return result;
    }
}
