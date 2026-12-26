package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.Roster;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntityLookup;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.util.HashSet;

/** Keeps the roster in step with the game's own list of entities, at the two places that change it. */
@Mixin(EntityLookup.class)
abstract class ChronosRoster implements Roster.Holder {
    @Unique private final Roster auramchronos$roster = new Roster();
    @Override public Roster auramchronos$roster() { return auramchronos$roster; }

    @WrapOperation(method = "add", at = @At(value = "INVOKE", remap = false,
            target = "Lit/unimi/dsi/fastutil/ints/Int2ObjectMap;put(ILjava/lang/Object;)Ljava/lang/Object;"))
    private Object auramchronos$arrive(Int2ObjectMap<Object> all, int id, Object entity, Operation<Object> original) {
        var replaced = original.call(all, id, entity);
        if (replaced != null) auramchronos$roster.remove((EntityAccess) replaced);
        auramchronos$roster.add((EntityAccess) entity);
        return replaced;
    }

    @WrapOperation(method = "remove", at = @At(value = "INVOKE", remap = false,
            target = "Lit/unimi/dsi/fastutil/ints/Int2ObjectMap;remove(I)Ljava/lang/Object;"))
    private Object auramchronos$leave(Int2ObjectMap<Object> all, int id, Operation<Object> original) {
        var gone = original.call(all, id);
        if (gone != null) auramchronos$roster.remove((EntityAccess) gone);
        return gone;
    }
}

@Mixin(PersistentEntitySectionManager.class)
abstract class ChronosTracked implements Roster.Holder {
    @Shadow @Final private EntityLookup<?> visibleEntityStorage;
    @Override public Roster auramchronos$roster() { return ((Roster.Holder) visibleEntityStorage).auramchronos$roster(); }
}

/** Other mods put their own getter in front of the game's, so this goes straight to what the world tracks. */
@Mixin(ServerLevel.class)
abstract class ChronosPopulation implements Roster.Holder {
    @Shadow @Final private PersistentEntitySectionManager<Entity> entityManager;
    @Override public Roster auramchronos$roster() { return ((Roster.Holder) entityManager).auramchronos$roster(); }
}

@Mixin(Entity.class)
abstract class ChronosTagged {
    @WrapOperation(method = "<init>", at = @At(value = "INVOKE", remap = false, target = "Lcom/google/common/collect/Sets;newHashSet()Ljava/util/HashSet;"))
    private HashSet<?> auramchronos$tags(Operation<HashSet<?>> original) { return new Roster.Tags((Entity) (Object) this); }
}
