package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.MachineEngine;
import art.arcane.auramchronos.PlayTurns;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketUtils;
import net.minecraft.network.protocol.game.ClientboundBlockChangedAckPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.util.thread.BlockableEventLoop;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.concurrent.atomic.AtomicInteger;

@Mixin(MinecraftServer.class)
abstract class ChronosInbox implements PlayTurns.Inbox {
    @Unique private final AtomicInteger auramchronos$packets = new AtomicInteger();
    @Override public AtomicInteger auramchronos$packets() { return auramchronos$packets; }

    @ModifyReturnValue(method = "shouldRun(Lnet/minecraft/server/TickTask;)Z", at = @At("RETURN"))
    private boolean auramchronos$play(boolean run) { return run || PlayTurns.waiting((MinecraftServer) (Object) this); }
}

@Mixin(PacketUtils.class)
abstract class ChronosPackets {
    @WrapOperation(method = "ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/util/thread/BlockableEventLoop;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/util/thread/BlockableEventLoop;executeIfPossible(Ljava/lang/Runnable;)V"))
    private static void auramchronos$arrive(BlockableEventLoop<?> loop, Runnable handler, Operation<Void> original) {
        if (!MachineEngine.INSTALLED || !(loop instanceof PlayTurns.Inbox inbox)) {
            original.call(loop, handler);
            return;
        }
        var packets = inbox.auramchronos$packets();
        packets.incrementAndGet();
        long arrived = System.nanoTime();
        original.call(loop, (Runnable) () -> {
            packets.decrementAndGet();
            PlayTurns.handle(arrived, handler);
        });
    }
}

@Mixin(ServerPlayerGameMode.class)
abstract class ChronosDigging {
    @Shadow @Final protected ServerPlayer player;
    @Shadow private int gameTicks;
    @Unique private final PlayTurns.Watch auramchronos$watch = new PlayTurns.Watch();

    @Shadow private int destroyProgressStart;

    @Inject(method = "handleBlockBreakAction", at = @At("HEAD"))
    private void auramchronos$dig(BlockPos pos, ServerboundPlayerActionPacket.Action action, Direction side, int height, int sequence, CallbackInfo info) {
        if (action == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK) auramchronos$watch.begin(player.server);
        // Both packets may have sat in the queue during one long tick. The time between their arrivals is what the player dug for.
        else if (action == ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK)
            destroyProgressStart = Math.min(destroyProgressStart, gameTicks - auramchronos$watch.spent(player.server));
    }

    // Nothing but block breaking reads this counter.
    @Inject(method = "tick", at = @At("HEAD"))
    private void auramchronos$turn(CallbackInfo info) { gameTicks += auramchronos$watch.extra(player.server); }
}

@Mixin(ServerGamePacketListenerImpl.class)
abstract class ChronosReplies {
    @Shadow public ServerPlayer player;
    @Shadow private int ackBlockChangesUpTo;
    @Shadow public abstract void send(Packet<?> packet);

    // The game would hold this until the end of the next tick, however long that takes.
    @WrapOperation(method = "handlePlayerAction", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;ackBlockChangesUpTo(I)V"))
    private void auramchronos$acknowledge(ServerGamePacketListenerImpl connection, int sequence, Operation<Void> original, @Local(argsOnly = true) ServerboundPlayerActionPacket packet) {
        original.call(connection, sequence);
        if (!MachineEngine.INSTALLED || ackBlockChangesUpTo < 0) return;
        // A block that is not quite broken yet may go in the next tick. Answering now would show it coming back.
        if (packet.getAction() == ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK && !player.level().getBlockState(packet.getPos()).isAir()) return;
        if (!PlayTurns.settle(player.serverLevel(), packet.getPos())) return;
        send(new ClientboundBlockChangedAckPacket(ackBlockChangesUpTo));
        ackBlockChangesUpTo = -1;
    }
}

@Mixin(ServerChunkCache.class)
abstract class ChronosPublisher implements PlayTurns.Publisher {
    @Shadow private ChunkHolder getVisibleChunkIfPresent(long chunk) { throw new AssertionError(); }

    @Override public void auramchronos$publish(int chunkX, int chunkZ) {
        var holder = getVisibleChunkIfPresent(ChunkPos.asLong(chunkX, chunkZ));
        var chunk = holder == null ? null : holder.getTickingChunk();
        if (chunk != null) holder.broadcastChanges(chunk);
    }
}
