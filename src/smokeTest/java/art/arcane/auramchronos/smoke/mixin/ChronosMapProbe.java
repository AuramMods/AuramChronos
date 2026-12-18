package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.ChronosLab;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MapItem.class)
abstract class ChronosMapProbe {
    @Inject(method = "renderBiomePreviewMap", at = @At("HEAD"))
    private static void chronosSmoke$preview(ServerLevel level, ItemStack stack, CallbackInfo callback) {
        if (!level.getServer().isSameThread()) return;
        var probe = ChronosLab.heldMap();
        if (probe != null) probe.preview();
    }

    @WrapMethod(method = "update")
    private void chronosSmoke$held(Level level, Entity entity, MapItemSavedData map, Operation<Void> original) {
        if (entity instanceof ServerPlayer player && level instanceof ServerLevel world && world.getServer().isSameThread()) {
            var probe = ChronosLab.heldMap();
            if (probe != null) {
                probe.update(player, map, () -> original.call(level, entity, map));
                return;
            }
        }
        original.call(level, entity, map);
    }
}
