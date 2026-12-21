package art.arcane.auramchronos.smoke;

import art.arcane.auramchronos.MachineEngine;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CalibratedSculkSensorBlock;
import net.minecraft.world.level.block.SculkCatalystBlock;
import net.minecraft.world.level.block.SculkSensorBlock;
import net.minecraft.world.level.block.SculkShriekerBlock;
import net.minecraft.world.level.block.SculkSpreader;
import net.minecraft.world.level.block.entity.SculkCatalystBlockEntity;
import net.minecraft.world.level.block.entity.SculkSensorBlockEntity;
import net.minecraft.world.level.block.entity.SculkShriekerBlockEntity;
import net.minecraft.world.level.block.state.properties.SculkSensorPhase;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.gameevent.vibrations.VibrationSystem;
import net.minecraftforge.common.util.FakePlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

final class EngineSculkReplay {
    private static final BlockPos SENSOR = new BlockPos(342, 100, 23);
    private static final BlockPos CALIBRATED = SENSOR.above(85);
    private static final BlockPos SHRIEKER = SENSOR.east(3);
    private static final BlockPos CATALYST = SENSOR.above(23);
    private static final BlockPos EDGE = new BlockPos(420, 111, 21);
    private static final ChunkPos DISTANT = new ChunkPos(EDGE);
    private final List<String> reference = new ArrayList<>();
    private SculkSensorBlockEntity sensor, calibrated, blocked;
    private SculkShriekerBlockEntity shrieker;
    private SculkCatalystBlockEntity catalyst;
    private EngineWitness.Counts normal, tuned, shrieks, spread;
    private FakePlayer source;

    EngineSculkReplay(ServerLevel world) {
        world.getChunkSource().addRegionTicket(TicketType.FORCED, DISTANT, 1, DISTANT);
        world.getChunkAt(EDGE);
    }

    boolean ready(ServerLevel world) {
        return world.shouldTickBlocksAt(EDGE) && world.areEntitiesLoaded(DISTANT.toLong());
    }

    void receipt(Object user, EngineWitness witness) {
        if (sensor == null) return;
        if (sensor.getVibrationUser() == user) witness.effect(sensor, "receive");
        if (blocked.getVibrationUser() == user) witness.effect(blocked, "receive");
        if (calibrated.getVibrationUser() == user) witness.effect(calibrated, "receive");
        if (shrieker.getVibrationUser() == user) witness.effect(shrieker, "receive");
    }

    private void place(ServerLevel world, EngineWitness witness) {
        source = new FakePlayer(world, new GameProfile(new UUID(0, 712), "ChronosSculk"));
        source.setPos(SENSOR.getX() - 5, SENSOR.getY(), SENSOR.getZ());
        for (var pos : List.of(SENSOR, SHRIEKER, CATALYST, CALIBRATED, EDGE)) world.setBlock(pos, Blocks.AIR.defaultBlockState(), 18);
        world.setBlock(SENSOR, Blocks.SCULK_SENSOR.defaultBlockState(), 18);
        world.setBlock(EDGE, Blocks.SCULK_SENSOR.defaultBlockState(), 18);
        world.setBlock(CALIBRATED.south(), Blocks.REDSTONE_BLOCK.defaultBlockState(), 18);
        world.setBlock(CALIBRATED, Blocks.CALIBRATED_SCULK_SENSOR.defaultBlockState()
                .setValue(CalibratedSculkSensorBlock.FACING, Direction.NORTH), 18);
        world.setBlock(SHRIEKER, Blocks.SCULK_SHRIEKER.defaultBlockState(), 18);
        world.setBlock(CATALYST, Blocks.SCULK_CATALYST.defaultBlockState(), 18);
        sensor = (SculkSensorBlockEntity) world.getBlockEntity(SENSOR);
        calibrated = (SculkSensorBlockEntity) world.getBlockEntity(CALIBRATED);
        blocked = (SculkSensorBlockEntity) world.getBlockEntity(EDGE);
        shrieker = (SculkShriekerBlockEntity) world.getBlockEntity(SHRIEKER);
        catalyst = (SculkCatalystBlockEntity) world.getBlockEntity(CATALYST);
        normal = witness.watch(sensor, this, "selection", "power", "cooldown", "save and reload", "adjacent ticket wait", "delivery");
        witness.watch(blocked, this, "adjacent ticket wait");
        tuned = witness.watch(calibrated, this, "back signal", "rejected frequency", "flight", "rearm");
        shrieks = witness.watch(shrieker, this, "sensor click", "player attribution", "scheduled response");
        spread = witness.watch(catalyst, this, "experience", "bloom", "single", "cursor collision", "list mutation");
        for (var live : List.of(sensor, calibrated, blocked, shrieker, catalyst))
            witness.scheduled(live, "sculk-pulse", this, "scheduled selection", "state reset");
    }

