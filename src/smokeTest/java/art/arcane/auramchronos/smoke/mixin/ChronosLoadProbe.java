package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.Thermal;
import art.arcane.auramchronos.smoke.LoadLab;
import cofh.thermal.lib.util.recipes.internal.IMachineRecipe;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.ai.sensing.NearestLivingEntitySensor;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathFinder;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;
import java.util.concurrent.locks.LockSupport;

@Mixin(targets = "art.arcane.auramchronos.api.Crew", remap = false)
abstract class ChronosLoadProbe {
    @Inject(method = "perform", at = @At("HEAD"))
    private void chronosSmoke$hold(Runnable task, boolean urgent, CallbackInfo info) {
        long end = System.nanoTime() + LoadLab.hold * 1_000_000L;
        while (!urgent && LoadLab.hold > 0 && System.nanoTime() < end) LockSupport.parkNanos(end - System.nanoTime());
    }
}

@Mixin(value = art.arcane.auramchronos.api.PredictionLane.class, remap = false)
abstract class ChronosLaneProbe {
    @WrapMethod(method = "land")
    private void chronosSmoke$land(int tick, long budget, Operation<Void> original) {
        long start = System.nanoTime();
        original.call(tick, budget);
        LoadLab.spend("lane", System.nanoTime() - start);
    }

    @WrapMethod(method = "dispatch()V")
    private void chronosSmoke$dispatch(Operation<Void> original) {
        long start = System.nanoTime();
        original.call();
        LoadLab.spend("lane", System.nanoTime() - start);
    }
}

@Mixin(targets = "net.minecraft.world.level.chunk.LevelChunk$BoundTickingBlockEntity")
abstract class ChronosMachineCost {
    @Shadow @Final private BlockEntity blockEntity;
    @WrapMethod(method = "tick")
    private void chronosSmoke$tick(Operation<Void> original) {
        long start = System.nanoTime();
        original.call();
        LoadLab.machine(blockEntity, System.nanoTime() - start);
    }
}

@Mixin(Level.class)
abstract class ChronosStageCost {
    @WrapMethod(method = "tickBlockEntities")
    private void chronosSmoke$machines(Operation<Void> original) {
        long start = System.nanoTime();
        original.call();
        if ((Object) this instanceof ServerLevel) LoadLab.spend("stage.machines", System.nanoTime() - start);
    }
}

@Mixin(PathFinder.class)
abstract class ChronosRouteKernel {
    @WrapMethod(method = "findPath(Lnet/minecraft/world/level/PathNavigationRegion;Lnet/minecraft/world/entity/Mob;Ljava/util/Set;FIF)Lnet/minecraft/world/level/pathfinder/Path;")
    private Path chronosSmoke$search(PathNavigationRegion region, Mob mob, Set<BlockPos> targets, float range, int reach, float depth, Operation<Path> original) {
        LoadLab.kernel("route");
        long start = System.nanoTime();
        var path = original.call(region, mob, targets, range, reach, depth);
        LoadLab.waited("search", (System.nanoTime() - start) / 1e6);
        return path;
    }
}

@Mixin(PathNavigation.class)
abstract class ChronosRouteCost {
    @WrapMethod(method = "createPath(Ljava/util/Set;IZIF)Lnet/minecraft/world/level/pathfinder/Path;")
    private Path chronosSmoke$route(Set<BlockPos> targets, int padding, boolean above, int reach, float range, Operation<Path> original) {
        long start = System.nanoTime();
        var path = original.call(targets, padding, above, reach, range);
        LoadLab.spend("route", System.nanoTime() - start);
        return path;
    }
}

/** From a mob asking for a route to the turn it can use the answer, and whether it then walks that route. */
@Mixin(value = art.arcane.auramchronos.DeferredPath.class)
abstract class ChronosDecisionProbe implements LoadLab.Nearness {
    @org.spongepowered.asm.mixin.Unique private boolean chronosSmoke$near;
    @Override public void chronosSmoke$near(boolean near) { chronosSmoke$near = near; }
    @org.spongepowered.asm.mixin.Unique private long chronosSmoke$asked;
    @Inject(method = "<init>", at = @At("RETURN"))
    private void chronosSmoke$ask(CallbackInfo info) { chronosSmoke$asked = System.nanoTime(); }
    @Inject(method = "land", at = @At("RETURN"), remap = false)
    private void chronosSmoke$land(Path answer, net.minecraft.world.phys.Vec3 position, CallbackInfo info) {
        LoadLab.waited(chronosSmoke$near ? "decision" : "decision-far", (System.nanoTime() - chronosSmoke$asked) / 1e6);
        LoadLab.note(answer == null ? "routes without an answer" : answer.canReach() ? "whole routes" : "partial routes");
    }
    @Inject(method = "advance", at = @At("RETURN"))
    private void chronosSmoke$walk(CallbackInfo info) {
        if (!((art.arcane.auramchronos.DeferredPath) (Object) this).pending()) LoadLab.note("steps on worker routes");
    }
}

