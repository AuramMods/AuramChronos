package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Operations;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity.AnimationStatus;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Set;
import java.util.function.Function;

import static art.arcane.auramchronos.Chronos.*;
import static art.arcane.auramchronos.api.Operations.*;

public final class IdleTickers {
    public enum State { QUIET, INPUT, COOLING, BREWING, FUEL, BOTTLES, MOVING, SETTLING, UNSUPPORTED }

    public interface Lid {
        State auramchronos$lidState();
    }

    public interface Stand {
        State auramchronos$standState();
    }

    public interface Fire {
        State auramchronos$cooldownState();
    }

    private final Operations catalog;
    private final Object epoch = new Object();
    private final Bound<CampfireBlockEntity, State, Boolean> cook, cooldown;
    private final Bound<BrewingStandBlockEntity, State, Boolean> standby;
    private final Bound<ShulkerBoxBlockEntity, State, Boolean> lid;

    IdleTickers(Operations catalog) {
        this.catalog = catalog;
        cook = register("campfire", "cook", CampfireBlockEntity.class, Blocks.CAMPFIRE, fire -> {
            if (!fire.getBlockState().getValue(CampfireBlock.LIT)) return State.UNSUPPORTED;
            var items = fire.getItems();
            if (items.size() != 4) return State.UNSUPPORTED;
            for (int slot = 0; slot < 4; slot++) if (items.get(slot) != ItemStack.EMPTY) return State.INPUT;
            return State.QUIET;
        }, "cooking slots");
        cooldown = register("campfire", "cooldown", CampfireBlockEntity.class, Blocks.CAMPFIRE,
                fire -> fire.getBlockState().getValue(CampfireBlock.LIT) || fire.getItems().size() != 4
                        ? State.UNSUPPORTED : ((Fire) fire).auramchronos$cooldownState(), "cooking progress");
        standby = register("brewing_stand", "standby", BrewingStandBlockEntity.class, Blocks.BREWING_STAND,
                stand -> ((Stand) stand).auramchronos$standState(), "fuel, brew time, slots and previous bottle flags");
        lid = register("shulker_box", "lid", ShulkerBoxBlockEntity.class, Blocks.SHULKER_BOX,
                box -> ((Lid) box).auramchronos$lidState(), "lid status, previous and current progress");
    }

    private <Machine extends BlockEntity> Bound<Machine, State, Boolean> register(String target, String name,
            Class<Machine> type, Block block, Function<Machine, State> capture, String inputs) {
        var traits = new Traits(Clock.ELIGIBLE_CALL, Set.of(new Port(inputs, Direction.READ, Scope.LOCAL)),
                Set.of("native ticker", "automation", "save"), Set.of(), Set.of(Wake.INPUT, Wake.REMOVE),
                Set.of(Stop.CALLBACK, Stop.CONFLICT, Stop.UNKNOWN));
        return catalog.register(1, new Key(Kind.MACHINE, "minecraft:" + target, name),
                new Family<>(name, State.class, Boolean.class, traits, (Sleep<State>) state -> state == State.QUIET),
                traits, new MachineReads.Read<>(type, block, capture), traits::equals);
    }

    public static State lid(AnimationStatus status, float previous, float current) {
        if (status != AnimationStatus.CLOSED && status != AnimationStatus.OPENED) return State.MOVING;
        int endpoint = Float.floatToRawIntBits(status == AnimationStatus.CLOSED ? 0.0F : 1.0F);
        return Float.floatToRawIntBits(previous) == endpoint && Float.floatToRawIntBits(current) == endpoint
                ? State.QUIET : State.SETTLING;
    }

    public static State cooling(int[] progress) {
        if (progress.length != 4) return State.UNSUPPORTED;
        for (int value : progress) if (value != 0) return State.COOLING;
        return State.QUIET;
    }

