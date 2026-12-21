package art.arcane.auramchronos.smoke;

import art.arcane.auramchronos.MachineEngine;
import art.arcane.auramchronos.Spawners;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.fml.ModList;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

final class EngineSpawnerReplay {
    private static final BlockPos POS = new BlockPos(326, 314, 4);
    private static final BlockPos TARGET = POS.east(2);
    private final List<String> reference = new ArrayList<>();
    private final boolean botania = ModList.get().isLoaded("botania");
    private final boolean pneumatic = ModList.get().isLoaded("pneumaticcraft");
    private FakePlayer player;
    private EmbeddedChannel channel;
    private SpawnerBlockEntity live;
    private EngineWitness.Counts visits;
    private Entity agitator;

    private void configure(int delay, boolean controlled) {
        var data = new CompoundTag();
        data.putShort("Delay", (short) delay);
        data.putShort("RequiredPlayerRange", (short) 6);
        data.putShort("MaxNearbyEntities", (short) 1);
        data.putShort("SpawnRange", (short) 4);
        data.putShort("MinSpawnDelay", (short) 35);
        data.putShort("MaxSpawnDelay", (short) 35);
        data.putShort("SpawnCount", (short) 1);
        data.putBoolean("ignore_players", controlled);
        data.putBoolean("redstone_control", controlled);
        var spawn = new CompoundTag();
        var entity = new CompoundTag();
        entity.putString("id", "minecraft:armor_stand");
        entity.putBoolean("NoGravity", true);
        var position = new ListTag();
        for (double value : new double[]{TARGET.getX() + .5, TARGET.getY(), TARGET.getZ() + .5}) position.add(DoubleTag.valueOf(value));
        entity.put("Pos", position);
        spawn.put("entity", entity);
        data.put("SpawnData", spawn);
        live.load(data);
    }

    private void attach(ServerLevel world, boolean install) throws ReflectiveOperationException {
        var tracker = Class.forName("me.desht.pneumaticcraft.common.semiblock.SemiblockTracker");
        var instance = tracker.getMethod("getInstance").invoke(null);
        if (install) {
            var types = Class.forName("me.desht.pneumaticcraft.common.core.ModEntityTypes");
            var type = (EntityType<?>) ((Supplier<?>) types.getField("SPAWNER_AGITATOR").get(null)).get();
            agitator = type.create(world);
            var attachment = Class.forName("me.desht.pneumaticcraft.api.semiblock.ISemiBlock");
            tracker.getMethod("putSemiblock", Level.class, BlockPos.class, attachment).invoke(instance, world, POS, agitator);
        } else {
            tracker.getMethod("clearSemiblock", Level.class, BlockPos.class, Direction.class).invoke(instance, world, POS, null);
            agitator = null;
        }
    }

