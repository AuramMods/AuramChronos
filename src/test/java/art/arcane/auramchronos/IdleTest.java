package art.arcane.auramchronos;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.entity.EntityEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.entity.living.LivingEvent.LivingTickEvent;
import org.junit.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;

import java.io.IOException;
import java.io.UncheckedIOException;

import static org.junit.Assert.*;
import static org.objectweb.asm.Opcodes.NOP;

public class IdleTest {
    private static final ClassLoader LOADER = IdleTest.class.getClassLoader();
    private static final String OWNER = Type.getInternalName(Listeners.class);
    private static final String TICK = Type.getDescriptor(LivingTickEvent.class);
    private static final String DESC = "(" + TICK + ")V";
    private final Idle idle = new Idle(IdleTest::read, LOADER);
    private static boolean initialized;

    private static ClassNode read(String name) {
        try (var in = LOADER.getResourceAsStream(name + ".class")) {
            if (in == null) return null;
            var node = new ClassNode();
            new ClassReader(in).accept(node, ClassReader.SKIP_DEBUG);
            return node;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static class Listeners {
        static Object saved;
        int changed;

        static void player(LivingTickEvent e) { if (e.getEntity() instanceof Player) saved = e; }
        void bridge(LivingTickEvent e) {
            LivingEvent living = e;
            EntityEvent entity = e;
            if (living.getEntity() instanceof Cow || entity.getEntity() instanceof Player) changed++;
        }
        void casts(LivingTickEvent e) {
            Object mob = e.getEntity();
            if (e == null || mob == null || !(mob instanceof Zombie)) changed++;
            else if (((Zombie) mob).level().isClientSide) changed++;
        }
        void server(LivingTickEvent e) {
            Level level = e.getEntity().level();
            if (level == null || level.isClientSide) changed++;
        }
        void world(LivingTickEvent e) { if (e.getEntity().getCommandSenderWorld().isClientSide) changed++; }
        void ticks(LivingTickEvent e) {
            if (e.getEntity().tickCount % 20 == 0 && e.getEntity() instanceof Player) changed++;
        }
        void cancelled(LivingTickEvent e) { if (!e.isCanceled() && e.getEntity() instanceof Player) changed++; }
        static void extra(long captured, Object value, LivingTickEvent e) {
            if (value == null) player(e);
            else if (e.getEntity() instanceof Cow) saved = value;
        }
        void helpers(LivingTickEvent e) {
            if (selected(identity(e)) || Helper.other(e.getEntity(), null, 300)) changed++;
        }
        private LivingEntity identity(LivingTickEvent e) { return e.getEntity(); }
        final boolean selected(Entity entity) { return entity instanceof Player; }
        void virtual(LivingTickEvent e) { open(e); }
        void open(LivingTickEvent e) {}
        void exact(LivingTickEvent e) {
            if (e.getEntity() instanceof Special special && special.active()) changed++;
        }
        void effect(LivingTickEvent e) { changed = 1; }
        void writes(LivingTickEvent e) { saved = e; }
        void array(Object[] a, LivingTickEvent e) { a[0] = e; }
        void escapes(LivingTickEvent e) { saved = new Object(); }
        void dynamic(LivingTickEvent e) { Runnable r = this::noop; }
        void noop() {}
        void monitor(LivingTickEvent e) { synchronized (e) {} }
        synchronized void locked(LivingTickEvent e) {}
        void throwsNull(LivingTickEvent e) { throw null; }
        void cast(LivingTickEvent e) { Player p = (Player) e.getEntity(); }
        void dereference(Listeners maybe, LivingTickEvent e) { maybe.selected(e.getEntity()); }
        void unknownCast(Object maybe, LivingTickEvent e) { Player p = (Player) maybe; }
        void unknown(Object maybe, LivingTickEvent e) { if (maybe == null) changed++; }
        void external(LivingTickEvent e) { System.nanoTime(); }
        void persistent(LivingTickEvent e) { e.getEntity().getPersistentData(); }
        void loop(LivingTickEvent e) { while (true) {} }
        void recursive(LivingTickEvent e) { recursiveHelper(e); }
        private void recursiveHelper(LivingTickEvent e) { recursiveHelper(e); }
        void divided(LivingTickEvent e) { int x = 5 / e.getEntity().tickCount; }
        void hidden(LivingTickEvent e) { if (e.getEntity().tickCount == 7) changed++; }
        void lazy(LivingTickEvent e) { Lazy.empty(); }
        void different(LivingTickEvent e) { if (flag(e)) changed++; }
        static boolean flag(LivingTickEvent e) { return e.getEntity().tickCount > 0; }
        void same(LivingTickEvent e) { if (sameValue(e) != 200) changed++; }
        static int sameValue(LivingTickEvent e) { if (e.isCanceled()) return 200; return 200; }
    }

    static class Helper {
        static boolean other(Entity mob, Object absent, int count) {
            return absent != null || (Player) absent != null || count * 2 - 1 != 599 || mob instanceof Cow;
        }
    }

    static class Lazy {
        static { initialized = true; }
        static void empty() {}
        static void listen(LivingTickEvent e) {}
    }

    static class Special extends Zombie {
        Special() { super(null); }
        public boolean active() { return false; }
    }

    static class Overridden extends Special {
        @Override public Level level() { Listeners.saved = this; return null; }
        @Override public boolean active() { Listeners.saved = this; return false; }
    }

    static class Descendant extends Overridden {}

    private boolean ignores(String name, Class<?> subject) { return idle.ignores(OWNER, name, DESC, subject); }

    @Test public void typesAndBridges() {
        assertTrue(ignores("player", Zombie.class));
        assertFalse(ignores("player", ServerPlayer.class));
        assertTrue(ignores("bridge", Zombie.class));
        assertFalse(ignores("bridge", Cow.class));
        assertFalse(ignores("bridge", ServerPlayer.class));
        assertTrue(ignores("casts", Zombie.class));
        assertFalse(ignores("casts", Cow.class));
        assertTrue(ignores("cast", ServerPlayer.class));
        assertTrue(idle.ignores(OWNER, "extra", "(JLjava/lang/Object;" + TICK + ")V", Zombie.class));
        assertFalse(idle.ignores(OWNER, "extra", "(JLjava/lang/Object;" + TICK + ")V", Cow.class));
    }

    @Test public void serverAndUnknownBranches() {
        for (String name : new String[]{"server", "world", "ticks", "cancelled", "same"}) assertTrue(name, ignores(name, Zombie.class));
        assertFalse(ignores("ticks", ServerPlayer.class));
        assertFalse(ignores("cancelled", ServerPlayer.class));
        assertFalse(ignores("different", Zombie.class));
    }

    @Test public void followsOnlyResolvedCalls() {
        assertTrue(ignores("helpers", Zombie.class));
        assertFalse(ignores("helpers", Cow.class));
        assertFalse(ignores("helpers", ServerPlayer.class));
        assertFalse(ignores("virtual", Zombie.class));
        assertTrue(ignores("exact", Special.class));
        for (var subject : new Class<?>[]{Overridden.class, Descendant.class})
            for (String name : new String[]{"server", "world", "exact"}) assertFalse(name, ignores(name, subject));
    }

    @Test public void possibleEffectsAndFailuresKeepTheCall() {
        for (String name : new String[]{"effect", "writes", "escapes", "dynamic", "monitor", "locked", "throwsNull", "cast",
                "external", "persistent", "loop", "recursive", "divided", "hidden"}) assertFalse(name, ignores(name, Zombie.class));
        assertFalse(idle.ignores(OWNER, "array", "([Ljava/lang/Object;" + TICK + ")V", Zombie.class));
        assertFalse(idle.ignores(OWNER, "dereference", "(L" + OWNER + ";" + TICK + ")V", Zombie.class));
        for (String name : new String[]{"unknownCast", "unknown"})
            assertFalse(idle.ignores(OWNER, name, "(Ljava/lang/Object;" + TICK + ")V", Zombie.class));
    }

    @Test public void doesNotRunOrSkipClassInitialization() {
        assertFalse(ignores("lazy", Zombie.class));
        assertFalse(idle.ignores(Type.getInternalName(Lazy.class), "listen", DESC, Zombie.class));
        assertFalse(initialized);
    }

    @Test public void missingCodeAndUnrecognizedSignaturesKeepTheCall() {
        assertFalse(new Idle(n -> null, LOADER).ignores(OWNER, "player", DESC, Zombie.class));
        assertFalse(new Idle(n -> n.equals(OWNER) ? read(n) : null, LOADER).ignores(OWNER, "helpers", DESC, Zombie.class));
        assertFalse(ignores("missing", Zombie.class));
        var node = read(OWNER);
        var player = node.methods.stream().filter(m -> m.name.equals("player")).findFirst().orElseThrow();
        var proof = new Idle(n -> node, LOADER);
        for (var insn : player.instructions) if (insn instanceof MethodInsnNode call) {
            call.desc = "()Ljava/lang/Object;";
            assertFalse(proof.ignores(OWNER, "player", DESC, Zombie.class));
            call.desc = "()Lnet/minecraft/world/entity/LivingEntity;";
            call.owner = OWNER;
            assertFalse(proof.ignores(OWNER, "player", DESC, Zombie.class));
        }
        var blocked = new ClassLoader(LOADER) {
            @Override public Class<?> loadClass(String name) throws ClassNotFoundException {
                if (name.equals(Player.class.getName())) throw new ClassNotFoundException();
                return super.loadClass(name);
            }
        };
        assertFalse(new Idle(IdleTest::read, blocked).ignores(OWNER, "player", DESC, Zombie.class));
    }

    @Test public void finiteWorkBudget() {
        var node = read(OWNER);
        var player = node.methods.stream().filter(m -> m.name.equals("player")).findFirst().orElseThrow();
        for (int i = 0; i < 5000; i++) player.instructions.insert(new InsnNode(NOP));
        assertFalse(new Idle(n -> node, LOADER).ignores(OWNER, "player", DESC, Zombie.class));
    }
}
