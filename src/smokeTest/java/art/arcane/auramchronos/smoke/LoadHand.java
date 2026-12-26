package art.arcane.auramchronos.smoke;

import com.mojang.authlib.GameProfile;
import io.netty.bootstrap.Bootstrap;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.DefaultEventLoopGroup;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.channel.local.LocalChannel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.Connection;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBlockChangedAckPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundKeepAlivePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundKeepAlivePacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.network.NetworkConstants;

import java.net.SocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.locks.LockSupport;

/** A client that keeps its own time and digs at vanilla speed. Its packets take the ordinary route to the server. */
final class LoadHand extends SimpleChannelInboundHandler<Packet<?>> {
    private static final DefaultEventLoopGroup NETWORK = new DefaultEventLoopGroup(1, new io.netty.util.concurrent.DefaultThreadFactory("lab-network", true));
    private static SocketAddress address;
    record Dig(String phase, long start, long end, double breakMillis, double ackMillis, boolean reappeared, boolean missed) {}

    final BlockPos stand;
    final List<BlockPos> wall = new ArrayList<>();
    final List<Dig> digs = java.util.Collections.synchronizedList(new ArrayList<>());
    private final Channel channel;
    private ServerPlayer player;
    private volatile float speed;
    private volatile boolean running;
    private volatile BlockPos target;
    private volatile long brokenAt, startAck, stopAck;
    private volatile int startSequence, stopSequence;
    private volatile boolean stopped, reappeared;

    LoadHand(MinecraftServer server, BlockPos stand) {
        super(false);
        this.stand = stand;
        if (address == null) address = server.getConnection().startMemoryChannel();
        channel = new Bootstrap().group(NETWORK).channel(LocalChannel.class).handler(this).connect(address).syncUninterruptibly().channel();
    }

