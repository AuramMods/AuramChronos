# Held map cost in a moving workshop

Holding a map did not exercise the explorer preview worker. In one Auram
launch on December 18, 2026, the player held a fresh map for 2,520 ticks.
The server ran `MapItem.update` 2,520 times and `renderBiomePreviewMap`
zero times across all 3,780 measured ticks. The player did not trade for
explorer maps. This says nothing about preview demand during trading.

## What ran

Use the [held map replay](README.md#measure-held-maps-separately-from-new-previews).
All nine windows ran with Chronos off. Each had 100 settling ticks followed
by 420 measured ticks, including the first teleport and any map equip.
The first three windows introduced each condition. The last six repeated
them in mirrored order. One server JVM ran inside the hidden client.

Each window had 144 stations, three trips and eight successful menu opens.
The open, locked, blocked and feeding rows completed 32, 64, 32 and 816
transfers respectively. Each window also had 16 brews, 64 smoked items and
12 base smelts. The three scale 0 maps ended with 16,384 painted pixels and
hash `1902175057`. All scale 2 maps had 2,768 and `-11465903`. These are
final image checks, not a comparison of every pixel or side effect.

The first four timing columns measure only the held map call on the server
thread. CPU and elapsed are means in ms per measured tick. Allocation is
KiB per measured tick. Server p95 and max use the full tick in ms.

| Window | Scale | CPU | Elapsed | First CPU ms | KiB | Server p95 | Server max |
|---:|---:|---:|---:|---:|---:|---:|---:|
| 0 | None | 0 | 0 | n/a | 0 | 8.511 | 37.125 |
| 1 | 0 | 0.879 | 0.884 | 100.407 | 1520.5 | 7.664 | 129.768 |
| 2 | 2 | 0.442 | 0.587 | 32.049 | 463.2 | 7.098 | 68.258 |
| 3 | None | 0 | 0 | n/a | 0 | 5.507 | 9.651 |
| 4 | 0 | 0.773 | 0.804 | 36.527 | 1617.6 | 11.911 | 60.693 |
| 5 | 2 | 0.302 | 0.303 | 3.713 | 409.2 | 5.691 | 13.786 |
| 6 | 2 | 0.295 | 0.314 | 3.337 | 409.2 | 5.168 | 16.245 |
| 7 | 0 | 0.609 | 0.644 | 8.020 | 1557.9 | 5.123 | 23.850 |
| 8 | None | 0 | 0 | n/a | 0 | 4.101 | 4.709 |

Ticks 661, 1181, 1182 and 2221 exceeded 50 ms. None recorded GC or
generation. Tick 661 exceeded the 100 ms target. Its first scale 0 update
took 100.934 ms elapsed. The tick also included a teleport and equip.
The first client menu took 555.888 ms. The slowest in window 7 took
145.918 ms. Neither number measures a server tick.

After the first call in each window, scale 0 still used 0.688 and 0.591 ms
CPU per tick in windows 4 and 7. Scale 2 used 0.294 and 0.287 in 5 and 6.
Whole-server owner CPU in the two later no-map controls fell from 3.871 to
2.774 ms per tick. That drift exceeds the measured map cost. Do not infer
a net speedup from this launch. The probe and profiler also add overhead.

## Where the time went

To repeat the profile, set `pid` to the lab Java child of `chronos_client.py`
and `AURAM_BENCHMARKS` to an absolute scratch directory. Create its `A`
subdirectory before starting. In another terminal, once `3-off-ticks.json`
appears, run:

```bash
"${java17%/*}/jcmd" "$pid" JFR.start settings=profile duration=103s \
    filename="$AURAM_BENCHMARKS/A/owner.jfr" 'jdk.ExecutionSample#period=2ms'
```

After recording, run the [perfkit recipe](README.md#check-which-vanilla-operations-show-up-on-the-server)
with `capture=A` and `profile=A/owner.jfr`, then run:

```bash
perf tree "$profile" --thread '^Server thread$' --focus 'MapItem.update$' \
    --depth 16 --min-pct 0.3 --max-lines 80
```

Source #1 `A/owner.jfr` covered parts of windows 4 through 7, including
settling time. Of 932 server thread CPU samples in 103.018 seconds, 200
included `MapItem.update`. The Supplementaries custom color hook appeared
in 95 of those stacks. Its `markColored` path included 63 samples in
`BiomeManager.getBiome`, 43 in `getFiddledDistance` and 8 in the live
`getNoiseBiome` lookup. `Multisets.copyHighestCountFirst` accounted for
19 samples directly under the vanilla update and 13 under the color hook.
These are inclusive samples. Nested frames overlap.

The color hook offsets positions before the lookup. Explorer preview code
assumes a fixed height and fractional offsets. The [follow-up](#biome-geometry)
therefore measured the actual block positions at `BiomeManager.getBiome`.

## Replay inputs

- M4 Max, 16 cores, 128 GiB, Temurin 17.0.18, G1, 2 to 12 GiB heap,
  60 FPS cap, render and simulation distance 5. No second game JVM appeared
  in the 15-second samples. One-minute load ranged from 4.30 to 8.49.
- Auram build 2083 at `3230ad11d41f521c95db874ea1d41009a139dadd`, Forge
  47.4.10, Minecraft 1.20.1, 713 loaded entries. Flat seed `104729`.
- Chronos source base `d16c56a427c5741cc990cb2e0b9460c89dbc51cf` with
  `src/smokeTest` tree `e90957f6a366204214c7bcd3df26e9fb09547f06`.
  All 149 production archive entries matched the published 1.0.0 jar.
- Local raw root `/private/tmp/chronos-4e.PmkJFTFz`. See `A/run.json`,
  `A/minecraft/*-held.json`, `A.json`, `A.load` and `profiles/A/analysis`.

| Artifact | SHA-256 |
|---|---|
| Seed `level.dat` | `9bb0f1b37685d904877e175f0d460f17a10ea2c332ccea36729ca03d98e765fa` |
| Core 1.0.426 | `7f19a99df76e5b47cbdad54201aa736154560efa36acf9630e538dd5d8ee85f2` |
| Chronos 1.0.0 rebuild | `614e5c93dc946b6bdbb7c41122615e716d4366a9d2f71928cdb76dac748d9fc2` |
| Smoke fixture | `b7886e9e98b15a8541e0ea887fe9faa165593b0051a3fc9d6431be40a2b035b0` |
| `profiles/A/owner.jfr` | `15cbb2f536ff057eba18fa0fdeae21f0f73b8985ab87ca8f0b5b14aea8b36a7c` |

## Biome geometry

The [smoke comparison](README.md#check-repeated-biome-calculations) found
no repeated positions **within** a tick. Almost all the repeats came on
later ticks. Discarding a table at the end of each tick would lose every hit.

Each window bound one table to a fresh held map and its exact vanilla
`BiomeManager` with a fixed zoom seed. Its 16,384 slots use the low seven
bits of each scaled horizontal coordinate. Each slot stores the full packed
block position, including height, and one byte identifying the chosen corner.
The arrays cost 144 KiB in every arm, including native. An empty slot or a
different key takes the native path. On a hit the probe reconstructs the
three quart coordinates and still calls the live biome source. It does not
move the color hook, biome access or map writes off the server thread.

Six windows ran in the order native, check, memo at scale 0 and then at
scale 2. For each scale all three ordered input and output coordinate streams
and all 420 images matched byte for byte. Replaying the native coordinates
also reproduced every tick's hit and collision counts. Results per map:

| Scale | Reads | Unique positions | Memo hits | Slot conflicts | Equip misses | Later misses | Later ticks with misses |
|---|---:|---:|---:|---:|---:|---:|---:|
| 0 | 444,281 | 16,341 | 427,940 | 0 | 15,741 | 600 | 12 |
| 2 | 59,224 | 2,776 | 56,440 | 16 | 2,066 | 718 | 9 |

At scale 2, eight previously seen positions missed after eviction. The
other eight conflicts were first visits to occupied slots. At scale 0, 323
of the 600 later misses occurred on travel ticks. At scale 2 the count was
148 of 718. The fixture equips the map on its first update tick, so there
is no earlier held-map request to dispatch. Even a perfect worker after
equip could replace only 1.43 or 1.71 remaining calculations per tick on
average. This is not a reason to submit worker jobs. The trace does not
establish how often positions repeat on a long journey across new terrain.

The instrumented proof had three ticks over 50 ms. Tick 141 took 182.530 ms
on first equip, with 104.661 ms of map CPU. Ticks 1701 and 1702 took 74.713
and 55.310 ms on the first two scale 2 updates. Tick 1701 recorded 4 ms of
GC. None recorded generation. The proof is not a timing comparison.

### Scale 0 timing screen

One separate launch repeated scale 0 without the binary recorder. Each of
the nine windows matched the proof's update counts, image hashes, travel,
machine actions and menus. All 72 menus opened. No preview ran. The first
three windows warmed native, memo and native. The table pools 840 measured
ticks per pair. CPU and elapsed times are ms per tick. Full tick times are
ms, with p99.9 equal to max at this sample size.

| Windows | Path | Map CPU | Owner CPU | Elapsed | Full mean | p50 | p95 | p99 | Max | Slowest menu ms |
|---|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 3, 8 | Native | 0.575 | 4.384 | 4.455 | 4.036 | 3.836 | 6.143 | 9.170 | 17.944 | 52.374 |
| 4, 7 | Memo | 0.407 | 4.190 | 4.239 | 3.784 | 3.525 | 5.597 | 6.843 | 27.196 | 103.278 |
| 5, 6 | Native control | 0.578 | 4.296 | 4.370 | 3.918 | 3.585 | 5.691 | 8.462 | 17.997 | 52.782 |

The map call used 0.168 ms less CPU with memo. The owner difference of
0.193 ms exceeded the 0.100 ms screen and 0.087 ms between native pairs.
But owner CPU fell from 5.114 to 3.653 ms between native windows 3 and 8.
The maximum rose to 27.196 ms in the memo pair. Only 0.366 ms of that tick
was in the map call. The slower menu was in a different window. A single
launch cannot establish that either increase came from the cache.

| Path | Process CPU ms/tick | Owner KiB/tick | Peak heap MiB | GC ms | TPS |
|---|---:|---:|---:|---:|---:|
| Native | 75.98 | 2,488 | 10,836 | 22 | 20.002 |
| Memo | 86.75 | 2,494 | 10,834 | 28 | 20.000 |
| Native control | 88.12 | 2,479 | 10,864 | 30 | 20.001 |

Process CPU includes the client. No scored tick exceeded 50 ms. Two warmup
windows did: first equip took 143.822 ms in window 0 and 54.750 ms in
window 1. Map CPU was 97.818 and 29.268 ms. Neither tick recorded GC or
generation. The cold run still missed the 100 ms target.

Keep this exact-position memo in the smoke jar. The later [survey trial](survey.md)
shares geometry between different positions instead. Both paths here include
probe overhead and the same table allocation. Neither represents
uninstrumented production. To assess a
future inline change, reverse the scored pairs in another launch and repeat
the original order in a third. Include an ordinary no-map control, changing
heights, travel over new terrain, multiple maps and lifecycle checks before
considering a production hook. The screen establishes no machine or worker
speedup and does not address first-use latency.

### Geometry replay inputs

Same pack, Core, hardware, Java, settings and stopped seed as the [demand
run](#replay-inputs). Both launches loaded 713 entries. The 15-second samples
showed no competing game JVM. One-minute load ranged from 4.96 to 11.23 in
proof and 5.16 to 10.21 in timing. No profiler ran. `ChronosMapProbe` and
`ChronosGeometryProbe` applied to `MapItem` and `BiomeManager` respectively.

- Chronos base `c5c5a1fd0e008956c3e845f7b5e42237342f8628`, `src/smokeTest`
  tree `51304cafa6509bf7dc88298d37b643211f698a11`. All 149 production
  archive entries matched the 1.0.0 release.
- Local root `/private/tmp/chronos-4f.u9vlbqXk`. Raw `proof/minecraft` and
  `A/minecraft`, plus each launch's `run.json`. Reports `proof-geometry.json`
  and `A-geometry.json`. Reproduce with the commands in the [probe guide](README.md#check-repeated-biome-calculations).

| Artifact | SHA-256 |
|---|---|
| Chronos 1.0.0 rebuild | `8ea4219a0cbdbb22f97defbd4a81758fc4da996cfaf85dd5e0745074db1c3a27` |
| Smoke fixture | `65ee544118edf899c44383ec92e34d6a7d7719bcc78ab3143ecd6034bd177ac1` |
| Scale 0 proof, each mode | `87687e67c67fc6f589e4a44a3b345c23adc1853584cdd9284971986ca9e378fe` |
| Scale 2 proof, each mode | `83834880b1a3fa3879d3a3cacf9a7ab004f36396d9bda635d2235b3e38f0a700` |
