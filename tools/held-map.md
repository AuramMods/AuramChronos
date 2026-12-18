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

Next, count repeated seed and exact block coordinate tuples at the vanilla
biome calculation. The color hook offsets positions before the lookup.
The explorer code assumes a fixed height and fractional offsets, so its
answers cannot be substituted here. Compare a bounded inline geometry
cache first. Only test a worker if enough uncached coordinates can be
known before use. Keep every biome read, color hook and map change on the
server thread. No production change follows from these samples alone.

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
