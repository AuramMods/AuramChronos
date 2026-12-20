package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Interval;
import art.arcane.auramchronos.api.Machines;
import art.arcane.auramchronos.mixin.minecraft.DaylightAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraft.world.level.block.entity.DaylightDetectorBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity.AnimationStatus;

import java.util.Set;

import static art.arcane.auramchronos.api.Machines.Source.ADAPTED;
import static art.arcane.auramchronos.api.Machines.block;
import static art.arcane.auramchronos.api.Operations.*;

public final class VanillaMachines {
    public record Brew(int time, int fuel, boolean powder, boolean possible, boolean sameIngredient) {}
    public enum Brewing { REFUEL, START, CONTINUE, CANCEL, IDLE }
    public interface Bottles {
        String auramchronos$rejectBrew();
        Brew auramchronos$brew(boolean allowRefill);
        Interval auramchronos$applyBrew(Brewing step);
        void auramchronos$subscribe(Interval.Handle handle);
    }

    public static Brewing brew(Brew input) {
        if (input.fuel <= 0 && input.powder) return Brewing.REFUEL;
        if (input.time > 0) return input.possible && input.sameIngredient ? Brewing.CONTINUE : Brewing.CANCEL;
        return input.possible && input.fuel > 0 ? Brewing.START : Brewing.IDLE;
    }

    private static final Traits BREWING = new Traits(Clock.ELIGIBLE_CALL,
            Set.of(new Port("slots", Direction.BOTH, Scope.LOCAL), new Port("heat", Direction.READ, Scope.NEIGHBOR),
                    new Port("recipes", Direction.READ, Scope.GLOBAL)), Set.of("menu", "save", "automation", "Jade"),
            Set.of(Effect.WRITE_COUNTER, Effect.INVENTORY, Effect.EVENT, Effect.SIGNAL),
            Set.of(Wake.DEADLINE, Wake.INPUT, Wake.OUTPUT, Wake.RELOAD, Wake.REMOVE), Set.of(Stop.CALLBACK, Stop.COMPLETION));
    private static final Family<Brew, Brewing> STAND = new Family<>("brewing", Brew.class, Brewing.class, BREWING, VanillaMachines::brew);

    private static final class Stand implements Machines.Fields<BrewingStandBlockEntity, Brew, Brewing> {
        public Class<BrewingStandBlockEntity> type() { return BrewingStandBlockEntity.class; }
        public Traits hooks() { return BREWING; }
        public String reject(BrewingStandBlockEntity live) { return ((Bottles) live).auramchronos$rejectBrew(); }
        public Brew read(BrewingStandBlockEntity live) { return ((Bottles) live).auramchronos$brew(true); }
        public Interval commit(BrewingStandBlockEntity live, Brewing action) { return ((Bottles) live).auramchronos$applyBrew(action); }
        public void subscribe(BrewingStandBlockEntity live, Interval.Handle handle) { ((Bottles) live).auramchronos$subscribe(handle); }
    }

    public record Lid(AnimationStatus status, float progress) {}
    public record Motion(AnimationStatus status, float progress, boolean push, boolean notifyNeighbors) {}
    public interface Box {
        Lid auramchronos$lid();
        Interval auramchronos$move(Motion motion);
    }

    static Motion move(Lid lid) {
        return switch (lid.status) {
            case CLOSED -> new Motion(AnimationStatus.CLOSED, 0, false, false);
            case OPENED -> new Motion(AnimationStatus.OPENED, 1, false, false);
            case OPENING -> {
                float next = lid.progress + 0.1F;
                yield new Motion(next >= 1 ? AnimationStatus.OPENED : lid.status, Math.min(next, 1), true, next >= 1);
            }
            case CLOSING -> {
                float next = lid.progress - 0.1F;
                yield new Motion(next <= 0 ? AnimationStatus.CLOSED : lid.status, Math.max(next, 0), false, next <= 0);
            }
        };
    }

    private static final Traits LID = new Traits(Clock.ELIGIBLE_CALL,
            Set.of(new Port("lid", Direction.BOTH, Scope.LOCAL), new Port("collisions", Direction.BOTH, Scope.NEIGHBOR)),
            Set.of("collision", "menu", "neighbors"), Set.of(Effect.WRITE_COUNTER, Effect.SIGNAL, Effect.EVENT),
            Set.of(Wake.INPUT, Wake.REMOVE), Set.of(Stop.CALLBACK));
    private static final Family<Lid, Motion> BOX = new Family<>("lid", Lid.class, Motion.class, LID, VanillaMachines::move);

    private static final class Shulker implements Machines.Fields<ShulkerBoxBlockEntity, Lid, Motion> {
        public Class<ShulkerBoxBlockEntity> type() { return ShulkerBoxBlockEntity.class; }
        public Traits hooks() { return LID; }
        public Lid read(ShulkerBoxBlockEntity live) { return ((Box) live).auramchronos$lid(); }
        public Interval commit(ShulkerBoxBlockEntity live, Motion motion) { return ((Box) live).auramchronos$move(motion); }
    }

    private record Signal(boolean update, long next) {}
    private static final Traits CADENCE = new Traits(Clock.GAME_TIME_AT_CALL,
            Set.of(new Port("sky", Direction.READ, Scope.GLOBAL)), Set.of("redstone"), Set.of(Effect.SIGNAL),
            Set.of(Wake.DEADLINE, Wake.REMOVE), Set.of(Stop.CALLBACK));
    private static final Family<Long, Signal> DAYLIGHT = new Family<>("daylight", Long.class, Signal.class, CADENCE,
            time -> new Signal(time % 20 == 0, time + 20 - Math.floorMod(time, 20)));

    private static final class Detector implements Machines.Fields<DaylightDetectorBlockEntity, Long, Signal> {
        public Class<DaylightDetectorBlockEntity> type() { return DaylightDetectorBlockEntity.class; }
        public Traits hooks() { return CADENCE; }
        public Long read(DaylightDetectorBlockEntity live) { return live.getLevel().getGameTime(); }
        public Interval commit(DaylightDetectorBlockEntity live, Signal signal) {
            if (signal.update) DaylightAccess.auramchronos$signal(live.getBlockState(), live.getLevel(), live.getBlockPos());
            return new Interval.AtTime(signal.next);
        }
    }

    static void register(Machines machines) {
        Playback.register(machines);
        Editors.register(machines);
        Bells.register(machines);
        Pistons.register(machines);
        Cooking.register(machines);
        Transfers.register(machines);
        GameEvents.register(machines);
        machines.register(SCHEMA, block("minecraft:brewing_stand"), ADAPTED, STAND, new Stand());
        machines.register(SCHEMA, block("minecraft:daylight_detector"), ADAPTED, DAYLIGHT, new Detector());
        var base = block("minecraft:shulker_box");
        var box = new Shulker();
        machines.register(SCHEMA, base, ADAPTED, BOX, box);
        for (var color : DyeColor.values()) {
            var id = BuiltInRegistries.BLOCK.getKey(ShulkerBoxBlock.getBlockByColor(color));
            machines.variant(SCHEMA, block(id.toString()), base, ADAPTED, BOX, LID, box);
        }
    }
}