/** Looking for a target, and confirming the one a mob already has. Other mods hang their own searches on both. */
@Mixin(net.minecraft.world.entity.ai.goal.WrappedGoal.class)
abstract class ChronosTargetCost {
    @Shadow @Final private net.minecraft.world.entity.ai.goal.Goal goal;

    @WrapMethod(method = "canUse")
    private boolean chronosSmoke$look(Operation<Boolean> original) {
        if (!(goal instanceof net.minecraft.world.entity.ai.goal.target.TargetGoal) && !(goal instanceof net.minecraft.world.entity.ai.goal.AvoidEntityGoal)) return original.call();
        long start = System.nanoTime();
        try {
            return original.call();
        } finally {
            LoadLab.spend("target", System.nanoTime() - start);
        }
    }

    @WrapMethod(method = "canContinueToUse")
    private boolean chronosSmoke$confirm(Operation<Boolean> original) {
        if (!(goal instanceof net.minecraft.world.entity.ai.goal.target.TargetGoal)) return original.call();
        long start = System.nanoTime();
        try {
            return original.call();
        } finally {
            LoadLab.spend("retarget", System.nanoTime() - start);
        }
    }
}

/** Mob ticking as a whole, so what is left native can be seen beside what moved. */
@Mixin(net.minecraft.world.level.entity.EntityTickList.class)
abstract class ChronosCrowdCost {
    @WrapMethod(method = "forEach")
    private void chronosSmoke$tick(java.util.function.Consumer<net.minecraft.world.entity.Entity> visitor, Operation<Void> original) {
        long start = System.nanoTime();
        original.call(visitor);
        LoadLab.spend("stage.entities", System.nanoTime() - start);
    }
}

@Mixin(NearestLivingEntitySensor.class)
abstract class ChronosSensorCost {
    @WrapMethod(method = "doTick")
    private void chronosSmoke$sense(ServerLevel world, net.minecraft.world.entity.LivingEntity observer, Operation<Void> original) {
        long start = System.nanoTime();
        original.call(world, observer);
        LoadLab.spend("sensor", System.nanoTime() - start);
    }
}

@Pseudo
@Mixin(targets = {
        "cofh.thermal.lib.util.managers.SingleItemRecipeManager",
        "cofh.thermal.core.util.managers.machine.SmelterRecipeManager",
        "cofh.thermal.core.util.managers.machine.PressRecipeManager",
        "cofh.thermal.core.util.managers.machine.RefineryRecipeManager",
        "cofh.thermal.core.util.managers.machine.CrystallizerRecipeManager",
        "cofh.thermal.core.util.managers.machine.BottlerRecipeManager",
        "cofh.thermal.core.util.managers.machine.BrewerRecipeManager",
        "cofh.thermal.core.util.managers.machine.ChillerRecipeManager"}, remap = false)
abstract class ChronosRecipeKernel {
    @Inject(method = "getRecipe(Lcofh/thermal/lib/util/recipes/IThermalInventory;)Lcofh/thermal/lib/util/recipes/internal/IMachineRecipe;", at = @At("HEAD"))
    private void chronosSmoke$search(CallbackInfoReturnable<IMachineRecipe> info) { LoadLab.kernel("thermal"); }
}

@Pseudo
@Mixin(targets = "cofh.thermal.lib.common.block.entity.MachineBlockEntity", remap = false)
abstract class ChronosCraftProbe {
    @Shadow protected IMachineRecipe curRecipe;
    @Inject(method = "processFinish", at = @At("HEAD"))
    private void chronosSmoke$finishing(CallbackInfo info) { LoadLab.finishing(this); }
    @Inject(method = "processFinish", at = @At("RETURN"))
    private void chronosSmoke$finished(CallbackInfo info) { LoadLab.finished(this, curRecipe); }
}

@Pseudo
@Mixin(targets = "appeng.parts.automation.IOBusPart", remap = false)
abstract class ChronosBusCost {
    @WrapMethod(method = "tickingRequest")
    private appeng.api.networking.ticking.TickRateModulation chronosSmoke$bus(appeng.api.networking.IGridNode node, int elapsed,
            Operation<appeng.api.networking.ticking.TickRateModulation> original) {
        long start = System.nanoTime();
        var rate = original.call(node, elapsed);
        LoadLab.spend("ae2-bus", System.nanoTime() - start);
        return rate;
    }
}

