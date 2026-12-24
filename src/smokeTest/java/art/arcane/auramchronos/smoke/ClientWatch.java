package art.arcane.auramchronos.smoke;

import art.arcane.auramchronos.DeferredPath;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Husk;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** What a player would see in singleplayer with Chronos on: blocks that stay dug, a machine that opens, a mob that finds its way. */
@Mod.EventBusSubscriber(modid = "auramchronos_smoke", value = Dist.CLIENT)
public final class ClientWatch {
    static final boolean ENABLED = Boolean.getBoolean("lab.clientWatch");
    private static final int DIGS = 4, SETTLED = 30, LIMIT = 2400;
    /** The hidden window has no mouse, so the client would let go of the block on every tick. */
    public static volatile boolean digging;

    private static volatile BlockPos stand;
    private static volatile Husk husk;
    private static volatile int workerSteps, turns;
    private static int ticks, dug, since = -1, opened;
    private static boolean built;
    private static double aside;
    private static volatile double crossing = Double.MAX_VALUE;

    private ClientWatch() {}

    private static BlockPos block(int index) { return stand.offset(index % 2, index / 2, 2); }
    private static BlockPos machine() { return stand.offset(-2, 0, 1); }
    private static Block centrifuge() { return BuiltInRegistries.BLOCK.get(new ResourceLocation("thermal", "machine_centrifuge")); }

