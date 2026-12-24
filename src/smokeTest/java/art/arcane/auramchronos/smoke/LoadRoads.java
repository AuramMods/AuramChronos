package art.arcane.auramchronos.smoke;

import net.minecraft.server.level.ServerLevel;
import net.oxcodsnet.roadarchitect.storage.EdgeStorage;
import net.oxcodsnet.roadarchitect.storage.PathStorage;
import net.oxcodsnet.roadarchitect.storage.RoadGraphState;
import net.oxcodsnet.roadarchitect.util.KeyUtil;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Where RoadArchitect's plans stand. A road it calls finished has to have its path. */
final class LoadRoads {
    private LoadRoads() {}

    static Map<String, Integer> counts(ServerLevel world) {
        var counts = new TreeMap<String, Integer>();
        RoadGraphState.get(world).edges().allWithStatus().values().forEach(status -> counts.merge(status.name(), 1, Integer::sum));
        return counts;
    }

    static List<String> broken(ServerLevel world) {
        var paths = PathStorage.get(world);
        return RoadGraphState.get(world).edges().allWithStatus().entrySet().stream().filter(edge -> edge.getValue() == EdgeStorage.Status.SUCCESS).filter(edge -> {
            var ends = KeyUtil.parseEdgeKey(edge.getKey());
            var path = paths.getPath(ends[0], ends[1]);
            return path == null || path.isEmpty();
        }).map(edge -> "road " + edge.getKey() + " is finished without a path").toList();
    }
}
