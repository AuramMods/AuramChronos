package art.arcane.auramchronos.smoke.scenes;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.registries.ForgeRegistries;

/** A cow beside a fiery cactus burns and the others do not. A husk after a player with the helmet withers. */
final class AstralChecks implements Scene {
    private Mob beside, diagonal, husk;
    private int turns;

    @Override public String mod() { return "astral_dimension"; }

    private static ResourceLocation id(String name) { return new ResourceLocation("astral_dimension", name); }
    private static Block block(String name) { return BuiltInRegistries.BLOCK.get(id(name)); }

    @Override public void build(ServerLevel world, BlockPos middle) {
        beside = Scenes.put(world, EntityType.COW, middle.offset(4, 0, 0));
        diagonal = Scenes.put(world, EntityType.COW, middle.offset(-6, 0, 0));
        husk = Scenes.put(world, EntityType.HUSK, middle.offset(0, 0, 6));
        for (var mob : new Mob[]{beside, diagonal, husk}) {
            mob.setNoAi(true);
            mob.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 100_000, 4));
        }
    }

    @Override public String watch(ServerLevel world, BlockPos middle, int turn) {
        var player = world.getNearestPlayer(middle.getX(), middle.getY() + 10, middle.getZ(), 6, false);
        if (turn == 30) {
            if (beside.isOnFire() || diagonal.isOnFire()) throw new AssertionError("A cow burns without a cactus");
            world.setBlock(beside.blockPosition().west(), block("large_fiery_cactus").defaultBlockState(), 2 | 16);
            world.setBlock(diagonal.blockPosition().offset(1, 0, 1), block("fiery_cactus").defaultBlockState(), 2 | 16);
        }
        if (turn == 40) {
            if (!beside.isOnFire() || diagonal.isOnFire()) throw new AssertionError("beside " + beside.isOnFire() + ", diagonal " + diagonal.isOnFire());
            world.setBlock(beside.blockPosition().west(), Blocks.AIR.defaultBlockState(), 2 | 16);
            husk.setTarget(player);
            player.addEffect(new MobEffectInstance(ForgeRegistries.MOB_EFFECTS.getValue(id("lifesteal")), 100_000, 0));
        }
        if (turn == 60) {
            if (husk.hasEffect(MobEffects.WITHER) || husk.hasEffect(MobEffects.WEAKNESS)) throw new AssertionError("The husk suffers without the helmet");
            player.setItemSlot(EquipmentSlot.HEAD, new ItemStack(BuiltInRegistries.ITEM.get(id("supreme_helmet"))));
            husk.setTarget(player);
            turns = husk.tickCount;
        }
        if (turn <= 60) return null;
        // TT20 lets effects run by the clock when the server lags, so on a busy Mac the weakness comes and goes. Look every turn.
        if (!husk.hasEffect(MobEffects.WEAKNESS)) {
            if (turn < 100) return null;
            throw new AssertionError("The helmet did nothing to a husk after " + husk.getTarget() + " in " + (husk.tickCount - turns) + " turns, player with "
                    + player.getItemBySlot(EquipmentSlot.HEAD) + " and " + player.getActiveEffects() + ", husk with " + husk.getActiveEffects());
        }
        player.setItemSlot(EquipmentSlot.HEAD, ItemStack.EMPTY);
        return "only the cow beside the cactus burned, and the helmet worked";
    }
}