    /** Joins once the server side of the connection exists. Returns true when the player is in the world. */
    boolean join(MinecraftServer server, String name) {
        if (player != null) return true;
        Connection connection = null;
        for (var candidate : server.getConnection().getConnections())
            if (candidate.isConnected() && channel.localAddress().equals(candidate.channel().remoteAddress())) connection = candidate;
        if (connection == null) return false;
        connection.channel().attr(io.netty.util.AttributeKey.<String>valueOf("fml:netversion")).set(NetworkConstants.NOVERSION);
        connection.setProtocol(ConnectionProtocol.PLAY);
        player = new ServerPlayer(server, server.overworld(),
                new GameProfile(UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)), name));
        player.setPos(stand.getX() + .5, stand.getY(), stand.getZ() + .5);
        server.getPlayerList().placeNewPlayer(connection, player);
        return true;
    }

    void settle(ServerLevel world) {
        if (player.level() != world || !player.blockPosition().equals(stand)) {
            selectOrigin(player);
            player.teleportTo(world, stand.getX() + .5, stand.getY(), stand.getZ() + .5, 0, 0);
        }
        player.setGameMode(GameType.SURVIVAL);
        player.setInvulnerable(true);
        player.getInventory().selected = 0;
        var pick = new ItemStack(Items.IRON_PICKAXE);
        pick.getOrCreateTag().putBoolean("Unbreakable", true);
        player.getInventory().setItem(0, pick);
        for (var pos : BlockPos.betweenClosed(stand.offset(-2, 0, -2), stand.offset(2, 2, 2))) {
            int reach = Math.max(Math.abs(pos.getX() - stand.getX()), Math.abs(pos.getZ() - stand.getZ()));
            world.setBlock(pos, reach == 0 ? Blocks.AIR.defaultBlockState() : Blocks.STONE.defaultBlockState(), 2);
            if (reach == 1) wall.add(pos.immutable());
        }
        for (int level : new int[]{-1, 3}) for (var pos : BlockPos.betweenClosed(stand.offset(-2, level, -2), stand.offset(2, level, 2)))
            world.setBlock(pos, Blocks.GLASS.defaultBlockState(), 2);
    }

    /** Stands over a place and leaves it alone. In the full pack mobs hardly move without a player near them. */
    void visit(ServerLevel world, BlockPos middle) {
        selectOrigin(player);
        var perch = middle.above(10);
        world.setBlock(perch.below(), Blocks.GLASS.defaultBlockState(), 2);
        // Nothing picks a fight with a player in creative mode.
        player.setGameMode(GameType.CREATIVE);
        player.setInvulnerable(true);
        player.teleportTo(world, perch.getX() + .5, perch.getY(), perch.getZ() + .5, 0, 90);
    }

    /** While their origin is being prepared, the pack makes new players spectators, whom mobs do not see. */
    boolean stands(ServerLevel world, BlockPos middle) { return player.level() == world && !player.isSpectator() && player.blockPosition().distManhattan(middle.above(10)) < 4; }

    /** The pack holds new players in a dimension of their own until they have chosen where to begin. */
    static void selectOrigin(ServerPlayer player) {
        if (!player.level().dimension().location().toString().equals("auram:zero")) return;
        try {
            var origins = Class.forName("art.arcane.auram.origin.OriginApi");
            var select = origins.getDeclaredMethod("select", ServerPlayer.class, net.minecraft.resources.ResourceLocation.class);
            select.setAccessible(true);
            select.invoke(null, player, origins.getField("KITCHEN_SINK").get(null));
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Could not select the disposable origin", error);
        }
    }

    ServerPlayer player() { return player; }

    /** Puts back what was dug and refreshes the speed the client believes in. Runs on the server thread. */
    void tend(ServerLevel world) {
        speed = Blocks.STONE.defaultBlockState().getDestroyProgress(player, world, wall.get(0));
        player.getFoodData().setFoodLevel(20);
        player.getFoodData().setSaturation(20);
        var busy = target;
        for (var pos : wall) if (!pos.equals(busy) && world.getBlockState(pos).isAir()) world.setBlock(pos, Blocks.STONE.defaultBlockState(), 2);
    }

    void start() {
        running = true;
        var thread = new Thread(this::dig, "lab-hand-" + stand.getX());
        thread.setDaemon(true);
        thread.start();
    }

    void stop() { running = false; }

    private static double millis(long from, long to) { return (to - from) / 1e6; }

    private void dig() {
        int sequence = 0;
        for (int index = 0; running; index++) {
            var pos = wall.get(index % wall.size());
            int turns = (int) Math.ceil(1 / speed);
            var phase = LoadLab.phase();
            brokenAt = startAck = stopAck = 0;
            stopped = reappeared = false;
            startSequence = ++sequence;
            stopSequence = ++sequence;
            target = pos;
            long start = System.nanoTime();
            send(new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, pos, Direction.UP, startSequence));
            for (int turn = 1; turn <= turns; turn++) {
                while (millis(start, System.nanoTime()) < turn * 50) LockSupport.parkNanos(500_000);
                // A client says it is standing on every turn. Without that the game digs five times slower.
                send(new ServerboundMovePlayerPacket.StatusOnly(true));
            }
            stopped = true;
            long stop = System.nanoTime();
            send(new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK, pos, Direction.UP, stopSequence));
            while (running && (brokenAt == 0 || stopAck == 0) && millis(stop, System.nanoTime()) < 5000) LockSupport.parkNanos(500_000);
            if (!running) break;
            boolean missed = brokenAt == 0 || stopAck == 0;
            double first = startAck == 0 ? 5000 : millis(start, startAck), second = stopAck == 0 ? 5000 : millis(stop, stopAck);
            if (phase.equals(LoadLab.phase())) digs.add(new Dig(phase, start, System.nanoTime(), missed ? 5000 : millis(start, brokenAt), Math.max(first, second), reappeared, missed));
            // The server puts blocks back while no one aims at them.
            target = null;
            LockSupport.parkNanos(150_000_000);
            send(new ServerboundMovePlayerPacket.StatusOnly(true));
        }
    }

    private void send(Packet<?> packet) { channel.writeAndFlush(packet); }

    private void seen(BlockPos pos, boolean air) {
        if (!pos.equals(target)) return;
        if (air) {
            if (brokenAt == 0) brokenAt = System.nanoTime();
        } else if (stopped) reappeared = true;
    }

    @Override protected void channelRead0(ChannelHandlerContext context, Packet<?> packet) {
        if (packet instanceof ClientboundBlockChangedAckPacket ack) {
            long now = System.nanoTime();
            if (startAck == 0 && ack.sequence() >= startSequence) startAck = now;
            if (stopAck == 0 && ack.sequence() >= stopSequence) {
                stopAck = now;
                // The client drops its guess here. Without an earlier update the block visibly comes back.
                if (brokenAt == 0) reappeared = true;
            }
        } else if (packet instanceof ClientboundBlockUpdatePacket update) seen(update.getPos(), update.getBlockState().isAir());
        else if (packet instanceof ClientboundSectionBlocksUpdatePacket update) update.runUpdates((pos, state) -> seen(pos.immutable(), state.isAir()));
        else if (packet instanceof ClientboundKeepAlivePacket alive) send(new ServerboundKeepAlivePacket(alive.getId()));
        else if (packet instanceof ClientboundPlayerPositionPacket moved) send(new ServerboundAcceptTeleportationPacket(moved.getId()));
        else if (packet instanceof net.minecraft.network.protocol.BundlePacket<?> bundle) for (var part : bundle.subPackets()) channelRead0(context, part);
    }

    @Override public void exceptionCaught(ChannelHandlerContext context, Throwable problem) {
        com.mojang.logging.LogUtils.getLogger().warn("Lab client", problem);
    }
}
