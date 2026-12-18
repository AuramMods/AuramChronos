package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.SectionProbe;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongSortedSet;
import net.minecraft.world.level.entity.EntitySectionStorage;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(EntitySectionStorage.class)
abstract class ChronosSectionProbe {
    @Shadow @Final private Long2ObjectMap<?> sections;

    @ModifyExpressionValue(method = "forEachAccessibleNonEmptySection", at = @At(value = "FIELD",
            target = "Lnet/minecraft/world/level/entity/EntitySectionStorage;sectionIds:Lit/unimi/dsi/fastutil/longs/LongSortedSet;"))
    private LongSortedSet chronosSmoke$check(LongSortedSet ids, @Local(index = 5) int minY, @Local(index = 6) int minZ,
                                           @Local(index = 8) int maxY, @Local(index = 9) int maxZ,
                                           @Local(index = 11) long first, @Local(index = 13) long last) {
        var active = SectionProbe.ENABLED ? SectionProbe.active() : null;
        if (active != null) active.check(ids, sections, first, last, minY, minZ, maxY, maxZ);
        return ids;
    }
}
