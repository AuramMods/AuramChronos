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

## Continue development here

Start in `src/main/java/art/arcane/auramchronos/`. The `api` package defines
typed operations, the bounded prediction lane and topology. Keep Minecraft
bindings and mixins here, with differential tests in `src/test` and disposable
fixtures in `src/smokeTest`. See the [porting guide](https://github.com/AuramMods/Auram/blob/main/docs/CHRONOS_PORTING.md)
and [Phase 4 measurements](https://github.com/AuramMods/Auram/blob/main/docs/CHRONOS_WORKSHOP.md).
The Auram repository holds the full-pack runners, reports and historical data.

1. Repeat dedicated and integrated parity after the split. Finish Phase 4
   with moving players, menus and unloaded-host controls. Compare one worker
   against the best inline path, not against unoptimized vanilla alone.
2. Phase 5: prove bounded quiet intervals for one vanilla machine. Stop at the
   first externally visible boundary, including fuel changes, transfers and
   callbacks. Validate same-tick interruption before applying any result.
3. Then test dependency bridges with revisions at both endpoints. Port one
   audited mod operation at a time. A topology declaration alone cannot make
   live inventory, energy or network calls safe on a worker.
