package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.ExplorerPreview;
import art.arcane.auramchronos.MapSurvey;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(MapItem.class)
abstract class ChronosExplorer {
    @WrapMethod(method = "update")
    private void auramchronos$survey(Level level, Entity entity, MapItemSavedData data, Operation<Void> original) {
        try (var survey = (Object) this == Items.FILLED_MAP ? MapSurvey.open(level, entity, data) : null) {
            original.call(level, entity, data);
        }
    }

    @ModifyExpressionValue(method = "renderBiomePreviewMap", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/MapItem;getSavedData(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/Level;)Lnet/minecraft/world/level/saveddata/maps/MapItemSavedData;"))
    private static MapItemSavedData auramchronos$plan(MapItemSavedData data, ServerLevel world, ItemStack stack,
                                                @Share("preview") LocalRef<ExplorerPreview> preview) {
        preview.set(ExplorerPreview.open(world, stack, data));
        return data;
    }

    @WrapOperation(method = "renderBiomePreviewMap", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;getBiome(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/Holder;"))
    private static Holder<Biome> auramchronos$sample(ServerLevel world, BlockPos pos, Operation<Holder<Biome>> original,
                                               @Share("preview") LocalRef<ExplorerPreview> preview) {
        var active = preview.get();
        return active == null ? original.call(world, pos) : active.sample(world, pos, original);
    }
}
