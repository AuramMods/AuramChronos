package art.arcane.auramchronos.smoke.scenes;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.fml.ModList;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

public final class Scenes {
    // Suppliers, so a scene for a mod that is not installed never loads its classes.
    private record Entry(String mod, Supplier<Supplier<Scene>> scene) {}
    private static final List<Entry> ALL = List.of(
            new Entry("minecraft", () -> DatapackSelectors::new),
            new Entry("minecraft", () -> FullGrids::new),
            new Entry("minecraft", () -> PlacesAround::new),
            new Entry("bewitchment", () -> WardedHusk::new),
            new Entry("royalvariations", () -> RoyalVictims::new),
            new Entry("royalvariations", () -> RoyalGaze::new),
            new Entry("guardvillagers", () -> VillageHelp::new),
            new Entry("guardvillagers", () -> VillageDefence::new),
            new Entry("amendments", () -> CauldronReaction::new),
            new Entry("dreamtinker", () -> GoldenFace::new),
            new Entry("twilightforest", () -> NagaCharge::new),
            new Entry("twilightforest", () -> RedcapTnt::new),
            new Entry("occultism", () -> SpiritWork::new),
            new Entry("industrialforegoing", () -> StoneWorks::new),
            new Entry("incendium", () -> CastleStands::new),
            new Entry("ars_nouveau", () -> ArsHelpers::new),
            new Entry("terramity", () -> BossPedestal::new),
            new Entry("block_factorys_bosses", () -> BossesRiseCinematic::new),
            new Entry("pehkui", () -> InteractionBoxes::new),
            new Entry("astral_dimension", () -> AstralChecks::new));

    private Scenes() {}

    public static List<Scene> installed() {
        var scenes = new ArrayList<Scene>();
        for (var entry : ALL) if (ModList.get().isLoaded(entry.mod)) scenes.add(entry.scene.get().get());
        return scenes;
    }

    /** Glass walls, so that nobody wanders into another scene. */
    static void pen(ServerLevel world, BlockPos middle, int reach) {
        for (int x = -reach; x <= reach; x++) for (int z = -reach; z <= reach; z++) if (Math.abs(x) == reach || Math.abs(z) == reach)
            for (int up = 0; up < 4; up++) world.setBlock(middle.offset(x, up, z), Blocks.GLASS.defaultBlockState(), 2);
    }

    /** Endermen that see the sky by day leave. */
    static void roof(ServerLevel world, BlockPos middle, int reach) {
        for (int x = -reach; x <= reach; x++) for (int z = -reach; z <= reach; z++) world.setBlock(middle.offset(x, 4, z), Blocks.STONE.defaultBlockState(), 2);
    }

    static <Kind extends Mob> Kind put(ServerLevel world, EntityType<Kind> type, BlockPos pos) {
        var mob = type.create(world);
        mob.moveTo(pos.getX() + .5, pos.getY(), pos.getZ() + .5, 0, 0);
        mob.finalizeSpawn(world, world.getCurrentDifficultyAt(pos), MobSpawnType.COMMAND, null, null);
        mob.setPersistenceRequired();
        if (!world.addFreshEntity(mob)) throw new AssertionError("Cannot spawn " + type);
        return mob;
    }
}