    private static void build(MinecraftServer server) {
        var player = server.getPlayerList().getPlayers().get(0);
        var world = server.overworld();
        LoadHand.selectOrigin(player);
        var place = new BlockPos(200, 0, 200);
        world.getChunkAt(place);
        stand = world.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, place);
        server.setDifficulty(Difficulty.NORMAL, true);
        world.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, server);
        world.setDayTime(6000);
        var source = server.createCommandSourceStack();
        server.getCommands().performPrefixedCommand(source, "chronos on");
        server.getCommands().performPrefixedCommand(source, "chronos workers 4");
        for (var pos : BlockPos.betweenClosed(stand.offset(-4, 0, -6), stand.offset(18, 3, 6))) world.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        for (var pos : BlockPos.betweenClosed(stand.offset(-4, -1, -6), stand.offset(18, -1, 6))) world.setBlockAndUpdate(pos, Blocks.GRASS_BLOCK.defaultBlockState());
        for (int index = 0; index < DIGS; index++) world.setBlockAndUpdate(block(index), Blocks.STONE.defaultBlockState());
        world.setBlockAndUpdate(machine(), centrifuge().defaultBlockState());
        // The straight way to the player is shut. Going round takes a real route.
        for (int z = -3; z <= 3; z++) for (int y = 0; y < 3; y++) world.setBlockAndUpdate(stand.offset(8, y, z), Blocks.BRICKS.defaultBlockState());
        settle(player);
        spawn(world);
    }

    private static void settle(net.minecraft.server.level.ServerPlayer player) {
        player.setGameMode(GameType.SURVIVAL);
        player.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, MobEffectInstance.INFINITE_DURATION, 4, false, false));
        player.getInventory().setItem(player.getInventory().selected, new ItemStack(Items.IRON_PICKAXE));
        player.teleportTo(player.server.overworld(), stand.getX() + .5, stand.getY(), stand.getZ() + .5, 0, 20);
    }

    private static void spawn(ServerLevel world) {
        var mob = EntityType.HUSK.create(world);
        mob.moveTo(stand.getX() + 15.5, stand.getY(), stand.getZ() + .5, 90, 0);
        mob.setPersistenceRequired();
        if (!world.addFreshEntity(mob)) throw new AssertionError("No husk");
        husk = mob;
    }

    @SubscribeEvent public static void server(TickEvent.ServerTickEvent event) {
        if (!ENABLED || event.phase != TickEvent.Phase.END || husk == null) return;
        // Choosing an origin sends the player off once more, some time later.
        if (event.getServer().getTickCount() % 20 == 0) for (var player : event.getServer().getPlayerList().getPlayers())
            if (player.serverLevel() != event.getServer().overworld() || !stand.closerToCenterThan(player.position(), 3)
                    || player.gameMode.getGameModeForPlayer() != GameType.SURVIVAL) {
                LoadHand.selectOrigin(player);
                settle(player);
            }
        turns++;
        // The wall is one block thick and reaches three blocks to either side.
        if (Math.abs(husk.getX() - stand.getX() - 8.5) < .5) crossing = Math.min(crossing, Math.abs(husk.getZ() - stand.getZ() - .5));
        // A husk goes for whoever it can see, and the wall is in the way. Without this it strolls about until it happens to look round.
        if (husk.getTarget() == null && !event.getServer().getPlayerList().getPlayers().isEmpty()) husk.setTarget(event.getServer().getPlayerList().getPlayers().get(0));
        if (husk.getNavigation().getPath() instanceof DeferredPath path && !path.pending() && husk.getDeltaMovement().horizontalDistanceSqr() > 1e-4) workerSteps++;
    }

    private static void fail(String reason) { throw new AssertionError("Client watch: " + reason + " after " + ticks + " ticks and " + turns + " server turns, dug " + dug + ", opened " + opened
            + ", worker steps " + workerSteps + ", husk " + (husk == null ? null : husk.position()) + ", stand " + stand + ", " + view()); }

    private static String view() {
        var client = Minecraft.getInstance();
        return "player " + client.player.position() + " in " + client.level.dimension().location() + (client.player.onGround() ? "" : " off the ground") + ", mode "
                + client.gameMode.getPlayerMode() + ", screen " + client.screen + ", sees " + (stand == null ? null : client.level.getBlockState(block(DIGS - 1)));
    }

    static void tick(Minecraft client) throws IOException {
        var player = client.player;
        if (player == null || client.level == null || client.gameMode == null || !client.hasSingleplayerServer()) return;
        // Counted in turns the server really had. A busy machine gives it fewer than the client.
        if (++ticks > LIMIT * 4 || turns > LIMIT) fail("ran out of time");
        if (ticks < 100) return;
        if (!built) {
            built = true;
            var server = client.getSingleplayerServer();
            server.execute(() -> build(server));
            return;
        }
        if (stand == null || client.level.dimension() != net.minecraft.world.level.Level.OVERWORLD) return;
        if (client.gameMode.getPlayerMode() != GameType.SURVIVAL) return;
        // Its own client copy has to go round the end of the wall, not through it. It may do so while the player still digs.
        var seen = husk == null ? null : client.level.getEntity(husk.getId());
        if (seen != null) aside = Math.max(aside, Math.abs(seen.getZ() - stand.getZ() - .5));
        if (dug < DIGS) {
            if (dug == 0 && !digging && (!client.level.getBlockState(block(DIGS - 1)).is(Blocks.STONE) || !stand.closerToCenterThan(player.position(), 2) || !player.onGround())) return;
            var pos = block(dug);
            digging = true;
            if (client.level.getBlockState(pos).isAir()) {
                if (since < 0) since = ticks;
                // Long enough for the server to disagree.
                if (ticks - since < SETTLED) return;
                dug++;
                since = -1;
            } else if (since >= 0) fail("block " + dug + " came back");
            else client.gameMode.continueDestroyBlock(pos, Direction.NORTH);
            digging = dug < DIGS;
            return;
        }
        if (opened == 0) {
            if (!client.level.getBlockState(machine()).is(centrifuge())) return;
            opened = 1;
            client.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, new BlockHitResult(machine().getCenter(), Direction.EAST, machine(), false));
        } else if (opened == 1 && player.containerMenu != player.inventoryMenu) {
            opened = 2;
            player.closeContainer();
        }
        if (seen == null) return;
        if (opened < 2 || seen.distanceTo(player) > 3) return;
        for (int index = 0; index < DIGS; index++) if (!client.level.getBlockState(block(index)).isAir()) fail("block " + index + " came back later");
        if (workerSteps == 0) fail("the husk never walked a worker's route");
        if (aside < 3 || crossing < 3) fail("the husk came through the wall, " + aside + " aside, " + crossing + " where it passed");
        Files.write(Path.of("chronos-pass.txt"), List.of("Client: " + DIGS + " blocks stayed dug, the centrifuge opened, a husk came round a wall in " + turns
                + " turns, " + workerSteps + " of them on worker routes."));
    }
}
