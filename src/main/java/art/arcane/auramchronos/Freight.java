package art.arcane.auramchronos;

import art.arcane.auramchronos.api.PredictionLane;
import it.unimi.dsi.fastutil.objects.Object2DoubleOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import mekanism.api.Coord4D;
import mekanism.api.text.EnumColor;
import mekanism.common.content.network.InventoryNetwork;
import mekanism.common.content.network.transmitter.LogisticalTransporterBase;
import mekanism.common.content.transporter.TransporterManager;
import mekanism.common.content.transporter.TransporterPathfinder.Destination;
import mekanism.common.content.transporter.TransporterPathfinder.IdlePathData;
import mekanism.common.content.transporter.TransporterStack;
import mekanism.common.lib.SidedBlockPos;
import mekanism.common.lib.inventory.TransitRequest;
import mekanism.common.tile.TileEntityLogisticalSorter;
import mekanism.common.util.TransporterUtils;
import mekanism.common.util.WorldUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.capabilities.ForgeCapabilities;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Finds the ways through Mekanism's item transporters on workers. For each place items enter, a worker lists every
 * inventory it can reach, nearest first. The list lasts until the network changes. The server then asks inventories
 * in that order and stops at the first one with room, where Mekanism used to ask all of them for every stack.
 */
public final class Freight {
    static final String FAMILY = "item-transport";
    private static final PredictionLane.Source SOURCE = new PredictionLane.Source(FAMILY, PredictionLane.Purpose.LIVE);
    private static final Direction[] DIRECTIONS = Direction.values();
    private static final int REMEMBERED = 4096, FAILURE_LIMIT = 3;

    /** Held by a network. Null means nothing is known since it last changed. */
    public interface Network {
        Lines auramchronos$lines();
        void auramchronos$lines(Lines lines);
        /** Every inventory on the network and the faces it can be reached through, in the network's own order. */
        Map<BlockPos, Set<Direction>> auramchronos$inventories();
    }

    /** What is known about one network until it changes. */
    public static final class Lines {
        private Graph graph;
        private final Map<Entry, Answer> answers = new HashMap<>();
    }

    private static final class Answer {
        private boolean pending = true;
        private List<Route> routes;
    }

    /** Where a stack is, what color it carries, and where it came from if it is being sent back. */
    private record Entry(BlockPos start, EnumColor color, BlockPos home) {}

    /** One transporter: which faces it connects through, and which it can push items out of. */
    private record Node(double cost, EnumColor color, int connects, int emits) {
        private boolean connects(Direction side) { return (connects >> side.ordinal() & 1) != 0; }
        private boolean emits(Direction side) { return (emits >> side.ordinal() & 1) != 0; }
    }
    private record Stop(BlockPos pos, List<Direction> faces) {}
    private record Graph(Map<BlockPos, Node> nodes, List<Stop> stops) {}
    private record Question(Graph graph, Entry entry) {}
    /** A way to one face of one inventory. The path runs backwards from there, as Mekanism keeps it. */
    private record Route(List<BlockPos> path, Direction side, double cost) {
        private BlockPos end() { return path.get(0); }
    }
    private record Routes(List<Route> all) {}

    private static final List<Route> WAITING = new ArrayList<>(0);
    private static int failures;
    private static boolean waited;

    private Freight() {}

    static void forget() { failures = 0; }

    private static double distance(BlockPos from, BlockPos to) { return Math.sqrt(from.distSqr(to)); }

    private static Routes search(Question question) {
        var entry = question.entry;
        var found = new ArrayList<Route>();
        if (entry.home != null) {
            for (var side : DIRECTIONS) add(found, route(question.graph, entry, entry.home, side));
        } else for (var stop : question.graph.stops) for (var face : stop.faces) add(found, route(question.graph, entry, stop.pos, face.getOpposite()));
        // Ties keep the order the network lists its inventories in.
        found.sort(Comparator.comparingDouble(Route::cost).thenComparingInt(route -> route.path.size()));
        return new Routes(found);
    }

    private static void add(List<Route> routes, Route route) { if (route != null) routes.add(route); }

