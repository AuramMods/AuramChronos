package art.arcane.auramchronos.smoke;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.TheEndGatewayBlockEntity;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.List;

final class EngineGatewayReplay {
    private static final BlockPos GATE = new BlockPos(335, 173, 5);
    private static final BlockPos EXIT = GATE.east(5);
    private static final AABB INTAKE = new AABB(GATE);
    private final List<String> reference = new ArrayList<>();
    private TheEndGatewayBlockEntity gate;
    private ArmorStand traveler;
    private EngineWitness.Counts visits;

    void before(ServerLevel world, int turn, EngineWitness witness) {
        if (turn == 1) {
            for (var roof : BlockPos.betweenClosed(GATE.offset(-4, 3, -4), GATE.offset(4, 3, 4)))
                world.setBlock(roof, Blocks.STONE.defaultBlockState(), 18);
            world.setBlockAndUpdate(GATE, Blocks.AIR.defaultBlockState());
            world.setBlockAndUpdate(GATE, Blocks.END_GATEWAY.defaultBlockState());
            gate = (TheEndGatewayBlockEntity) world.getBlockEntity(GATE);
            gate.setExitPosition(EXIT, true);
            visits = witness.watch(gate, this, "empty", "arrival", "exact exit", "cooldown", "spawn", "attention", "load");
        }
        if (turn == 60) {
            traveler = new ArmorStand(world, GATE.getX() + 2.5, GATE.getY(), GATE.getZ() + .5);
            traveler.setNoGravity(true);
            if (!world.addFreshEntity(traveler)) throw new AssertionError("missing gate traveler");
        }
        if (turn == 75) traveler.setPos(GATE.getX() + .5, GATE.getY(), GATE.getZ() + .5);
        if (turn == 80) {
            traveler.discard();
            traveler = null;
        }
        if (turn == 180) gate.triggerEvent(1, 0);
        if (turn == 260) {
            var data = gate.saveWithoutMetadata();
            data.putLong("Age", 2397);
            gate.load(data);
        }
    }

    void query(ServerLevel world, AABB bounds) {
        if (gate != null && gate.getLevel() == world && INTAKE.equals(bounds)) EngineReplay.effect(gate, "search");
    }

    void after(int turn, boolean enabled) {
        if (turn == 75 && !traveler.blockPosition().equals(EXIT)) throw new AssertionError("missed gate entry");
        if (turn == 262 && !gate.isCoolingDown()) throw new AssertionError("missed attention pulse");
        var row = gate.saveWithoutMetadata() + ":" + gate.getSpawnPercent(.25f) + ":" + gate.getCooldownPercent(.5f)
                + ":" + gate.isSpawning() + ":" + gate.isCoolingDown() + ":" + (traveler == null ? "" : traveler.position());
        if (!enabled) reference.add(row);
        else if (!row.equals(reference.get(turn - 1))) throw new AssertionError("gateway turn " + turn + ": "
                + reference.get(turn - 1) + " vs " + row);
        if (turn == 404 && (visits.count("teleport") != 1 || visits.count("pulse") != 2 || visits.count("search") == 0
                || (enabled ? visits.bound > 18 || visits.count("search") > 12 : visits.count("search") < 250)))
            throw new AssertionError(counts() + visits.effects);
    }

    String counts() { return " gateway=" + visits.bound + " gateSearches=" + visits.count("search"); }
}
