package art.arcane.auramchronos.mixin.compat;

import art.arcane.auramchronos.MachineEngine;
import art.arcane.auramchronos.Spawners;
import art.arcane.auramchronos.api.Inputs;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BaseSpawner;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "dev.shadowsoffire.apotheosis.spawn.spawner.ApothSpawnerTile", remap = false)
abstract class ChronosSpawnerControls implements Spawners.Controls {
    @Shadow public boolean ignoresPlayers;
    @Shadow public boolean redstoneControl;
    @Override public boolean auramchronos$ignoresPlayers() { return ignoresPlayers; }
    @Override public boolean auramchronos$needsPower() { return redstoneControl; }
}

@Pseudo
@Mixin(targets = "dev.shadowsoffire.apotheosis.spawn.spawner.ApothSpawnerTile$SpawnerLogicExt", remap = false)
abstract class ChronosSpawnerExtension {
    @Inject(method = "m_151311_", at = @At("HEAD"))
    private void auramchronos$manual(CallbackInfo info) { Inputs.change(((BaseSpawner) (Object) this).getSpawnerBlockEntity()); }
}

@Pseudo
@Mixin(targets = "dev.shadowsoffire.apotheosis.util.SpawnerStats", remap = false)
abstract class ChronosSpawnerStats {
    @Inject(method = "apply", at = @At("HEAD"))
    private void auramchronos$stats(SpawnerBlockEntity tile, CallbackInfo info) { Inputs.change(tile); }
}

@Pseudo
@Mixin(targets = "dev.shadowsoffire.apotheosis.spawn.modifiers.StatModifier", remap = false)
abstract class ChronosSpawnerModifier {
    @Inject(method = "apply", at = @At("HEAD"))
    private void auramchronos$modify(@Coerce Object tile, CallbackInfoReturnable<Boolean> info) { Inputs.change(tile); }
}

@Pseudo
@Mixin(targets = "vazkii.botania.common.block.block_entity.LifeImbuerBlockEntity", remap = false)
abstract class ChronosLifeImbuer implements Spawners.Imbuer {
    @Shadow private int mana;
    @Override public boolean auramchronos$funded() { return mana > 5; }
    @Inject(method = {"receiveMana", "readPacketNBT"}, at = @At("HEAD"))
    private void auramchronos$mana(CallbackInfo info) { Inputs.change(this); }
}

@Pseudo
@Mixin(targets = "me.desht.pneumaticcraft.common.semiblock.SemiblockTracker", remap = false)
abstract class ChronosAgitator {
    @Inject(method = "putSemiblock", at = @At("RETURN"))
    private void auramchronos$put(Level world, BlockPos pos, @Coerce Object attachment, CallbackInfoReturnable<Boolean> info) {
        if (MachineEngine.INSTALLED && !world.isClientSide) MachineEngine.edited(world, pos);
    }
    @Inject(method = "clearSemiblock", at = @At("RETURN"))
    private void auramchronos$clear(Level world, BlockPos pos, Direction side, CallbackInfo info) {
        if (MachineEngine.INSTALLED && !world.isClientSide) MachineEngine.edited(world, pos);
    }
}

@Pseudo
@Mixin(targets = "me.desht.pneumaticcraft.common.hacking.block.HackableMobSpawner", remap = false)
abstract class ChronosSpawnerHack {
    @Inject(method = "onHackComplete", at = @At("HEAD"))
    private void auramchronos$start(Level world, BlockPos pos, Player player, CallbackInfo info) {
        if (MachineEngine.INSTALLED && !world.isClientSide) Inputs.change(world.getBlockEntity(pos));
    }
    @Inject(method = "afterHackTick", at = @At("HEAD"))
    private void auramchronos$finish(BlockGetter world, BlockPos pos, CallbackInfoReturnable<Boolean> info) {
        if (MachineEngine.INSTALLED && world instanceof net.minecraft.server.level.ServerLevel) Inputs.change(world.getBlockEntity(pos));
    }
}

@Pseudo
@Mixin(targets = "com.natamus.collective_common_forge.functions.TileEntityFunctions", remap = false)
abstract class ChronosSpawnerDelay {
    @Inject(method = "setMobSpawnerDelay", at = @At("HEAD"))
    private static void auramchronos$write(BaseSpawner logic, int delay, CallbackInfo info) { Inputs.change(logic.getSpawnerBlockEntity()); }
}
