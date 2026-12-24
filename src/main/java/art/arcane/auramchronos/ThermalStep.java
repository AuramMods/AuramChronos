package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Buffered;

/** What a Thermal machine does on one eligible turn, from flags and counters alone. */
enum ThermalStep {
    WAIT, TRANSFER, CHECK, IMPORT_AND_CHECK, CONSUME, FINISH, EXHAUST;

    record State(boolean active, boolean permitted, boolean transfer, boolean recipe, Buffered run) {}

    static ThermalStep next(State state) {
        if (state.active) {
            var run = state.run;
            if (run.remaining() <= run.rate()) return FINISH;
            return run.stored() - run.rate() < run.rate() ? EXHAUST : CONSUME;
        }
        if (!state.permitted) return WAIT;
        if (state.recipe) return state.transfer ? IMPORT_AND_CHECK : CHECK;
        return state.transfer ? TRANSFER : WAIT;
    }
}
