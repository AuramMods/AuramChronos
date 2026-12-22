# AuramChronos

Auram's opt-in simulation engine for Minecraft 1.20.1, Forge 47.4.10 and Java 17.
The engine is off by default. With the production jar from this checkout, add
`-Dauramchronos.engine=true` to the server or integrated client's Java arguments
and restart. Use a test world first. No lab jar is needed to play.

## Try it

Build here, then run the paired demo from the [Auram pack](https://github.com/AuramMods/Auram).
Use AuramCore 1.0.426 or newer in the pack. Older Core builds contain duplicate hooks.

```sh
./gradlew clean build --no-daemon
jar="$PWD/build/libs/AuramChronos-$(sed -n 's/^mod_version=//p' gradle.properties).jar"
java -cp "$jar" examples/Press.java
java -cp "$jar" examples/Relay.java
java -cp "$jar" examples/Bus.java
cd /path/to/Auram
python3 scripts/chronos.py "$jar" --demo
```

The demo uses Python 3.11+, Java 17, the pack's Forge libraries, and the matching
`-smoke-test.jar`. It runs the same inputs with the engine off and on, restarts a
copy of the saved world with the engine disabled, and prints the paths to the
`engine.html` inspector, `vanilla.json` and the all-mod `operations.json` ledger. See the
[lab guide](https://github.com/AuramMods/Auram/blob/main/docs/CHRONOS_LAB.md)
for prerequisites, client checks and how to read the report. The
[coverage matrix](ENGINE.md) records tested families and where they still call the host.

For manual play use only the production jar. Do not install the slim or smoke jar.
Workers default to half the reported processors, capped at four. Override with
`-Dauramchronos.workers=4`. Tracing is off unless you set `-Dauramchronos.capture=8192`
or enable it in game. Operators with permission level 2 can use:

| Command | Effect |
| --- | --- |
| `/chronos status` | Show the current dimension's scheduling counts, server queue and export status. |
| `/chronos family` | List exact switches. Try `/chronos family smelting false` or `true`. |
| `/chronos workers 0` | Compute inline. Use 1 for one worker or up to 32 for a pool. |
| `/chronos jobs 128` | Change the outstanding job limit, 1 to 4096. |
| `/chronos capture 8192` | Start a fresh bounded trace. Use 0 to stop, maximum 65536. |
| `/chronos inspect 20 0` | Inspect captured activity by chunk X and Z in the current dimension. |
| `/chronos export` | Write `chronos/<uuid>.json` in the game directory. Check status for completion. |
| `/chronos reset` | Clear the current run's counters and trace while retaining settings. |
| `/chronos off` | Settle and disable across dimensions. `/chronos engine true` resumes. |

Export before changing settings. Reconfiguration replaces the worker runtime and
clears its capture. To inspect an export run `python3 scripts/chronos_report.py
capture.json report.html` from the pack. To roll back, save and stop, then remove
the engine JVM flag. This restores the host list and original adapted tickers.
Keep the jar if content depends on the API. Authored blocks still run inline.
Saves store normal machine state, never queued work or offline progress.

## Who advances time?

`MachineEngine` replaces server block entity dispatch with `EventOrder`. Ready
entries retain their slots among ordinary tickers. Idle entries have subscriptions
but no per-turn callback or active clock. A running interval shares an eligibility
check with its chunk. Reads project only the turns earned so far, including the
current turn only after that slot. An input change closes the interval first.
Some effects, such as charging or callbacks, still need an ordered service each turn.

`PredictionLane` schedules detached production batches, spatial indexes for
busy intake sections, villager sensor orders and reusable navigation terrain.
Deadline, demand across links, distance and missed turns affect admission.
World access, recipe callbacks,
visibility, path selection and inventory mutations stay on the server. A late or
invalid answer costs one inline calculation, never a wait for the worker. A
blocked machine waits on its input, not on a thread. Neither a chunk boundary nor
a mod ID grants permission to run arbitrary game code in parallel.

## Author a machine

See the [port guide](https://github.com/AuramMods/Auram/blob/main/docs/CHRONOS_PORTING.md)
and [standalone consumer](examples/Press.java). Register a family in a Forge bus
`RegisterMachines` listener with `event.machines().register(SCHEMA,
Machines.block("example:press"), Machines.Source.AUTHORED, PRESS, new Fields())`.
Return no server ticker. For an existing ticker, wrap the original at its factory
with `Inputs.adapt(original)` and register `ADAPTED` instead.

1. Define a typed `Operations.Family` and its minimum clock, ports, observers,
   effects, wakes and stops. Map exact IDs and live classes with `Machines.Fields`.
   Use `variant` for siblings. A variant may require more hooks, never fewer.
2. Read and commit the current turn on the owner. Return `UNTIL_INPUT` for an
   idle machine, `NEXT_TURN` for an immediate service or `Interval.AtTime` for a
   calendar wake. For a stable run return `Evolution.until(deadline)`. Only its
   immutable anchor and pure model go to a worker. Compute the state at `through`
   from the anchor or a delta over `(from, through]`. Never capture the live block
   in the model. Its result consumer runs on the owner.
3. If ten steps are paid, consume one now and set the deadline nine turns ahead.
   The interval covers at most eight additional quiet turns. Emit output only
   on the next `commit`. Observe before reads with `Inputs.observe` and invalidate
   **before** writes with `Inputs.change`, including cached capability writes.
   Bind other resources with `Inputs.watch` in `subscribe`. Save normal fields.

For an operation selected by a neighbor, menu or scheduled tick, see the
[event-only relay](examples/Relay.java). Register a `Kind.BLOCK` key with
`Machines.Event.of`. In game, call `Inputs.dispatch(level, key, input)`
at the selected point. Run the original operation only if dispatch returns
false. The standalone example calls the resolved port directly. No clock is
installed, even when a duplicate notification produces no effect.

For a shared service, keep the host clock. [Bus.java](examples/Bus.java) uses
`Networks.Seat`, `PartPlan` and `Slots` to reuse a sparse selection until the
part, node, controller, configuration or generation changes. `BusPlans` uses
this pattern inside AE2's existing requests. No plan grants access to items,
reserves energy or commits a transfer. Disable `grid-automation` to use native
filter traversal, `grid-charge` for the charger or `thermal-process` for
metered processors. The engine remains off unless explicitly enabled.

`VanillaMachines`, `Thermal`, `Kitchen`, `Entangled`, `Quantum` and `EntityModels`
are production bindings. `NoTicker` is a Forge fixture, not counted as coverage.
The old idle, sleep, range and run dispatch experiments have been removed.
