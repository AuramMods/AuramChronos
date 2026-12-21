package art.arcane.auramchronos.smoke;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CommandBlock;
import net.minecraft.world.level.block.entity.BrushableBlockEntity;
import net.minecraft.world.level.block.entity.CommandBlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.util.FakePlayer;

import java.util.ArrayList;
import java.util.List;

final class EngineSelectedReplay {
    private static final BlockPos IMPULSE = new BlockPos(335, 43, 8);
    private static final BlockPos LINK = IMPULSE.east();
    private static final BlockPos REPEAT = IMPULSE.south(5);
    private static final BlockPos SAND = IMPULSE.south(10);
    private static final BlockPos GRAVEL = SAND.east(4);
    private static final BlockPos FALL = SAND.west(5);
    private static final List<BlockPos> SITES = List.of(SAND, GRAVEL);
    private static final String QUERY = "time query gametime";
    private record Result(boolean powered, boolean met, boolean ran, int successes) {}
    private record Observation(Result impulse, Result link, Result repeat, int sand, int gravel, boolean fell) {}
    private final List<Observation> reference = new ArrayList<>();
    private final List<EngineWitness.Counts> strokes = new ArrayList<>();
    private FakePlayer visitor;

    void before(ServerLevel world, int turn, EngineWitness witness) {
        if (turn == 1) {
            visitor = EngineStorageReplay.visitor(world, SAND);
            place(world, IMPULSE, Blocks.COMMAND_BLOCK, witness);
            place(world, LINK, Blocks.CHAIN_COMMAND_BLOCK, witness);
            place(world, REPEAT, Blocks.REPEATING_COMMAND_BLOCK, witness);
            strokes.clear();
            for (var pos : List.of(SAND, GRAVEL, FALL)) {
                world.setBlock(pos, Blocks.AIR.defaultBlockState(), 18);
                world.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 18);
                world.setBlock(pos.below(3), Blocks.STONE.defaultBlockState(), 18);
                world.setBlock(pos, (pos.equals(GRAVEL) ? Blocks.SUSPICIOUS_GRAVEL : Blocks.SUSPICIOUS_SAND).defaultBlockState(), 18);
                if (pos.equals(FALL)) continue;
                var live = (BrushableBlockEntity) world.getBlockEntity(pos);
                var loot = new CompoundTag();
                loot.put("item", new ItemStack(Items.EMERALD).save(new CompoundTag()));
                live.load(loot);
                strokes.add(witness.storage(live, this, "no server slot", "native stored loot"));
                witness.event(live, "brush", this, "cooldown", "first face", "delayed decay", "resume", "loot and replacement");
            }
        }
        if (turn == 10 || turn == 17 || turn == 28 || turn == 34) {
            if (turn == 28) command(world, IMPULSE).getCommandBlock().setCommand("");
            var supply = turn == 10 || turn == 28 ? Blocks.REDSTONE_BLOCK : Blocks.AIR;
            world.setBlockAndUpdate(IMPULSE.west(), supply.defaultBlockState());
            world.setBlockAndUpdate(REPEAT.west(), supply.defaultBlockState());
        }
        if (turn == 40) world.setBlockAndUpdate(FALL.below(), Blocks.AIR.defaultBlockState());
        if (turn == 10 || turn == 20 || turn == 30 || turn == 36 || turn >= 90 && turn <= 180 && turn % 10 == 0) {
            for (var pos : SITES) {
                var live = (BrushableBlockEntity) world.getBlockEntity(pos);
                var face = turn < 20 ? Direction.NORTH : Direction.UP;
                boolean finished = live.brush(world.getGameTime(), visitor, face);
                if (finished != (turn == 180) || live.getHitDirection() != (turn < 90 ? Direction.NORTH : Direction.UP))
                    throw new AssertionError("brush " + pos + " at " + turn);
            }
        }
    }

    private void place(ServerLevel world, BlockPos pos, Block block, EngineWitness witness) {
        world.setBlock(pos, Blocks.AIR.defaultBlockState(), 18);
        boolean link = block == Blocks.CHAIN_COMMAND_BLOCK;
        world.setBlock(pos, block.defaultBlockState().setValue(CommandBlock.FACING, Direction.EAST)
                .setValue(CommandBlock.CONDITIONAL, link), 18);
        var live = command(world, pos);
        if (!live.onlyOpCanSetNbt() || visitor.canUseGameMasterBlocks()) throw new AssertionError("command permissions");
        live.getCommandBlock().setCommand(QUERY);
        live.getCommandBlock().setTrackOutput(false);
        witness.storage(live, this, "operator-only data", "no server slot");
        if (link) witness.event(live, "command", this, "conditional cross-chunk chain", "failed predecessor");
        else witness.scheduled(live, "command", this, "held power", "release", "second pulse", "dispatcher result");
    }

    private static CommandBlockEntity command(ServerLevel world, BlockPos pos) {
        return (CommandBlockEntity) world.getBlockEntity(pos);
    }
    private static Result result(ServerLevel world, BlockPos pos) {
        var live = command(world, pos);
        return new Result(live.isPowered(), live.wasConditionMet(), live.saveWithoutMetadata().getLong("LastExecution") == world.getGameTime(),
                live.getCommandBlock().getSuccessCount());
    }
    private static int dust(ServerLevel world, BlockPos pos) {
        return world.getBlockState(pos).getOptionalValue(BlockStateProperties.DUSTED).orElse(-1);
    }

    void after(ServerLevel world, int turn, boolean enabled) {
        if (turn > 180) return;
        var state = new Observation(result(world, IMPULSE), result(world, LINK), result(world, REPEAT), dust(world, SAND),
                dust(world, GRAVEL), world.getBlockState(FALL).isAir());
        if (!enabled) reference.add(state);
        else if (!state.equals(reference.get(turn - 1))) throw new AssertionError("selected turn " + turn + " " + state + " vs " + reference.get(turn - 1));
        boolean allowed = world.getServer().isCommandBlockEnabled();
        boolean correct = switch (turn) {
            case 14 -> (state.impulse.successes > 0) == allowed && state.link.met == allowed
                    && state.link.successes == state.impulse.successes && state.repeat.successes == state.impulse.successes
                    && state.repeat.ran && !state.impulse.ran && state.sand == 1;
            case 21 -> !state.repeat.ran && !state.repeat.powered;
            case 32 -> !state.link.met && state.link.successes == 0 && state.repeat.ran && state.sand == 2;
            case 45 -> state.fell && !state.repeat.ran;
            case 73 -> state.sand == 2;
            case 77 -> state.sand == 1;
            case 84 -> state.sand == 0 && ((BrushableBlockEntity) world.getBlockEntity(SAND)).getHitDirection() == null;
            case 140 -> state.sand == 3;
            case 180 -> world.getBlockState(SAND).is(Blocks.SAND) && world.getBlockState(GRAVEL).is(Blocks.GRAVEL)
                    && strokes.stream().allMatch(counts -> counts.count("brushingCompleted") == 1);
            default -> true;
        };
        if (!correct || state.sand != state.gravel) throw new AssertionError("selected turn " + turn + " " + state);
        if (turn == 180) for (var pos : SITES) {
            var drops = world.getEntitiesOfClass(ItemEntity.class, new AABB(pos.above()).inflate(.5), item -> item.getItem().is(Items.EMERALD));
            if (drops.size() != 1 || drops.get(0).getItem().getCount() != 1) throw new AssertionError("brush loot " + pos + " " + drops);
            drops.get(0).discard();
        }
    }
}
