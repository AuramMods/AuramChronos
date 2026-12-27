# Simulation engine progress

Run the pack's `scripts/chronos.py <production-jar> --demo` with the matching
smoke jar beside it. It writes `vanilla.json`, `operations.json` and `engine.html` in the first
server directory. See the [lab guide](https://github.com/AuramMods/Auram/blob/main/docs/CHRONOS_LAB.md)
for the minimal Forge comparison. The engine stays opt-in.

## Decisions on workers

Each row is a search that used to run on the server thread. With one worker or
more it runs only on workers. The server copies the inputs and checks the answer
before using it. `route.native`, `recipe.native` and `late.*` in
`/chronosdebug status` show what stayed native and what each family costs.

| Family | Hook | Kept on the server | Not covered |
| --- | --- | --- | --- |
| Mob routes (`route`) | `PathNavigation.createPath`. The game's `PathFinder` runs over copied sections with a stand-in mob. `DeferredPath` continues the old route until the answer fills it in. | Movement, checking the ground along the route, retry after a change (three tries) | Mods with their own `PathFinder` or evaluator state, Sable ship paths, Cubism edges, Adapt climbers. Listed by class. |
| Targets and senses (`sight`) | `NearestAttackableTargetGoal`, any `TargetGoal` or `AvoidEntityGoal` from any mod, and the nearest-entity and nearest-item sensors. One copy of the crowd per turn. | Line of sight and each mob's own rules, nearest first | Goals of other kinds that scan for themselves |
| Target reminders (`sight`) | `TargetGoal.canContinueToUse` confirmed an unchanged target ten times a second, and other mods scan the area each time. They now hear of it twice a second. | The event itself, and the first scan | |
| Villager places (`sight`) | `AcquirePoi`. Beds, job blocks and bells per chunk column, copied again when one changes. | Whether a place is still free, and the villager's patience with places it failed to reach | |
| Thermal (`thermal-process`) | All 14 processors: recipe search, room for the output, the plan for a run. Plain inputs share answers. | Energy, chance rolls, transfers, starting and stopping | Recipes that build their output from item data compute it on the server |
| AE2 buses (`grid-transfer`) | Which slots an import takes from and an export can use | AE2's schedule, permissions, power and every transfer | Buses from other mods |
| Mekanism item transporters (`item-transport`) | `TransporterPathfinder`. Every way from one entrance to every inventory, nearest first, found once and kept until the network changes. | Asking inventories for room, nearest first, and moving the items | Mekanism's other pipes, which do not search |
| Recipe lookup (`recipe-lookup`) | `RecipeManager.getRecipeFor`, and Recipe Essentials' replacement for it, for NuclearCraft processors and Ender IO machines | Everything after the recipe is known | Machines whose ticker was not read, recipe types with fewer than 12 recipes |
| Road planning (RoadArchitect) | `PipelineRunner`, `StructureLocator`, `PathFinderManager`. The mod already searched on its own threads and read from the disk thread, but the server waited for both. It no longer does. | Which structures count, storing the roads, the first round in a new world | Runs on RoadArchitect's own threads, not on Chronos workers |
| Natural spawning (`spawn-places`) | Finds starts where something could stand | The mob, each chance roll, light, collision and every spawn rule | Counting what already lives there |

The server thread never takes a lock that workers hold. A worker can lose its
core at any moment, and the server would wait with it. `Crew` passes tasks
through a lock-free inbox, and `CrewTest` freezes a worker to prove it.

Player packets that are waiting when a tick ends are handled before the next one.
Dig acknowledgements go out at once, after the block changes they refer to.

## Searches that no longer happen

Many searches need no worker, because the answer is certain before they start.
These run on the server thread and only cut work out. Each has a name in
`/chronosdebug family` and follows `/chronos on`.

| Name | What asked | What it did | What happens now |
| --- | --- | --- | --- |
| `selectors` | Commands and datapacks with `@e[tag=…]` or `@e[scores=…]`, 34 of them every turn from the gun datapack alone | Tested every entity of every dimension | `Roster` knows who has which tag, and the scoreboard who ever got a score. Only those are tested. |
| `recipes` | Every search for a crafting or smelting recipe, from any machine, grid or mod | Tried every recipe until one fit, and all of them when none did. Recipe Essentials did it twice. A furnace that holds something it cannot smelt did it every turn. | Tries only the recipes that take one of the items. Recipes with a rule of their own are always tried. |
| `places` | Everything that looks for a bed, hive, workplace, portal or feeding trough | Read every height of every chunk around, then looked at the distance | Reads the heights within reach |
| `bewitchment` | Everything that is hit, burned or poisoned, every fall and every helpful effect | Read the 35,937 blocks around for a glyph or a sigil | Asks whether the ground holds a glyph, and goes through the mod's own list of sigils |
| `royalvariations` | Every undead mob and enderman, every other turn | Asked everyone within 20 blocks about teams and owners, then about one effect | Lists once a turn who has the effect |
| `guardvillagers` | Every villager, three times a turn. Every mob that targets or hurts a villager. | Went through everyone in sight, then asked about the villager's trade. Went through every mob around. | Asks about the trade first, and whether a guard or golem is near |
| `amendments` | Every item lying in a cauldron, every turn | Tried every crafting recipe with every container the liquid fits | Remembers contents that made nothing, for up to five seconds |
| `occultism` | Spirits with a machine to run, and lumberjacks | Read the whole work area block by block, up to a million blocks | Goes to the blocks that hold something, or to the logs |
| `astral_dimension` | Everything alive, every turn, and every player | Read each of the four blocks beside it twice for a cactus, and looked for the nearest player to check for one helmet | Reads each block once, and looks once a turn whether anyone wears the helmet |
| `ars_nouveau` | Starbuncles, whirlisprigs and machines that take source | Read every block around them | Goes to the berries, plants and jars |
| `terramity` | A dying pair of bosses, fairy jars and two trinkets | Read two million blocks for a pedestal. Sorted everything around, then used only the players or the living | Reads as far as the furthest pedestal, and asks only for those |
| `twilightforest` | Every idle redcap | Read 4,913 blocks for TNT | Asks whether the ground holds any |
| `dreamtinker` | Every mob that sets or confirms a target | Read six slots of gear off everyone in range, for one rare modifier | Lists once a turn who has it, as soon as a few mobs ask |
| `block_factorys_bosses` | Every player, every turn | Sorted everything within 16 blocks, then asked for four bosses | Asks whether one of the four is near |
| `titanium` | Industrial Foregoing's machines | Copied every recipe of a kind on each call, and searched the copy for each slot | Hands out one list until recipes change, and tries only the recipes that take the item |
| `riders` | Everything near a player who moves | Went through the riders and their riders to see how far away it is visible | Does so only for those that carry somebody |

A chunk section knows which kinds of block it has. `Ground` skips the sections
without the wanted one, so an area with none costs a few lookups.

A search that might find somebody still runs as the mod wrote it. The lists are
made at most once a turn, so someone who gets an effect or puts on gear is
noticed the turn after.

Measured on December 26, 2026, in the loaded world with one call in eight
checked against the original. Other programs used 58 to 85% of the Mac, so read
the shares and not the milliseconds.

| Per tick | Original, one call | Patched, one call | Saved |
| --- | --- | --- | --- |
| `royalvariations` | 84 µs | 0.1 µs, and a list once a turn | 10.8 ms |
| `guardvillagers` | 20 µs | 0.1 µs | 5.5 ms |
| `selectors` | 20 µs | 0.1 µs | 4.2 ms |
| `bewitchment` | 1,727 µs | 60 µs | 3.2 ms |
| `astral_dimension` | 0.9 µs | 0.6 µs | 0.3 ms |
| `places` | 60 µs | 12 µs | 0.3 ms |

What the others save depends on what stands around. In the full pack an item in a
cauldron cost 95 ms a turn, a dying Terramity boss 48 ms and a spirit looking for
its storage 23 ms. All take under a millisecond now. A furnace that holds
something it cannot smelt went from 1.2 ms a turn to 0.1 ms.

The last four came with 1.0.9 on December 27. The Mac was swamped, so only shares of the
server thread mean anything. Dreamtinker went from 3.9% to 0.2% and Bosses' Rises
from 0.8% to 0.1%. In the full pack a call for Titanium's recipes went from 195 µs
to 10. Empty rider lists were 0.8% of the thread before.

In a separate run of the full pack, 903 kinds of mob lived among each other.
6.2 million patched calls gave the same answer as the original. With 1.0.9 it was 5.2 million.

A test world runs the original beside every patched call and compares. A patch
that disagrees is switched off and named. See the
[guide](https://github.com/AuramMods/Auram/blob/main/docs/CHRONOS_PORTING.md#patch-a-search-in-another-mod)
for adding one.

### What still runs on the server thread

Shares of server thread time in the loaded world with Chronos 1.0.9 and AuramAdapt
3.0.16, full pack, December 27, 2026. One run on a swamped Mac, so take them as a
rough order. Rows overlap where one mod's work happens inside another's.

| Share | Work | Why it is still there |
| --- | --- | --- |
| 14% | Movement and collision of mobs and dropped items | Has to see the live world in order |
| 12% | Breaking blocks, with Adapt, Cubism and pneumatic drill hooks. It was 15% before. | This is the play that Chronos protects |
| 8% | Pehkui's sizes, about half of it in area searches | Pehkui forgets its answer every turn. A shortcut was tried and saved nothing. |
| 6% | Melee hits, with damage hooks. It was 10% before. | Each hook may change the result |
| 5% | Machines and pipes of every kind together | Energy, transfers and chance rolls |
| 3% | Datapack functions that run every tick. They were 6% before the pack's Incendium fix. | Commands change the world as they go |
| 3% | About 100 small listeners that hear every turn of every mob | Few can be ruled out by the kind of mob |

XNet item channels were ported twice and removed. XNet already skips full
inventories within a pass, so copying them cost the server as much as asking.

Recipe tables that Thermal rebuilds during a reload are read under a lock, and
every plan remembers which tables it came from.

### Loaded world, 1.0.5

`scripts/chronos.py --load` in the full pack, 8 workers on a 16 core Mac, jar
`4d20942dd0e2`. 2,800 Thermal machines, 540 machines from other mods, 144 AE2
networks, 48 Mekanism pipe loops, 560 mobs and four connections that dig without
pause. All columns come from one run. Off and busy ran twice. Other programs
used 22 to 34% of the machine.

| p99 | Chronos off | Factory quiet | Factory busy | Every job held 200 ms | Hold released |
| --- | --- | --- | --- | --- | --- |
| Dig started to block broken | 464 ms | 341 ms | 342 ms | 345 ms | 336 ms |
| Dig packet to acknowledgement | 558 ms | 100 ms | 126 ms | 125 ms | 101 ms |
| Mob asked for a route to having one | on the server | 92 ms | 110 ms | 110 ms | 98 ms |
| Dug blocks that came back | 24 | 0 | 0 | 0 | 0 |

| Server time per tick, same demand | Off | On |
| --- | --- | --- |
| Targets, senses and reminders | 36.0 ms | 11.0 ms |
| Mob routes | 11.0 ms | 1.2 ms |
| Villager places | 8.9 ms | 0.3 ms |
| Mekanism item transporters | 2.4 ms | 2.1 ms |
| AE2 buses | 1.6 ms | 1.4 ms |
| Thermal | 1.1 ms | 0.9 ms |
| NuclearCraft and Ender IO recipes | 0.6 ms | 0.3 ms |

No search ran on the server thread while Chronos was on. With jobs held, eight
workers finished 34,467 crafts and 845,728 AE2 transfers in a separate run. Two
finished 28,697 and 111,280. AE2, Mekanism and Thermal save little here because
most of a transfer or a craft is the transfer or the craft itself.

Timed runs count only when other programs stay at or below half of the machine
in every phase. Seven runs of this version did not, and five of those missed a
limit. The last of them recorded who had the cores. In their slowest ticks the
game used one or two and other programs up to 16. Chronos cannot give the server
a core that something else has taken.

RoadArchitect used to stop the server for 350 to 600 ms every two minutes, with
or without Chronos. That wait is gone since 1.0.5.

## Thermal and AE2, 1.0.2

The inline acceptance run on Auram `0a1e0e1e` used 641 mods, Java 17, Forge
47.4.10, Thermal Expansion 11.0.1.29 and AE2 15.4.10. The pre-version build
was `0bad4ebf9c53` (smoke `a546b2d5e412`), not the published 1.0.1 jar.
These are operation counts over 404 matched turns per pass, not TPS.

* `EngineThermalReplay` and `EngineThermalMatrix` finished products on all
  14 metered processors. Bound calls fell from 5,656 to 118, original
  `tickServer` entries from 5,656 to zero and start checks from 402 to 48.
  Both passes delivered 16 completions. The fixtures check intermediate FE,
  tanks, inventories, progress, RNG draws, control and augment changes.
  `EngineThermalLine` separately runs 256 centrifuges in four chunks,
  replaces one and tests automatic transfers between barrels.
* `EngineBusReplay` and `EngineGridReplay` join an Overworld drive to a
  Nether centrifuge and refinery. Two alliums became six dye for 3,200 FE.
  Between disconnect and relink the centrifuge spent 800 FE locally and the
  second flower stayed remote. One bucket of sap became 500 mB each of syrup
  and water for 4,000 FE. The competing importers returned 16 tagged diamonds.
  Bus and charger draws matched at 19 and 85,600 AE respectively.
* AE2 made the same 29 export, 58 import and 39 charger requests in each
  pass. Default-order slot plans reduced item/fluid key reads from 385/143
  to 44/8. Each of the 15 compilations also scanned the raw slot array up
  to the current capacity. One round-robin request used native order.
  Import filter enumerations fell from 36/11 to 14/4, including compilation.
  Charger work calls fell from 39 to 31. Neither direction bypasses AE2's
  pulse consumption, sleep checks, adaptive scheduling or transactions.
* `EngineModLifecycle` checks the original ticker and active-state callbacks
  alongside FE and identity. A transition that changes the block state can
  run without leaving a pending interval. An interval alone cannot prove
  which path ran. `EngineChunkReplay` checks detach and resume, and
  `EngineLifecycle` checks reload, save and native recovery.

Coverage is limited to these operations. Creative or zero-rate supplies,
the crafter, dynamos, ducts and foreign subclasses stay native. The pack
uses infinite channels. The replay tests loss of power and connectivity,
not finite-channel saturation, autocrafting CPUs or arbitrary addons.

## Vanilla acceptance, December 20, 2026

The clean build and the final smoke rebuild passed. The Java suite ran 119
tests. `Press.java` and `Relay.java` ran against the production jar, SHA-256
`ce1ed3c997c58289a4413649c29c5e31c1109bae17c284e1cace97b5ab9b8766`.
The same file ran on the dedicated and integrated servers. No release or
default change is implied by this evidence.

* Minimal Forge on pack `06e95ccd` ran 404 host turns and 404 inline turns.
  The 41 types mapped to 163 vanilla pairs and 3,235 states. All 181 operations
  had paired evidence. Recurring visits went from 37,529 to 684. No worker jobs
  ran. Only the navigation use log overflowed, by 4,587 samples. No machine
  records were lost.
* Auram `450cbebc` with Core 1.0.443 and 641 loaded mods used the same smoke
  jar as the inline run, SHA-256
  `f5fa0053d954aa15bdada4196a107b14c16ec6219b2cde21c4900a1d83af4c6c`.
  The 41 types mapped to 164 vanilla pairs and 3,387 state mappings, with 22
  types ticking on at least one state. None of the Forge pairs disappeared.
  The reverse scan covered 168 vanilla blocks and 3,395 states, including
  five blocks with foreign storage. The barrel's extra beacon registration
  never created a beacon. Movement, not the default factory, creates a piston
  entity. The 124 foreign blocks using vanilla types are outside this port.
* In that four-worker run the ledger classified 64 engine and 36 hybrid
  operations, 81 storage rows and one registration only. The 181 paired
  rows comprise 82 recurring, 11 scheduled, seven event and 81 storage cases.
  None were unresolved or refused. Each recurring case reduced bound visits.
  Across those cases, 38,741 visits fell to 726 and 38,744 original body
  entries to 36. The separate intake and production grids are not in these
  totals. Across the enabled workload the owner performed 75,158 recurring
  services, including active vapor and collision work. This is not a TPS test.
* In 35 batches, 811 production advances used worker results. One stale
  decision ran inline. Four consumed arrival masks pruned 25,592 candidates
  in 320 queries. Twenty pairs of accepted jobs overlapped on different
  threads and chunks, including 13 production pairs and six arrival pairs.
  No trace records were lost. The lab also switched the smelting family,
  reloaded resources and changed worker limits to zero, one and three.
* The isolated 641-mod demo on `12a9a6b3` and its cold restart on `06e95ccd`
  used smoke `be9913178602` and identical staged jars. The disabled server
  checked disk NBT and native loading of the furnace, jukebox, brewing stand
  and Thermal machine. The furnace resumed at 41 and an authored machine ran
  once inline. The engine was absent.
* The 728-mod integrated client on `a86a0133`, smoke `7dcecf78be43`, saw
  synchronized progress in two new worlds. Each player turned a lectern to
  page one, triggered both pulse edges and quick-moved four crafted sticks.
  The second world inherited neither machine state nor the first worker limit.

`EngineChunkReplay` releases a dirty chunk during playback, verifies that the
old interval detached, leaves the chunk absent for 25 turns and compares the
reloaded NBT. The new jukebox advances once on each of 24 resumed turns. The
fixture marks the chunk dirty to require an actual save, not to change the
game's normal autosave policy.

## Per-operation evidence

Rows record the run that exercised each change. A visit is a bound dispatch,
not a measurement of server time. Host effects, services and worker use have
separate probes. A verified operation does not cover every recipe or another
mod's subclass.

| Area | Implemented and checked | Limits and follow-up |
| --- | --- | --- |
| Moving piston | `EnginePistonReplay`, pack `76c2c09e`, Forge inline and Auram workers: extension across a chunk edge, contact, honey retraction, short pulse and replacement. Visits 8 → 6, original bodies 8 → 2, six collision sweeps, sticky checks 6 → 2. `Interval.Ordered` runs the two intervening sweeps without projection. | The owner retains Moonlight's moved-block hook. Only placement uses the transformed final step, including Quark's placement flags and Moonlight's finish hook. |
| Skulls | `EngineSkullReplay` checked 14 actual heads and wall variants under power and at rest, including saved note sound and update tag. Neither pass installed a server ticker. | Dragon and piglin animation is client-only. Storage stays native. |
| Ownership and clocks | `EventOrder` replaces the previous idle, range and run dispatchers. Tests cover 4,096 idle entries, withheld turns, reads on both sides of a slot, same-deadline peer wakes, removal, replacement and clock jumps. | Active clocks check chunk eligibility. Sable plots, moving borders and unknown tickers retain host behavior. |
| Authoring | `RegisterMachines`, `Machines.Fields`, `Inputs`, `Interval`, `Evolution` and `Networks`. `MachinesTest` checks local rejection and inheritance. Forge `NoTicker` runs a normally unticked fixture through two input changes in one turn. | Bind exact classes, observers and mutation sources. Declaring a trait cannot intercept a direct field writer. |
| Signs and hanging signs | `Editors` binds 44 exact variants via `Machines.variants`. In `EngineTransientReplay` on minimal Forge and Auram `fbf7bf6f`, 17,776 bound visits fell to 92 with zero original bodies. Tested missing editors on all variants, and movement across the eight-block limit, reassignment and departure on oak. | `Inputs.watchPosition` follows the assigned entity only. Amendments wraps hanging sign tickers for client animation. Chronos adapts the outer factory on the server and retains the wrapper for handoff. |
| Bell | The same replay covered ringing, a moving raider, glow at turn 68, a second strike and a reset. Visits 404 → 11, original bodies 404 → 0, raid searches 61 → 4. | The host still builds the hearing list at the strike and emits sounds and glow. During shaking, 101 ordered increments keep the public age visible. No dormant service. |
| Jukebox | `Playback` schedules the first of a pulse and the stop deadline. An occupied stopped deck uses `Interval.untilChange` for its saved counters. `EnginePlaybackReplay` matched minimal Forge and 641-mod Auram `579c85d4`: 353 → 25 visits, 353 → 0 original bodies, 10 pulses, two stops, no visits during the stopped span. Tested insertion, load, restart, ejection and saved clocks. | Owner emits pulses, particles and stops. Custom record classes retain the transformed ticker. Amendments' rotation hook returns on the server. |
| Brewing | `EngineReplay` matched 404 turns on Forge inline and Auram workers. Six Auram stands: 2,424 → 41 visits, 12 original calls, three brew callbacks including one cancellation. A heated stand needed 20 visits, a productive one four and an idle one two including refill. | Extra Alchemy heat competes with eligible brew time. Actual heat pulses, fuel hooks and completion run in host order. Unknown heat contracts stay native. |
| Shulker lids | `EngineLidReplay`, pack `9134bfd6`: all 17 boxes opened, closed and reversed twice. Visits 6,868 → 255, original bodies 6,868 → 0. The owner still made 391 collision sweeps (306 ordered services) and 170 neighbor updates. Contact displacement and interpolation matched. | `LidPath` indexes exact float samples during closing. `getProgress` observes both samples, including for bounding boxes. Opening keeps each live sweep. |
| Daylight | Same replay: 404 → 24 visits, no original bodies. Compared power every turn, including a day/night change and two actual inversions. | All 22 signal calls go through the transformed method, including Cubism's sky and sun redirects. No sky means no server ticker. |
| Cooking | `EngineCookingReplay` matched ten Auram machines over 404 turns: 4,040 → 51 visits, 4,042 → 21 original calls. Cold blocked output slept until sided extraction. Matched Ad Astra calorite, remainders, extra calls, one denied operation and 7 XP. | Shared recipes, all 1,269 active vapor callbacks and campfire dirty effects retain ordered slots. |
| Hopper transfer | `EngineTransferReplay` on Forge inline and 641-mod Auram workers. Five hoppers, 404 turns, 2,020 → 61 visits, 291 → 15 source queries. Matched 31 successful moves, two opposite-order chains, jam, lock, sided edits, replacement and an explicit extra step (the only retained call). Empty open intake ran once in 89 turns and woke for a crossing item, two arrivals and a chest cart. | `Inputs.watchArea` subscribes to arrivals only after observing empty air. Occupied or unknown sides keep live checks. Index work varies with entity movement: 93 section lookups in this Auram replay and 33,355 on standalone Forge. Timestamp-only waits share one eligibility check per participating chunk. |
| End gateway | `EngineGatewayReplay`, pack `d4688a01`, Forge inline and Auram workers: 404 → 14 visits, 284 → 7 entity searches. Matched one exact-exit teleport and two cooldown pulses through save and age changes. | Subscribe to arrivals, retain live searches for occupants, selection, destination and teleport on the owner. |
| Conduit | `EngineConduitReplay`, same pair: 404 → 13 visits in Auram, 10 → 6 frame scans. Target damage, frame disruption, water loss and all eight effect and target calls matched. | The public counter remains ordered. Only a full, stable, single-section vanilla frame can reuse a scan. Ambient sound draws set the next deadline. |
| Hive and nest | `EngineHiveReplay`, same pair: 808 → 26 visits, 808 → 6 occupant scans. Eight releases matched through overlapping stays, obstruction, rain, night and emergency eviction. | Empty colonies sleep. Occupied colonies keep the sound draw, and actual release uses the live bee and world hooks. |
| Beacon | `EngineBeaconReplay`, pack `d4688a01`, Forge inline and Auram workers. Auram: 404 → 31 visits, 1,212 → 93 height queries, five base checks and four effect pulses. Matched beam cursor, obstruction, color, base changes, sound and Quark corundum redirection. | `Inputs.watchColumn` invalidates the stable beam. Partial beams still advance in order. Base validation and effect application stay live. |
| Spawner | `EngineSpawnerReplay`, same pair: 404 → 29 visits in Auram, 404 → 8 host steps and 364 → 11 proximity tests. Matched strict range, departure, failed attempt, cap, reset, Apotheosis power, Botania mana and PneumaticCraft agitation. | `Inputs.PlayerRange` tracks arrivals and departures. Ordered delay writes, paid activations, RNG and real spawn attempts stay live. Quark replacement and unknown logic use the host. |
| Vibration and sculk | `EngineSculkReplay`, pack `d4688a01`, Forge inline and Auram workers. Four listeners including calibrated sensor and shrieker: 1,616 → 31 visits, sensor delivery checks 55 → 4. Four chunk subscriptions, one wake. Catalyst 404 → 13 visits with all 15 cursor updates. Ten scheduled pulses in Auram. | During flight retain ordered particle and dirty callbacks. The host selects scheduled turns and Chronos resolves the state changes. Spread, RNG, attribution and actual response run on the owner. |
| Storage and client animation | `EngineStorageReplay`, pack `d4688a01`, Forge inline and Auram workers. Live NBT round trips and no server slot on 32 banners, both halves of 16 bed colors, real decorated pot, jigsaw, structure block, enchanting table and End portal. Tested enchanting access and portal contact selecting the End, not a physical transfer. | Keep native data, menu, collision and client operations. In Auram, three anvil variants and two hanging lanterns use foreign storage. Standing lanterns have no tile. The authored test fixture is separate from the pot. |
| Crafting table | `EngineStorageReplay` found no tile or server slot. Pickup and quick move consumed the right inputs and fired two Forge craft events per arm. Removing the table invalidated the menu. | Keep the transformed menu, recipe choice and progression callbacks, without a Chronos clock. |
| Chests and barrel | `EngineContainerReplay`, pack `d4688a01`, Forge inline and Auram workers: paired chest across a chunk edge, blocked access, stale capability on split, trapped power, personal Ender inventory, barrel open state and missing viewer. Twelve rechecks in the Auram trace, no fallback. | `Machines.variants` shares one viewer transition. The transformed reach query and host scheduled selection remain. Closed containers stop scheduling. |
| Analog signals and dispensers | `EngineSignalReplay`, pack `12a9a6b3`, Forge inline and Auram workers. Matched 404 turns including three shelf edits, five cross-chunk comparator selections, two page resets and four dispenser/dropper selections. The 21 original comparator calculations fell to zero. The basin filled and drained; the barrel received two bricks. | Chronos reads transformed front and side signals, changes occupancy, latches edges and times pulses. The host selects scheduled ticks, edits books, propagates updates and executes item hooks. No recurring slots. |
| Commands and archaeology | `EngineSelectedReplay`, same pair. Two impulse and 15 repeat selections, conditional chain success and reset, repeat shutoff and a non-operator access check. Sand and gravel each had nine selected checks. Matched rejected strokes, dust decay, resumption, a single emerald per site and a separate fall. No original decision bodies on these paths in engine mode. | Keep command authorization, execution, chain guards, loot, completion and gravity on the host. Only the fresh isolated flat fixture enables commands. |
| Dense arrivals and production | `EngineIntakeReplay`, pack `12a9a6b3`: 160 hoppers across four chunks, 64,640 → 178 visits, no original bodies. Inline and workers matched the four cross-chunk pickups and barrel deliveries. Four worker-built section masks eliminated 25,592 candidates in 320 queries. In the same run, 811 production advances used 35 batches. Five arrival pairs and five production pairs overlapped across threads and chunks. | The owner copied 320 bounds. Across area watches it indexed 358 entries and made 5,146 exact tests. Movement, not sleeping hoppers, triggers lookups. Membership changes invalidate masks. Unavailable answers take the flat path. |
| Game events | `Machines.Event` drives stone/wood button transitions, indexed carried slots plus dynamic overflow, and dropped-item merge transactions. `EngineEventReplay` matched Forge and Auram (`chronos-b_u3vkvq`): two scheduled releases, 32 inventory passes including BigInventory, one merge with pickup delay, pickup and expiry. | Host retains scheduled selection, item eligibility, callbacks and movement. |
| Thermal Expansion | `Buffered` stops before the local FE or completion boundary. All 14 processors have productive witnesses in the 1.0.2 matrix. | Charging, transfer cadence, recipe callbacks and chance rolls stay on the owner. |
| Farmer's Delight | `EngineKitchenReplay` matched 404 turns in Auram (`chronos-fj5uqr_n`): interrupted heat, stew held until a bowl arrived, two stove meals, a spill and skillet completion. Pot, stove and skillet visits went from 404/393/404 to 7/9/5, original bodies from 1,201 to zero. The unlit stove earned no time. | Custom recipes and blocked serving retain the required live service. |
| Shared resources | `Networks.alias`, `MachineNetwork` and `Topology` join directional hopper subscriptions to canonical live resources. `EngineAliasReplay` in Auram (`chronos-x6odh024`) matched 404 turns in 23 hopper visits, delivering five iron and three gold via Entangled. Simulated insertion, cached write, relink, unbind, replacement and missing chunk all passed. | Unknown or incomplete paths require the real transfer attempt. |
| AE2 | `Networks.shared` follows the tick manager and formed quantum links. `Networks.PartPlan` reuses import type sets and default export slot masks by exact seat and generation. The linked replay matched 300 connected turns and reduced bridge visits from 7,272 to 198. | AE2 owns cadence, live endpoints, permissions, transactions and grid energy. |

## Earlier example and regression baseline

The [December 20 example](https://github.com/AuramMods/Auram/blob/main/docs/chronos-engine-example.html)
used pack `d5c66dcc` and production SHA-256
`2961436340969608e011c17175a67cf368ef5e9cb9a5cf543a50807c50adec80`.
That build passed 87 tests and ran `examples/Press.java`. It recorded 73,544
recurring owner services. The following counts belong to that earlier build.

| Area | Implemented and checked | Limits and follow-up |
| --- | --- | --- |
| Production workers | `Evolution` and `MachineBatches` apply detached advances at ordered observation slots. The replay includes 256 productive machines across four chunks with an interruption. The owner accepted 807 results from 33 batches. One stale and two late decisions ran inline. `MachineBatchesTest` covers reversed, duplicate, failed and saturated work. | Per-member validation and effects stay on the owner. |
| Combined capture | `EngineTrace`, `EngineInventory` and the inspector show 61 accepted jobs on four workers, ten overlapping cross-chunk production pairs and zero dropped records. Across 6,261 block/type mappings and registered operations, two engine and 34 hybrid rows had live evidence. Four topology, 3,526 legacy and 2,864 unobserved rows do not count as conversions. | Counts are per operation, not mods or a TPS measurement. Twelve Thermal siblings were idle only. |
| Operations | `chronos-3p4t1yol` passed reload, family handoff, switches to 0/1/3 workers and save. The 641-mod cold restart (`chronos-a9roes99`) matched raw chunk NBT and native deserialization at all three checkpoints. With the engine disabled, the furnace resumed at 41 and an authored machine advanced once inline. In `chronos-worlds-Gi1Ak6Uo` a 728-mod client opened a lit furnace and observed synchronized progress in two independent worlds. The inspector showed a player 2.06 blocks away. All three copies loaded exactly one matching production and smoke jar each. | Only for disposable copies. No launcher release or default enablement. |
