package art.arcane.auramchronos;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.fml.ModList;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

public final class FurnaceServices {
    public static final boolean SHARED_RECIPES = ModList.get().isLoaded("fastsuite") || ModList.get().isLoaded("recipeessentials");
    private static final MethodHandle VAPOR = vapor();

    private static MethodHandle vapor() {
        if (!ModList.get().isLoaded("auramatmos")) return null;
        try {
            var owner = Class.forName("art.arcane.auram.vapor.VaporDemonstrators");
            return MethodHandles.publicLookup().findStatic(owner, "furnace", MethodType.methodType(void.class,
                    ServerLevel.class, BlockPos.class, BlockState.class, boolean.class));
        } catch (ReflectiveOperationException unavailable) {
            throw new IllegalStateException("Cannot bind AuramAtmos furnace service", unavailable);
        }
    }

    public static boolean recurring(boolean cooking) { return SHARED_RECIPES || cooking && VAPOR != null; }

    public static void publish(AbstractFurnaceBlockEntity machine, boolean cooking) {
        if (VAPOR == null) return;
        try {
            VAPOR.invokeExact((ServerLevel) machine.getLevel(), machine.getBlockPos(), machine.getBlockState(), cooking);
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Throwable failure) {
            throw new IllegalStateException(failure);
        }
    }
}
