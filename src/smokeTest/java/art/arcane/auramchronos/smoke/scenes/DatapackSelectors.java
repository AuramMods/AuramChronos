package art.arcane.auramchronos.smoke.scenes;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.List;

/** What a datapack does with tags and scores: add, look up, take away, pick the oldest, and clean up. */
final class DatapackSelectors implements Scene {
    private static int runs;
    private final String own = "scene" + ++runs;
    private final List<Integer> seen = new ArrayList<>();

    @Override public String mod() { return "minecraft"; }

    private int run(ServerLevel world, String command) {
        var server = world.getServer();
        return server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command.replace("OWN", own));
    }

    @Override public void build(ServerLevel world, BlockPos middle) {
        run(world, "scoreboard objectives add OWN dummy");
        for (int count = 0; count < 5; count++)
            run(world, "summon armor_stand " + (middle.getX() + count) + " " + middle.getY() + " " + middle.getZ() + " {NoGravity:1b,Tags:[\"OWN\",\"number" + count + "\"]}");
    }

    private String numbers(ServerLevel world, BlockPos middle, String tag) {
        return world.getEntitiesOfClass(Entity.class, new AABB(middle).inflate(12), entity -> entity.getTags().contains(tag.replace("OWN", own))).stream()
                .flatMap(entity -> entity.getTags().stream()).filter(name -> name.startsWith("number")).sorted().toList().toString();
    }

    @Override public String watch(ServerLevel world, BlockPos middle, int turn) {
        switch (turn) {
            case 5 -> {
                seen.add(run(world, "execute if entity @e[tag=OWN]"));
                seen.add(run(world, "tag @e[tag=OWN,limit=2] add OWN_first"));
                seen.add(run(world, "scoreboard players add @e[tag=OWN,tag=!OWN_first] OWN 3"));
                seen.add(run(world, "scoreboard players set nobody OWN 9"));
            }
            case 7 -> {
                seen.add(run(world, "execute if entity @e[scores={OWN=1..}]"));
                seen.add(run(world, "execute if entity @e[type=armor_stand,tag=OWN_first]"));
                seen.add(run(world, "execute if entity @e[type=pig,tag=OWN]"));
                seen.add(run(world, "execute positioned " + middle.getX() + " " + middle.getY() + " " + middle.getZ() + " if entity @e[tag=OWN,distance=..2.6]"));
                seen.add(run(world, "execute positioned " + middle.getX() + " " + (middle.getY() + 40) + " " + middle.getZ() + " if entity @e[tag=OWN,distance=..2.6]"));
                seen.add(run(world, "tag @e[tag=OWN_first,limit=1] remove OWN"));
            }
            case 9 -> {
                seen.add(run(world, "execute if entity @e[tag=OWN]"));
                seen.add(run(world, "scoreboard players reset @e[tag=OWN,scores={OWN=3},limit=1] OWN"));
                seen.add(run(world, "execute if entity @e[scores={OWN=1..}]"));
                seen.add(run(world, "execute if entity @e[scores={OWN=1..,never_made=1}]"));
            }
            case 11 -> {
                var left = numbers(world, middle, "OWN") + numbers(world, middle, "OWN_first");
                seen.add(run(world, "kill @e[tag=OWN]"));
                if (seen.get(0) != 5 || seen.get(1) != 2 || seen.get(4) != 3) throw new AssertionError("Selectors found " + seen);
                return seen + " " + left;
            }
            default -> {}
        }
        return null;
    }
}
