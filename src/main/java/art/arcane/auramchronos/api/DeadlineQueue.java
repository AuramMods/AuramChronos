package art.arcane.auramchronos.api;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;

public final class DeadlineQueue<Key, Value> {
    private final Map<Key, Integer> deadlines = new HashMap<>();
    private final TreeMap<Integer, Map<Key, Value>> buckets = new TreeMap<>();
    private final int capacity;
    private long preparedThrough = Long.MIN_VALUE;

    public DeadlineQueue(int capacity) {
        if (capacity <= 0) throw new IllegalArgumentException("Invalid notice capacity");
        this.capacity = capacity;
    }

    public boolean schedule(Key key, int due, Value notice) {
        if (due <= preparedThrough || size() >= capacity || deadlines.putIfAbsent(key, due) != null) return false;
        buckets.computeIfAbsent(due, ignored -> new LinkedHashMap<>()).put(key, notice);
        return true;
    }

    public Value remove(Key key) {
        Integer due = deadlines.remove(key);
        if (due == null) return null;
        var bucket = buckets.get(due);
        Value notice = bucket.remove(key);
        if (bucket.isEmpty()) buckets.remove(due);
        return notice;
    }

    public List<Value> endTick(int now, Consumer<Value> expire) {
        while (!buckets.isEmpty() && buckets.firstKey() <= now) {
            var expired = buckets.pollFirstEntry().getValue();
            expired.forEach((key, notice) -> {
                deadlines.remove(key);
                expire.accept(notice);
            });
        }
        if ((long) now + 1 <= preparedThrough) return List.of();
        preparedThrough = (long) now + 1;
        return !buckets.isEmpty() && buckets.firstKey() == preparedThrough
                ? List.copyOf(buckets.firstEntry().getValue().values()) : List.of();
    }

    public int size() { return deadlines.size(); }

    public void clear(Consumer<Value> expire) {
        buckets.values().forEach(bucket -> bucket.values().forEach(expire));
        buckets.clear();
        deadlines.clear();
        preparedThrough = Long.MIN_VALUE;
    }
}