/** AE2's own slot by slot search. A bus with a plan never enters it. */
@Pseudo
@Mixin(targets = {"appeng.me.storage.ExternalStorageFacade$ItemHandlerFacade"}, remap = false)
abstract class ChronosBusKernel {
    @Inject(method = "getStackInSlot", at = @At("HEAD"))
    private void chronosSmoke$scan(int slot, CallbackInfoReturnable<?> info) { if (slot == 0) LoadLab.kernel("ae2-pull"); }
}

@Mixin(value = art.arcane.auramchronos.Buses.class, remap = false)
abstract class ChronosBusChoice {
    @Inject(method = "choose(Lart/arcane/auramchronos/Buses$Question;)Lart/arcane/auramchronos/Buses$Plan;", at = @At("HEAD"))
    private static void chronosSmoke$choose(CallbackInfoReturnable<?> info) { LoadLab.kernel("ae2-choose"); }
}

/** The game's scan over every recipe of a type, wherever it runs from. */
@Mixin(value = art.arcane.auramchronos.Lookups.class, remap = false)
abstract class ChronosLookupKernel {
    @Inject(method = "search", at = @At("HEAD"))
    private static void chronosSmoke$search(CallbackInfoReturnable<?> info) { LoadLab.kernel("recipe"); }
}

/** One transporter's turn, and Mekanism's own searches wherever they still run. */
@Pseudo
@Mixin(targets = "mekanism.common.content.network.transmitter.LogisticalTransporterBase", remap = false)
abstract class ChronosPipeCost {
    @WrapMethod(method = "onUpdateServer")
    private void chronosSmoke$turn(Operation<Void> original) {
        long start = System.nanoTime();
        original.call();
        LoadLab.spend("mek-transport", System.nanoTime() - start);
    }
}

@Pseudo
@Mixin(targets = "mekanism.common.content.transporter.TransporterPathfinder", remap = false)
abstract class ChronosPipeKernel {
    @Inject(method = "getPaths", at = @At("HEAD"))
    private static void chronosSmoke$search(CallbackInfoReturnable<?> info) { LoadLab.kernel("mek-routes"); }
}

@Mixin(value = art.arcane.auramchronos.Freight.class, remap = false)
abstract class ChronosFreightKernel {
    @Inject(method = "search", at = @At("HEAD"))
    private static void chronosSmoke$search(CallbackInfoReturnable<?> info) { LoadLab.kernel("mek-routes"); }
}

/** Natural spawning as the server pays for it: counting what lives, then every chunk's attempts. */
@Mixin(net.minecraft.world.level.NaturalSpawner.class)
abstract class ChronosSpawnCost {
    @WrapMethod(method = "spawnForChunk")
    private static void chronosSmoke$spawn(ServerLevel world, net.minecraft.world.level.chunk.LevelChunk chunk, net.minecraft.world.level.NaturalSpawner.SpawnState state,
                                           boolean friendly, boolean hostile, boolean rare, Operation<Void> original) {
        long start = System.nanoTime();
        original.call(world, chunk, state, friendly, hostile, rare);
        LoadLab.spend("spawn", System.nanoTime() - start);
    }

    @WrapMethod(method = "createState")
    private static net.minecraft.world.level.NaturalSpawner.SpawnState chronosSmoke$census(int chunks, Iterable<net.minecraft.world.entity.Entity> entities,
            net.minecraft.world.level.NaturalSpawner.ChunkGetter getter, net.minecraft.world.level.LocalMobCapCalculator caps,
            Operation<net.minecraft.world.level.NaturalSpawner.SpawnState> original) {
        long start = System.nanoTime();
        var state = original.call(chunks, entities, getter, caps);
        LoadLab.spend("spawn-census", System.nanoTime() - start);
        return state;
    }

    @WrapMethod(method = "spawnCategoryForChunk")
    private static void chronosSmoke$search(net.minecraft.world.entity.MobCategory category, ServerLevel world, net.minecraft.world.level.chunk.LevelChunk chunk,
            net.minecraft.world.level.NaturalSpawner.SpawnPredicate allowed, net.minecraft.world.level.NaturalSpawner.AfterSpawnCallback spawned, Operation<Void> original) {
        LoadLab.kernel("spawn-search");
        original.call(category, world, chunk, allowed, spawned);
    }
}

@Mixin(value = art.arcane.auramchronos.Spawning.class, remap = false)
abstract class ChronosSpawnKernel {
    @Inject(method = "search", at = @At("HEAD"))
    private static void chronosSmoke$search(CallbackInfoReturnable<?> info) { LoadLab.kernel("spawn-choose"); }
}

