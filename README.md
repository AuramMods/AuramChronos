# AuramChronos

Moves heavy server decisions to worker threads, so factories stop slowing down
digging and mobs. For Minecraft 1.20.1, Forge 47.4.10 and Java 17.

## Play

Run **`/chronos on`** in your world. That is the whole setup.
Use **`/chronos off`** to settle earned progress and return to normal ticking.
Both choices persist for this world across dimensions and restarts. New worlds
start off. Server operators and the singleplayer host can change these settings.

- `/chronos` shows the current state and a clickable switch.
- `/chronos workers 4` sets the worker count for this world, even while off.
  The default is half the reported processors. Choose 1–32, or 0 to run
  everything on the server thread.

No JVM argument is required. Existing `-Dauramchronos.engine=true` and
`-Dauramchronos.workers=N` provide defaults until a setting is saved.
For a cold start with adapters bypassed, `-Dauramchronos.engine=false`
overrides saved settings and disables live switching until removed.
Authored blocks still run inline. Machine saves contain no queued work.

## Developer replay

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

### Diagnostics

Permission level 2 is required for `/chronosdebug`. Use `status` for clocks
and counters, `family` for switches and `jobs 128` for the queue limit.
For example, `/chronosdebug family thermal-process false` returns the metered
processors to Thermal. Use `true` to restore them.

Start a trace with `/chronosdebug capture 8192`, inspect a chunk with
`/chronosdebug inspect 20 0`, then run `/chronosdebug export` and check
`/chronosdebug status` for the file. Render it from the pack with
`python3 scripts/chronos_report.py capture.json report.html`.
Export before changing settings or running `/chronosdebug reset`.
Tracing defaults to off. The maximum is 65,536 records.

## Who advances time?

`MachineEngine` replaces server block entity dispatch with `EventOrder`. Ready
entries retain their slots among ordinary tickers. Idle entries have subscriptions
but no per-turn callback or active clock. A running interval shares an eligibility
check with its chunk. Reads project only the turns earned so far, including the
current turn only after that slot. An input change closes the interval first.
Some effects, such as charging or callbacks, still need an ordered service each turn.

Searches run on workers through `PredictionLane`: mob routes, nearby targets,
Thermal recipes and run planning, AE2 transfer choices, the ways through
Mekanism's item transporters, recipe lookup for NuclearCraft and Ender IO, and
places for natural spawning. The server also no longer waits for RoadArchitect. The server
copies the inputs, continues, and applies the answer after checking it still
fits. A machine whose answer is late waits. It is never worked out on the
server thread instead. One worker is always kept free of factory work for
players and the mobs near them. World access, chance rolls, transfers and
callbacks stay on the server.

Some searches are not moved but avoided. A live index knows who is in each world
by type and tag, and small patches for other mods ask the cheap question first.
[Searches that no longer happen](ENGINE.md#searches-that-no-longer-happen) lists them.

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

To move a search to workers, declare the family `Operations.Pace.PATIENT` and
answer `Fields.step`, `read`, `holds` and `commit`. See `ThermalStep` and the
port guide.

`VanillaMachines`, `Thermal`, `Kitchen`, `Entangled` and `Quantum` are
production bindings. `NoTicker` is a Forge fixture, not counted as coverage.
The old idle, sleep, range and run dispatch experiments have been removed.
