package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.Likeness;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(Entity.class)
abstract class ChronosShape implements Likeness.Shape {
    @Shadow private Vec3 position;
    @Shadow private BlockPos blockPosition;
    @Shadow private AABB bb;
    @Shadow private boolean onGround;
    @Shadow private EntityDimensions dimensions;

    @Override public void auramchronos$position(Vec3 value) { position = value; }
    @Override public void auramchronos$blockPosition(BlockPos value) { blockPosition = value; }
    @Override public void auramchronos$box(AABB value) { bb = value; }
    @Override public void auramchronos$grounded(boolean value) { onGround = value; }
    @Override public void auramchronos$dimensions(EntityDimensions value) { dimensions = value; }
    @Override public EntityDimensions auramchronos$dimensions() { return dimensions; }
}
