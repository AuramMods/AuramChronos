package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Inputs;
import art.arcane.auramchronos.api.Interval;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.lang.reflect.Field;

public final class BrewingHeat {
    private record Config(Field instance, Field enabled, Field delay, Field capacity) {}
    private static final Inputs.Changes changes = new Inputs.Changes();
    private static final Config config = bind();

    private static Config bind() {
        try {
            var instance = Class.forName("zabi.minecraft.extraalchemy.config.ModConfig").getField("INSTANCE");
            var type = instance.getType();
            return new Config(instance, type.getField("enableBrewingStandFire"), type.getField("brewingStandHeatIncrementDelay"),
                    type.getField("brewingStandFireMaxCapacity"));
        } catch (ReflectiveOperationException unavailable) {
            return null;
        }
    }

    public static VanillaMachines.Fire read() {
        if (config == null) return null;
        try {
            var value = config.instance.get(null);
            if (value == null) return null;
            if (!config.enabled.getBoolean(value)) return VanillaMachines.Fire.OFF;
            int period = 20 * config.delay.getInt(value);
            return period <= 0 ? null : new VanillaMachines.Fire(period, Math.min(20, config.capacity.getInt(value)));
        } catch (IllegalAccessException unavailable) {
            return null;
        }
    }

    public static void watch(Interval.Handle handle) { changes.watch(handle); }

    public static void changed() {
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server != null) server.execute(changes::publish);
    }
}
