package art.arcane.auramchronos.smoke;

import com.google.gson.Gson;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.AbstractFurnaceMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

final class ChronosInteraction {
    private record Response(int phase, String mode, int elapsed, long nanos, String result) {}
    private static final List<Response> responses = new ArrayList<>();
    private static ChronosLab.Visit last;
    private static long sent;

    private static void record(String result) {
        responses.add(new Response(last.phase(), last.mode(), last.elapsed(), sent == 0 ? 0 : System.nanoTime() - sent, result));
        if (responses.size() == 1 || !result.equals("opened")) System.out.println("Chronos menu " + responses.get(responses.size() - 1));
        sent = 0;
    }

    static void tick(Minecraft client) {
        if (BoxMenuReplay.ENABLED && client.player != null && client.player.containerMenu instanceof ShulkerBoxMenu menu) {
            if (sent != 0) {
                var stack = menu.getSlot(0).getItem();
                if (stack.is(Items.CARROT) && stack.getCount() == (last.elapsed() == 40 ? 3 : 5)) {
                    record("opened");
                }
            } else if (last != null && last == BoxMenuReplay.collect) {
                System.out.println("Chronos quick move " + last);
                client.gameMode.handleInventoryMouseClick(menu.containerId, 0, 0, ClickType.QUICK_MOVE, client.player);
                client.player.closeContainer();
            }
        } else if (!BoxMenuReplay.ENABLED && sent != 0 && client.player != null && client.player.containerMenu instanceof AbstractFurnaceMenu) {
            record("opened");
            client.player.closeContainer();
        }
        var request = ChronosLab.visit;
        if (request != last) {
            if (sent != 0) record("timeout");
            last = request;
            var address = request.address();
            var target = BoxMenuReplay.ENABLED ? Blocks.SHULKER_BOX : Blocks.FURNACE;
            if (client.player == null || client.gameMode == null || client.level == null || client.level.dimension() != Level.OVERWORLD
                    || !client.level.getBlockState(address).is(target) || !address.closerToCenterThan(client.player.position(), 4)) {
                record("not-ready");
            } else {
                var hit = new BlockHitResult(Vec3.atCenterOf(address), Direction.UP, address, false);
                sent = System.nanoTime();
                client.gameMode.useItemOn(client.player, InteractionHand.MAIN_HAND, hit);
            }
        }
        if (Files.exists(Path.of("chronos-pass.txt"))) {
            if (sent != 0) record("timeout");
            try {
                Files.writeString(Path.of("interactions.json"), new Gson().toJson(responses));
            } catch (IOException error) {
                throw new UncheckedIOException(error);
            }
        }
    }
}
