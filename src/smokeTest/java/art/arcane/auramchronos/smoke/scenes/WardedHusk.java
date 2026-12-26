package art.arcane.auramchronos.smoke.scenes;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Husk;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.ArrayList;
import java.util.List;

/** A glyph at the very edge of its reach shields a husk and one beyond it does not. The nearer of two sigils is used up. */
final class WardedHusk implements Scene {
    private static final String MOD = "moriyashiine.bewitchment.common.";
    private Husk husk;

    @Override public String mod() { return "bewitchment"; }

    @Override public void build(ServerLevel world, BlockPos middle) {
        husk = Scenes.put(world, EntityType.HUSK, middle);
        husk.setNoAi(true);
    }

    // The mod is made for another loader, so its classes only fit once the game runs.
    private static Object constant(String owner, String name) throws ReflectiveOperationException { return Class.forName(MOD + "registry." + owner).getField(name).get(null); }

    private static BlockEntity place(ServerLevel world, BlockPos pos, String block) {
        world.setBlock(pos, BuiltInRegistries.BLOCK.get(new ResourceLocation("bewitchment", block)).defaultBlockState(), 2 | 16);
        return world.getBlockEntity(pos);
    }

    private static BlockEntity sigil(ServerLevel world, BlockPos pos, String kind) throws ReflectiveOperationException {
        var sigil = place(world, pos, "sigil");
        sigil.getClass().getMethod("setSigil", Class.forName("moriyashiine.bewitchment.api.registry.Sigil")).invoke(sigil, constant("BWSigils", kind));
        sigil.getClass().getMethod("setUses", int.class).invoke(sigil, 9);
        return sigil;
    }

    private static int uses(BlockEntity sigil) throws ReflectiveOperationException { return (int) sigil.getClass().getMethod("getUses").invoke(sigil); }

    /** How much a hit takes, in tenths. */
    private int hit(DamageSource source) {
        husk.setHealth(husk.getMaxHealth());
        husk.invulnerableTime = 0;
        husk.hurt(source, 4);
        return Math.round((husk.getMaxHealth() - husk.getHealth()) * 10);
    }

    @Override public String watch(ServerLevel world, BlockPos middle, int turn) throws ReflectiveOperationException {
        if (turn < 20) return null;
        var at = husk.blockPosition();
        var magic = world.damageSources().magic();
        var fall = world.damageSources().fall();
        var seen = new ArrayList<Integer>();
        int plain = hit(magic), fallen = hit(fall);
        for (var glyph : List.of(at.offset(-16, 9, 16), at.offset(17, 0, 0), at.offset(0, 1, 0))) {
            var circle = place(world, glyph, "golden_glyph");
            seen.add(hit(magic));
            circle.getClass().getField("ritualFunction").set(circle, constant("BWRitualFunctions", "PREVENT_DAMAGE"));
            seen.add(hit(magic));
            world.setBlock(glyph, Blocks.AIR.defaultBlockState(), 2 | 16);
            seen.add(hit(magic));
        }
        if (plain <= 0 || !seen.equals(List.of(plain, 0, plain, plain, plain, plain, plain, 0, plain))) throw new AssertionError("A plain hit took " + plain + " and the others " + seen);
        var places = new BlockPos[]{at.offset(9, 0, 9), at.offset(-3, 2, 4), at.offset(0, 0, -17)};
        var heavy = new BlockEntity[3];
        for (int index = 0; index < 3; index++) heavy[index] = sigil(world, places[index], "HEAVY");
        int heavier = hit(fall);
        var ruin = sigil(world, at.offset(1, 0, 0), "RUIN");
        boolean hasted = husk.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 100));
        var left = List.of(uses(heavy[0]), uses(heavy[1]), uses(heavy[2]), uses(ruin));
        for (var pos : places) world.setBlock(pos, Blocks.AIR.defaultBlockState(), 2 | 16);
        world.setBlock(at.offset(1, 0, 0), Blocks.AIR.defaultBlockState(), 2 | 16);
        boolean later = husk.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 100));
        // In the full pack another mod asks about an effect too, and each time uses one up.
        if (heavier <= fallen || !left.subList(0, 3).equals(List.of(9, 8, 9)) || left.get(3) == 9 || hasted || !later)
            throw new AssertionError("A fall took " + fallen + " and then " + heavier + ", uses left " + left + ", sped up " + hasted + " and then " + later);
        return "a hit took " + plain + " or nothing, a fall " + fallen + " or " + heavier + ", uses left " + left;
    }
}