    void before(ServerLevel world, int turn, EngineWitness witness) {
        if (turn == 1) {
            player = new FakePlayer(world, new GameProfile(new UUID(0, 449), "ChronosRange"));
            var connection = new Connection(PacketFlow.SERVERBOUND);
            channel = new EmbeddedChannel(connection);
            player.connection = new ServerGamePacketListenerImpl(world.getServer(), connection, player) {
                @Override public void send(Packet<?> packet, PacketSendListener listener) {}
            };
            world.setBlock(POS, Blocks.AIR.defaultBlockState(), 18);
            world.setBlock(POS, BuiltInRegistries.BLOCK.get(new ResourceLocation("minecraft:spawner")).defaultBlockState(), 18);
            live = (SpawnerBlockEntity) world.getBlockEntity(POS);
            configure(15, false);
            var cases = new ArrayList<>(List.of("strict radius", "departure", "obstruction", "spawn", "nearby cap", "delay reset"));
            if (live instanceof Spawners.Controls) cases.add("Apotheosis redstone");
            if (botania) cases.add("Botania mana");
            if (pneumatic) cases.add("PneumaticCraft agitator");
            visits = witness.watch(live, this, cases.toArray(String[]::new));
        }
        if (turn == 63) world.setBlock(TARGET, Blocks.STONE.defaultBlockState(), 18);
        if (turn == 69) world.setBlock(TARGET, Blocks.AIR.defaultBlockState(), 18);
        if (turn == 85) for (var stand : stands(world)) stand.setPos(TARGET.getX() + 1.5, TARGET.getY(), TARGET.getZ() + .5);
        if (turn == 110 || turn == 150) stands(world).forEach(Entity::discard);
        if (turn == 155) configure(-1, false);
        if (turn == 200) configure(23, true);
        if (turn == 210) world.setBlockAndUpdate(POS.west(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        if (turn == 218) world.setBlockAndUpdate(POS.west(), Blocks.AIR.defaultBlockState());
        if (turn == 240) configure(30, false);
        try {
            if (botania && turn == 250) world.setBlock(POS.above(), BuiltInRegistries.BLOCK.get(
                    new ResourceLocation("botania:spawner_claw")).defaultBlockState(), 18);
            if (botania && turn == 258) {
                var claw = world.getBlockEntity(POS.above());
                claw.getClass().getMethod("receiveMana", int.class).invoke(claw, 18);
            }
            if (botania && turn == 273) world.setBlock(POS.above(), Blocks.AIR.defaultBlockState(), 18);
            if (pneumatic && (turn == 300 || turn == 310)) attach(world, turn == 300);
        } catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
    }

    void player(ServerLevel world, int turn, boolean entering) {
        if (player == null || player.level() != world) return;
        if (!entering) {
            world.players().remove(player);
            return;
        }
        if (turn == 145 || turn == 156) MachineEngine.playerChanged(player, true);
        if (turn < 36 || turn >= 145 && turn != 155) return;
        world.players().add(player);
        if (turn == 36 || turn == 40 || turn == 50 || turn == 60 || turn == 155) {
            double distance = turn == 36 || turn == 50 ? 6 : 5.99;
            player.setPos(POS.getX() + .5 - distance, POS.getY() + .5, POS.getZ() + .5);
            MachineEngine.playerChanged(player, false);
        }
    }

    private List<ArmorStand> stands(ServerLevel world) {
        return world.getEntitiesOfClass(ArmorStand.class, new AABB(TARGET).inflate(1));
    }

    void after(ServerLevel world, int turn, boolean enabled) {
        if (turn == 156) channel.finishAndReleaseAll();
        int delay = live.saveWithoutMetadata().getShort("Delay");
        int spawned = stands(world).size();
        String row = delay + ":" + spawned;
        if (!enabled) reference.add(row);
        else if (!row.equals(reference.get(turn - 1))) throw new AssertionError("spawner " + turn + " " + row + " vs " + reference.get(turn - 1));
        if (turn == 39 && delay != 15 || turn == 59 && delay != 5 || turn == 68 && (delay != 0 || spawned != 0)
                || (turn == 69 || turn == 105 || turn == 141) && (delay != 35 || spawned != 1)
                || turn == 155 && delay != 34 || turn == 224 && delay != (live instanceof Spawners.Controls ? 15 : 23)
                || turn == 272 && delay != (botania ? 27 : 30) || turn == 404 && delay != 30 - (botania ? 3 : 0) - (pneumatic ? 10 : 0))
            throw new AssertionError("spawner at " + turn + " " + row + " " + visits.effects + " " + live.saveWithoutMetadata());
        if (turn == 404 && (enabled ? visits.bound > 45 || visits.count("host") > 10 || visits.count("near") > 15
                : visits.count("host") != 404 || visits.count("near") < 350)) throw new AssertionError(counts());
    }

    String counts() { return " spawner=" + visits.bound + " spawnHost=" + visits.count("host") + " spawnNear=" + visits.count("near"); }
}
