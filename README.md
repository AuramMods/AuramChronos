# AuramChronos

Opt-in server tick experiments for Auram, Minecraft 1.20.1, Forge 47.4.10 and
Java 17. AuramChronos owns the `/chronos` commands, Forge subscribers, mixins,
operation API and replay fixtures previously in AuramCore. The production mod
loads through Forge without calling Core. If Core is installed, use 1.0.426 or
newer. Earlier builds include their own copy of the hooks.

## Build and run

Run `./gradlew clean build --no-daemon` to test and build. Install only
`build/libs/AuramChronos-<version>.jar`. It includes MixinExtras. The slim jar
is not the release artifact. The separate `-smoke-test.jar` creates disposable
workloads and belongs only in the [pack lab](https://github.com/AuramMods/Auram/blob/main/docs/CHRONOS_LAB.md).

Chronos starts off. An operator can run `/chronos status`, `/chronos observe`,
`/chronos export` and `/chronos off`. Use the lab before enabling individual
sites. Workers compute from immutable inputs. The server thread validates each
ready answer at the native call site and runs the synchronous path on a miss.
No worker ticks a world or commits an inventory change.

## Event engine (source builds, disposable worlds)

Start Forge with `-Dauramchronos.engine=true`. `/chronos engine false` settles
the current state and returns control to ordinary tickers. `/chronos engine true`
enrolls machines on their next authorized visit. `/chronos status` reports
the current dimension's event counts separately from older site experiments.
`scheduled` includes input subscriptions; `advancingChunks` only includes
chunks with running intervals or observable transfer clocks. Removing the flag
restores the original list.

Run the pack's `scripts/chronos.py` with the two matching jars, `--run`,
`--jvm=-Dauramchronos.engine=true --jvm=-Dlab.engine=true` for a paired
off/on replay. `--minimal` isolates Forge from the pack. See [engine progress](ENGINE.md)
for what this actually exercises. This does not enable the engine in the pack.

## Author a machine

Compile against the production jar and register a family from a Forge bus
`RegisterMachines` listener. Call `event.machines().register(SCHEMA,
Machines.block("example:press"), Machines.Source.AUTHORED, PRESS, new Fields())`.
Return no server ticker from the block. Chronos supplies the ordered slot.
With the event engine disabled the same transition runs once per eligible
turn, so an authored block need not implement a second simulation.
For an existing ticker, return `Inputs.adapt(original)` at the ticker factory
and use `ADAPTED`. Unrecognized wrappers, types and IDs retain their ticker.

1. A `Family` pairs immutable input and action types with a deterministic
   function. Declare the clock, ports, observers, effects, wakes and stops.
   Use `variant` with the same family and a new exact binding for each sibling.
   Variant requirements add to those of the parent. `resolve` reports conflicts,
   schema errors, cycles and missing hooks by key, not for the whole catalog.
2. Implement `Machines.Fields`. Read live inputs on the owner. In `commit`,
   apply exactly this turn and choose `UNTIL_INPUT`, `NEXT_TURN`,
   `new Interval.AtTime(gameTime)` or `Interval.after(turns, advance)`.
   `advance` receives **additional quiet turns**, never the boundary turn.
   With 10 turns of energy at start, consume one now, schedule 9 ahead,
   advance at most 8 in total and produce on the next `commit`. Only advance
   local fields here. Use `reject` only for a turn the original ticker must own.
3. Call `Inputs.observe(machine)` before reading lazy fields and
   `Inputs.change(machine)` **before** writes, including cached handler writes.
   `subscribe` can watch mutable stacks and block positions and attach cleanup
   to the handle. The engine projects before normal block entity serialization
   and retires intervals on replacement, unload, reload and mode changes.
   Store ordinary game state, not the handle or a future timestamp.

Run `java -cp build/libs/AuramChronos-1.0.0.jar examples/Press.java` with JDK 17
to exercise a separate consumer without Forge or internal imports. It models
local energy only. `NoTicker` in the smoke jar tests actual event registration
and wakeup without an old ticker. `VanillaMachines` shows the adapted path.

In source builds, `/chronos apply ground` scans only the neighbors it needs
on the server thread, even with workers available to other sites. The 1.0.0
release instead switches to whole terrain tables when you enable workers.
To reproduce that experiment, use `/chronos ground-memo true`. To stage only
busy tiles, start a fresh session with `/chronos off`, then `apply ground`,
`workers 1` and `ground-burst true`. Both experiments can hold shared slots
between searches. Leave them off when testing other worker jobs.

The source-only [idle body replay](https://github.com/AuramMods/Auram/blob/main/docs/CHRONOS_LAB.md#idle-body-replay)
tests `/chronos apply campfire` and `/chronos apply standby`. Each guard reads
the current state at every normal visit. It can omit an empty cooking loop,
finished cooldown or quiet fully fueled brewing stand body. It never removes
the visit, predicts a later wake or offloads a live ticker. Keep these sites
off outside the lab. Global apply leaves them off.

The [bound dispatch experiment](https://github.com/AuramMods/Auram/blob/main/docs/CHRONOS_LAB.md#bound-dispatch-replay)
also requires `-Dauramchronos.dispatch=true` at startup and `/chronos apply dispatch`.
With the matching guard enabled, a quiet stand or a lit campfire with an
unchanged empty inventory can bypass the bound ticker. Minecraft still
visits the wrapper. `/chronos off dispatch` restores bound calls. Use
`/chronos off` to disable all sites and restart without the JVM flag to
restore vanilla campfire lists. This experiment is not in the 1.0.0 release.

The [sleep experiment](https://github.com/AuramMods/Auram/blob/main/docs/CHRONOS_LAB.md#sleep-and-wake-replay)
adds `-Dauramchronos.sleep=true` alongside the dispatch flag. Run `/chronos apply campfire`,
`/chronos apply dispatch` and `/chronos apply sleep` on a disposable server.
`TickOrder` skips an empty lit regular campfire until its slots change.
`/chronos apply shulker` lets a settled uncolored vanilla box sleep until
its lid needs a tick. A hopper can still fill it. An earlier machine can
wake either ticker for its normal turn in the same tick. Removing a ticker
through the server iterator leaves unrelated sleepers alone. Reordering
the list or changing sessions discards the sleep proofs. Other readers
still see the whole list. Stands and unlit fires never park.
`/chronos off sleep` restores visits. Restart without both flags to restore
the original list classes.

To isolate one rule, use `/chronos off sleep` then `/chronos apply sleep campfire`.
Add `/chronos apply sleep shulker` or remove only that rule with
`/chronos off sleep shulker`. `detector` works the same way for clocked wakes.
These commands change which families may park, not their guards or dispatch.
`/chronos apply sleep` selects all three. `/chronos status` reports `sleepSites`.
Changing the selection starts a fresh session, so every ticker earns its ticket
again. See the [family comparison](https://github.com/AuramMods/Auram/blob/main/docs/CHRONOS_LAB.md#isolate-sleep-by-family).
This is a source-only scheduling experiment, not a recommendation to enable it.

The [range experiment](https://github.com/AuramMods/Auram/blob/main/docs/CHRONOS_LAB.md#share-an-inactive-chunk-decision)
uses `-Dauramchronos.range=true` and `/chronos apply range`. It groups checks
only after Minecraft denies a turn. Add `-Dauramchronos.runs=true` to cache
group membership. Without sleep, a pass with no eligible denials returns the
level to its normal iterator. The first new denial requests grouping on the
next pass. No active machine loses a turn. Keep this off outside the lab.
Use `/chronos off range` to stop grouping.

## Continue development here

Start in `src/main/java/art/arcane/auramchronos/`. The `api` package defines
typed operations, the bounded prediction lane and topology. Keep Minecraft
bindings and mixins here, with differential tests in `src/test` and disposable
fixtures in `src/smokeTest`. See the [porting guide](https://github.com/AuramMods/Auram/blob/main/docs/CHRONOS_PORTING.md)
and [Phase 4 measurements](https://github.com/AuramMods/Auram/blob/main/docs/CHRONOS_WORKSHOP.md).
The Auram repository holds the full-pack runners, reports and historical data.

The [standalone replay](https://github.com/AuramMods/Auram/blob/main/docs/CHRONOS_WORKSHOP.md#standalone-replay)
matched the dedicated and integrated machine observations. The worker
replay also consumed item orders computed on one, two and four workers.
These checks establish correctness for the recorded cases, not a speedup.

The [blocked barrel comparison](https://github.com/AuramMods/Auram/blob/main/docs/CHRONOS_LAB.md#blocked-barrel-scan)
uses `src/smokeTest` only. It tests direct slot traversal after Forge declines
an insertion. There is no production `slots` mode or cached inventory result.

The [held map experiment](tools/survey.md) targets repeated biome arithmetic
on level terrain, not explorer previews. Try `/chronos apply survey` and
`/chronos workers 0` on a disposable server. Compare `workers 1` on a fresh
map with the same coverage. Each configuration change starts a new session.
Use `/chronos off` when finished. The site is excluded from global apply.

1. **Phase 4, measure ordinary play.** [Check server profiles for candidate work](tools/README.md)
   before adding a worker. Use the [moving player comparison](https://github.com/AuramMods/Auram/blob/main/docs/CHRONOS_LAB.md#moving-player-and-furnace-menus)
   for machine changes. Hopper pickup reuses the shape, not the entity search.
   Brewing stands reuse unchanged bottle flags, not the recipe decision.
   For worker changes, first measure how often a costly, independent operation
   occurs in a real workload. Compare one worker with the best inline path,
   including copying, misses and validation. Keep both experiments opt-in.
2. **Phase 5, one vanilla machine.** Prove a bounded quiet interval in shadow.
   Stop before fuel, completion, transfer, callback or any earlier observation.
   Test two changes in one tick, cached inventory access, save and unload.
   Keep ticking normally wherever an observer cannot be accounted for.
3. **Buffered mod machines.** Port one audited operation using the existing
   registration API. Spend only the machine's internal buffer. Ask a neighbor
   for energy only on the server thread at the original call.
4. **Shared networks and bridges.** Track the service and both endpoint
   revisions, including replacement and disconnect. Test cross-dimensional
   links without loading remote chunks. A dependency declaration never grants
   permission to move items, energy or live world ticks onto a worker.
