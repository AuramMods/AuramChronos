package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.Reach;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.datafixers.DataFixer;
import com.mojang.serialization.Codec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiRecord;
import net.minecraft.world.entity.ai.village.poi.PoiSection;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.storage.SectionStorage;
import org.spongepowered.asm.mixin.Mixin;

import java.nio.file.Path;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;

/** Looks for places only at the heights within reach. */
@Mixin(PoiManager.class)
abstract class ChronosNearbyPlaces extends SectionStorage<PoiSection> {
    private ChronosNearbyPlaces(Path folder, Function<Runnable, Codec<PoiSection>> codec, Function<Runnable, PoiSection> factory, DataFixer fixer,
                                DataFixTypes type, boolean sync, RegistryAccess registries, LevelHeightAccessor heights) {
        super(folder, codec, factory, fixer, type, sync, registries, heights);
    }

    @WrapMethod(method = "getInRange")
    private Stream<PoiRecord> auramchronos$near(Predicate<Holder<PoiType>> kind, BlockPos pos, int distance, PoiManager.Occupancy occupancy, Operation<Stream<PoiRecord>> original) {
        return Reach.places(this::getOrLoad, levelHeightAccessor, kind, pos, distance, occupancy, () -> original.call(kind, pos, distance, occupancy));
    }
}
