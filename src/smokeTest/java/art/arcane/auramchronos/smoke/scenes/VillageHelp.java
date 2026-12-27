package art.arcane.auramchronos.smoke.scenes;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import tallestegg.guardvillagers.GuardEntityType;
import tallestegg.guardvillagers.entities.Guard;
import tallestegg.guardvillagers.entities.GuardVillagersVillagerData;

import java.util.ArrayList;
import java.util.List;

/** A cleric heals a guard, smiths repair a golem and a guard's armor, and a farmer with the same patients does nothing. */
final class VillageHelp implements Scene {
    private final List<Villager> farmers = new ArrayList<>();
    private Villager cleric, smith, armorer;
    private final List<Mob> golems = new ArrayList<>();

    @Override public String mod() { return "guardvillagers"; }

    @Override public void build(ServerLevel world, BlockPos middle) {
        world.setDayTime(6000);
        cleric = room(world, middle.offset(-10, 0, -10), VillagerProfession.CLERIC, false);
        smith = room(world, middle.offset(10, 0, -10), VillagerProfession.WEAPONSMITH, true);
        armorer = room(world, middle.offset(-10, 0, 10), VillagerProfession.ARMORER, false);
        farmers.add(room(world, middle.offset(10, 0, 10), VillagerProfession.FARMER, false));
        farmers.add(room(world, middle, VillagerProfession.FARMER, true));
    }

    private Villager room(ServerLevel world, BlockPos middle, VillagerProfession trade, boolean golem) {
        Scenes.pen(world, middle, 3);
        var villager = Scenes.put(world, EntityType.VILLAGER, middle.offset(-1, 0, 0));
        // An experienced villager keeps its trade without a job block.
        villager.setVillagerData(villager.getVillagerData().setProfession(trade).setLevel(2));
        villager.setVillagerXp(20);
        Mob patient;
        if (golem) golems.add(patient = Scenes.put(world, EntityType.IRON_GOLEM, middle.offset(1, 0, 0)));
        else {
            Guard guard = Scenes.put(world, GuardEntityType.GUARD.get(), middle.offset(1, 0, 0));
            var worn = new ItemStack(Items.IRON_CHESTPLATE);
            worn.setDamageValue(worn.getMaxDamage() - 10);
            guard.guardInventory.setItem(1, worn);
            patient = guard;
        }
        patient.setHealth(patient.getMaxHealth() * (golem ? .3F : .5F));
        return villager;
    }

    private static GuardVillagersVillagerData record(Villager villager) { return (GuardVillagersVillagerData) villager; }

    @Override public String watch(ServerLevel world, BlockPos middle, int turn) {
        world.setDayTime(6000);
        for (var farmer : farmers) if (record(farmer).getTimesThrownPotion() + record(farmer).getTimesHealedGolem() + record(farmer).getTimesRepairedGuard() > 0)
            throw new AssertionError("A farmer did a cleric's or a smith's work");
        boolean healed = record(cleric).getTimesThrownPotion() > 0 || record(cleric).getLastThrownPotion() > 0;
        boolean mended = record(smith).getTimesHealedGolem() > 0 || record(smith).getLastRepairedGolem() > 0;
        boolean repaired = record(armorer).getTimesRepairedGuard() > 0 || record(armorer).getLastRepairedGuard() > 0;
        // Other mods let mobs recover by the clock, and on a slow server a golem would be well before anybody got to it.
        if (!mended) for (var golem : golems) golem.setHealth(Math.min(golem.getHealth(), golem.getMaxHealth() * .3F));
        if (turn == PATIENCE - 1 && !(healed && mended && repaired)) throw new AssertionError("healed " + healed + ", mended " + mended + ", repaired " + repaired);
        return healed && mended && repaired ? "the cleric healed, both smiths repaired and the farmers did not" : null;
    }
}
