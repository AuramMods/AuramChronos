package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Inputs;
import art.arcane.auramchronos.api.Interval;
import art.arcane.auramchronos.api.Machines;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.HangingSignBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;

import java.util.Set;

import static art.arcane.auramchronos.api.Operations.*;

record Editors<Sign extends SignBlockEntity>(Class<Sign> type) implements Machines.Fields<Sign, Editors.Session, Boolean> {
    record Session(boolean assigned, boolean outOfRange) {}
    private static final Traits TRAITS = new Traits(Clock.ELIGIBLE_CALL,
            Set.of(new Port("editor", Direction.BOTH, Scope.LOCAL), new Port("player", Direction.READ, Scope.GLOBAL)),
            Set.of("sign-edit"), Set.of(Effect.EVENT), Set.of(Wake.INPUT, Wake.MOVE, Wake.REMOVE), Set.of(Stop.COMPLETION));
    private static final Family<Session, Boolean> EDITOR = new Family<>("editor", Session.class, Boolean.class,
            TRAITS, state -> state.assigned && state.outOfRange);

    static void register(Machines machines) {
        register(machines, BlockEntityType.SIGN, SignBlockEntity.class);
        register(machines, BlockEntityType.HANGING_SIGN, HangingSignBlockEntity.class);
    }

    private static <Sign extends SignBlockEntity> void register(Machines machines, BlockEntityType<Sign> type, Class<Sign> live) {
        var variants = BuiltInRegistries.BLOCK.stream().filter(block -> type.isValid(block.defaultBlockState()))
                .map(BuiltInRegistries.BLOCK::getKey).filter(id -> id.getNamespace().equals("minecraft"))
                .map(id -> Machines.block(id.toString())).toList();
        machines.variants(SCHEMA, variants, Machines.Source.ADAPTED, EDITOR, new Editors<>(live));
    }

    public Traits hooks() { return TRAITS; }
    public Session read(Sign live) {
        var editor = live.getPlayerWhoMayEdit();
        return new Session(editor != null, editor != null && live.playerIsTooFarAwayToEdit(editor));
    }
    public Interval commit(Sign live, Boolean expire) {
        if (expire) live.setAllowedPlayerEditor(null);
        return Interval.Rest.UNTIL_INPUT;
    }
    public void subscribe(Sign live, Interval.Handle handle) {
        var editor = live.getPlayerWhoMayEdit();
        if (editor == null) return;
        var player = live.getLevel().getPlayerByUUID(editor);
        if (player == null) handle.invalidate();
        else Inputs.watchPosition(player, handle);
    }
}
