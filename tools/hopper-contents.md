# Does the hopper need a stream to check five slots?

The installed `HopperBlockEntity.tryMoveItems` calls `isEmpty` on the
hopper itself. The transformed `RandomizableContainerBlockEntity.isEmpty`
unpacks loot, then calls `getItems().stream().allMatch(ItemStack::isEmpty)`.
The workshop profile attributed 45 of 2,348 server CPU samples to that
path, 40 through `AbstractPipeline.evaluate`. These are samples, not ms.

The smoke hook runs only for the registered vanilla workshop hoppers on
the server thread. `NATIVE` records vanilla's result. `CHECK` calls vanilla
once, then scans the slots and fails on a different answer. `DIRECT` unpacks
loot once and stops at the first nonempty slot. It keeps no stack references
between calls. Forge insert and extract, cooldowns, neighbor searches and
the hopper ticker still run. The test does not cover modded hoppers or
prove that replacing another mod's `isEmpty` hook is safe.

## Reproduce

From AuramChronos, build with Java 17 and set `pack` to Auram and `world`
to a stopped copy of the [dedicated fixture](https://github.com/AuramMods/Auram/blob/main/docs/CHRONOS_WORKSHOP.md#standalone-replay).
Use the same copy for both launches. The runner clones it for each run.

```bash
./gradlew clean build --no-daemon
series=$(mktemp -d)
run() {
    local name=$1 prop
    shift
    local args=()
    for prop in site=workshop areas=2 machines=0 villagers=0 drops=0 warmup=100 stagger=true "$@"; do
        args+=(--jvm="-Dlab.$prop")
    done
    python3 "$pack/scripts/chronos.py" "$PWD/build/libs/AuramChronos-1.0.0.jar" \
        --smoke "$PWD/build/libs/AuramChronos-1.0.0-smoke-test.jar" --run --java "$JAVA_HOME/bin/java" \
        --world "$world" --timeout 1200 --parent "$series" "${args[@]}" > "$series/$name.path"
}
run proof workshop=2 ticks=420 capture=32768 settled=false workshopReplay=true census=true \
    modes=off,apply0,apply0,off hopperContents=NATIVE,CHECK,DIRECT,NATIVE
proof=$(cat "$series/proof.path")
PYTHONPATH="$pack/scripts" python3 tools/hopper_contents.py "$proof"
run A workshop=192 ticks=380 capture=0 settled=true \
    modes=off,apply0,apply0,apply0,apply0,apply0,apply0,apply0,apply0 \
    hopperContents=NATIVE,NATIVE,DIRECT,NATIVE,DIRECT,NATIVE,NATIVE,DIRECT,NATIVE
PYTHONPATH="$pack/scripts" python3 tools/hopper_contents.py "$proof" "$(cat "$series/A.path")"
```

The proof checks the complete ordered station record against native.
The timing run turns off per-ticker timing and event capture. It retains
the same read counters in both arms. Window 0 is cold. Windows 1 and 2 warm
both paths. All later windows use production pickup and bottle reads with
zero workers. Compare windows 3 and 8 with 4 and 7. Windows 5 and 6 repeat
the native control. `savedMs` is native minus direct owner CPU per tick.
`driftMs` is the absolute difference between the two native pairs. Reverse
the scored pairs by swapping 3 with 4 and 7 with 8. Require positive savings
in all three launches, original, reversed, original, and median savings
above both 0.100 ms/t and median drift before considering a production test.

## December 18, 2026

Both dedicated launches used Auram build 2083 at `3230ad11d41f521c95db874ea1d41009a139dadd`,
Forge 47.4.10, Minecraft 1.20.1, Temurin 17.0.18 with 2 to 12 GiB, M4 Max,
16 cores, 128 GiB. Seed 104729, same stopped `level.dat` and Core 1.0.426
as the standalone replay. The proof also exported transformed classes with
`-Dmixin.debug.export=true -Dmixin.debug.export.filter=net.minecraft.world.level.block.entity.*`.

| Input | Revision or SHA-256 |
|---|---|
| Production source, unchanged since v1.0.0 | `e819ba152cd5db9a1e159762dedb5b69c3935e08` |
| `src/smokeTest` Git tree | `aff7cd142eb1a7e714d956ff0f7293cd6d96226c` |
| Production rebuild, all 149 entries match the release | `ad9d8267ff2ae23afd27438b6a8b23dd814a7e8cce84e655ac58a4edae6228a6` |
| Smoke jar | `21cd60d75bf9dbb9187625b579d42b8c2efe5f413e75fc5da64cd92a0fae20a2` |

All four proof windows matched on 15,120 station observations each. Of
3,452 reads, 1,592 returned empty. Every comparison in `CHECK` matched.
Each window completed 8 open, 16 unlocked, 8 unblocked and 212 feeding
transfers, 4 brews and 16 smelts.

The dense screen ran 3,456 stations. Each of the nine windows started
measurement with 4,992 feeding transfers and 384 smelts. Each then added
21,024 transfers, 384 brews and 1,152 smelts in 380 ticks. All had 295,584
hopper reads, 134,784 empty. Both logs show `ChronosContactProbe`,
`ChronosHopper` and `ChronosBottles` in the expected classes, with 626
loaded entries. The timing run had no other JVM in the six-second samples.

| Pair, 760 ticks each | Owner / elapsed / process ms per tick | Owner KiB/t | Peak heap MiB / GC ms | Full p50 / p95 / p99 / p99.9 / max ms | Read p95 µs |
|---|---|---:|---|---|---:|
| Native | 4.628 / 4.644 / 9.111 | 4,474 | 8,925 / 0 | 3.527 / 8.367 / 10.624 / 15.650 / 15.650 | 6.54 |
| Direct | 4.555 / 4.582 / 9.077 | 4,302 | 9,220 / 9 | 3.607 / 8.298 / 10.362 / 13.893 / 13.893 | 7.00 |
| Native control | 4.439 / 4.462 / 9.203 | 4,487 | 9,167 / 16 | 3.113 / 8.375 / 10.893 / 15.701 / 15.701 | 7.00 |

All pairs ran at about 20 TPS. No tick crossed 50 ms, including warm-up
windows. Cold p95 was 13.107 ms and the largest observed tick was 31.314 ms
in window 1. The loop saved 0.073 ms/t against one native pair but cost
0.116 ms/t against the other. That is inside the 0.189 ms/t control drift.
Keep the stream in production. This was one screen, not a replicated
comparison or a worker result. Only run the reverse and repeat if revisiting
this candidate.

Local output: `/private/tmp/chronos-4g.JgijtnQY/chronos-suaz3vty` for
proof and `chronos-hgvhg91e` alongside it for A. The parent holds
`A.checked.json`, `run.sh`, `proof.load`, `A.load` and the transformed
bytecode listings. For the CPU sample counts, follow the [profile workflow](README.md)
on `workshop/owner.jfr` and run `perf tree workshop/owner.jfr --thread
'^Server thread$' --focus 'Level.tickBlockEntities$' --depth 10 --min-pct 0.6 --max-lines 65`.
