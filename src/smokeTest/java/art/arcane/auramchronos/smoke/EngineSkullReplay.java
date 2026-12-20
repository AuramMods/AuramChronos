package art.arcane.auramchronos.smoke;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.SkullBlockEntity;

import java.util.ArrayList;
import java.util.List;

final class EngineSkullReplay {
    private final List<SkullBlockEntity> skulls = new ArrayList<>();

    void before(ServerLevel world, int turn, EngineWitness witness) {
        if (turn == 1) {
            skulls.clear();
            for (var block : BuiltInRegistries.BLOCK) {
                var state = block.defaultBlockState();
                if (!BuiltInRegistries.BLOCK.getKey(block).getNamespace().equals("minecraft") || !BlockEntityType.SKULL.isValid(state)) continue;
                int index = skulls.size();
                var pos = new BlockPos(322 + 4 * (index % 7), 285, 3 + 6 * (index / 7));
                world.setBlock(pos, Blocks.AIR.defaultBlockState(), 18);
                for (var side : Direction.values()) world.setBlock(pos.relative(side), Blocks.STONE.defaultBlockState(), 18);
                world.setBlock(pos, state, 18);
                var skull = (SkullBlockEntity) world.getBlockEntity(pos);
                var tag = skull.saveWithoutMetadata();
                tag.putString("note_block_sound", "minecraft:block.bell.use");
                skull.load(tag);
                skulls.add(skull);
                witness.storage(skull, this, "power", "save", "note-sound", "client-animation-only");
            }
            if (skulls.isEmpty()) throw new AssertionError("Missing skulls");
        }
        if (turn == 5 || turn == 10) for (var skull : skulls)
            world.setBlockAndUpdate(skull.getBlockPos().below(), (turn == 5 ? Blocks.REDSTONE_BLOCK : Blocks.STONE).defaultBlockState());
    }

    void after(ServerLevel world, int turn) {
        if (turn != 8 && turn != 404) return;
        for (var skull : skulls) {
            EngineWitness.verifyUnticked(skull);
            if (world.hasNeighborSignal(skull.getBlockPos()) != (turn == 8) || skull.getAnimation(1) != 0
                    || !skull.getUpdateTag().getString("note_block_sound").equals("minecraft:block.bell.use"))
                throw new AssertionError("Skull power or storage changed: " + skull.getBlockState());
        }
    }
}
