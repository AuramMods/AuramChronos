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
    private static final List<Chronos.Site> MACHINES = ChronosWorkshop.SCHEDULER
            ? List.of(Chronos.Site.PICKUP, Chronos.Site.BOTTLES, Chronos.Site.CAMPFIRE, Chronos.Site.SHULKER,
                      Chronos.Site.STANDBY, Chronos.Site.DISPATCH, Chronos.Site.SLEEP)
            : List.of(Chronos.Site.PICKUP, Chronos.Site.BOTTLES);
    record Block(int lastStep, String arm, int serverTick, Map<?, Integer> completed, BarrelScan.Counts barrels,
                 Map<String, Long> sleep) {}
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
        if (arm.equals("prior")) selectSite(server, "apply", Chronos.Site.HOPPER);
        if (BarrelScan.ENABLED) ChronosLab.workshop().barrels.select(arm.equals("slots"));
        if (reads()) configureMachines(server, "apply");
    }

    static void configureMachines(MinecraftServer server, String mode) {
        for (var site : MACHINES) selectSite(server, mode, site);
    }

    private boolean reads() {
        return BarrelScan.ENABLED ? !arm.equals("off") : arm.equals("apply0");
    }

    private static void selectSite(MinecraftServer server, String mode, Chronos.Site site) {
        var source = server.createCommandSourceStack().withSuppressedOutput();
        String command = "chronos " + mode + " " + site.name().toLowerCase(java.util.Locale.ROOT);
        if (server.getCommands().performPrefixedCommand(source, command) != 1) {
            throw new AssertionError("Failed to run " + command);
        }
    }

    void verify(ServerLevel world, int step) {
        if (active(world, Chronos.Site.HOPPER) != arm.equals("prior")) {
            throw new AssertionError("Unexpected workshop sites in " + arm);
        }
        for (var site : MACHINES) {
            if (active(world, site) != reads()) throw new AssertionError("Unexpected " + site + " in " + arm);
        }
        if ((step + 1) % PERIOD == 0) {
            var workshop = ChronosLab.workshop();
            var scheduler = Chronos.current(world, Chronos.Site.SLEEP);
            blocks.add(new Block(step, arm, world.getServer().getTickCount(),
                    workshop == null ? Map.of() : workshop.totals(), BarrelScan.ENABLED ? workshop.barrels.counts() : null,
                    scheduler == null ? null : scheduler.sleepTotals()));
        }
    }

    private static boolean active(ServerLevel world, Chronos.Site site) {
        var runtime = Chronos.current(world, site);
        if (runtime != null && runtime.recording()) throw new AssertionError("Switchback tracing enabled");
        return runtime != null;
    }
}