    public static State brewing(int remaining, int fuel, boolean emptyIngredient, MachineReads.Bottles bottles) {
        if (remaining != 0) return State.BREWING;
        if (fuel != 20) return State.FUEL;
        if (!emptyIngredient) return State.INPUT;
        return bottles.auramchronos$bottleFlags().same() ? State.QUIET : State.BOTTLES;
    }

    public static BlockEntityTicker<CampfireBlockEntity> cooking(BlockEntityTicker<CampfireBlockEntity> original) {
        return new Guard<>(original, Site.CAMPFIRE, BlockEntityType.CAMPFIRE, idle -> idle.cook);
    }

    public static BlockEntityTicker<CampfireBlockEntity> cooling(BlockEntityTicker<CampfireBlockEntity> original) {
        return new Guard<>(original, Site.CAMPFIRE, BlockEntityType.CAMPFIRE, idle -> idle.cooldown);
    }

    public static BlockEntityTicker<BrewingStandBlockEntity> standby(BlockEntityTicker<BrewingStandBlockEntity> original) {
        return new Guard<>(original, Site.STANDBY, BlockEntityType.BREWING_STAND, idle -> idle.standby);
    }

    public static BlockEntityTicker<ShulkerBoxBlockEntity> lid(BlockEntityTicker<ShulkerBoxBlockEntity> original) {
        return new Guard<>(original, Site.SHULKER, BlockEntityType.SHULKER_BOX, idle -> idle.lid);
    }

    record Guard<Machine extends BlockEntity>(BlockEntityTicker<Machine> original, Site site,
            BlockEntityType<Machine> type, Function<IdleTickers, Bound<Machine, State, Boolean>> select)
            implements BlockEntityTicker<Machine> {
        @Override public void tick(Level world, BlockPos pos, BlockState state, Machine machine) {
            var runtime = Chronos.current(world, site);
            if (runtime == null) {
                original.tick(world, pos, state, machine);
                return;
            }
            long start = runtime.capturing() ? System.nanoTime() : 0;
            var entry = select.apply(runtime.idle);
            State input = State.UNSUPPORTED;
            boolean quiet = false;
            if (runtime.idle.catalog.active(entry) && entry.inspect(machine) == null && machine.getType() == type
                    && machine.getLevel() == world && machine.getBlockPos().equals(pos) && machine.getBlockState() == state) {
                input = entry.binding().capture(machine);
                quiet = entry.binding().valid(machine, input, entry.compute(input));
            }
            boolean skip = quiet && runtime.mode(site) == Mode.APPLY;
            if (MachineDispatch.ENABLED && quiet && entry == runtime.idle.cook
                    && runtime.mode(Site.DISPATCH) != Mode.OFF && machine instanceof CampfireBlockEntity fire
                    && fire.getItems() instanceof MachineDispatch.Slots slots) {
                slots.arm(runtime.idle.epoch, this);
            }
            if (start != 0) {
                String reason = skip ? "body-avoided" : quiet ? "would-avoid" : "native";
                runtime.record(world, pos, machine, site, start, System.nanoTime(), 1,
                        entry == null ? null : entry.key().operation(), input.name(), reason);
            }
            if (!skip) original.tick(world, pos, state, machine);
        }

        String quietOperation(IdleTickers idle, BlockEntity machine) {
            var entry = select.apply(idle);
            if (machine.getType() != type || !idle.catalog.active(entry) || entry.inspect(machine) != null) return null;
            if (entry == idle.cook && machine instanceof CampfireBlockEntity fire) {
                if (!(fire.getItems() instanceof MachineDispatch.Slots slots) || !slots.armed(idle.epoch, this)
                        || !fire.getBlockState().getValue(CampfireBlock.LIT)) return null;
            } else if (entry == idle.standby || entry == idle.lid) {
                Machine live = entry.binding().type().cast(machine);
                State input = entry.binding().capture(live);
                if (!entry.binding().valid(live, input, entry.compute(input))) return null;
            } else return null;
            return entry.key().operation();
        }
    }
}
