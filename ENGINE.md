# Simulation engine progress

This tracks the opt-in engine, not earlier forecasts or the installed pack jar.
Each row lists working code, reproducible evidence and the next missing behavior.

| Area | Implemented and checked | Next work |
| --- | --- | --- |
| Ownership and clocks | `EventOrder` dispatches ready slots in insertion order. Only running chunks earn eligible turns. `EventOrderTest` covers 4,096 idle entries, withheld turns, reads on both sides of a slot, wakes, replacement and clock jumps. | Resource identities, topology revisions and repeated/nested host calls. |
| Authoring | `RegisterMachines`, `Machines.Fields`, `Inputs`, `Interval`. Public jar runs `examples/Press.java`. `MachinesTest` checks local rejection and inheritance. Forge `NoTicker` runs a normally unticked fixture through two input changes in one turn. | Connect typed contracts to network and worker operations. |
| Brewing | `EngineReplay` in standalone Forge and Auram compares interrupted, refilled and productive stands over 404 turns. Independent probes recorded 404 → 4 bound visits, 404 → 1 original body call at the brewing callback and 404 → 2 idle visits including refill. | External heat and nonstandard fuel use the original turn. |
| Signals and containers | Daylight uses game-time deadlines. All 17 shulker boxes share one animation model. Standalone and full-pack replay matched signal and lid observations every turn including reversals, with 23 detector and 35 lid visits rather than 404 each. | Exercise occupied collision volumes and neighbor effects. |
| Cooking | Furnace, smoker, blast furnace and both campfires use `Cooking` intervals. `EngineCookingReplay` matched all 404 turns in standalone Forge and Auram (`chronos-6imr3b7c`), including output changes, interrupts and remainders. Eight machines received 3–10 bound visits and 1–3 original boundary calls each. Shared recipe, vapor and dirty effects retain ordered slots. | Exercise hopper access, XP and canceled completions alongside production. |
| Other game work | Existing single-site experiments remain separate. They are not engine coverage. | Convert transfers, blocks, items, powered and multi-stage machines; enumerate actual coverage. |
| Shared resources and workers | No live network or worker result claimed by this engine yet. | Bind shared services, remote aliases and formed quantum bridges; schedule and validate detached machine and entity work. |
| Operations | JVM opt-in, operator toggle, status counts, separate smoke jar with loaded hashes. | Family controls, live trace inspector, combined full-pack replay, restart and rollback. |
