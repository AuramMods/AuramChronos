package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.api.Inputs;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BeaconBlock;
import net.minecraft.world.level.block.BellBlock;
import net.minecraft.world.level.block.BeehiveBlock;
import net.minecraft.world.level.block.CeilingHangingSignBlock;
import net.minecraft.world.level.block.ConduitBlock;
import net.minecraft.world.level.block.CalibratedSculkSensorBlock;
import net.minecraft.world.level.block.SculkCatalystBlock;
import net.minecraft.world.level.block.SculkSensorBlock;
import net.minecraft.world.level.block.SculkShriekerBlock;
import net.minecraft.world.level.block.EndGatewayBlock;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.SpawnerBlock;
import net.minecraft.world.level.block.WallHangingSignBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.piston.MovingPistonBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = {SignBlock.class, CeilingHangingSignBlock.class, WallHangingSignBlock.class, BellBlock.class,
        MovingPistonBlock.class, EndGatewayBlock.class, ConduitBlock.class, BeehiveBlock.class, BeaconBlock.class,
        SpawnerBlock.class, SculkSensorBlock.class, CalibratedSculkSensorBlock.class, SculkCatalystBlock.class,
        SculkShriekerBlock.class}, priority = 1100)
abstract class ChronosTransientTickers {
    @WrapMethod(method = "getTicker")
    private <Live extends BlockEntity> BlockEntityTicker<Live> auramchronos$factory(Level world, BlockState state,
            BlockEntityType<Live> type, Operation<BlockEntityTicker<Live>> original) {
        var ticker = original.call(world, state, type);
        if (ticker == null || world.isClientSide || !ticker.getClass().isHidden()) return ticker;
        var factory = ticker.getClass().getNestHost();
        return factory == SignBlock.class || factory == CeilingHangingSignBlock.class
                || factory == WallHangingSignBlock.class || factory == BellBlock.class || factory == MovingPistonBlock.class
                || factory == EndGatewayBlock.class || factory == ConduitBlock.class || factory == BeehiveBlock.class || factory == BeaconBlock.class
                || factory == SpawnerBlock.class || factory == SculkSensorBlock.class || factory == CalibratedSculkSensorBlock.class
                || factory == SculkCatalystBlock.class || factory == SculkShriekerBlock.class ? Inputs.adapt(ticker) : ticker;
    }
}
