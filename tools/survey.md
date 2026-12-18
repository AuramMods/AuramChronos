# Held map strips, December 18, 2026

Keep `survey` off by default. The first update of a scale-zero map on flat
ground can spend more CPU choosing biome coordinates than subsequent updates.
Chronos can calculate those coordinates once. A worker can also calculate
three strips while the owner paints the first. These are different savings:
the worker has nothing left to do on the next 419 updates in this replay.

## What the owner still does

The [earlier profile](held-map.md#where-the-time-went) found costly jitter
arithmetic inside a map color hook. The first 15,741 reads had no repeated
block positions. Adjacent blocks do share candidate corners. `SurfaceCorners`
reuses their offsets and evaluates the eight distances in vanilla order.
It stores the winning index, not the biome. An update observes real positions
before choosing this path. It never assumes the next column will be flat.
An unexpected height or location uses vanilla at that read. The owner still
queries the live biome source once, runs the color hook and writes the map.

The cache retains one sheet of up to four 4,096-byte strips per session.
Each build uses a private 680-int grid. The shared squared-offset tables
hold 8 × 1,024 doubles. With workers, at most three 8 KiB reservations per
plan compete for the existing bounded lane. The first strip is inline. At
each later use the owner checks the ticket once and computes inline if it
cannot use the answer. A changed origin, seed or session cannot reuse a
different sheet. See the [binding and bytecode assumptions](https://github.com/AuramMods/Auram/blob/main/docs/CHRONOS_PORTING.md#reuse-a-held-map-corner).

## Correctness

The [replay](README.md#compare-held-map-strips) uses two moving workshop
bases, a real integrated player, 144 stations and a fresh offhand map.
After 100 settling ticks each 420-tick window included three trips, eight
successful menu requests, 32 open, 64 unlocked, 32 unblocked and 816 feeding
transfers, 16 brews, 64 smoked items and 12 base smelts. That is 944 transfer
events in 420 ticks, about 45 per second at 20 TPS. No preview was requested.
The gameplay counters are not a new machine speed test. Machine sites were off.

The proof ran off, shadow with one worker, apply with 0/1/2/4 workers, off
again, then apply with one worker on an unsupported scale-2 map. Every
ordered position, source coordinate and image byte matched the [native
recording](held-map.md#geometry-replay-inputs) taken before this hook existed.
Timing comparisons use per-tick image hashes, not the binary recorder.

| Scale | Reads / distinct positions | First update | Selected in apply | SHA-256 of the ordered proof |
|---|---:|---:|---:|---|
| 0 | 444,281 / 16,341 | 15,741 | 437,916 | `87687e67c67fc6f589e4a44a3b345c23adc1853584cdd9284971986ca9e378fe` |
| 2 | 59,224 / 2,776 | 2,066 | 0 | `83834880b1a3fa3879d3a3cacf9a7ab004f36396d9bda635d2235b3e38f0a700` |

On first equip, 15,472 of 15,741 reads used the sheet. `Chronos-1` finished
the last three strips 1.220, 2.465 and 3.710 ms before the owner reached
them. Worker CPU was .625 ms. Two workers used two threads (.366 ms total
CPU), four used three (.383 ms). All nine answers were consumed. No pending
jobs, bytes, or dropped spans remained. Shadow checked the same 437,916
choices against an independent vanilla manager without replacing a live read.

The 39-test build includes 409,600 comparisons against the vanilla source
coordinates across five seeds, four origins and five heights. Plan tests
cover changing demand, incomplete scans, nested calls, stalled and failed
workers, out-of-order completion, capacity rejection, stale deadlines and
areas, expiry, close and unused tickets. Those forced failures are tests,
not extra successes in the gameplay measurements.

## Without the smoke jar

The [dedicated production check](https://github.com/AuramMods/Auram/blob/main/docs/CHRONOS_LAB.md#production-only-survey-check)
called the production map update six times with an unconnected player.
Chronos was off at tick 40. At tick 50 the owner used all three `Chronos-1`
answers, with 6.078, 11.159 and 16.297 ms to spare. All were due that same
tick. The five enabled calls selected 13,966, 14,093, 0, 0 and 14,093 corners
at center X 384, 384, 512, 512 and 384 respectively. Both calls at the
second center stayed native. The other calls reused only the first footprint.
This is a functional test on a copied workshop, not a timing comparison.

The same trace includes 247 empty and one occupied pickup query, plus
398 reused and two changed bottle checks. At tick 61 the hopper found the
item and the stand saw changed flags. The console returned exactly one carrot
in the adjacent barrel, a potion in slot zero, and Chronos off. All three
jobs completed, none were wasted, the lane drained and no spans dropped.
The exported `getBiome` method contained the two Chronos local hooks, final
masks 4, 2 and 1 and one source invocation, without the smoke probe.

Under the local root below see `chronos-dtux1vgs/console.log`, `lab.json`
inside that directory, `biome-prod.txt` in the root and the export
`chronos-dtux1vgs/chronos/f38c6a35-1558-4feb-93ab-db053096131b.json`
(SHA-256 `281c4783ffda2e28921704efb0b51f01b998f01da0a88007b6dc881f49e49d2a`).
The dedicated seed `level.dat` SHA-256 was
`114e3d29bb439a1e7db259cbf4dd8b2f78f86017c9954afeebf2f21aadc2ded7`.
The server used the production and Core jars listed below, no smoke jar,
and view and simulation distances 4. KubeJS supplied the test inputs.

## Timing design

Each JVM warmed off, inline and one worker. A and C then ran off, inline,
one, inline, inline, one, inline, off. B reversed the outside arms. Pair
windows 3/10, 4/9 and 5/8. The middle 6/7 pair repeats inline. Each arm
has 840 ticks and only two first equips. Configuring a window starts a
fresh session, including any worker startup. This measures a first use,
not repeated dispatch on an already warm pool. The two apply paths use
identical kernels, eligibility and cache rules. Timing disables capture,
geometry logging and profiling. The held-map and workshop probes still run.

The worker test requires positive first-update map CPU savings in all three
launches and a median above both .100 ms per equip and the absolute drift
between the two inline pairs. Check full ticks and total CPU separately.
`stripOwnerWallMs` includes submission, polling, validation, retirement and
inline fallback, but not every read or the rest of the map. No benefit can
be inferred from hit rate or strip wall time alone.

### Results without another game client

**Reusing coordinates helped on this flat route. One worker did not
reliably improve on inline.** The median saving after first equip was
.141 ms per update from the inline calculation. The worker did no new
work on those ticks. At first equip the worker saved a median .110 ms
inside the map method but lost in A. In C2 the apparent 2.040 ms gain was
smaller than the 2.066 ms drift: the two inline first calls took 9.961
and 5.824 ms. Keep both. The full equip tick took longer with one worker
in all three JVMs, by a median 1.957 ms.

Positive values are CPU saved, except for the absolute drift. First and
later columns measure only `MapItem.update`. Whole-window averages include
the server's other work. Compare each difference within the same JVM.

| JVM | First ms: off − inline / inline − one / drift | Later ms: off − inline / inline − one / drift | First tick owner ms: inline − one / drift | Whole window owner ms/t: off − inline / inline − one / drift |
|---|---:|---:|---:|---:|
| A | 1.269 / −.104 / .089 | .136 / −.002 / .001 | −2.057 / .419 | .198 / .097 / .207 |
| B2 | 1.200 / .110 / .091 | .141 / .006 / .005 | −2.169 / .299 | .078 / .045 / .283 |
| C2 | −.770 / 2.040 / 2.066 | .147 / .003 / .001 | .551 / 2.580 | .324 / .152 / .210 |

All 18 worker strips arrived in time. Per equip, workers used .405, .349
and .351 ms of CPU. The sum of the three queue intervals averaged .921,
.798 and .809 ms respectively. Those intervals overlap the owner, not
time it waited. The capture supplier returned the already detached inputs
in .25, .19 and .42 µs. Creating the inputs is part of strip wall time.
Unused worker CPU was zero. Mean owner wall time for all four strip
operations fell from .610 to .322, .458 to .294 and .470 to .281 ms.
This small local saving did not carry through to the equip tick. The
first dispatch starts a thread, but this comparison cannot isolate that
cost. CPU differences over the whole window did not clear the median
.210 ms/t control drift. Map allocation stayed within .3 KiB/t of off in
each launch. Process CPU includes the client. There was no TPS gain.

One-minute load ranged from 7.57–22.93, 5.09–15.50 and 5.77–9.90. The
15-second samples also showed an idle Gradle JVM during B2 and C2. All
264 menu requests opened. The slowest in each launch took 587.6, 547.8
and 866.3 ms including client scheduling. No scored tick exceeded 50 ms.
Even including warm-up windows, p95 stayed below 11.21 ms, but each first
off window **missed the 100 ms target** at tick 141 during travel and map
equip: 136.048, 140.517 and 137.198 ms. No GC or generation was recorded.
The traced proof also missed at that tick (200.174 ms). Its other ticks
over 50 ms were 661 (54.881 ms, 7 ms GC) and 3781–3782 (59.496 and
53.150 ms, native scale 2). No scored result explains away those spikes.

### Scored windows

Each row pools 840 ticks. `apply0` and `control` both use inline. `apply1`
uses one worker. Map wall time is the mean over all updates. Full tick
statistics use the original samples, not window percentiles. Process CPU
and TPS omit each window's first interval. B is shown separately from the
three-launch comparison because a second client started during it.

| JVM / arm | Map ms: first CPU / later CPU / wall | Owner / elapsed / process ms/t | Owner KiB/t / peak heap MiB / GC ms | Full ms: mean / p50 / p95 / p99 / p99.9 / max | >50 / >100 | TPS / read p95 µs / menu max ms |
|---|---:|---:|---:|---:|---:|---:|
| A off | 7.245 / 0.548 / 0.564 | 3.903 / 3.924 / 64.032 | 2323 / 10960 / 13 | 3.56 / 3.43 / 5.38 / 6.46 / 14.90 / 14.90 | 0 / 0 | 20.00 / 13.5 / 57.5 |
| A apply0 | 5.976 / 0.412 / 0.448 | 3.705 / 3.754 / 65.715 | 2324 / 10923 / 24 | 3.38 / 3.20 / 5.15 / 6.37 / 20.23 / 20.23 | 0 / 0 | 19.99 / 13.2 / 55.6 |
| A apply1 | 6.081 / 0.415 / 0.444 | 3.608 / 3.662 / 66.467 | 2315 / 10894 / 31 | 3.31 / 3.03 / 5.02 / 6.63 / 16.50 / 16.50 | 0 / 0 | 20.00 / 13.4 / 55.0 |
| A control | 5.888 / 0.414 / 0.429 | 3.498 / 3.510 / 70.979 | 2314 / 10867 / 4 | 3.13 / 2.87 / 4.87 / 5.93 / 11.21 / 11.21 | 0 / 0 | 20.00 / 13.8 / 102.4 |
| B2 apply1 | 5.416 / 0.398 / 0.415 | 3.902 / 3.948 / 72.672 | 2578 / 10790 / 26 | 3.56 / 3.36 / 5.47 / 7.15 / 13.80 / 13.80 | 0 / 0 | 20.00 / 12.8 / 52.9 |
| B2 apply0 | 5.526 / 0.403 / 0.413 | 3.947 / 3.998 / 78.635 | 2581 / 10871 / 28 | 3.61 / 3.34 / 5.74 / 7.22 / 19.01 / 19.01 | 0 / 0 | 20.00 / 13.6 / 52.5 |
| B2 off | 6.726 / 0.544 / 0.571 | 4.025 / 4.096 / 72.008 | 2568 / 10853 / 23 | 3.70 / 3.42 / 5.60 / 7.09 / 19.23 / 19.23 | 0 / 0 | 20.00 / 14.5 / 56.0 |
| B2 control | 5.434 / 0.398 / 0.408 | 3.664 / 3.721 / 78.138 | 2566 / 10869 / 28 | 3.30 / 3.03 / 5.08 / 6.00 / 12.14 / 12.14 | 0 / 0 | 20.00 / 13.5 / 98.1 |
| C2 off | 7.123 / 0.578 / 0.603 | 4.314 / 4.536 / 72.770 | 2461 / 10970 / 26 | 4.12 / 3.81 / 6.21 / 10.45 / 45.44 / 45.44 | 0 / 0 | 20.00 / 16.1 / 52.7 |
| C2 apply0 | 7.893 / 0.431 / 0.451 | 3.991 / 4.031 / 64.089 | 2464 / 10955 / 22 | 3.65 / 3.43 / 5.45 / 7.24 / 19.42 / 19.42 | 0 / 0 | 20.00 / 16.0 / 52.8 |
| C2 apply1 | 5.853 / 0.428 / 0.452 | 3.839 / 3.881 / 70.317 | 2456 / 10910 / 21 | 3.52 / 3.27 / 5.20 / 6.53 / 17.09 / 17.09 | 0 / 0 | 20.00 / 16.4 / 52.7 |
| C2 control | 5.827 / 0.430 / 0.448 | 3.780 / 3.811 / 84.157 | 2453 / 10874 / 22 | 3.42 / 3.13 / 5.29 / 6.35 / 13.23 / 13.23 | 0 / 0 | 20.00 / 15.9 / 118.2 |
| B apply1 | 6.432 / 0.497 / 0.542 | 4.924 / 5.142 / 83.481 | 2653 / 10926 / 48 | 4.67 / 4.16 / 7.71 / 14.72 / 24.56 / 24.56 | 0 / 0 | 20.00 / 20.4 / 53.1 |
| B apply0 | 6.398 / 0.462 / 0.481 | 4.377 / 4.434 / 82.783 | 2662 / 10842 / 8 | 4.02 / 3.66 / 6.32 / 8.98 / 22.82 / 22.82 | 0 / 0 | 20.00 / 18.2 / 53.0 |
| B off | 7.496 / 0.568 / 0.592 | 4.038 / 4.097 / 70.032 | 2647 / 10851 / 28 | 3.72 / 3.43 / 5.74 / 7.19 / 20.09 / 20.09 | 0 / 0 | 20.00 / 15.4 / 53.0 |
| B control | 6.590 / 0.444 / 0.467 | 3.987 / 4.090 / 85.550 | 2648 / 10851 / 29 | 3.68 / 3.32 / 5.59 / 8.15 / 19.46 / 19.46 | 0 / 0 | 20.00 / 16.9 / 114.5 |

### Competing client

A second game JVM appeared in the 15-second samples at 08:23:52 EST in B
and was last seen at 08:33:28 in C. Load averages ranged from 6.61 to
12.10 in B and 7.95 to 25.17 in C. Keep both launches separate. B passed
the gameplay checks. All six worker answers arrived, but the first update
cost .035 ms more than inline, with .192 ms drift. Full-window owner CPU
rose .547 ms/t, with .390 drift. The scored p95 went from 6.32 to 7.71 ms.
There was no scored tick above 50 ms. The first off window had a 143.345 ms
tick and the slowest menu took 648.8 ms.

C exited normally but failed interaction parity. Two off-window requests
at steps 120 and 160 returned `not-ready`. Only 86 of 88 menus opened.
That first window had ten ticks over 50 ms, including 312.193, 119.077
and 129.012 ms at ticks 141, 241 and 261. None recorded generation or GC.
The first spent 280.393 ms on the owner, including 229.665 ms in the map.
The other two used 15.131 and 14.638 ms of owner CPU. No other C window
exceeded 50 ms. Do not score C or infer the cause from load alone. B2
and C2 repeat the same orders without the competing game.

### Decision

Use zero workers to experiment with this site. A constant height over a
large scan and repeated reads on the same sheet favor this fixture. No
result here establishes a win on uneven terrain, a global improvement in
world ticks, or savings from running machine logic asynchronously. Off
uses the same instrumented build, so these trials cannot price the dormant
hook against a jar that lacks it. Before more worker changes, count new
eligible footprints per session in normal play. If they recur, compare
the first cold dispatch and later dispatches in one living pool against
the same inline path. Do not create extra maps to keep a worker busy.

## Replay inputs

- Apple M4 Max, 16 cores, 128 GiB, Temurin 17.0.18, G1, 2–12 GiB heap,
  hidden integrated client at 60 FPS cap, render and simulation distances 5.
  Flat stopped seed 104729, `level.dat` SHA-256
  `9bb0f1b37685d904877e175f0d460f17a10ea2c332ccea36729ca03d98e765fa`.
- Minecraft 1.20.1, Forge 47.4.10, Auram build 2083 at
  `3230ad11d41f521c95db874ea1d41009a139dadd`, 713 loaded entries.
  Core 1.0.426 SHA-256 `7f19a99df76e5b47cbdad54201aa736154560efa36acf9630e538dd5d8ee85f2`.
- Chronos source trees: `src/main` `4c7ea712b187524af319caec5bb3c51b3b37b5ac`,
  `src/smokeTest` `aff7cd142eb1a7e714d956ff0f7293cd6d96226c`,
  `src/test` `53163ceb78db5d86ecce06f23b9396face78bf77`.
  `./gradlew clean build --offline --no-daemon`. These are local builds,
  not the published 1.0.0 jars. Production SHA-256
  `1e4aa8d35a57f0303f6f7f768d2020b0e84106d9723e157892697b926ca90002`,
  smoke `301bf47ed018b2847758c26199dc650f403bbd4a4269ec80cb5bcb7160e808cd`.
- Local root `/private/tmp/chronos-4h.GHwSAeWG`. Use `proof2`, not the
  superseded `proof` build. Each integrated launch has `run.json`,
  `minecraft/` and a sibling `.load` sample log. See `proof2.final.json`
  and the `.visits` and `.checked.json` reports for A, B, B2 and C2. C's
  failure is in `C.driver.log`. The native reference is under
  `/private/tmp/chronos-4f.u9vlbqXk/proof/minecraft`.
  `biome2.txt` is the integrated transformed method. The proof
  also enabled `mixin.debug.export` filtered to `net.minecraft.world.level.biome.BiomeManager`.
