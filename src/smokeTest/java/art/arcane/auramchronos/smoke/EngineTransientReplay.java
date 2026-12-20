package art.arcane.auramchronos.smoke;

import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Pillager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BellBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraftforge.common.util.FakePlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

final class EngineTransientReplay {
    private static final BlockPos BELL = new BlockPos(346, 274, 8);
    private static final UUID MISSING = new UUID(0, 333);
    private final List<SignBlockEntity> signs = new ArrayList<>();
    private final List<EngineWitness.Counts> counters = new ArrayList<>();
    private final List<String> reference = new ArrayList<>();
    private EngineWitness.Counts ringing;
    private BellBlockEntity bell;
    private FakePlayer player;
    private Pillager raider;

    private void setup(ServerLevel world, EngineWitness witness) {
        signs.clear();
        counters.clear();
        for (var block : BuiltInRegistries.BLOCK) {
            var state = block.defaultBlockState();
            if (!BuiltInRegistries.BLOCK.getKey(block).getNamespace().equals("minecraft")
                    || !(BlockEntityType.SIGN.isValid(state) || BlockEntityType.HANGING_SIGN.isValid(state))) continue;
            int index = signs.size();
            var pos = new BlockPos(321 + 3 * (index % 10), 266, 2 + 3 * (index / 10));
            world.setBlock(pos, Blocks.AIR.defaultBlockState(), 18);
            for (var direction : Direction.values()) world.setBlock(pos.relative(direction), Blocks.STONE.defaultBlockState(), 18);
            world.setBlock(pos, state, 18);
            var sign = (SignBlockEntity) world.getBlockEntity(pos);
            signs.add(sign);
            counters.add(index == 0 ? witness.watch(sign, this, "idle", "missing-editor", "range", "departure")
                    : witness.watch(sign, this, "idle", "missing-editor"));
        }
        if (signs.isEmpty()) throw new AssertionError("No signs installed");
        world.setBlockAndUpdate(BELL, Blocks.AIR.defaultBlockState());
        world.setBlockAndUpdate(BELL.below(), Blocks.STONE.defaultBlockState());
        world.setBlockAndUpdate(BELL, Blocks.BELL.defaultBlockState());
        bell = (BellBlockEntity) world.getBlockEntity(BELL);
        ringing = witness.watch(bell, this, "idle", "re-ring", "raider-movement", "glow");
        raider = EntityType.PILLAGER.create(world);
        raider.setNoAi(true);
        raider.setNoGravity(true);
        raider.setPersistenceRequired();
        raider.moveTo(BELL.getX() + 0.5, BELL.getY() - 36, BELL.getZ() + 0.5);
        if (!world.addFreshEntity(raider)) throw new AssertionError("No bell listener");
    }

    void before(ServerLevel world, int turn, EngineWitness witness) {
        if (turn == 1) setup(world, witness);
        if (turn == 4) signs.forEach(sign -> sign.setAllowedPlayerEditor(MISSING));
        var sign = signs.get(0);
        var pos = sign.getBlockPos();
        if (turn == 10) {
            player = new FakePlayer(world, new GameProfile(new UUID(0, 334), "ChronosEditor"));
            player.setPos(pos.getX() + 8, pos.getY(), pos.getZ());
            sign.setAllowedPlayerEditor(player.getUUID());
        }
        if (turn == 16) player.setPos(pos.getX() + 8.01, pos.getY(), pos.getZ());
        if (turn == 17) {
            player.setPos(pos.getX(), pos.getY(), pos.getZ());
            sign.setAllowedPlayerEditor(player.getUUID());
        }
        if (turn == 19) {
            player.discard();
            player = null;
        }
        if (turn == 15 || turn == 120) bell.triggerEvent(1, Direction.NORTH.get3DDataValue());
        if (turn == 28) raider.setPos(BELL.getX() + 0.5, BELL.getY() - 12, BELL.getZ() + 0.5);
        if (turn == 80) raider.discard();
        if (turn == 130) bell.onHit(Direction.EAST);
    }

    void editor(ServerLevel world, boolean present) {
        if (player == null || player.level() != world) return;
        if (present) world.players().add(player);
        else world.players().remove(player);
    }

    void after(int turn, boolean enabled) {
        boolean editing = turn >= 10 && turn < 16 || turn >= 17 && turn < 19;
        for (int index = 0; index < signs.size(); index++) {
            var sign = signs.get(index);
            if (!java.util.Objects.equals(index == 0 && editing ? player.getUUID() : null, sign.getPlayerWhoMayEdit()))
                throw new AssertionError("Editor at turn " + turn + ": " + sign.getBlockState());
        }
        var glow = raider.getEffect(MobEffects.GLOWING);
        String row = bell.ticks + ":" + bell.shaking + ":" + bell.clickDirection + ":" + (glow == null ? 0 : glow.getDuration());
        if (!enabled) reference.add(row);
        else if (!reference.get(turn - 1).equals(row)) throw new AssertionError("Bell " + turn + ": "
                + reference.get(turn - 1) + " vs " + row);
        if (turn == 68 && glow == null) throw new AssertionError("Raider did not glow");
        if (turn != 404) return;
        for (int index = 0; index < signs.size(); index++) {
            int expected = enabled ? index == 0 ? 6 : 2 : 404;
            if (counters.get(index).bound != expected) throw new AssertionError(signs.get(index).getBlockState()
                    + " expected " + expected + " visits, got " + counters.get(index).bound);
        }
        if (enabled ? ringing.bound > 16 || ringing.count("search") > 5 : ringing.bodies != 404 || ringing.count("search") < 48)
            throw new AssertionError(counts());
    }

    void search(BlockPos pos, EngineWitness witness) {
        if (BELL.equals(pos) && bell != null) witness.effect(bell, "search");
    }

    String counts() {
        return " signs=" + counters.stream().mapToInt(count -> count.bound).sum() + " bell=" + ringing.bound
                + " bellSearches=" + ringing.count("search");
    }
}
