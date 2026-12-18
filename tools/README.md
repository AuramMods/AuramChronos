# Check which vanilla operations show up on the server

Run [server-demand.sql](server-demand.sql) through the Auram pack's
[perfkit](https://github.com/AuramMods/Auram/blob/main/performance/tools/README.md).
The query needs no Minecraft launch or Chronos instrumentation. It reads
the index, not the captures. Use one directory per workload under the
capture root. Keep the index and reports outside the captures.

From the AuramChronos root, set `pack` to the Auram checkout. Set
`AURAM_BENCHMARKS` to the parent of the capture directory. For example:

```sh
pack=/path/to/Auram
export AURAM_BENCHMARKS=/path/to/captures
capture=idle_capture_3
profile="$capture/server.sparkprofile"
work=$(mktemp -d)
perf() { "$pack/performance/perf" "$@" --db "$work/index.sqlite"; }
perf inventory
perf ingest --only "$profile"
perf report "$capture" --out "$work/report.md"
perf info "$profile"
perf sql -n 10000 -f csv "$(cat tools/server-demand.sql)" > "$work/demand.csv"
```

For another profile under the same root, set `capture` and `profile` again.
Reuse `work` and repeat from `inventory`. For example, set `capture=workshop`
and `profile=workshop/owner.jfr` for the workshop recording. The CSV covers all indexed Spark
and JFR CPU profiles with a `Server thread`, including integrated servers.
Do not count concurrent recordings of one session as independent trials.

The columns give inclusive sampled cost. Nested rows overlap: don't add
pickup to hopper, or entity lookup to selector. JFR samples are neither
milliseconds nor call counts. `not sampled` means no matching frame, not
zero calls. Check mapped names with `perf top` if a known operation is missing.

## What the existing captures support

The query above gave these `Server thread` results for three historical
integrated Spark CPU profiles. Each used a 4 ms sampling interval. These
are idle sessions, not a benchmark of the standalone release.

| Source | Ticks | Selector ms/tick | Entity lookup ms/tick | New preview |
|---|---:|---:|---:|---|
| #79 `idle_capture_2/server.sparkprofile` | 2,345 | 1.95821 | 0.76759 | Not sampled |
| #99 `idle_capture_3/server.sparkprofile` | 2,367 | 0.71990 | 0.62357 | Not sampled |
| #104 `idle_capture_3/repeat/server.sparkprofile` | 2,413 | 0.90676 | 0.69789 | Not sampled |

For a positive control, the [workshop](https://github.com/AuramMods/Auram/blob/main/docs/CHRONOS_WORKSHOP.md#census-calibration-and-remaining-costs)
JFR CPU profile #2 `workshop/owner.jfr` had 2,348 `Server thread` samples.
The same query found 663 in hopper ticks, including 248 in pickup, and
188 in brewing ticks, including 136 in the recipe check.

To inspect lookup cost in a Spark profile, run:

```sh
perf tree "$profile" --thread '^Server thread$' --per tick --focus 'EntityLookup.getEntities$' --depth 12
```

Health and scoreboard predicates read live entities. The inclusive cost
is not a budget for detached computation.

## Measure held maps separately from new previews

`MapItem.update` on an existing map does not create a preview. Count new
previews separately in the [replay](https://github.com/AuramMods/Auram/blob/main/docs/CHRONOS_LAB.md#explorer-map-previews).
At the [lower-load median](https://github.com/AuramMods/Auram/blob/main/docs/CHRONOS_WORKSHOP.md#preview-repeat)
of 0.470 ms saved per preview, even two previews per second at 20 TPS
would save only 0.047 ms/tick on average. Test latency on the creation
tick against zero workers. Do not project that saving onto idle ticks.

Build both jars from this checkout. Use the [integrated lab helper](https://github.com/AuramMods/Auram/blob/main/docs/CHRONOS_LAB.md#ground-navigation)
with a stopped, disposable `world` and an empty offhand. Run in Bash:

```bash
moving=(site=workshop interact=true areas=2 machines=2 villagers=0 drops=0
        ticks=420 warmup=100 capture=0 stagger=true settled=true workshop=8)
client_run held "${moving[@]}" modes=off,off,off,off,off,off,off,off,off \
    heldMap=none,0,2,none,0,2,2,0,none
PYTHONPATH="$pack/scripts" python3 "$chrono/tools/held_map.py" "$series/held/minecraft"
```

`lab.heldMap` takes a scale from 0 to 4 or `none` for each window. At the
first measured visit the smoke fixture equips a fresh blank map or leaves
the offhand empty. Normal inventory ticks paint it. The fixture never calls
`update` or `renderBiomePreviewMap` to create demand. Don't use `lab.mapInterval`
with this trial. The smoke probe times only the selected player's map and
counts all server-thread preview entries during measured ticks. Neither
probe ships in the production jar.

The report checks player travel, furnace menu responses, workshop output
and one native update per held tick. It shows the first call separately
and includes it in the overall mean. `map.cpuMs`, `map.wallMs` and
`map.ownerKiB` are per measured tick. `server.fullMs` is mean, p50, p95,
p99, p99.9 and max. The server totals also include setup on the equip tick.
The color hash helps locate changes but cannot prove pixel equality.

The [first integrated replay](held-map.md) recorded 2,520 updates and no
new previews. It also caught a 130 ms tick on the first scale 0 update.

## Check repeated biome calculations

Use the same `moving` array, `client_run` helper and stopped `world` as
above. Run one hidden client at a time. All production sites stay off.
`lab.mapGeometry` selects the smoke probe for each held map:

- `NATIVE` records the block position and the biome coordinates vanilla chose.
- `CHECK` also checks each repeated choice but leaves the calculation in place.
- `MEMO` reuses the corner on an exact hit. It still reads the live biome
  source at that point. It never caches a biome, color or map update.

First compare every coordinate and every pixel on both scales:

```bash
geometry() { PYTHONPATH="$pack/scripts" python3 "$chrono/tools/map_geometry.py" "$@"; }
client_run corners "${moving[@]}" modes=off,off,off,off,off,off \
    heldMap=0,0,0,2,2,2 mapProof=true mapGeometry=NATIVE,CHECK,MEMO,NATIVE,CHECK,MEMO
proof="$series/corners/minecraft"
geometry "$proof"
```

Each `*-geometry.bin` holds one pair of big-endian packed positions per
read, then 16,384 color bytes, for each tick in `*-held.json` order. The
32 MiB per-window proof buffer fails on overflow. Shorten the window rather
than dropping samples. Keep these files outside Git. The checker replays
the table against the native positions, including collisions, then compares
the other two streams byte for byte. Proof timings include recording costs.

For a scale 0 timing screen, omit `mapProof`:

```bash
client_run timingA "${moving[@]}" modes=off,off,off,off,off,off,off,off,off \
    heldMap=0,0,0,0,0,0,0,0,0 mapGeometry=NATIVE,MEMO,NATIVE,NATIVE,MEMO,NATIVE,NATIVE,MEMO,NATIVE
geometry "$proof" "$series/timingA/minecraft"
```

The checker compares the loaded builds, settings, actions, per-tick demand,
hit and collision counts and image hashes with the proof. Only the proof run
checks raw pixels. Timing windows 0 to 2 warm both paths. Windows 3 and 8
form one pair, 4 and 7 the other. Windows 5 and 6 give a second native pair.
Reverse the scored pairs by swapping the modes at 3 and 4, and at 7 and 8.
`savingsMs` is native minus memo per tick. `driftMs` is the absolute owner
CPU difference between the two native pairs. Full tick statistics include
travel and first use. See the [measured results](held-map.md#biome-geometry).

## Compare held map strips

Build the production and smoke jars together. Run the [coordinate proof](#check-repeated-biome-calculations)
first. Keep `proof`, `world`, `series`, `pack`, `chrono` and the `client_run`
helper from that recipe. Use Bash and distinct output names. Each client
must exit before the next one starts. Record competing game processes by
launch. The smoke geometry probe only observes native calls in this proof.
Leave it out of timing.

```bash
survey=(site=survey interact=true areas=2 machines=2 villagers=0 drops=0
        ticks=420 warmup=100 stagger=true settled=true workshop=8)
client_run survey-proof "${survey[@]}" capture=1024 mapProof=true \
    modes=off,shadow1,apply0,apply1,apply2,apply4,off,apply1 \
    heldMap=0,0,0,0,0,0,0,2 mapGeometry=NATIVE,NATIVE,NATIVE,NATIVE,NATIVE,NATIVE,NATIVE,NATIVE
checked="$series/survey-proof/minecraft"
check_survey() { PYTHONPATH="$pack/scripts" python3 -B "$chrono/tools/survey.py" "$proof" "$checked" "$@"; }
check_survey > "$series/survey-proof.json"
for trial in A B C; do
    order=off,apply0,apply1,off,apply0,apply1,apply0,apply0,apply1,apply0,off
    if [[ $trial == B ]]; then order=off,apply0,apply1,apply1,apply0,off,apply0,apply0,off,apply0,apply1; fi
    client_run "survey-$trial" "${survey[@]}" capture=0 modes="$order" heldMap=0,0,0,0,0,0,0,0,0,0,0 || break
    game="$series/survey-$trial/minecraft"
    python3 "$pack/scripts/chronos_compare.py" "$game" --verify-visits || break
    check_survey "$game" > "$series/survey-$trial.json" || break
done
```

The checker compares the ordered block and quart positions and all image
bytes in proof mode. Timing uses per-tick image hashes, machine completions,
travel, menu opens, selected counts and lane accounting. `arms` pools original
ticks from matched windows. `differencesMs` uses off minus inline, inline
minus one worker and the absolute difference between two inline pairs.
Compare `map_firstCpuMs` for the first equip, `map_subsequentCpuMs` for the
next 419 updates and `owner` for the entire server window. A strip is not
one map update. See the [measurements and limits](survey.md).

## Check a hopper's own inventory

[Hopper contents](hopper-contents.md) compares the native emptiness test
with a loop over the same live slots. This is a separate question from
whether a hopper can insert into a blocked barrel. Neither change ships
in the production jar. Use the [replay checker](hopper_contents.py) to
compare a timing run with a traced proof.