    /** Mekanism's own search, step for step, over a copy of the network and for one face of the inventory. */
    private static Route route(Graph graph, Entry entry, BlockPos end, Direction side) {
        var start = entry.start;
        var open = new ObjectOpenHashSet<BlockPos>();
        var closed = new ObjectOpenHashSet<BlockPos>();
        var came = new Object2ObjectOpenHashMap<BlockPos, BlockPos>();
        var walked = new Object2DoubleOpenHashMap<BlockPos>();
        var guess = new Object2DoubleOpenHashMap<BlockPos>();
        double total = distance(start, end), limit = Math.max(2 * total, 4);
        open.add(start);
        walked.put(start, 0);
        guess.put(start, total);
        boolean leads = false;
        for (var direction : DIRECTIONS) {
            if (step(graph, entry, start, direction) != null) {
                leads = true;
                break;
            }
            if (arrives(graph, entry, start, direction, end, side)) return finish(came, walked, start, end, side);
        }
        if (!leads) return null;
        while (!open.isEmpty()) {
            BlockPos current = null;
            double lowest = 0;
            for (var pos : open) if (current == null || guess.getDouble(pos) < lowest) {
                current = pos;
                lowest = guess.getDouble(pos);
            }
            open.remove(current);
            closed.add(current);
            if (distance(start, current) > limit) continue;
            double score = walked.getDouble(current);
            for (var direction : DIRECTIONS) {
                var next = step(graph, entry, current, direction);
                if (next != null) {
                    var pos = current.relative(direction);
                    double further = score + next.cost;
                    if ((!closed.contains(pos) || further < walked.getDouble(pos)) && (!open.contains(pos) || further < walked.getDouble(pos))) {
                        came.put(pos, current);
                        walked.put(pos, further);
                        guess.put(pos, further + distance(pos, end));
                        open.add(pos);
                    }
                } else if (arrives(graph, entry, current, direction, end, side)) return finish(came, walked, current, end, side);
            }
        }
        return null;
    }

    private static Node step(Graph graph, Entry entry, BlockPos from, Direction direction) {
        var next = graph.nodes.get(from.relative(direction));
        if (next == null || next.color != null && next.color != entry.color || !next.connects(direction.getOpposite())) return null;
        var here = graph.nodes.get(from);
        return here == null || here.connects(direction) ? next : null;
    }

    private static boolean arrives(Graph graph, Entry entry, BlockPos from, Direction direction, BlockPos end, Direction side) {
        var here = graph.nodes.get(from);
        return here != null && direction == side && from.relative(direction).equals(end)
                && (here.emits(direction) || end.equals(entry.home) && here.connects(direction));
    }

    private static Route finish(Map<BlockPos, BlockPos> came, Object2DoubleOpenHashMap<BlockPos> walked, BlockPos last, BlockPos end, Direction side) {
        var path = new ArrayList<BlockPos>();
        path.add(end);
        for (var pos = last; pos != null; pos = came.get(pos)) path.add(pos);
        return new Route(List.copyOf(path), side, walked.getDouble(last) + distance(last, end));
    }

    private static Graph copy(InventoryNetwork network) {
        var nodes = new HashMap<BlockPos, Node>();
        for (var transporter : network.getTransmitters()) {
            int connects = 0, emits = 0;
            for (var side : DIRECTIONS) {
                if (transporter.canConnect(side)) connects |= 1 << side.ordinal();
                if (transporter.canEmitTo(side)) emits |= 1 << side.ordinal();
            }
            nodes.put(transporter.getTilePos().immutable(), new Node(transporter.getCost(), transporter.getColor(), connects, emits));
        }
        var stops = new ArrayList<Stop>();
        ((Network) network).auramchronos$inventories().forEach((pos, faces) -> stops.add(new Stop(pos.immutable(), List.copyOf(faces))));
        return new Graph(nodes, stops);
    }

    /** The known routes, WAITING while a worker is looking, or null when Mekanism has to search by itself. */
    private static List<Route> routes(LogisticalTransporterBase start, EnumColor color, BlockPos home) {
        var network = start.getTransmitterNetwork();
        if (!MachineEngine.INSTALLED || network == null || failures >= FAILURE_LIMIT || !(start.getTileWorld() instanceof ServerLevel world) || !world.getServer().isSameThread()) return null;
        var runtime = Chronos.owner(world.getServer());
        if (runtime == null || runtime.workers() == 0 || !MachineEngine.allows(world.getServer(), FAMILY)) return null;
        var holder = (Network) network;
        if (holder.auramchronos$lines() == null) holder.auramchronos$lines(new Lines());
        var lines = holder.auramchronos$lines();
        var pos = start.getTilePos();
        var entry = new Entry(pos.immutable(), color, home);
        var answer = lines.answers.get(entry);
        if (answer != null) return answer.pending ? WAITING : answer.routes;
        if (lines.answers.size() >= REMEMBERED) lines.answers.clear();
        var asked = new Answer();
        lines.answers.put(entry, asked);
        int now = world.getServer().getTickCount();
        runtime.lane().request(new PredictionLane.Priority(Chronos.area(world, pos), now, 0, Chronos.distance(world, pos), SOURCE), now, Freight::search, () -> {
            if (lines.graph == null) lines.graph = copy(network);
            return new Question(lines.graph, entry);
        }, found -> {
            asked.pending = false;
            if (found.failure() == null) {
                failures = 0;
                asked.routes = found.value().all;
            } else {
                lines.answers.remove(entry, asked);
                if (!found.failure().equals("closed") && ++failures == FAILURE_LIMIT)
                    com.mojang.logging.LogUtils.getLogger().error("Chronos returned Mekanism's transporters to their own search: {}", found.failure());
            }
        });
        return WAITING;
    }