    void before(ServerLevel world, int turn, EngineWitness witness) {
        if (turn == 1) place(world, witness);
        if (turn == 35) {
            world.gameEvent(source, GameEvent.STEP, SENSOR.west(7));
            world.gameEvent(source, GameEvent.STEP, SENSOR.west(5));
            world.gameEvent(source, GameEvent.BLOCK_PLACE, SENSOR.west(5));
            world.gameEvent(source, GameEvent.STEP, CALIBRATED.west(6));
        }
        if (turn == 55) world.gameEvent(source, GameEvent.ENTITY_DIE, CALIBRATED.west(12));
        if (turn == 110) world.gameEvent(null, GameEvent.STEP, SENSOR.west(7));
        if (turn == 112) sensor.load(sensor.saveWithoutMetadata());
        if (turn == 150) {
            var zombie = EntityType.ZOMBIE.create(world);
            world.gameEvent(zombie, GameEvent.ENTITY_DIE, CATALYST.east(4));
            if (!zombie.wasExperienceConsumed() || catalyst.getListener().getSculkSpreader().getCursors().isEmpty())
                throw new AssertionError("catalyst did not take experience");
        }
        if (turn == 175) {
            var tag = new CompoundTag();
            var entries = new ListTag();
            for (int charge : new int[]{900, 120, 80}) {
                var cursor = new CompoundTag();
                cursor.putIntArray("pos", new int[]{346, CATALYST.getY(), 23});
                cursor.putInt("charge", charge);
                cursor.putInt("update_delay", 5);
                var faces = new ListTag();
                faces.add(StringTag.valueOf("up"));
                cursor.put("facings", faces);
                entries.add(cursor);
            }
            tag.put("cursors", entries);
            catalyst.load(tag);
        }
        if (turn == 179) catalyst.getListener().getSculkSpreader().clear();
        if (turn == 190) catalyst.getListener().getSculkSpreader().getCursors().add(new SculkSpreader.ChargeCursor(CATALYST.west(4), 8));
        if (turn == 201) world.gameEvent(null, GameEvent.STEP, EDGE.east(3));
        if (turn == 255) world.getChunkSource().addRegionTicket(TicketType.FORCED, DISTANT, 2, DISTANT);
        if (turn == 350) world.getChunkSource().removeRegionTicket(TicketType.FORCED, DISTANT, 2, DISTANT);
    }

    private String state(SculkSensorBlockEntity live) {
        return live.getBlockState() + ":" + live.getLastVibrationFrequency() + ":" + flight(live);
    }

    private String flight(VibrationSystem listener) {
        var data = listener.getVibrationData();
        var hit = data.getCurrentVibration();
        return data.getTravelTimeInTicks() + ":" + (hit == null ? "quiet" : hit.gameEvent()) + ":" + data.shouldReloadVibrationParticle();
    }

    private boolean active(SculkSensorBlockEntity live) { return SculkSensorBlock.getPhase(live.getBlockState()) == SculkSensorPhase.ACTIVE; }

    void after(ServerLevel world, int turn, boolean enabled) {
        var bloom = catalyst.getBlockState().getValue(SculkCatalystBlock.PULSE);
        var shrieking = shrieker.getBlockState().getValue(SculkShriekerBlock.SHRIEKING);
        var cursors = catalyst.getListener().getSculkSpreader().getCursors();
        String row = state(sensor) + ":" + state(calibrated) + ":" + state(blocked) + ":" + flight(shrieker) + ":" + shrieking
                + ":" + bloom + ":" + catalyst.saveWithoutMetadata().get("cursors") + ":" + world.getSignal(SENSOR, Direction.UP);
        if (!enabled) reference.add(row);
        else if (!row.equals(reference.get(turn - 1))) throw new AssertionError("sculk " + turn + " " + row + " vs " + reference.get(turn - 1));
        if (turn == 36 && (sensor.getVibrationData().getTravelTimeInTicks() != 3 || calibrated.getVibrationData().getCurrentVibration() != null)
                || turn == 40 && (!active(sensor) || sensor.getLastVibrationFrequency() != VibrationSystem.getGameEventFrequency(GameEvent.BLOCK_PLACE))
                || turn == 46 && (!shrieking || active(calibrated)) || turn == 67 && !active(calibrated)
                || turn == 73 && SculkSensorBlock.getPhase(sensor.getBlockState()) != SculkSensorPhase.COOLDOWN
                || turn == 90 && (active(calibrated) || !SculkSensorBlock.canActivate(sensor.getBlockState()))
                || turn == 118 && !active(sensor) || turn == 150 && (!bloom || shrieking) || turn == 160 && bloom
                || turn == 175 && (cursors.size() != 2 || cursors.get(1).getCharge() != 200)
                || turn == 221 && (blocked.getVibrationData().getCurrentVibration() == null || blocked.getVibrationData().getTravelTimeInTicks() != 0)
                || turn == 259 && !active(blocked)) throw new AssertionError("sculk at " + turn + " " + row);
        if (turn == 404 && (enabled ? normal.bound > 40 || tuned.bound > 15 || shrieks.bound > 15 || spread.bound > 30
                || normal.count("receive") > 6 || MachineEngine.status(world).getOrDefault("readiness.wakes", 0L) < 1
                || MachineEngine.status(world).getOrDefault("event.sculk-pulse", 0L) < 10 : normal.count("receive") < 50))
            throw new AssertionError(counts() + " " + MachineEngine.status(world));
    }

    String counts() {
        return " vibration=" + (normal.bound + tuned.bound + shrieks.bound) + " receipts=" + normal.count("receive")
                + " catalyst=" + spread.bound + " cursorUpdates=" + spread.count("cursor");
    }
}
