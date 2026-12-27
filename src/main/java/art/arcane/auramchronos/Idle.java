package art.arcane.auramchronos;

import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import static art.arcane.auramchronos.Idle.Value.*;
import static org.objectweb.asm.Opcodes.*;

/** Proves a listener body idle for an exact living tick subject on the server. Anything uncertain keeps the listener. */
public final class Idle {
    public interface Source { ClassNode find(String internalName); }

    private static final int DEPTH = 12, STEPS = 4096;
    private static final String ENTITY_EVENT = "net/minecraftforge/event/entity/EntityEvent";
    private static final String LIVING_EVENT = "net/minecraftforge/event/entity/living/LivingEvent";
    private static final String TICK = LIVING_EVENT + "$LivingTickEvent";
    private static final String ENTITY = "net/minecraft/world/entity/Entity", LIVING = "net/minecraft/world/entity/LivingEntity";
    private static final String WORLD = "net/minecraft/world/level/Level";
    private static final Set<String> EVENTS = Set.of(TICK, LIVING_EVENT, ENTITY_EVENT);
    private final Source source;
    private final ClassLoader loader;

    public Idle(Source source, ClassLoader loader) {
        this.source = source;
        this.loader = loader;
    }

    public boolean ignores(String owner, String method, String descriptor, Class<?> subject) {
        try {
            var types = Type.getArgumentTypes(descriptor);
            if (types.length == 0 || !types[types.length - 1].equals(Type.getType(type(TICK)))
                    || Type.getReturnType(descriptor) != Type.VOID_TYPE || !type(LIVING).isAssignableFrom(subject)) return false;
            var args = new Object[types.length];
            Arrays.fill(args, UNKNOWN);
            args[args.length - 1] = EVENT;
            var listener = node(owner);
            var entry = method(listener, method, descriptor);
            new Proof(subject, type(owner)).run(listener, entry, (entry.access & ACC_STATIC) == 0 ? RECEIVER : null, args);
            return true;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
            return false;
        }
    }

    private Class<?> type(String name) throws ClassNotFoundException {
        return Class.forName(name.replace('/', '.'), false, loader);
    }

    private ClassNode node(String owner) {
        var node = source.find(owner);
        if (node == null || !owner.equals(node.name)) throw STOP;
        return node;
    }

    private static MethodNode method(ClassNode node, String name, String desc) {
        for (var m : node.methods) if (name.equals(m.name) && desc.equals(m.desc)) return m;
        throw STOP;
    }

    private static final RuntimeException STOP = new RuntimeException() {
        @Override public Throwable fillInStackTrace() { return this; }
    };

    enum Value { UNKNOWN, NIL, EVENT, SUBJECT, LEVEL, RECEIVER, STRING, VOID }

    private static final class Path {
        AbstractInsnNode next;
        final Object[] locals;
        final ArrayDeque<Object> stack;

        Path(MethodNode m, Object receiver, Object[] args) {
            next = m.instructions.getFirst();
            locals = new Object[m.maxLocals];
            stack = new ArrayDeque<>();
            int slot = 0;
            if (receiver != null) locals[slot++] = receiver;
            var types = Type.getArgumentTypes(m.desc);
            for (int i = 0; i < args.length; i++) {
                locals[slot] = args[i];
                slot += types[i].getSize();
            }
        }

        Path(Path from, LabelNode target) {
            next = target;
            locals = from.locals.clone();
            stack = new ArrayDeque<>(from.stack);
        }
    }

    private record Call(String owner, String name, String desc) {}

    private final class Proof {
        final Class<?> subject, listener;
        final Set<Call> active = new HashSet<>();
        int steps = STEPS;

        Proof(Class<?> subject, Class<?> listener) {
            this.subject = subject;
            this.listener = listener;
        }