    // Mekanism's own prediction for one inventory, counting what is already on its way there.
    private static Destination offer(LogisticalTransporterBase start, TransporterStack stack, TransitRequest request, int min,
                                     Map<Coord4D, Set<TransporterStack>> additional, Route route) {
        var end = route.end();
        if (end.equals(stack.homeLocation) || !stands(start.getTransmitterNetwork(), stack, route)) return null;
        var world = start.getTileWorld();
        var tile = WorldUtils.getTileEntity(world, end);
        var face = route.side.getOpposite();
        var items = tile == null ? null : tile.getCapability(ForgeCapabilities.ITEM_HANDLER, face).resolve().orElse(null);
        if (items == null) return null;
        var response = TransporterManager.getPredictedInsert(new Coord4D(end, world), face, items, request, additional);
        return response.isEmpty() || response.getSendingAmount() < min || !TransporterUtils.canInsert(tile, stack.color, response.getStack(), route.side, false)
                ? null : new Destination(route.path, false, response, route.cost);
    }

    private static boolean stands(InventoryNetwork network, TransporterStack stack, Route route) {
        for (int index = route.path.size() - 1; index > 0; index--) {
            var transporter = network.getTransmitter(route.path.get(index));
            if (transporter == null || transporter.getColor() != null && transporter.getColor() != stack.color) return false;
        }
        return true;
    }

    /** The nearest inventory that takes the stack. Null means none does, or that the routes are not known yet. */
    public static Destination nearest(LogisticalTransporterBase start, TransporterStack stack, TransitRequest request, int min,
                                      Map<Coord4D, Set<TransporterStack>> additional, Supplier<Destination> original) {
        var routes = routes(start, stack.color, null);
        if (routes == null) return original.get();
        waited = routes == WAITING;
        for (var route : routes) {
            var destination = offer(start, stack, request, min, additional, route);
            if (destination != null) return destination;
        }
        return null;
    }

    /** The same for a sorter that takes turns between its inventories. */
    public static Destination next(LogisticalTransporterBase start, TransporterStack stack, TransitRequest request, TileEntityLogisticalSorter sorter, int min,
                                   Supplier<Destination> original) {
        var routes = routes(start, stack.color, null);
        if (routes == null) return original.get();
        waited = routes == WAITING;
        var turn = sorter.rrTarget;
        int first = -1;
        Destination chosen = null;
        if (turn != null) for (int index = 0; index < routes.size() && first < 0; index++) {
            var route = routes.get(index);
            if (route.end().equals(turn.pos()) && route.side.getOpposite() == turn.side() && (chosen = offer(start, stack, request, min, Map.of(), route)) != null) first = index;
        }
        for (int index = 0; index < routes.size() && first < 0; index++)
            if ((chosen = offer(start, stack, request, min, Map.of(), routes.get(index))) != null) first = index;
        if (first < 0) return null;
        // Whoever comes after it goes next time. The list wraps around.
        var following = chosen;
        for (int step = 1; step < routes.size(); step++) {
            var after = offer(start, stack, request, min, Map.of(), routes.get((first + step) % routes.size()));
            if (after != null) {
                following = after;
                break;
            }
        }
        sorter.rrTarget = SidedBlockPos.get(following);
        return chosen;
    }

    /** The way back to where a stack came from, for when nothing else takes it. */
    public static IdlePathData home(LogisticalTransporterBase start, TransporterStack stack, Supplier<IdlePathData> original) {
        var routes = stack.homeLocation == null ? null : routes(start, stack.color, stack.homeLocation.immutable());
        if (routes == null || routes == WAITING) return original.get();
        for (var route : routes) {
            BlockEntity tile = WorldUtils.getTileEntity(start.getTileWorld(), route.end());
            if (tile != null && stands(start.getTransmitterNetwork(), stack, route) && TransporterUtils.canInsert(tile, stack.color, stack.itemStack, route.side, true))
                return new IdlePathData(new ArrayList<>(route.path), TransporterStack.Path.HOME);
        }
        stack.homeLocation = null;
        return original.get();
    }

    /** Whether a stack on the move has to wait before it can be sent somewhere else. It keeps its old way until then. */
    public static boolean waiting(LogisticalTransporterBase transporter, TransporterStack stack) {
        boolean waiting = stack.getPathType() != TransporterStack.Path.NONE && routes(transporter, stack.color, null) == WAITING;
        return waiting | (stack.homeLocation != null && routes(transporter, stack.color, stack.homeLocation.immutable()) == WAITING);
    }

    /** Whether the last attempt to send something ended only because its routes are still being worked out. */
    public static boolean waited() {
        boolean result = waited;
        waited = false;
        return result;
    }
}
