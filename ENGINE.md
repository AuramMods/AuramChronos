# Simulation engine progress

This tracks the opt-in engine, not earlier forecasts or the installed pack jar.
Each row lists working code, reproducible evidence and the next missing behavior.

| Area | Implemented and checked | Next work |
| --- | --- | --- |
| Ownership and clocks | `EventOrder` dispatches ready slots in insertion order. Running chunks earn eligible turns. Dormant slots have subscriptions but no clock. `EventOrderTest` covers 4,096 idle entries, withheld turns, before/after reads, wakes and replacement. | Absolute game-time events, author registration and resource revisions. |
| Brewing | `EngineReplay` in standalone Forge compares ten observations over 404 turns including in-place interruption, refill and output. Independent probes recorded 404 → 4 bound visits, 404 → 1 original body call at the brewing callback and 404 → 2 idle visits including refill. | Cover pack dependencies, external heat/fuel, move field bindings onto the public family contract. |
| Other game work | Existing single-site experiments remain separate. They are not engine coverage. | Convert vanilla production, transfers, blocks, items, powered and multi-stage machines; enumerate actual coverage. |
| Shared resources and workers | No live network or worker result claimed by this engine yet. | Bind shared services, remote aliases and formed quantum bridges; schedule and validate detached machine and entity work. |
| Operations | JVM opt-in, operator toggle, status counts, separate smoke jar with loaded hashes. | Family controls, live trace inspector, combined full-pack replay, restart and rollback. |