        Object run(ClassNode owner, MethodNode m, Object receiver, Object[] args) throws ReflectiveOperationException {
            var call = new Call(owner.name, m.name, m.desc);
            if (active.size() >= DEPTH || !active.add(call) || (m.access & (ACC_SYNCHRONIZED | ACC_ABSTRACT | ACC_NATIVE)) != 0
                    || m.name.startsWith("<") || !m.tryCatchBlocks.isEmpty()) throw STOP;
            // Even an empty static method can run a class initializer the first time.
            if (receiver == null && (!"java/lang/Object".equals(owner.superName) || !owner.interfaces.isEmpty()
                    || owner.methods.stream().anyMatch(other -> other.name.equals("<clinit>")))) throw STOP;
            var pending = new ArrayDeque<Path>();
            pending.push(new Path(m, receiver, args));
            Object result = null;
            paths: while (!pending.isEmpty()) {
                var path = pending.pop();
                var stack = path.stack;
                while (true) {
                    var insn = path.next;
                    if (insn == null || --steps < 0) throw STOP;
                    path.next = insn.getNext();
                    int op = insn.getOpcode();
                    switch (op) {
                        case -1, NOP -> {}
                        case ACONST_NULL -> stack.push(NIL);
                        case ICONST_M1, ICONST_0, ICONST_1, ICONST_2, ICONST_3, ICONST_4, ICONST_5 -> stack.push(op - ICONST_0);
                        case BIPUSH, SIPUSH -> stack.push(((IntInsnNode) insn).operand);
                        case LDC -> {
                            Object c = ((LdcInsnNode) insn).cst;
                            if (c instanceof String) stack.push(STRING);
                            else if (c instanceof Integer) stack.push(c);
                            else throw STOP;
                        }
                        case ALOAD, ILOAD -> stack.push(path.locals[((VarInsnNode) insn).var]);
                        case ASTORE, ISTORE -> path.locals[((VarInsnNode) insn).var] = stack.pop();
                        case DUP -> stack.push(stack.element());
                        case POP -> stack.pop();
                        case INSTANCEOF, CHECKCAST -> {
                            Object value = stack.pop();
                            var target = type(((TypeInsnNode) insn).desc);
                            Object fits = instance(value, target);
                            if (op == INSTANCEOF) stack.push(fits);
                            else if (value == NIL || Integer.valueOf(1).equals(fits)) stack.push(value);
                            else throw STOP;
                        }
                        case IADD, ISUB, IMUL, IREM, IDIV, IAND, IOR, IXOR -> {
                            Object right = stack.pop();
                            stack.push(arithmetic(op, stack.pop(), right));
                        }
                        case GETFIELD -> stack.push(read((FieldInsnNode) insn, stack.pop()));
                        case INVOKESTATIC, INVOKESPECIAL, INVOKEVIRTUAL, INVOKEINTERFACE -> {
                            Object value = invoke((MethodInsnNode) insn, stack);
                            if (value != VOID) stack.push(value);
                        }
                        case GOTO -> path.next = ((JumpInsnNode) insn).label;
                        case IFNULL, IFNONNULL, IFEQ, IFNE, IFLT, IFLE, IFGT, IFGE,
                                IF_ICMPEQ, IF_ICMPNE, IF_ICMPLT, IF_ICMPLE, IF_ICMPGT, IF_ICMPGE, IF_ACMPEQ, IF_ACMPNE -> {
                            var target = ((JumpInsnNode) insn).label;
                            Boolean jump = branch(op, stack);
                            if (jump == null) pending.push(new Path(path, target));
                            else if (jump) path.next = target;
                        }
                        case RETURN, ARETURN, IRETURN -> {
                            Object value = op == RETURN ? VOID : stack.pop();
                            if (op == IRETURN && value instanceof Integer i) value = narrow(i, Type.getReturnType(m.desc));
                            result = result == null || result.equals(value) ? value : UNKNOWN;
                            continue paths;
                        }
                        default -> throw STOP;
                    }
                }
            }
            active.remove(call);
            return result;
        }

        Object instance(Object value, Class<?> target) throws ClassNotFoundException {
            if (value == NIL) return 0;
            if (value == SUBJECT) return target.isAssignableFrom(subject) ? 1 : 0;
            if (value == EVENT) return target.isAssignableFrom(type(TICK)) ? 1 : 0;
            if (value == STRING) return target.isAssignableFrom(String.class) ? 1 : 0;
            if (value == LEVEL && target.isAssignableFrom(type(WORLD))) return 1;
            if (value == RECEIVER && target.isAssignableFrom(listener)) return 1;
            return UNKNOWN;
        }

        // Only the vanilla fields. tickCount may have any value, even on the first turn we see.
        Object read(FieldInsnNode f, Object value) throws ReflectiveOperationException {
            if (value == LEVEL && f.owner.equals(WORLD) && f.desc.equals("Z")
                    && (f.name.equals("isClientSide") || f.name.equals("f_46443_"))
                    && type(WORLD).getField(f.name).getType() == boolean.class) return 0;
            if (value == SUBJECT && f.desc.equals("I") && (f.name.equals("tickCount") || f.name.equals("f_19797_"))
                    && type(f.owner).isAssignableFrom(subject) && type(f.owner).getField(f.name).getDeclaringClass() == type(ENTITY)) return UNKNOWN;
            throw STOP;
        }

