package art.arcane.auramchronos.smoke;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DaylightDetectorBlock;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class CadenceReplay {
    private record Sample(int step, int tick, long time, long position, boolean inverted, int power, int signal,
                          int visits, int updates) {}
    private static final class Sensor {
        BlockEntity machine;
        int visits, updates;
    }

    final List<Sample> samples = new ArrayList<>();
    private final Map<BlockPos, Sensor> sensors = new LinkedHashMap<>();

    void install(ServerLevel world, BlockPos origin) {
        for (var pos : List.of(origin, origin.east(3))) {
            for (var face : Direction.values()) world.setBlockAndUpdate(pos.relative(face), Blocks.STONE.defaultBlockState());
            var sensor = new Sensor();
            replace(world, pos, sensor);
            sensors.put(pos, sensor);
        }
    }

    private void replace(ServerLevel world, BlockPos pos, Sensor sensor) {
        world.removeBlock(pos, false);
        world.setBlockAndUpdate(pos, Blocks.DAYLIGHT_DETECTOR.defaultBlockState().setValue(DaylightDetectorBlock.POWER, 7));
        var machine = world.getBlockEntity(pos);
        if (machine == null || machine == sensor.machine) throw new AssertionError("Detector not replaced");
        sensor.machine = machine;
    }

    void change(ServerLevel world, int step) {
        if (step != 31 && step != 67 && step != 104) return;
        var pos = sensors.keySet().iterator().next();
        if (step == 67) replace(world, pos, sensors.get(pos));
        else {
            var state = world.getBlockState(pos);
            world.setBlockAndUpdate(pos, state.cycle(DaylightDetectorBlock.INVERTED));
            if (step == 104) world.setBlockAndUpdate(pos, state);
        }
    }

    void visit(BlockEntity machine) {
        var sensor = sensors.get(machine.getBlockPos());
        if (sensor != null && sensor.machine == machine) sensor.visits++;
    }

    void update(ServerLevel world, BlockPos pos) {
        var sensor = sensors.get(pos);
        if (sensor != null && sensor.machine.getLevel() == world) sensor.updates++;
    }

    void observe(ServerLevel world, int step) {
        sensors.forEach((pos, sensor) -> {
            if (sensor.machine != world.getBlockEntity(pos)) throw new AssertionError("Unexpected detector replacement");
            var state = world.getBlockState(pos);
            samples.add(new Sample(step, world.getServer().getTickCount(), world.getGameTime(), pos.asLong(),
                    state.getValue(DaylightDetectorBlock.INVERTED), state.getValue(DaylightDetectorBlock.POWER),
                    world.getSignal(pos, Direction.UP), sensor.visits, sensor.updates));
            sensor.visits = sensor.updates = 0;
        });
    }
}