/** The game's own recipe scan. This sits inside Chronos's hook, so it counts only what still reaches the game. */
@Mixin(value = net.minecraft.world.item.crafting.RecipeManager.class, priority = 500)
abstract class ChronosRecipeScan {
    @Shadow private <Input extends net.minecraft.world.Container, Made extends net.minecraft.world.item.crafting.Recipe<Input>>
            java.util.Map<net.minecraft.resources.ResourceLocation, Made> byType(net.minecraft.world.item.crafting.RecipeType<Made> type) { throw new AssertionError(); }

    @WrapMethod(method = "getRecipeFor(Lnet/minecraft/world/item/crafting/RecipeType;Lnet/minecraft/world/Container;Lnet/minecraft/world/level/Level;)Ljava/util/Optional;")
    private <Input extends net.minecraft.world.Container, Made extends net.minecraft.world.item.crafting.Recipe<Input>> java.util.Optional<Made> chronosSmoke$scan(
            net.minecraft.world.item.crafting.RecipeType<Made> type, Input input, Level level, Operation<java.util.Optional<Made>> original) {
        if (LoadLab.phase().isEmpty() || !art.arcane.auramchronos.Lookups.busy()) return original.call(type, input, level);
        LoadLab.kernel(byType(type).size() < 12 ? "recipe-short" : "recipe");
        return original.call(type, input, level);
    }
}

/** Notes how far from a player the mob was when it asked. */
@Mixin(value = art.arcane.auramchronos.Routes.class, remap = false)
abstract class ChronosRouteAsk {
    @Inject(method = "send", at = @At("HEAD"))
    private void chronosSmoke$from(ServerLevel world, PathNavigation navigation, Mob mob, @org.spongepowered.asm.mixin.injection.Coerce Object asking,
                                   art.arcane.auramchronos.DeferredPath path, int radius, long since, int attempt, CallbackInfo info) {
        if (attempt == 1) ((LoadLab.Nearness) (Object) path).chronosSmoke$near(world.players().stream().anyMatch(player -> player.distanceToSqr(mob) <= 64 * 64));
    }
}

/** Villagers looking for beds, job blocks and bells. */
@Mixin(net.minecraft.world.entity.ai.behavior.AcquirePoi.class)
abstract class ChronosPlaceCost {
    @WrapMethod(method = {"lambda$create$6", "m_257163_"}, remap = false)
    private static boolean chronosSmoke$places(boolean adults, org.apache.commons.lang3.mutable.MutableLong next, it.unimi.dsi.fastutil.longs.Long2ObjectMap<?> retries,
            java.util.function.Predicate<?> types, net.minecraft.world.entity.ai.behavior.declarative.MemoryAccessor<?, ?> memory, java.util.Optional<?> event,
            ServerLevel level, net.minecraft.world.entity.PathfinderMob mob, long time, Operation<Boolean> original) {
        long start = System.nanoTime();
        boolean ran = original.call(adults, next, retries, types, memory, event, level, mob, time);
        LoadLab.spend("places", System.nanoTime() - start);
        return ran;
    }
}

@Mixin(net.minecraft.world.entity.ai.village.poi.PoiManager.class)
abstract class ChronosPlaceKernel {
    @Inject(method = "findAllClosestFirstWithType", at = @At("HEAD"))
    private void chronosSmoke$search(CallbackInfoReturnable<?> info) { LoadLab.kernel("places"); }
}

/** Why the server would not break a block the client had finished with. */
@Mixin(net.minecraft.server.level.ServerPlayerGameMode.class)
abstract class ChronosRefusedDig {
    @Shadow protected ServerLevel level;
    @Shadow @Final protected net.minecraft.server.level.ServerPlayer player;
    @Shadow private int gameTicks;
    @Shadow private int destroyProgressStart;
    @Shadow private boolean hasDelayedDestroy;
    @Shadow private BlockPos destroyPos;

    @Inject(method = "handleBlockBreakAction", at = @At("RETURN"))
    private void chronosSmoke$refused(BlockPos pos, net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action action, net.minecraft.core.Direction side,
                                      int height, int sequence, CallbackInfo info) {
        if (action != net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK || level.getBlockState(pos).isAir()) return;
        LoadLab.note("refused dig, " + (gameTicks - destroyProgressStart) + " turns at " + String.format("%.3f", level.getBlockState(pos).getDestroyProgress(player, level, pos))
                + (player.onGround() ? "" : " off the ground") + (hasDelayedDestroy ? " delayed" : "") + (pos.equals(destroyPos) ? "" : " elsewhere"));
    }
}

/** RoadArchitect's searches that were still going when the server moved on. */
@Pseudo
@Mixin(targets = "art.arcane.auramchronos.Roads", remap = false)
abstract class ChronosRoadNote {
    @Inject(method = "finish", at = @At("HEAD"))
    private static void chronosSmoke$finish(CallbackInfo info) { LoadLab.note("road searches the server did not wait for"); }
}
