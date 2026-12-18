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

For the next worker trial, record active play with new explorer maps.
`MapItem.update` on an existing map does not create a preview. Count new
previews separately in the [replay](https://github.com/AuramMods/Auram/blob/main/docs/CHRONOS_LAB.md#explorer-map-previews).
At the [lower-load median](https://github.com/AuramMods/Auram/blob/main/docs/CHRONOS_WORKSHOP.md#preview-repeat)
of 0.470 ms saved per preview, even two previews per second at 20 TPS
would save only 0.047 ms/tick on average. Test latency on the creation
tick against zero workers. Do not project that saving onto idle ticks.
