package art.arcane.auramchronos;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.pathfinder.BlockPathTypes;

import java.util.ArrayDeque;

/** What a path search reads from a mob, copied onto a stand-in that never enters the world. */
public final class Likeness {
    /** Fields the game keeps private. Written straight, so no movement listener runs for a stand-in. */
    public interface Shape {
        void auramchronos$position(net.minecraft.world.phys.Vec3 position);
        void auramchronos$blockPosition(net.minecraft.core.BlockPos position);
        void auramchronos$box(net.minecraft.world.phys.AABB box);
        void auramchronos$grounded(boolean grounded);
        void auramchronos$dimensions(net.minecraft.world.entity.EntityDimensions dimensions);
        net.minecraft.world.entity.EntityDimensions auramchronos$dimensions();
    }

    // Values also cover types that mods add to the enum.
    private static final BlockPathTypes[] TYPES = BlockPathTypes.values();
    private static final ClassValue<Boolean> STANDS_ON_FLUID = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> type) {
            for (Class<?> owner = type; owner != LivingEntity.class && owner != null; owner = owner.getSuperclass())
                for (var method : owner.getDeclaredMethods())
                    if (method.getParameterCount() == 1 && method.getParameterTypes()[0] == FluidState.class && method.getReturnType() == boolean.class) return true;
            return false;
        }
    };

    private final float[] malus = new float[TYPES.length];
    private final RandomSource random = RandomSource.create();
    private EntityType<?> type;
    private float step;
    private int fall;
    private boolean swimming, onWater, onLava;
    private ItemStack held = ItemStack.EMPTY, boots = ItemStack.EMPTY;

    private void read(Mob mob) {
        // Some mobs change what they will cross just before a search and change it back after.
        mob.onPathfindingStart();
        for (var kind : TYPES) malus[kind.ordinal()] = mob.getPathfindingMalus(kind);
        mob.onPathfindingDone();
        type = mob.getType();
        step = mob.getStepHeight();
        fall = mob.getMaxFallDistance();
        swimming = mob.isInWater();
        boolean floats = STANDS_ON_FLUID.get(mob.getClass());
        onWater = floats && mob.canStandOnFluid(net.minecraft.world.level.material.Fluids.WATER.defaultFluidState());
        onLava = floats && mob.canStandOnFluid(net.minecraft.world.level.material.Fluids.LAVA.defaultFluidState());
        held = copy(mob.getMainHandItem());
        boots = copy(mob.getItemBySlot(EquipmentSlot.FEET));
    }

    private static ItemStack copy(ItemStack stack) { return stack.isEmpty() ? ItemStack.EMPTY : stack.copy(); }

    private boolean stands(FluidState fluid) {
        return onWater && fluid.is(net.minecraft.tags.FluidTags.WATER) || onLava && fluid.is(net.minecraft.tags.FluidTags.LAVA);
    }

    private ItemStack worn(EquipmentSlot slot) {
        return slot == EquipmentSlot.MAINHAND ? held : slot == EquipmentSlot.FEET ? boots : ItemStack.EMPTY;
    }

    /** Mods tell monsters apart from other mobs inside the search, so there are two stand-ins. */
    interface Double { Likeness likeness(); }

    private static final class Walker extends PathfinderMob implements Double {
        private Likeness likeness;
        Walker(Level world) {
            super(EntityType.PIG, world);
            likeness = new Likeness();
        }
        public Likeness likeness() { return likeness; }
        @Override public EntityType<?> getType() { return likeness == null || likeness.type == null ? super.getType() : likeness.type; }
        @Override public float getPathfindingMalus(BlockPathTypes kind) { return likeness == null ? 0 : likeness.malus[kind.ordinal()]; }
        @Override public void setPathfindingMalus(BlockPathTypes kind, float cost) { if (likeness != null) likeness.malus[kind.ordinal()] = cost; }
        @Override public float getStepHeight() { return likeness.step; }
        @Override public int getMaxFallDistance() { return likeness.fall; }
        @Override public boolean isInWater() { return likeness != null && likeness.swimming; }
        @Override public boolean canStandOnFluid(FluidState fluid) { return likeness.stands(fluid); }
        @Override public RandomSource getRandom() { return likeness == null ? super.getRandom() : likeness.random; }
        @Override public ItemStack getItemBySlot(EquipmentSlot slot) { return likeness == null ? ItemStack.EMPTY : likeness.worn(slot); }
        @Override public boolean isDescending() { return false; }
    }

    private static final class Fiend extends Monster implements Double {
        private Likeness likeness;
        Fiend(Level world) {
            super(EntityType.ZOMBIE, world);
            likeness = new Likeness();
        }
        public Likeness likeness() { return likeness; }
        @Override public EntityType<?> getType() { return likeness == null || likeness.type == null ? super.getType() : likeness.type; }
        @Override public float getPathfindingMalus(BlockPathTypes kind) { return likeness == null ? 0 : likeness.malus[kind.ordinal()]; }
        @Override public void setPathfindingMalus(BlockPathTypes kind, float cost) { if (likeness != null) likeness.malus[kind.ordinal()] = cost; }
        @Override public float getStepHeight() { return likeness.step; }
        @Override public int getMaxFallDistance() { return likeness.fall; }
        @Override public boolean isInWater() { return likeness != null && likeness.swimming; }
        @Override public boolean canStandOnFluid(FluidState fluid) { return likeness.stands(fluid); }
        @Override public RandomSource getRandom() { return likeness == null ? super.getRandom() : likeness.random; }
        @Override public ItemStack getItemBySlot(EquipmentSlot slot) { return likeness == null ? ItemStack.EMPTY : likeness.worn(slot); }
        @Override public boolean isDescending() { return false; }
    }

    /** Stand-ins for one level. A search borrows one until its answer lands. */
    static final class Pool {
        private final ServerLevel world;
        private final ArrayDeque<Mob> walkers = new ArrayDeque<>(), fiends = new ArrayDeque<>();

        Pool(ServerLevel world) { this.world = world; }

        Mob borrow(Mob mob) {
            boolean fiend = mob instanceof Monster;
            var free = (fiend ? fiends : walkers).poll();
            var likeness = free != null ? free : fiend ? new Fiend(world) : new Walker(world);
            ((Double) likeness).likeness().read(mob);
            var shape = (Shape) likeness;
            shape.auramchronos$position(mob.position());
            shape.auramchronos$blockPosition(mob.blockPosition());
            shape.auramchronos$box(mob.getBoundingBox());
            shape.auramchronos$grounded(mob.onGround());
            shape.auramchronos$dimensions(((Shape) mob).auramchronos$dimensions());
            return likeness;
        }

        void give(Mob likeness) { (likeness instanceof Fiend ? fiends : walkers).add(likeness); }
    }
}
