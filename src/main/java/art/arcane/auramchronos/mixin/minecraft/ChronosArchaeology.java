package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.Archaeology;
import art.arcane.auramchronos.MachineEngine;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BrushableBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(BrushableBlockEntity.class)
abstract class ChronosArchaeology implements Archaeology.Surface {
    @Shadow private int brushCount;
    @Shadow private long brushCountResetsAtTick;
    @Shadow private long coolDownEndsAtTick;
    @Shadow private Direction hitDirection;
    @Shadow protected abstract void brushingCompleted(Player player);

    @Override public int auramchronos$count() { return brushCount; }
    @Override public long auramchronos$deadline() { return brushCountResetsAtTick; }
    @Override public long auramchronos$cooldown() { return coolDownEndsAtTick; }
    @Override public void auramchronos$touch(Direction face, long expires) {
        if (hitDirection == null) hitDirection = face;
        brushCountResetsAtTick = expires;
    }
    @Override public void auramchronos$cooldown(long until) { coolDownEndsAtTick = until; }
    @Override public void auramchronos$count(int value) { brushCount = value; }
    @Override public void auramchronos$decay(long expires) {
        brushCountResetsAtTick = expires;
        if (expires == 0) {
            hitDirection = null;
            coolDownEndsAtTick = 0;
        }
    }
    @Override public void auramchronos$finish(Player player) { brushingCompleted(player); }

    @WrapMethod(method = "brush")
    private boolean auramchronos$stroke(long now, Player player, Direction face, Operation<Boolean> original) {
        if (MachineEngine.INSTALLED && face != null && Archaeology.handle((BrushableBlockEntity) (Object) this, now, player, face))
            return brushCount >= 10;
        return original.call(now, player, face);
    }
    @WrapMethod(method = "checkReset")
    private void auramchronos$reset(Operation<Void> original) {
        var live = (BrushableBlockEntity) (Object) this;
        if (!MachineEngine.INSTALLED || live.getLevel() == null || !Archaeology.handle(live, live.getLevel().getGameTime(), null, null))
            original.call();
    }
}