        Object invoke(MethodInsnNode c, ArrayDeque<Object> stack) throws ReflectiveOperationException {
            var args = new Object[Type.getArgumentTypes(c.desc).length];
            for (int i = args.length - 1; i >= 0; i--) args[i] = stack.pop();
            Object receiver = c.getOpcode() == INVOKESTATIC ? null : stack.pop();
            if (receiver == UNKNOWN || receiver == NIL) throw STOP;

            // Forge's covariant getEntity and its bridges refer to the same entity. Cancellation is a plain flag.
            if (receiver == EVENT && c.getOpcode() == INVOKEVIRTUAL && EVENTS.contains(c.owner)) {
                if (c.name.equals("getEntity") && (c.desc.equals("()L" + ENTITY + ";")
                        || !c.owner.equals(ENTITY_EVENT) && c.desc.equals("()L" + LIVING + ";"))) return SUBJECT;
                if (c.name.equals("isCanceled") && c.desc.equals("()Z")) return UNKNOWN;
            }
            // getCommandSenderWorld calls level virtually. Both calls must still reach Entity.
            if (receiver == SUBJECT && c.getOpcode() == INVOKEVIRTUAL && c.desc.equals("()L" + WORLD + ";")
                    && type(ENTITY).isAssignableFrom(type(c.owner)) && type(c.owner).isAssignableFrom(subject)) {
                String level = switch (c.name) {
                    case "getCommandSenderWorld", "level" -> "level";
                    case "m_20193_", "m_9236_" -> "m_9236_";
                    default -> null;
                };
                if (level != null) {
                    if (!vanilla(c.name) || !level.equals(c.name) && !vanilla(level)) throw STOP;
                    return LEVEL;
                }
            }

            Class<?> owner = type(c.owner);
            if (owner.getClassLoader() == null || owner.getClassLoader() == ClassLoader.getPlatformClassLoader()
                    || c.owner.startsWith("net/minecraft/") || c.owner.startsWith("net/minecraftforge/")) throw STOP;
            var code = node(c.owner);
            var target = method(code, c.name, c.desc);
            if ((receiver == null) != ((target.access & ACC_STATIC) != 0)) throw STOP;
            if (receiver != null && (target.access & (ACC_PRIVATE | ACC_FINAL)) == 0 && (code.access & ACC_FINAL) == 0) {
                // A registered instance may be a subclass. Only the mob has a known dispatch target.
                if (receiver != SUBJECT || (target.access & ACC_PUBLIC) == 0 || c.getOpcode() == INVOKESPECIAL) throw STOP;
                for (Class<?> t = subject; t != owner; t = t.getSuperclass()) {
                    if (t == null) throw STOP;
                    for (var override : t.getDeclaredMethods())
                        if (override.getName().equals(c.name) && Type.getMethodDescriptor(override).equals(c.desc)) throw STOP;
                }
            }
            return run(code, target, receiver, args);
        }

        boolean vanilla(String name) throws ReflectiveOperationException {
            var getter = subject.getMethod(name);
            return getter.getDeclaringClass() == type(ENTITY) && getter.getReturnType() == type(WORLD);
        }
    }

    private static int narrow(int i, Type result) {
        return switch (result.getSort()) {
            case Type.BOOLEAN -> i & 1;
            case Type.BYTE -> (byte) i;
            case Type.CHAR -> (char) i;
            case Type.SHORT -> (short) i;
            default -> i;
        };
    }

    private static Object arithmetic(int op, Object left, Object right) {
        if ((op == IREM || op == IDIV) && (right == UNKNOWN || right.equals(0))) throw STOP;
        if (!(left instanceof Integer a) || !(right instanceof Integer b)) return UNKNOWN;
        return switch (op) {
            case IADD -> a + b;
            case ISUB -> a - b;
            case IMUL -> a * b;
            case IREM -> a % b;
            case IDIV -> a / b;
            case IAND -> a & b;
            case IOR -> a | b;
            case IXOR -> a ^ b;
            default -> throw STOP;
        };
    }

    private static Boolean branch(int op, ArrayDeque<Object> stack) {
        Object value = stack.pop();
        if (op == IFNULL || op == IFNONNULL) return value == UNKNOWN ? null : (value == NIL) == (op == IFNULL);
        if (op == IF_ACMPEQ || op == IF_ACMPNE) {
            Object other = stack.pop();
            if (value == UNKNOWN || other == UNKNOWN || value != NIL && other != NIL) return null;
            return (value == other) == (op == IF_ACMPEQ);
        }
        Object left = op >= IF_ICMPEQ ? stack.pop() : value;
        Object right = op >= IF_ICMPEQ ? value : 0;
        if (!(left instanceof Integer a) || !(right instanceof Integer b)) return null;
        return switch (op) {
            case IFEQ, IF_ICMPEQ -> a.equals(b);
            case IFNE, IF_ICMPNE -> !a.equals(b);
            case IFLT, IF_ICMPLT -> a < b;
            case IFLE, IF_ICMPLE -> a <= b;
            case IFGT, IF_ICMPGT -> a > b;
            case IFGE, IF_ICMPGE -> a >= b;
            default -> throw STOP;
        };
    }
}
