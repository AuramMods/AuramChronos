package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.Selectors;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.brigadier.StringReader;
import net.minecraft.commands.arguments.selector.EntitySelector;
import net.minecraft.commands.arguments.selector.EntitySelectorParser;
import net.minecraft.commands.arguments.selector.options.EntitySelectorOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.Score;
import net.minecraft.world.scores.Scoreboard;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.function.Predicate;

@Mixin(EntitySelector.class)
abstract class ChronosSelector implements Selectors.Choosy {
    // Null for a selector that asks for neither, which then takes no detour at all.
    @Unique private Selectors.Needs auramchronos$needs;
    @Override public Selectors.Needs auramchronos$needs() { return auramchronos$needs; }
    @Override public void auramchronos$needs(Selectors.Needs needs) { auramchronos$needs = needs; }

    @WrapOperation(method = "addEntities", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;getEntities(Lnet/minecraft/world/level/entity/EntityTypeTest;Ljava/util/function/Predicate;Ljava/util/List;I)V"))
    private void auramchronos$everywhere(ServerLevel world, EntityTypeTest<Entity, ?> type, Predicate<Entity> test, List<Entity> found, int limit, Operation<Void> original) {
        Selectors.everywhere(world, auramchronos$needs, type, test, found, limit, () -> original.call(world, type, test, found, limit));
    }

    @WrapOperation(method = "addEntities", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;getEntities(Lnet/minecraft/world/level/entity/EntityTypeTest;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;Ljava/util/List;I)V"))
    private void auramchronos$near(ServerLevel world, EntityTypeTest<Entity, ?> type, AABB area, Predicate<Entity> test, List<Entity> found, int limit, Operation<Void> original) {
        Selectors.near(world, auramchronos$needs, area, found, () -> original.call(world, type, area, test, found, limit));
    }
}

/** Notes which tags and scores a selector asks for while the game reads it. */
@Mixin(EntitySelectorParser.class)
abstract class ChronosSelectorText {
    @Shadow @Final private StringReader reader;
    @Unique private Selectors.Needs auramchronos$needs = Selectors.Needs.NOTHING;

    @WrapOperation(method = "parseOptions", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/commands/arguments/selector/options/EntitySelectorOptions$Modifier;handle(Lnet/minecraft/commands/arguments/selector/EntitySelectorParser;)V"))
    private void auramchronos$read(EntitySelectorOptions.Modifier modifier, EntitySelectorParser parser, Operation<Void> original, @Local String option) {
        int from = reader.getCursor();
        original.call(modifier, parser);
        auramchronos$needs = auramchronos$needs.with(option, reader.getString().substring(from, reader.getCursor()));
    }

    @Inject(method = "getSelector", at = @At("RETURN"))
    private void auramchronos$hand(CallbackInfoReturnable<EntitySelector> info) {
        if (!auramchronos$needs.tags().isEmpty() || !auramchronos$needs.scores().isEmpty()) ((Selectors.Choosy) info.getReturnValue()).auramchronos$needs(auramchronos$needs);
    }
}

@Mixin(Scoreboard.class)
abstract class ChronosBoard implements Selectors.Board {
    @Unique private final Selectors.Holders auramchronos$holders = new Selectors.Holders();
    @Override public Selectors.Holders auramchronos$holders() { return auramchronos$holders; }

    /** Every score that goes away goes through here, also when a mob dies. */
    @Inject(method = "resetPlayerScore", at = @At("HEAD"))
    private void auramchronos$drop(String owner, Objective objective, CallbackInfo info) { auramchronos$holders.remove(objective, owner); }
}

/** A score exists from here on, whichever way it was made. */
@Mixin(Score.class)
abstract class ChronosScore {
    @Inject(method = "<init>", at = @At("RETURN"))
    private void auramchronos$hold(Scoreboard board, Objective objective, String owner, CallbackInfo info) {
        ((Selectors.Board) board).auramchronos$holders().add(objective, owner);
    }
}
