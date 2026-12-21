package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.Hives;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(targets = "net.minecraft.world.level.block.entity.BeehiveBlockEntity$BeeData")
abstract class ChronosBee implements Hives.Bee {
    @Shadow int ticksInHive;
    @Shadow @Final int minOccupationTicks;
    public int auramchronos$age() { return ticksInHive; }
    public int auramchronos$minimum() { return minOccupationTicks; }
    public void auramchronos$advance(int turns) { ticksInHive += turns; }
}
