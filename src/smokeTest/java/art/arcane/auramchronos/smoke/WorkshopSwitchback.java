package art.arcane.auramchronos.smoke;

import art.arcane.auramchronos.Chronos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class WorkshopSwitchback {
    private static final int PERIOD = 19;
    private static final int[] ORDER = {0, 1, 3, 2};
    private static final String[] ARMS = BarrelScan.ENABLED ? new String[]{"off", "apply0", "slots", "control"}
            : new String[]{"off", "prior", "apply0", "control"};
    record Block(int lastStep, String arm, int serverTick, Map<?, Integer> completed, BarrelScan.Counts barrels) {}
    final List<Block> blocks = new ArrayList<>();
    private final int row;
    private String arm;

    WorkshopSwitchback(String mode, int ticks, int warmup) {
        if (!mode.matches("switch[0-3]") || ticks != 20 * PERIOD || warmup != 100
                || !"workshop".equals(System.getProperty("lab.site")) || Integer.getInteger("lab.capture", -1) != 0
                || !Boolean.getBoolean("lab.settled") || !Boolean.getBoolean("lab.stagger")) {
            throw new IllegalArgumentException("Expected switch0..3, settled staggered workshop, capture=0 and 100+380 ticks");
        }
        row = mode.charAt(mode.length() - 1) - '0';
    }

    void select(MinecraftServer server, int step) {
        if (step % PERIOD != 0) return;
        int block = step / PERIOD;
        arm = ARMS[(row + ORDER[block % 4] + block / 4) % 4];
        Chronos.start(server, Chronos.Mode.OFF, 0);
        if (arm.equals("prior")) apply(server, "hopper");
        if (BarrelScan.ENABLED) ChronosLab.workshop().barrels.select(arm.equals("slots"));
        if (reads()) {
            apply(server, "pickup");
            apply(server, "bottles");
        }
    }

    private boolean reads() {
        return BarrelScan.ENABLED ? !arm.equals("off") : arm.equals("apply0");
    }

    private static void apply(MinecraftServer server, String site) {
        var source = server.createCommandSourceStack().withSuppressedOutput();
        if (server.getCommands().performPrefixedCommand(source, "chronos apply " + site) != 1) {
            throw new AssertionError("Failed to apply " + site);
        }
    }

    void verify(ServerLevel world, int step) {
        if (active(world, Chronos.Site.HOPPER) != arm.equals("prior")
                || active(world, Chronos.Site.PICKUP) != reads()
                || active(world, Chronos.Site.BOTTLES) != reads()) {
            throw new AssertionError("Unexpected workshop sites in " + arm);
        }
        if ((step + 1) % PERIOD == 0) {
            var workshop = ChronosLab.workshop();
            blocks.add(new Block(step, arm, world.getServer().getTickCount(),
                    workshop == null ? Map.of() : workshop.totals(), BarrelScan.ENABLED ? workshop.barrels.counts() : null));
        }
    }

    private static boolean active(ServerLevel world, Chronos.Site site) {
        var runtime = Chronos.current(world, site);
        if (runtime != null && runtime.recording()) throw new AssertionError("Switchback tracing enabled");
        return runtime != null;
    }
}
